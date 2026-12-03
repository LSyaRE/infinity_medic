package com.luminesway.infinityclinic.sync

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.auth.AuthApi
import com.luminesway.infinityclinic.auth.AuthResult
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicApi
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.patients.PatientApi
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.cleanName
import com.luminesway.infinityclinic.settings.isAllowedServerUrl
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.time.Clock

enum class SyncKind { PROFILE, CLINIC, BRANCH, PATIENT }

/** Which record a conflict is about, in this computer's ids. */
@Serializable
data class SyncTarget(val kind: SyncKind, val clinicId: Long = 0, val branchId: Long = 0, val document: String = "") {
    val key: String get() = when (kind) {
        SyncKind.PROFILE -> "profile"
        SyncKind.CLINIC -> "clinic:$clinicId"
        SyncKind.BRANCH -> "branch:$branchId"
        SyncKind.PATIENT -> "patient:$clinicId:$document"
    }
}

/** A record waiting for the user to pick, field by field, what stays. [merged] already has every other field merged. */
@Serializable
data class SyncConflict(val target: SyncTarget, val title: String, val merged: JsonObject, val fields: List<FieldConflict>)

/**
 * What a computer remembers about syncing one account with one server: which local ids are which remote ids,
 * every record as it was at its last sync (the merge base) and the conflicts still open.
 */
@Serializable
data class SyncState(
    val clinics: Map<Long, Long> = emptyMap(),
    val branches: Map<Long, Long> = emptyMap(),
    val base: Map<String, JsonObject> = emptyMap(),
    val conflicts: List<SyncConflict> = emptyList(),
    val lastSync: Long? = null,
)

/** Why a sync stopped. Everything uploaded before it is kept, so the next one picks up from there. */
enum class SyncError {
    NETWORK, LOCAL_SESSION, REMOTE_SESSION, WRONG_PASSWORD, REJECTED,
    /** R-23: the remote server is plain http:// outside this computer ([isAllowedServerUrl]); nothing is sent. */
    INSECURE,
}

/** R-23: stops before anything, password included, goes to a server that isn't [isAllowedServerUrl]. */
internal fun requireAllowedServer(remoteUrl: String) {
    if (!isAllowedServerUrl(remoteUrl)) throw SyncFailure(SyncError.INSECURE)
}

class SyncFailure(val error: SyncError) : Exception(error.name)

private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

internal val PROFILE_FIELDS = listOf("name", "phone", "title", "acessRegistration", "photo", "cedula", "profession", "specialty")
internal val CLINIC_FIELDS = listOf("name", "logo", "sharePatients", "taxId", "phone", "email")
internal val BRANCH_FIELDS = listOf("name", "address", "city", "phone", "typology", "ruesCode", "permitExpiresOn")
// nameNeedsReview isn't merged: each server clears it itself once the first surname is filled in.
internal val PATIENT_FIELDS = listOf(
    "firstSurname", "secondSurname", "firstName", "middleName", "birthDate", "sex", "phone", "email", "address", "emergencyName", "emergencyRelation", "emergencyPhone",
    "bloodType", "allergies", "conditions", "medications", "documentType",
)

private fun fieldsOf(kind: SyncKind) = when (kind) {
    SyncKind.PROFILE -> PROFILE_FIELDS
    SyncKind.CLINIC -> CLINIC_FIELDS
    SyncKind.BRANCH -> BRANCH_FIELDS
    SyncKind.PATIENT -> PATIENT_FIELDS
}

private fun <T> encode(serializer: KSerializer<T>, value: T): JsonObject = json.encodeToJsonElement(serializer, value).jsonObject

/** [this] record with [fields] taken from [from]. */
private fun <T> T.withFields(serializer: KSerializer<T>, from: JsonObject, fields: List<String>): T =
    json.decodeFromJsonElement(serializer, JsonObject(encode(serializer, this) + fields.mapNotNull { f -> from[f]?.let { f to it } }))

private fun JsonObject.sameAs(other: JsonObject, fields: List<String>) = fields.all { this[it] == other[it] }

private fun <T> ApiResult<T>.ok(remote: Boolean): T = when (this) {
    is ApiResult.Ok -> value
    ApiResult.SessionExpired -> throw SyncFailure(if (remote) SyncError.REMOTE_SESSION else SyncError.LOCAL_SESSION)
    ApiResult.Rejected -> throw SyncFailure(SyncError.REJECTED)
    ApiResult.Conflict, ApiResult.Failed -> throw SyncFailure(SyncError.NETWORK)
}

/**
 * Signs in to the remote server as [email], creating the account there if it doesn't exist yet. If it exists,
 * [password] must be the remote one, so nobody takes over an account on the server from a computer of their own.
 */
suspend fun connectRemote(remoteUrl: String, email: String, password: String): String {
    requireAllowedServer(remoteUrl)
    val api = AuthApi(server = { remoteUrl })
    val result = api.register(email, password).let { if (it is AuthResult.EmailTaken) api.login(email, password) else it }
    return when (result) {
        is AuthResult.Success -> result.session.token
        AuthResult.InvalidCredentials, AuthResult.InvalidData, AuthResult.EmailTaken -> throw SyncFailure(SyncError.WRONG_PASSWORD)
        AuthResult.NetworkError -> throw SyncFailure(SyncError.NETWORK)
    }
}

/**
 * Uploads one account's data from this computer's server to a remote one: profile, the clinics it owns with their
 * branches and team, and their patients. Local first: this computer is never changed except to apply a merge.
 * Records changed on both sides become [SyncConflict]s instead of being overwritten.
 * ponytail: one pass over everything per run; send only what changed since [SyncState.lastSync] past a few thousand patients.
 */
class SyncEngine(
    remoteUrl: String,
    private val localToken: String,
    private val remoteToken: String,
    initial: SyncState,
    localUrl: () -> String = { currentServerUrl },
) {
    init { requireAllowedServer(remoteUrl) }

    private val local = Side(AuthApi(server = localUrl), ClinicApi(server = localUrl), PatientApi(server = localUrl), localToken, remote = false)
    private val remote = Side(
        AuthApi(server = { remoteUrl }), ClinicApi(server = { remoteUrl }), PatientApi(server = { remoteUrl }), remoteToken, remote = true,
    )
    private val clinicMap = initial.clinics.toMutableMap()
    private val branchMap = initial.branches.toMutableMap()
    private val base = initial.base.toMutableMap()
    private val conflicts = initial.conflicts.toMutableList()
    private var lastSync = initial.lastSync

    /** Everything done so far, also after a failure: saving it keeps what was uploaded. */
    val state: SyncState get() = SyncState(clinicMap, branchMap, base, conflicts.toList(), lastSync)

    private class Side(val auth: AuthApi, val clinics: ClinicApi, val patients: PatientApi, val token: String, val remote: Boolean)

    /** [progress] gets (done, total) records as the upload goes. */
    suspend fun run(progress: (Int, Int) -> Unit = { _, _ -> }) {
        val profile = local.profile()
        syncRecord(SyncTarget(SyncKind.PROFILE), profile.displayName, encode(Profile.serializer(), profile), encode(Profile.serializer(), remote.profile()))

        val localClinics = local.ownClinics()
        var remoteClinics = remote.ownClinics()
        // Deleted here since the last sync: delete it there too (logically; the server keeps it restorable).
        for ((lid, rid) in clinicMap.toMap()) if (localClinics.none { it.id == lid }) {
            if (remoteClinics.any { it.id == rid }) remote.clinics.delete(remoteToken, rid).ok(true)
            clinicMap -= lid
        }
        val total = localClinics.sumOf { local.patientsOf(it.id).size }.coerceAtLeast(1)
        var done = 0
        for (lc in localClinics) {
            val rid = clinicMap[lc.id]
                ?: remoteClinics.firstOrNull { rc -> rc.id !in clinicMap.values && cleanName(rc.name).equals(cleanName(lc.name), true) }?.id
                ?: remote.clinics.save(remoteToken, lc.copy(id = 0, branches = lc.branches.map { it.copy(id = 0) })).ok(true).id
            clinicMap[lc.id] = rid
            remoteClinics = remote.ownClinics()
            val rc = remoteClinics.firstOrNull { it.id == rid } ?: continue // deleted on the server: not brought back
            syncRecord(SyncTarget(SyncKind.CLINIC, lc.id), lc.name, encode(Clinic.serializer(), lc), encode(Clinic.serializer(), rc))
            syncBranches(lc, rid)
            syncMembers(lc.id, rid)
            done = syncPatients(lc.id, rid) { progress(done + it, total) } + done
        }
        lastSync = Clock.System.now().toEpochMilliseconds()
        progress(total, total)
    }

    /** Applies the user's picks to a conflict, on both sides, and closes it. */
    suspend fun resolve(conflict: SyncConflict, keepLocal: Map<String, Boolean>) {
        val merged = resolve(conflict.merged, conflict.fields, keepLocal)
        write(conflict.target, merged, local)
        write(conflict.target, merged, remote)
        base[conflict.target.key] = merged
        conflicts.removeAll { it.target == conflict.target }
    }

    private suspend fun syncBranches(lc: Clinic, rid: Long) {
        var rc = remote.clinic(rid) ?: return
        val missing = lc.branches.filter { lb ->
            val match = branchMap[lb.id]?.let { id -> rc.branches.firstOrNull { it.id == id } }
                ?: rc.branches.firstOrNull { rb -> rb.id !in branchMap.values && cleanName(rb.name).equals(cleanName(lb.name), true) }
            if (match != null) branchMap[lb.id] = match.id
            match == null
        }
        if (missing.isNotEmpty()) {
            rc = remote.clinics.save(remoteToken, rc.copy(branches = rc.branches + missing.map { it.copy(id = 0) })).ok(true)
            for (lb in missing) {
                rc.branches.firstOrNull { cleanName(it.name).equals(cleanName(lb.name), true) }?.let { branchMap[lb.id] = it.id }
                base[SyncTarget(SyncKind.BRANCH, branchId = lb.id).key] = encode(Branch.serializer(), lb)
            }
        }
        for (lb in lc.branches) {
            val rb = rc.branches.firstOrNull { it.id == branchMap[lb.id] } ?: continue
            syncRecord(SyncTarget(SyncKind.BRANCH, lc.id, lb.id), lb.name, encode(Branch.serializer(), lb), encode(Branch.serializer(), rb))
        }
    }

    /** Team: additions and removals made here go up. People are only added or removed, never edited, so nothing conflicts. */
    private suspend fun syncMembers(lid: Long, rid: Long) {
        val mine = local.clinics.members(localToken, lid).ok(false)
        val theirs = remote.clinics.members(remoteToken, rid).ok(true)
        fun key(email: String) = "member:$lid:$email"
        for (m in mine) {
            val known = key(m.email) in base
            val there = theirs.any { it.email == m.email }
            val branch = branchMap[m.branchId] ?: continue
            // Not there but synced before: removed on the server, not brought back.
            if (!there && !known) remote.clinics.addMember(remoteToken, rid, Member(m.email, m.role, branch)).ok(true)
            base[key(m.email)] = JsonObject(emptyMap())
        }
        for (k in base.keys.filter { it.startsWith(key("")) }) {
            val email = k.removePrefix(key(""))
            if (mine.none { it.email == email }) {
                if (theirs.any { it.email == email }) remote.clinics.removeMember(remoteToken, rid, email).ok(true)
                base -= k
            }
        }
    }

    /** Returns how many patients it went through. */
    private suspend fun syncPatients(lid: Long, rid: Long, progress: (Int) -> Unit): Int {
        val mine = local.patientsOf(lid)
        val theirs = remote.patientsOf(rid).associateBy { it.document }
        mine.forEachIndexed { i, p ->
            val target = SyncTarget(SyncKind.PATIENT, lid, document = p.document)
            val r = theirs[p.document]
            when {
                r != null -> syncRecord(target, p.fullName, encode(PatientSummary.serializer(), p), encode(PatientSummary.serializer(), r))
                target.key !in base -> {
                    val sent = p.copy(branchId = p.branchId?.let(branchMap::get), branchName = null, clinicId = 0)
                    when (val result = remote.patients.create(remoteToken, rid, sent)) {
                        is ApiResult.Ok, ApiResult.Conflict -> {} // Conflict: deleted on the server, its document stays taken
                        else -> result.ok(true)
                    }
                    base[target.key] = encode(PatientSummary.serializer(), p)
                }
                // In the base but gone from the server: deleted there, not brought back.
            }
            progress(i + 1)
        }
        val prefix = SyncTarget(SyncKind.PATIENT, lid).key
        for (k in base.keys.filter { it.startsWith(prefix) }) {
            val document = k.removePrefix(prefix)
            if (mine.none { it.document == document }) {
                if (document in theirs) remote.patients.delete(remoteToken, rid, document).ok(true)
                base -= k
            }
        }
        return mine.size
    }

    /** Merges one record; writes the result where it differs, or files a conflict. Open conflicts wait for the user. */
    private suspend fun syncRecord(target: SyncTarget, title: String, mine: JsonObject, theirs: JsonObject) {
        if (conflicts.any { it.target == target }) return
        val fields = fieldsOf(target.kind)
        val result = merge3(base[target.key], mine, theirs, fields)
        if (result.conflicts.isNotEmpty()) {
            conflicts += SyncConflict(target, title, result.merged, result.conflicts)
            return
        }
        if (!result.merged.sameAs(theirs, fields)) write(target, result.merged, remote)
        if (!result.merged.sameAs(mine, fields)) write(target, result.merged, local)
        base[target.key] = result.merged
    }

    /** Stores [merged]'s fields in [side]'s copy of the record. */
    private suspend fun write(target: SyncTarget, merged: JsonObject, side: Side) {
        val fields = fieldsOf(target.kind)
        val clinicId = if (!side.remote || target.kind == SyncKind.PROFILE) target.clinicId else clinicMap[target.clinicId] ?: return
        when (target.kind) {
            SyncKind.PROFILE -> side.auth.saveProfile(side.token, side.profile().withFields(Profile.serializer(), merged, fields)).ok(side.remote)
            SyncKind.CLINIC -> {
                val clinic = side.clinic(clinicId) ?: return
                side.clinics.save(side.token, clinic.withFields(Clinic.serializer(), merged, fields)).ok(side.remote)
            }
            SyncKind.BRANCH -> {
                val clinic = side.clinic(clinicId) ?: return
                val branchId = if (side.remote) branchMap[target.branchId] ?: return else target.branchId
                val branches = clinic.branches.map { if (it.id == branchId) it.withFields(Branch.serializer(), merged, fields) else it }
                side.clinics.save(side.token, clinic.copy(branches = branches)).ok(side.remote)
            }
            SyncKind.PATIENT -> {
                val patient = side.patientsOf(clinicId).firstOrNull { it.document == target.document } ?: return
                side.patients.update(side.token, clinicId, patient.withFields(PatientSummary.serializer(), merged, fields)).ok(side.remote)
            }
        }
    }

    private suspend fun Side.profile(): Profile = auth.profile(token).ok(remote)
    private suspend fun Side.ownClinics(): List<Clinic> = clinics.list(token).ok(remote).filter { it.isAdmin }
    private suspend fun Side.clinic(id: Long): Clinic? = ownClinics().firstOrNull { it.id == id }
    /** Its own patients only: a sharing clinic's list also has the other clinics' ones. */
    private suspend fun Side.patientsOf(clinicId: Long): List<PatientSummary> =
        patients.list(token, clinicId).ok(remote).filter { it.clinicId == clinicId }
}
