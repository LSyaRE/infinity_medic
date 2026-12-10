package com.luminesway.infinityclinic.sync

import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clientOutdated
import com.luminesway.infinityclinic.currentServerUrl
import com.luminesway.infinityclinic.serverEpoch
import com.luminesway.infinityclinic.audit.ACCESS_LOG_BATCH
import com.luminesway.infinityclinic.audit.AccessLogImport
import com.luminesway.infinityclinic.auth.AuthApi
import com.luminesway.infinityclinic.auth.AuthResult
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicApi
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.medications.Medication
import com.luminesway.infinityclinic.medications.MedicationApi
import com.luminesway.infinityclinic.medications.editsMedications
import com.luminesway.infinityclinic.medications.sameContent
import com.luminesway.infinityclinic.patients.CONTACT_FIELDS
import com.luminesway.infinityclinic.consultations.Consent
import com.luminesway.infinityclinic.consultations.ConsentApi
import com.luminesway.infinityclinic.consultations.ExamOrder
import com.luminesway.infinityclinic.consultations.ExamOrderApi
import com.luminesway.infinityclinic.consultations.ExamResult
import com.luminesway.infinityclinic.consultations.Consultation
import com.luminesway.infinityclinic.consultations.ConsultationApi
import com.luminesway.infinityclinic.consultations.Prescription
import com.luminesway.infinityclinic.consultations.PrescriptionApi
import com.luminesway.infinityclinic.consultations.RestCertificate
import com.luminesway.infinityclinic.consultations.RestCertificateApi
import com.luminesway.infinityclinic.patients.PatientApi
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.settings.isAllowedServerUrl
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

enum class SyncKind { PROFILE, CLINIC, BRANCH, PATIENT }

/**
 * Which record a conflict is about, in this computer's ids. A16: a patient by its [uid], the same on both sides,
 * since its document may be corrected on either; [document] is only what this side called it when the conflict arose.
 */
@Serializable
data class SyncTarget(val kind: SyncKind, val clinicId: Long = 0, val branchId: Long = 0, val document: String = "", val uid: String = "") {
    val key: String get() = when (kind) {
        SyncKind.PROFILE -> "profile"
        SyncKind.CLINIC -> "clinic:$clinicId"
        SyncKind.BRANCH -> "branch:$branchId"
        SyncKind.PATIENT -> "patient:$clinicId:$uid"
    }
}

/** A record waiting for the user to pick, field by field, what stays. [merged] already has every other field merged. */
@Serializable
data class SyncConflict(val target: SyncTarget, val title: String, val merged: JsonObject, val fields: List<FieldConflict>)

/**
 * What a computer remembers about syncing one account with one server: which local ids are which remote ids,
 * every record as it was at its last sync (the merge base) and the conflicts still open.
 * The id maps belong to the computer, not the account ([SyncController] keeps them in one file per server), so a
 * member can sync a clinic its administrator mapped from here. [pending] names the clinics where the account is a
 * member that can't sync yet: not mapped from here, or the server doesn't count it in their team yet.
 */
@Serializable
data class SyncState(
    val clinics: Map<Long, Long> = emptyMap(),
    val branches: Map<Long, Long> = emptyMap(),
    val base: Map<String, JsonObject> = emptyMap(),
    val conflicts: List<SyncConflict> = emptyList(),
    val lastSync: Long? = null,
    val pending: List<String> = emptyList(),
    /** A09: each database's epoch ("local", "remote") when [base] and [conflicts] last matched it. Kept per account. */
    val epochs: Map<String, String> = emptyMap(),
    /** A09: likewise for [clinics] and [branches], kept with them in the server's file, so one reset serves every account. */
    val mapEpochs: Map<String, String> = emptyMap(),
    /**
     * This computer's id, the same for every account: tells the central server whose telemetry (A12) and access log
     * (A04) it gets. A UUID made on the first sync, kept in the server's file with the id maps.
     */
    val nodeId: String = "",
    /** A04: per local clinic, the hash of the last access-log line the central server took. Kept with [clinics]. */
    val logCursors: Map<Long, String> = emptyMap(),
)

/** R-23: stops before anything, password included, goes to a server that isn't [isAllowedServerUrl]. */
internal fun requireAllowedServer(remoteUrl: String) {
    if (!isAllowedServerUrl(remoteUrl)) throw SyncFailure(SyncError.INSECURE)
}

class SyncFailure(val error: SyncError) : Exception(error.name)

private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

internal val PROFILE_FIELDS = listOf("name", "phone", "title", "acessRegistration", "photo", "cedula", "profession", "specialty")
// A13: the logo by its hash; the clinic list doesn't carry the bytes, [write] copies them.
internal val CLINIC_FIELDS = listOf("name", "logoHash", "sharePatients", "taxId", "phone", "email")
internal val BRANCH_FIELDS = listOf("name", "address", "city", "phone", "typology", "ruesCode", "permitExpiresOn", "province")
// nameNeedsReview isn't merged: each server clears it itself once the first surname is filled in. Nor contactErasedAt:
// each server sets its own (R-32), and syncPatients answers an erasure on the other side instead of merging it.
// A16: the document merges like any field, since patients pair by uid: a correction on one side reaches the other.
internal val PATIENT_FIELDS = listOf(
    "document",
    "firstSurname", "secondSurname", "firstName", "middleName", "birthDate", "sex", "phone", "email", "address", "emergencyName", "emergencyRelation", "emergencyPhone",
    "bloodType", "allergies", "noKnownAllergies", "conditions", "medications", "documentType",
    "legallyIncapable", "representativeName", "representativeDocument", "representativeRelation", "representativePhone", "representativeDocumentType",
    "catastrophic",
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
    ApiResult.Conflict, ApiResult.Failed -> throw SyncFailure(if (clientOutdated) SyncError.CLIENT_OUTDATED else SyncError.NETWORK)
}

/** A listing; null if the server refused it (403: staff without clinical access, R-21). */
private fun <T> ApiResult<List<T>>.listedOrNull(remote: Boolean): List<T>? = if (this == ApiResult.Rejected) null else ok(remote)

/** What the server created; null if it refused it (400, 403, 409), so it stays on this side and is tried again. */
private fun <T> ApiResult<T>.createdOrNull(remote: Boolean): T? =
    if (this == ApiResult.Rejected || this == ApiResult.Conflict) null else ok(remote)

/**
 * Signs in to the remote server as [email], creating the account there if it doesn't exist yet. If it exists,
 * [password] must be the remote one, so nobody takes over an account on the server from a computer of their own.
 * F4, R-24: if the remote account has a second factor, [code] is its TOTP or recovery code; without it this throws
 * [SyncError.MFA_CODE_NEEDED], with a wrong one [SyncError.WRONG_MFA_CODE]. A 426 still wins over both (A06).
 */
suspend fun connectRemote(remoteUrl: String, email: String, password: String, code: String? = null): String {
    requireAllowedServer(remoteUrl)
    val api = AuthApi(server = { remoteUrl })
    val result = api.register(email, password).let { if (it is AuthResult.EmailTaken) api.login(email, password) else it }
    return when (result) {
        is AuthResult.Success -> result.session.token
        // TooManyAttempts: the server locked this e-mail after wrong passwords (R-24); the fix is the same.
        AuthResult.InvalidCredentials, AuthResult.InvalidData, AuthResult.EmailTaken, AuthResult.TooManyAttempts ->
            throw SyncFailure(SyncError.WRONG_PASSWORD)
        AuthResult.NetworkError -> throw SyncFailure(SyncError.NETWORK)
        AuthResult.ClientOutdated -> throw SyncFailure(SyncError.CLIENT_OUTDATED)
        is AuthResult.MfaRequired -> when (val second = api.verifyMfa(result.challenge, code ?: throw SyncFailure(SyncError.MFA_CODE_NEEDED))) {
            is AuthResult.Success -> second.session.token
            AuthResult.NetworkError -> throw SyncFailure(SyncError.NETWORK)
            AuthResult.ClientOutdated -> throw SyncFailure(SyncError.CLIENT_OUTDATED)
            else -> throw SyncFailure(SyncError.WRONG_MFA_CODE)
        }
    }
}

/**
 * Syncs one account's data between this computer's server and a remote one: profile, the clinics it owns with their
 * branches and team, and their patients; in clinics where it is a member, only the patients of its branch. Local first: what's here goes up, then what was created on the server from
 * another device comes down. Something synced before and missing on one side was deleted there and isn't brought back.
 * Records changed on both sides become [SyncConflict]s instead of being overwritten. The patients' clinical records
 * are never changed (R-12), so they are only added where missing, without merging ([syncClinical]).
 * ponytail: one pass over everything per run; send only what changed since [SyncState.lastSync] past a few thousand patients.
 * ponytail: appointments and schedules are not synced (F8): the agenda lives on the server the app points at. Sync them
 * only with a booking-conflict rule (refuse overlaps, notify the receptionist).
 */
class SyncEngine(
    private val remoteUrl: String,
    private val localToken: String,
    private val remoteToken: String,
    initial: SyncState,
    private val localUrl: () -> String = { currentServerUrl },
    /**
     * A12 (R-25, R-26): what to report to the remote server for a local clinic this account administers, after a
     * pass that finished; null sends nothing. Its failure never turns a good sync into a failed one.
     */
    private val telemetry: (localClinicId: Long, state: SyncState) -> NodeTelemetry? = { _, _ -> null },
) {
    init { requireAllowedServer(remoteUrl) }

    private val local = Side(localUrl, localToken, remote = false)
    private val remote = Side({ remoteUrl }, remoteToken, remote = true)
    /** The account's e-mail, the same on both servers: only its own clinical records travel (R-11). */
    private var email = ""
    private val clinicMap = initial.clinics.toMutableMap()
    private val branchMap = initial.branches.toMutableMap()
    private val base = initial.base.toMutableMap()
    private val conflicts = initial.conflicts.toMutableList()
    private var lastSync = initial.lastSync
    private var pending = initial.pending
    private var epochs = initial.epochs
    private var mapEpochs = initial.mapEpochs
    @OptIn(ExperimentalUuidApi::class)
    private val nodeId = initial.nodeId.ifEmpty { Uuid.random().toString() }
    private val logCursors = initial.logCursors.toMutableMap()

    /** Everything done so far, also after a failure: saving it keeps what was uploaded. */
    val state: SyncState get() =
        SyncState(clinicMap, branchMap, base, conflicts.toList(), lastSync, pending, epochs, mapEpochs, nodeId, logCursors.toMap())

    private class Side(url: () -> String, val token: String, val remote: Boolean) {
        val auth = AuthApi(server = url)
        val clinics = ClinicApi(server = url)
        val patients = PatientApi(server = url)
        val consultations = ConsultationApi(server = url)
        val prescriptions = PrescriptionApi(server = url)
        val certificates = RestCertificateApi(server = url)
        val consents = ConsentApi(server = url)
        val exams = ExamOrderApi(server = url)
        val medications = MedicationApi(server = url)
    }

    /** [progress] gets (done, total) records as the upload goes. */
    suspend fun run(progress: (Int, Int) -> Unit = { _, _ -> }) {
        // F4, R-24, D4: before anything is written. Its 403s would otherwise read as "no clinical access" (R-21) and
        // be skipped in silence, leaving a half sync. Own clinics and those it is a member of alike.
        // ponytail: one clinic needing MFA stops the whole run; skip only that clinic if accounts in several clinics complain.
        if (remote.clinics.list(remoteToken).ok(true).any { it.mfaSetupRequired }) throw SyncFailure(SyncError.MFA_SETUP_NEEDED)
        checkEpochs()
        val profile = local.profile()
        email = profile.email
        syncRecord(SyncTarget(SyncKind.PROFILE), profile.displayName, encode(Profile.serializer(), profile), encode(Profile.serializer(), remote.profile()))

        val localClinics = local.ownClinics()
        var remoteClinics = remote.ownClinics()
        // Deleted here since the last sync: delete it there too (logically; the server keeps it restorable).
        // Only clinics this account administers there: the map is shared with the computer's other accounts.
        for ((lid, rid) in clinicMap.toMap()) if (localClinics.none { it.id == lid } && remoteClinics.any { it.id == rid }) {
            remote.clinics.delete(remoteToken, rid).ok(true)
            clinicMap -= lid
        }
        val memberOf = local.clinics.list(localToken).ok(false).filter { !it.isAdmin }
        val total = (localClinics + memberOf).sumOf { local.patientsOf(it.id).size }.coerceAtLeast(1)
        var done = 0
        for (lc in localClinics) {
            // A08 (R-03): the same clinic on both sides has the same uid, whatever its name; never paired by name.
            val rid = clinicMap[lc.id]
                ?: remoteClinics.firstOrNull { it.uid == lc.uid }?.id
                ?: when (val created = remote.clinics.save(remoteToken, lc.copy(id = 0, branches = lc.branches.map { it.copy(id = 0) }))) {
                    ApiResult.Conflict -> continue // its uid is a clinic deleted on the server: not brought back
                    else -> created.ok(true).id
                }
            clinicMap[lc.id] = rid
            remoteClinics = remote.ownClinics()
            val rc = remoteClinics.firstOrNull { it.id == rid } ?: continue // deleted on the server: not brought back
            // Just created there by this pass: the first check couldn't see it (F4, D4). Only its empty shell went up.
            if (rc.mfaSetupRequired) throw SyncFailure(SyncError.MFA_SETUP_NEEDED)
            done = syncClinic(lc, rc) { progress(done + it, total) } + done
        }
        // Created on the server from another device: comes down. Deleted here ones already left clinicMap and the server.
        for (rc in remote.ownClinics().filter { it.id !in clinicMap.values }) {
            // With its uid (A08); a Conflict is a clinic deleted here, which isn't brought back either. With its branches
            // (O2: a clinic needs one), which syncBranches then pairs by uid, as an upload does.
            val lc = local.clinics.save(localToken, rc.copy(id = 0, branches = rc.branches.map { it.copy(id = 0) })).createdOrNull(false) ?: continue
            clinicMap[lc.id] = rc.id
            base[SyncTarget(SyncKind.CLINIC, lc.id).key] = encode(Clinic.serializer(), lc)
            syncClinic(lc, rc) {}
        }
        // Member: only its branch's patients. The clinic, its branches and team are the administrator's to sync.
        val remoteMemberOf = remote.clinics.list(remoteToken).ok(true).filter { !it.isAdmin }
        pending = memberOf.filter { lc ->
            val rc = remoteMemberOf.firstOrNull { it.id == clinicMap[lc.id] } ?: return@filter true
            syncMedications(lc.id, rc.id, lc.editsMedications)
            done = syncPatients(lc.id, rc.id, onlyBranch = lc.myBranchId) { progress(done + it, total) } + done
            false
        }.map { it.name }
        lastSync = Clock.System.now().toEpochMilliseconds()
        for (lc in localClinics) {
            val rid = clinicMap[lc.id] ?: continue
            val report = telemetry(lc.id, state) ?: continue
            // The answer is ignored: telemetry never fails a sync (A12).
            runCatching { remote.clinics.sendTelemetry(remoteToken, rid, report) }
        }
        progress(total, total)
    }

    /**
     * A09 (R-12, R-33): a restore on either side, told by a new database epoch (see [SyncState.epochs]): what the merge base
     * remembers may no longer be there, and must not read as deleted (here, deleted on the other side; there, not
     * uploaded again). So the base and open conflicts are forgotten, and the id maps too (a restored database reuses
     * ids): clinics and branches pair up again by uid (A08), records merge without a base (an empty value is filled, two
     * different ones become a conflict). An empty epoch (an older server) is no change.
     */
    private suspend fun checkEpochs() {
        val now = mapOf("local" to localUrl(), "remote" to remoteUrl)
            .mapValues { (_, url) -> serverEpoch(url) ?: throw SyncFailure(SyncError.NETWORK) }
            .filterValues { it.isNotEmpty() }
        fun changed(known: Map<String, String>) = now.any { (side, epoch) -> known[side].let { it != null && it != epoch } }
        if (changed(epochs)) {
            base.clear()
            conflicts.clear()
        }
        if (changed(mapEpochs)) {
            clinicMap.clear()
            branchMap.clear()
            logCursors.clear() // A04: the central server may have lost lines it took; it skips the ones it still has
        }
        epochs += now
        mapEpochs += now
    }

    /** Applies the user's picks to a conflict, on both sides, and closes it. */
    suspend fun resolve(conflict: SyncConflict, keepLocal: Map<String, Boolean>) {
        val merged = resolve(conflict.merged, conflict.fields, keepLocal)
        write(conflict.target, merged, local)
        write(conflict.target, merged, remote)
        base[conflict.target.key] = merged
        conflicts.removeAll { it.target == conflict.target }
    }

    /** One clinic mapped on both sides, its branches, team and patients. Returns how many local patients it went through. */
    private suspend fun syncClinic(lc: Clinic, rc: Clinic, progress: (Int) -> Unit): Int {
        val here = syncBranches(lc, rc.id) // first, so the clinic's base has the branches that came down
        syncRecord(SyncTarget(SyncKind.CLINIC, lc.id), here.name, encode(Clinic.serializer(), here), encode(Clinic.serializer(), rc))
        syncMembers(lc.id, rc.id)
        syncMedications(lc.id, rc.id, lc.editsMedications)
        val done = syncPatients(lc.id, rc.id, progress = progress)
        uploadAccessLog(lc.id, rc.id)
        return done
    }

    /**
     * R-22 (A04): this computer's access-log lines of the clinic, every account's, go to the central server in
     * batches; the cursor moves only with its answer, so a cut-off upload resumes where it stopped. Administrator
     * only (members don't read the log), so it runs for the clinics this account owns. Reading the lines logs nothing,
     * so the loop ends.
     */
    private suspend fun uploadAccessLog(lid: Long, rid: Long) {
        while (true) {
            val lines = local.clinics.accessLogLines(localToken, lid, logCursors[lid]).ok(false)
            if (lines.isEmpty()) return
            logCursors[lid] = remote.clinics.importAccessLog(remoteToken, rid, AccessLogImport(nodeId, lines)).ok(true).lastHash ?: return
            if (lines.size < ACCESS_LOG_BATCH) return
        }
    }

    /** Returns the local clinic as it is afterwards. */
    private suspend fun syncBranches(lc: Clinic, rid: Long): Clinic {
        var rc = remote.clinic(rid) ?: return lc
        val missing = lc.branches.filter { lb ->
            val match = branchMap[lb.id]?.let { id -> rc.branches.firstOrNull { it.id == id } }
                ?: rc.branches.firstOrNull { it.uid == lb.uid } // A08: by uid, never by name
            if (match != null) branchMap[lb.id] = match.id
            match == null
        }
        if (missing.isNotEmpty()) {
            rc = remote.clinics.save(remoteToken, rc.copy(branches = rc.branches + missing.map { it.copy(id = 0) })).ok(true)
            for (lb in missing) {
                rc.branches.firstOrNull { it.uid == lb.uid }?.let { branchMap[lb.id] = it.id }
                base[SyncTarget(SyncKind.BRANCH, branchId = lb.id).key] = encode(Branch.serializer(), lb)
            }
        }
        // Created on the server: comes down. A branch deleted here stays in branchMap, so it isn't brought back.
        val created = rc.branches.filter { it.id !in branchMap.values }
        var here = lc
        if (created.isNotEmpty()) {
            val now = local.clinic(lc.id) ?: return lc
            here = local.clinics.save(localToken, now.copy(branches = now.branches + created.map { it.copy(id = 0) })).ok(false)
            for (rb in created) {
                val lb = here.branches.firstOrNull { it.uid == rb.uid } ?: continue
                branchMap[lb.id] = rb.id
                base[SyncTarget(SyncKind.BRANCH, branchId = lb.id).key] = encode(Branch.serializer(), lb)
            }
        }
        for (lb in here.branches) {
            val rb = rc.branches.firstOrNull { it.id == branchMap[lb.id] } ?: continue
            syncRecord(SyncTarget(SyncKind.BRANCH, lc.id, lb.id), lb.name, encode(Branch.serializer(), lb), encode(Branch.serializer(), rb))
        }
        // Re-read (C33): a branch merge above may have written to the local clinic, and its base must not keep the old list.
        return local.clinic(lc.id) ?: here
    }

    /**
     * Team: additions and removals made here go up, people added on the server come down. People are only added or
     * removed, never edited, so nothing conflicts.
     */
    private suspend fun syncMembers(lid: Long, rid: Long) {
        val mine = local.clinics.members(localToken, lid).ok(false).toMutableList()
        val theirs = remote.clinics.members(remoteToken, rid).ok(true)
        fun key(email: String) = "member:$lid:$email"
        for (m in mine) {
            val known = key(m.email) in base
            val there = theirs.any { it.email == m.email }
            val branch = branchMap[m.branchId] ?: continue
            // Not there but synced before: removed on the server, not brought back.
            if (!there && !known) remote.clinics.addMember(remoteToken, rid, m.copy(branchId = branch)).ok(true)
            base[key(m.email)] = JsonObject(emptyMap())
        }
        for (m in theirs) {
            if (key(m.email) in base || mine.any { it.email == m.email }) continue // removed here: the loop below removes it there
            val branch = branchMap.entries.firstOrNull { it.value == m.branchId }?.key ?: continue
            mine += local.clinics.addMember(localToken, lid, m.copy(branchId = branch)).ok(false)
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

    /**
     * Medication catalog, for every member of the clinic (not only its administrator): matched by uid, the clinic's
     * seeded rows have the same one on both sides (derived from the clinic's uid). What is on one side only is created
     * on the other; if both have it and the content differs the latest [Medication.updatedAt] wins, with no conflict
     * dialog: it is a catalog, not a clinical record, and a prescription copies its data when issued. Hidden rows travel
     * too, so hiding syncs. Up to the central server only if the account [canWrite] (prescriber or administrator): the
     * rest only download. A refused write (403, duplicate) leaves that row as is and doesn't fail the sync. Both sides
     * end with the same content, so a next pass does nothing: no base to keep. "Newest wins" really compares the times
     * each server received the write (a server stamps `updatedAt` on every write, including this sync's own copies);
     * accepted for a catalog. Untouched seeds carry `updatedAt = 0`, so they never beat an edit.
     * ponytail: lists the whole catalog on every run; a "changed since" listing past a few thousand rows.
     */
    private suspend fun syncMedications(lid: Long, rid: Long, canWrite: Boolean) {
        val mine = local.medications.list(localToken, lid, includeHidden = true).listedOrNull(false) ?: return
        val theirs = remote.medications.list(remoteToken, rid, includeHidden = true).listedOrNull(true) ?: return
        val theirsByUid = theirs.filter { it.uid != null }.associateBy { it.uid }
        val mineUids = mine.mapNotNull { it.uid }.toSet()
        for (l in mine) {
            val r = theirsByUid[l.uid]
            when {
                r == null -> if (canWrite) remote.medications.create(remoteToken, rid, l.copy(id = 0)).createdOrNull(true)
                l.sameContent(r) -> {}
                r.updatedAt > l.updatedAt -> local.medications.update(localToken, lid, r.copy(id = l.id)).createdOrNull(false)
                canWrite -> remote.medications.update(remoteToken, rid, l.copy(id = r.id)).createdOrNull(true)
            }
        }
        for (r in theirs) if (r.uid !in mineUids) local.medications.create(localToken, lid, r.copy(id = 0)).createdOrNull(false)
    }

    /**
     * Returns how many patients it went through. With [onlyBranch] (a local branch id) only that branch's patients go
     * up and come down. Clinical fields a member doesn't see (R-21) arrive empty on both sides, so they merge as
     * unchanged, and each server keeps the stored ones on update. A patient that leaves [onlyBranch] while still alive
     * here (its member moved to another branch) is only forgotten from the base, never deleted on the server (C36,
     * R-30, R-22): a later return to that branch merges without a base, asking instead of trusting an old one.
     */
    private suspend fun syncPatients(lid: Long, rid: Long, onlyBranch: Long? = null, progress: (Int) -> Unit): Int {
        val mine = local.patientsOf(lid).filter { onlyBranch == null || it.branchId == onlyBranch }.toMutableList()
        // A16 (R-03): a patient is the same on both sides by its uid, whatever document each side has now.
        val theirs = remote.patientsOf(rid).associateBy { it.uid }
        val uploaded = mine.size
        mine.forEachIndexed { i, p ->
            val target = p.target(lid)
            val r = theirs[p.uid]
            when {
                r != null -> {
                    // R-32: an erasure request answered on one side since the last sync is answered on the other too,
                    // so the copy there doesn't bring the contact back (the merge fills an empty field, or files a
                    // conflict a user could resolve with it). It wins over contact edited there before this sync.
                    var (here, there) = p to r
                    if (p.erasedSinceLastSync() && !r.erasedSinceLastSync() && r.hasContact) there = remote.eraseContact(rid, r)
                    if (r.erasedSinceLastSync() && !p.erasedSinceLastSync() && p.hasContact) here = local.eraseContact(lid, p)
                    if (here !== p || there !== r) {
                        base[target.key]?.let { base[target.key] = JsonObject(it - CONTACT_FIELDS.toSet()) }
                        conflicts.removeAll { it.target == target } // may hold the erased contact; the merge files it again without it
                    }
                    syncRecord(target, p.displayLabel, encode(PatientSummary.serializer(), here), encode(PatientSummary.serializer(), there))
                }
                target.key !in base -> {
                    val sent = p.copy(branchId = p.branchId?.let(branchMap::get), branchName = null, clinicId = 0)
                    // R-06: a copy, not a new patient: one from before R-06 without representative still goes up.
                    when (val result = remote.patients.create(remoteToken, rid, sent, syncCopy = true)) {
                        is ApiResult.Ok, ApiResult.Conflict -> {} // Conflict: deleted on the server, its document stays taken
                        else -> result.ok(true)
                    }
                    base[target.key] = encode(PatientSummary.serializer(), p)
                }
                // In the base but gone from the server: deleted there, not brought back.
            }
            progress(i + 1)
        }
        // Created on the server: comes down, in the local branch. In the base but not here: deleted here, removed below.
        for (r in theirs.values) {
            if (onlyBranch != null && r.branchId != branchMap[onlyBranch]) continue
            val target = r.target(lid)
            if (target.key in base || mine.any { it.uid == r.uid }) continue
            val branch = r.branchId?.let { id -> branchMap.entries.firstOrNull { it.value == id }?.key }
            when (val result = local.patients.create(localToken, lid, r.copy(branchId = branch, branchName = null, clinicId = 0), syncCopy = true)) {
                is ApiResult.Ok -> {
                    mine += result.value
                    base[target.key] = encode(PatientSummary.serializer(), result.value)
                }
                ApiResult.Conflict -> {} // document taken here, by a deleted patient or another clinic's (R-03): left for the user
                else -> result.ok(false)
            }
        }
        val prefix = SyncTarget(SyncKind.PATIENT, lid).key
        val gone = base.keys.filter { k -> k.startsWith(prefix) && mine.none { it.uid == k.removePrefix(prefix) } }
        // A member's full list is only its branch (F1 T5), so the clinic-wide list view tells a patient moved out of the
        // branch from a deleted one. Asked only when something left, so a pass without changes leaves no LIST line.
        val alive = if (onlyBranch == null || gone.isEmpty()) emptySet()
        else local.patients.list(localToken, lid).ok(false).filter { it.clinicId == lid }.mapTo(HashSet()) { it.uid }
        for (k in gone) {
            val uid = k.removePrefix(prefix)
            // Still alive here but out of this member's branch (it was moved, R-21): forgotten, not deleted there (C36, R-30).
            if (uid !in alive) theirs[uid]?.let { remote.patients.delete(remoteToken, rid, it.document).ok(true) }
            base -= k
        }
        val there = remote.patientsOf(rid).associateBy { it.uid }
        for (p in mine) there[p.uid]?.let { syncClinical(lid, rid, p.document, it.document) }
        return uploaded
    }

    /**
     * R-12: one patient's consultations, prescriptions, rest certificates, consents and exam orders (F9, R-10) with
     * their scans. They are never
     * edited, so nothing merges: what one side lacks is created there, a correction after its original with
     * [Consultation.replacesId] (and the consultation a document hangs from) in that side's ids. A record is the same
     * on both sides when its uid matches (A08), whatever either clock says, so a second sync, or one cut short, never
     * duplicates: a create the server already has answers the stored record.
     * R-11: only the account's own records travel, keeping author, time and issuer copy (the server checks it,
     * `SYNC_CREATED_AT_HEADER`); a colleague's wait until they sync from here with their own account. Staff who don't
     * see clinical data (403, R-21) skip it all. A record the other server refuses (say, already corrected there) stays
     * on this side and is tried again next time.
     * Its listings are logged as one SYNC_PULL per patient and day (A02, R-22).
     * ponytail: lists every patient's records on every run; a per-clinic "changed since" listing past a few thousand.
     */
    private suspend fun syncClinical(lid: Long, rid: Long, here: String, there: String) {
        val docs = here to there // A16: the patient's document on each side; they differ while a correction travels
        val consultations = syncInserts(CONSULTATIONS, lid, rid, docs, emptyList()) ?: return
        syncInserts(PRESCRIPTIONS, lid, rid, docs, consultations)
        syncInserts(CERTIFICATES, lid, rid, docs, consultations)
        val consents = syncInserts(CONSENTS, lid, rid, docs, consultations) ?: return
        // The scan, added once (R-12), goes to whichever side lacks it, with who added it and when.
        for ((l, r) in consents) when {
            l.hasAttachment && !r.hasAttachment && l.attachedBy == email -> copyScan(local, lid, here, l, remote, rid, there, r.id)
            r.hasAttachment && !l.hasAttachment && r.attachedBy == email -> copyScan(remote, rid, there, r, local, lid, here, l.id)
        }
        // F9: exam orders and their result, the same way.
        val exams = syncInserts(EXAM_ORDERS, lid, rid, docs, consultations) ?: return
        for ((l, r) in exams) when {
            l.resultAt != null && r.resultAt == null && l.resultBy == email -> copyResult(local, lid, here, l, remote, rid, there, r.id)
            r.resultAt != null && l.resultAt == null && r.resultBy == email -> copyResult(remote, rid, there, r, local, lid, here, l.id)
        }
    }

    /** The result of [order] on [from] added to order [toId] on [to], with the time the account added it (R-11). */
    private suspend fun copyResult(from: Side, fromClinic: Long, fromDocument: String, order: ExamOrder, to: Side, toClinic: Long, toDocument: String, toId: Long) {
        val bytes = from.exams.result(from.token, fromClinic, fromDocument, order.id, syncPull = true).ok(from.remote)
        to.exams.attach(to.token, toClinic, toDocument, toId, ExamResult(Base64.encode(bytes), uploadedBy = email), order.resultAt).createdOrNull(to.remote)
    }

    /** The scan of [consent] on [from] added to consent [toId] on [to], with the time the account added it (R-11). */
    private suspend fun copyScan(from: Side, fromClinic: Long, fromDocument: String, consent: Consent, to: Side, toClinic: Long, toDocument: String, toId: Long) {
        val bytes = from.consents.attachment(from.token, fromClinic, fromDocument, consent.id, syncPull = true).ok(from.remote)
        to.consents.attach(to.token, toClinic, toDocument, toId, bytes, consent.attachedAt, email).createdOrNull(to.remote)
    }

    /**
     * One [kind] of a patient's records between both sides (see [syncClinical]); [consultations] pairs this side's
     * consultations with the server's. Returns every record present on both, as (here, there); null if a side refused
     * the listing (no clinical access).
     */
    private suspend fun <T : Any> syncInserts(
        kind: Inserts<T>, lid: Long, rid: Long, docs: Pair<String, String>, consultations: List<Pair<Consultation, Consultation>>,
    ): List<Pair<T, T>>? {
        val (here, there) = docs
        val mine = kind.list(local, lid, here).listedOrNull(false) ?: return null
        val theirs = kind.list(remote, rid, there).listedOrNull(true) ?: return null
        val pairs = mine.mapNotNull { l ->
            theirs.firstOrNull { kind.uid(it) == kind.uid(l) }?.let { l to it }
        }.toMutableList()
        val up = Ids(
            own = { id -> pairs.firstOrNull { kind.id(it.first) == id }?.let { kind.id(it.second) } },
            consultation = { id -> consultations.firstOrNull { it.first.id == id }?.second?.id },
            branch = { branchMap[it] },
        )
        val down = Ids(
            own = { id -> pairs.firstOrNull { kind.id(it.second) == id }?.let { kind.id(it.first) } },
            consultation = { id -> consultations.firstOrNull { it.second.id == id }?.first?.id },
            branch = { id -> branchMap.entries.firstOrNull { it.value == id }?.key },
        )
        /** [r] with its references in the other side's [ids]; null while one of them isn't there. */
        fun move(r: T, ids: Ids): T? {
            val replaces = kind.replacesId(r)?.let { ids.own(it) ?: return null }
            val consultation = kind.consultationId(r)?.let { ids.consultation(it) ?: return null }
            return kind.moved(r, replaces, consultation, ids.branch)
        }
        // Oldest first, so an original is there before what corrects it.
        for (l in mine.sortedBy(kind.id)) {
            if (pairs.any { it.first === l } || kind.author(l) != email) continue
            val sent = move(l, up) ?: continue
            kind.create(remote, rid, there, sent, kind.createdAt(l)).createdOrNull(true)?.let { pairs += l to it }
        }
        for (r in theirs.sortedBy(kind.id)) {
            if (pairs.any { it.second === r } || kind.author(r) != email) continue
            val sent = move(r, down) ?: continue
            kind.create(local, lid, here, sent, kind.createdAt(r)).createdOrNull(false)?.let { pairs += it to r }
        }
        return pairs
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
        // A10 (R-11): a patient changed on one side only goes over as that edit, with its author and time, if the
        // syncing account made it; a merge of both sides, or someone else's edit, goes in the syncer's name, now.
        val declare = target.kind == SyncKind.PATIENT
        if (!result.merged.sameAs(theirs, fields)) {
            write(target, result.merged, remote, editedBy(mine).takeIf { declare && result.merged.sameAs(mine, fields) })
        }
        if (!result.merged.sameAs(mine, fields)) {
            write(target, result.merged, local, editedBy(theirs).takeIf { declare && result.merged.sameAs(theirs, fields) })
        }
        base[target.key] = result.merged
    }

    /** A10: who last edited [o] and when, if it was the syncing account; nobody else's edit is declared. */
    private fun editedBy(o: JsonObject): Pair<String, Long>? {
        val by = o["updatedBy"]?.jsonPrimitive?.contentOrNull
        val at = o["updatedAt"]?.jsonPrimitive?.longOrNull
        return if (by == email && at != null) by to at else null
    }

    /** Stores [merged]'s fields in [side]'s copy of the record; for a patient, as the [edited] edit if given (A10). */
    private suspend fun write(target: SyncTarget, merged: JsonObject, side: Side, edited: Pair<String, Long>? = null) {
        val fields = fieldsOf(target.kind)
        val clinicId = if (!side.remote || target.kind == SyncKind.PROFILE) target.clinicId else clinicMap[target.clinicId] ?: return
        when (target.kind) {
            SyncKind.PROFILE -> side.auth.saveProfile(side.token, side.profile().withFields(Profile.serializer(), merged, fields)).ok(side.remote)
            SyncKind.CLINIC -> {
                val clinic = side.clinic(clinicId) ?: return
                // A13: a null logo keeps this side's; a new hash brings the bytes from the other side, which has them.
                val hash = merged["logoHash"]?.jsonPrimitive?.contentOrNull
                val logo = if (hash == null || hash == clinic.logoHash) null else logoOf(if (side.remote) local else remote, target.clinicId)
                side.clinics.save(side.token, clinic.withFields(Clinic.serializer(), merged, fields).copy(logo = logo)).ok(side.remote)
                if (hash == null && clinic.logoHash != null) side.clinics.removeLogo(side.token, clinicId).ok(side.remote)
            }
            SyncKind.BRANCH -> {
                val clinic = side.clinic(clinicId) ?: return
                val branchId = if (side.remote) branchMap[target.branchId] ?: return else target.branchId
                val branches = clinic.branches.map { if (it.id == branchId) it.withFields(Branch.serializer(), merged, fields) else it }
                side.clinics.save(side.token, clinic.copy(branches = branches)).ok(side.remote)
            }
            SyncKind.PATIENT -> {
                val patient = side.patientsOf(clinicId).firstOrNull { it.uid == target.uid } ?: return
                // A16: by the document this side has now; a corrected one goes in the body. Taken there (409): left as is.
                // H17: an edit that recorded allergies and one that marked none, joined, keep the allergies (R-43).
                val changed = patient.withFields(PatientSummary.serializer(), merged, fields).allergiesFirst()
                var result = side.patients.update(side.token, clinicId, changed, patient.document, edited)
                // A declared time the server refuses (clock skew, newer history) must not stop the whole sync; the
                // edit then goes in the syncer's name, now.
                if (result is ApiResult.Rejected && edited != null) result = side.patients.update(side.token, clinicId, changed, patient.document)
                if (result != ApiResult.Conflict) result.ok(side.remote)
            }
        }
    }

    /**
     * R-32: whether an erasure request was answered on this patient's server since the last sync.
     * ponytail: compares that server's clock with this computer's; a remote clock ahead by more than a sync takes can
     * answer an erasure twice (losing contact given again in between). Keep each side's last seen time in the base if that bites.
     */
    private fun PatientSummary.erasedSinceLastSync(): Boolean = (contactErasedAt ?: return false) > (lastSync ?: Long.MIN_VALUE)

    private val PatientSummary.hasContact: Boolean get() = this != withoutContact()

    /** A16: this patient as a sync record of local clinic [lid], by its uid. */
    private fun PatientSummary.target(lid: Long) = SyncTarget(SyncKind.PATIENT, lid, document = document, uid = uid.orEmpty())

    /**
     * R-32: answers the erasure request on this side as well. A member may not ([ApiResult.Rejected], administrator
     * only): the contact is blanked with an edit instead, which leaves it in this side's version history until its
     * administrator answers the request there too.
     */
    private suspend fun Side.eraseContact(clinicId: Long, p: PatientSummary): PatientSummary =
        when (val result = patients.eraseContact(token, clinicId, p.document)) {
            ApiResult.Rejected -> patients.update(token, clinicId, p.withoutContact()).ok(remote)
            else -> result.ok(remote)
        }
    /** Ids on the other side of a record of the same kind, of a consultation and of a branch; null if not there (yet). */
    private class Ids(val own: (Long) -> Long?, val consultation: (Long) -> Long?, val branch: (Long) -> Long?)

    /**
     * One kind of insert-only clinical record (R-12): how to list and create it on a side ([create] gets the original
     * creation time), what identifies it, and [moved]: the record with its replacesId, consultation and branch already
     * put in the other side's ids.
     */
    private class Inserts<T>(
        val list: suspend (Side, Long, String) -> ApiResult<List<T>>,
        val create: suspend (Side, Long, String, T, Long) -> ApiResult<T>,
        val id: (T) -> Long,
        val uid: (T) -> String?,
        val author: (T) -> String,
        val createdAt: (T) -> Long,
        val replacesId: (T) -> Long?,
        val consultationId: (T) -> Long?,
        val moved: (T, replaces: Long?, consultation: Long?, branch: (Long) -> Long?) -> T,
    )

    private companion object {
        val CONSULTATIONS = Inserts<Consultation>(
            { s, c, d -> s.consultations.list(s.token, c, d, syncPull = true) }, { s, c, d, r, at -> s.consultations.create(s.token, c, d, r, at) },
            { it.id }, { it.uid }, { it.authorEmail }, { it.createdAt }, { it.replacesId }, { null },
        ) { r, replaces, _, branch -> r.copy(replacesId = replaces, branchId = r.branchId?.let(branch)) }
        val PRESCRIPTIONS = Inserts<Prescription>(
            { s, c, d -> s.prescriptions.list(s.token, c, d, syncPull = true) }, { s, c, d, r, at -> s.prescriptions.create(s.token, c, d, r, at) },
            { it.id }, { it.uid }, { it.authorEmail }, { it.issuedAt }, { it.replacesId }, { it.consultationId },
        ) { r, replaces, consultation, _ -> r.copy(replacesId = replaces, consultationId = consultation!!) }
        val CERTIFICATES = Inserts<RestCertificate>(
            { s, c, d -> s.certificates.list(s.token, c, d, syncPull = true) }, { s, c, d, r, at -> s.certificates.issue(s.token, c, d, r, at) },
            { it.id }, { it.uid }, { it.authorEmail }, { it.createdAt }, { it.replacesId }, { it.consultationId },
        ) { r, replaces, consultation, _ -> r.copy(replacesId = replaces, consultationId = consultation!!) }
        val CONSENTS = Inserts<Consent>(
            { s, c, d -> s.consents.list(s.token, c, d, syncPull = true) }, { s, c, d, r, at -> s.consents.create(s.token, c, d, r, at) },
            { it.id }, { it.uid }, { it.authorEmail }, { it.createdAt }, { it.replacesId }, { it.consultationId },
        ) { r, replaces, consultation, _ -> r.copy(replacesId = replaces, consultationId = consultation!!) }
        val EXAM_ORDERS = Inserts<ExamOrder>(
            { s, c, d -> s.exams.list(s.token, c, d, syncPull = true) }, { s, c, d, r, at -> s.exams.create(s.token, c, d, r, at) },
            { it.id }, { it.uid }, { it.authorEmail }, { it.createdAt }, { it.replacesId }, { it.consultationId },
        ) { r, replaces, consultation, _ -> r.copy(replacesId = replaces, consultationId = consultation!!) }
    }

    /** A13: the logo of local clinic [localId] as [side] stores it, in Base64. */
    private suspend fun logoOf(side: Side, localId: Long): String? {
        val id = if (side.remote) clinicMap[localId] ?: return null else localId
        return Base64.encode(side.clinics.logo(side.token, id).ok(side.remote))
    }

    private suspend fun Side.profile(): Profile = auth.profile(token).ok(remote)
    private suspend fun Side.ownClinics(): List<Clinic> = clinics.list(token).ok(remote).filter { it.isAdmin }
    private suspend fun Side.clinic(id: Long): Clinic? = ownClinics().firstOrNull { it.id == id }
    /**
     * Its own patients only: a sharing clinic's list also has the other clinics' ones. The full list (F1 T5), since
     * merging needs names and clinical data the list view hides; for a member, the server answers only its branch's.
     */
    private suspend fun Side.patientsOf(clinicId: Long): List<PatientSummary> =
        patients.list(token, clinicId, full = true).ok(remote).filter { it.clinicId == clinicId }
}
