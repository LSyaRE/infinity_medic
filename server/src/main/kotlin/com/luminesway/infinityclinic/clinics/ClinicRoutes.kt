package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.Members
import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.requireValidUids
import com.luminesway.infinityclinic.retryingUidRace
import org.jetbrains.exposed.v1.core.JoinType
import com.luminesway.infinityclinic.auth.AUTH_BEARER
import com.luminesway.infinityclinic.consultations.ConsultationService
import com.luminesway.infinityclinic.consultations.consultationRoutes
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.patients.patientRoutes
import io.ktor.http.*
import kotlinx.datetime.LocalDate
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat

class ClinicService(private val db: Database) {

    /**
     * The clinics the account works in, each with its [Clinic.role]: its own first, oldest first (so the first one
     * created stays first), then those it was added to. A deleted clinic, or one whose owner closed the account, is gone.
     */
    fun list(user: String): List<Clinic> = transaction(db) {
        val own = Clinics.selectAll().where { (Clinics.ownerEmail eq user) and Clinics.deletedAt.isNull() }
            .orderBy(Clinics.createdAt, SortOrder.ASC).map(::toClinic)
        val closed = closedAccounts()
        val joined = Clinics.join(Members, JoinType.INNER, Clinics.id, Members.clinicId)
            .selectAll().where { (Members.email eq user) and Members.deletedAt.isNull() and Clinics.deletedAt.isNull() }
            .orderBy(Members.createdAt, SortOrder.ASC)
            .filter { it[Clinics.ownerEmail] !in closed }
            .map {
                toClinic(it).copy(
                    role = Role.valueOf(it[Members.role]), myBranchId = it[Members.branchId], myStaffType = StaffType.valueOf(it[Members.staffType]),
                )
            }
        withBranches(own + joined)
    }

    /** The clinic as the account sees it (with its role), or null if it can't: missing, deleted, or not its own or joined. */
    fun get(user: String, id: Long): Clinic? = transaction(db) { list(user).firstOrNull { it.id == id } }

    /** Every clinic [owner] owns, deleted ones too, with its branches: what the account purge exports (R-33, C06). */
    internal fun allOwnedBy(owner: String): List<Clinic> = transaction(db) {
        withBranches(Clinics.selectAll().where { Clinics.ownerEmail eq owner }.orderBy(Clinics.id, SortOrder.ASC).map(::toClinic))
    }

    fun ownerOf(id: Long): String? = transaction(db) {
        Clinics.selectAll().where { Clinics.id eq id }.singleOrNull()?.get(Clinics.ownerEmail)
    }

    /** Whose patients [clinic] sees: its own, or every sharing clinic of the same owner when it shares. */
    fun visibleIds(clinic: Clinic): List<Long> = if (!clinic.sharePatients) listOf(clinic.id) else transaction(db) {
        val owner = ownerOf(clinic.id)
        Clinics.selectAll().where { (Clinics.ownerEmail eq (owner ?: "")) and (Clinics.sharePatients eq true) and Clinics.deletedAt.isNull() }
            .map { it[Clinics.id] }
    }

    private fun closedAccounts(): Set<String> =
        Users.selectAll().where { Users.deletedAt.isNotNull() }.mapTo(HashSet()) { it[Users.email] }

    /** What [create] did. */
    sealed interface Created {
        data class New(val clinic: Clinic) : Created
        /** A08: a clinic with that uid was already the owner's, alive: this is it, untouched (a retried create). */
        data class Existing(val clinic: Clinic) : Created
        /** A08: the uid (of the clinic or a branch) belongs to a deleted clinic or someone else's. */
        data object Taken : Created
    }

    /**
     * Stores [c] for [owner], with its branches. A08 (R-03): the clinic and each branch keep the uid they were sent
     * with, or get one; a clinic sent again with a uid already stored answers [Created.Existing] or [Created.Taken].
     */
    fun create(owner: String, c: Clinic): Created = transaction(db) {
        c.uid?.let { uid ->
            val row = Clinics.selectAll().where { Clinics.uid eq uid }.singleOrNull()
            if (row != null) {
                val mine = row[Clinics.ownerEmail] == owner && row[Clinics.deletedAt] == null
                return@transaction if (mine) Created.Existing(get(owner, row[Clinics.id])!!) else Created.Taken
            }
        }
        if (c.branches.any { b -> b.uid?.let { branchClinic(it) } != null }) return@transaction Created.Taken
        val id = Clinics.insert {
            c.uid?.let { uid -> it[Clinics.uid] = uid }
            it[ownerEmail] = owner
            it[name] = c.name
            it[logo] = c.logo
            it[sharePatients] = c.sharePatients
            it[taxId] = c.taxId
            it[phone] = c.phone
            it[email] = c.email
            it[ownerStaffType] = c.myStaffType.name
            it[createdAt] = System.currentTimeMillis()
        }[Clinics.id]
        for (b in c.branches) insertBranch(id, b)
        // Its creator is its administrator, whatever role the body carried.
        Created.New(get(owner, id)!!)
    }

    /** A08: the clinic holding the branch with [uid], or null. */
    private fun branchClinic(uid: String): Long? =
        Branches.selectAll().where { Branches.uid eq uid }.singleOrNull()?.get(Branches.clinicId)

    /** A08: whether a new branch of [c] carries the uid of a branch of another clinic than [id] (a 409). */
    fun branchUidTaken(id: Long, c: Clinic): Boolean = transaction(db) {
        c.branches.any { b -> b.id == 0L && b.uid?.let { branchClinic(it) }.let { it != null && it != id } }
    }

    /**
     * Null if the clinic isn't the owner's. Branches with id 0 are added, the others renamed; a branch left out
     * of [c] is kept, since its patients still point at it. Returns the clinic as stored.
     * A08: uids never change here. A branch with id 0 whose uid is already this clinic's is that branch, sent again
     * (a retried save): it is updated, not added twice. Check [branchUidTaken] first.
     */
    fun update(owner: String, id: Long, c: Clinic): Clinic? = transaction(db) {
        val updated = Clinics.update({ (Clinics.id eq id) and (Clinics.ownerEmail eq owner) }) {
            it[name] = c.name
            if (c.logo != null) it[logo] = c.logo // A13: null keeps it; [removeLogo] removes it
            it[sharePatients] = c.sharePatients
            it[taxId] = c.taxId
            it[phone] = c.phone
            it[email] = c.email
            it[exportedAt] = null // R-33: an earlier export no longer has everything
        } == 1
        if (!updated) return@transaction null // not its own: members can't edit the clinic
        for (b in c.branches) {
            // clinicId in the filter: a branch id of another clinic is ignored, not renamed.
            val sameUid = b.uid?.takeIf { b.id == 0L }
                ?.let { uid -> Branches.selectAll().where { (Branches.uid eq uid) and (Branches.clinicId eq id) }.singleOrNull() }
            if (sameUid != null) Branches.update({ Branches.id eq sameUid[Branches.id] }) { it.setFields(b) }
            else if (b.id == 0L) insertBranch(id, b)
            else Branches.update({ (Branches.id eq b.id) and (Branches.clinicId eq id) }) { it.setFields(b) }
        }
        get(owner, id)
    }

    /** A13: removes the logo of [owner]'s clinic [id]; null if it isn't the owner's. Returns the clinic as stored. */
    fun removeLogo(owner: String, id: Long): Clinic? = transaction(db) {
        val updated = Clinics.update({ (Clinics.id eq id) and (Clinics.ownerEmail eq owner) }) {
            it[logo] = null
            it[exportedAt] = null // R-33: an earlier export has the logo
        } == 1
        if (updated) get(owner, id) else null
    }

    /**
     * Soft delete: the clinic, its branches and its patients disappear from every list (shared ones too), but
     * nothing is erased, so [restore] brings it all back. Returns the clinic as it was, or null if not the owner's.
     */
    fun delete(owner: String, id: Long): Clinic? = transaction(db) {
        val clinic = get(owner, id)?.takeIf { it.isAdmin } ?: return@transaction null
        Clinics.update({ Clinics.id eq id }) { it[deletedAt] = System.currentTimeMillis() }
        clinic
    }

    /** Undoes [delete]. Null if the clinic isn't the owner's or isn't deleted. */
    fun restore(owner: String, id: Long): Clinic? = transaction(db) {
        val restored = Clinics.update({ (Clinics.id eq id) and (Clinics.ownerEmail eq owner) and Clinics.deletedAt.isNotNull() }) {
            it[deletedAt] = null
        } == 1
        if (restored) get(owner, id) else null
    }

    private fun insertBranch(clinicId: Long, b: Branch): Long = Branches.insert {
        b.uid?.let { uid -> it[Branches.uid] = uid }
        it[Branches.clinicId] = clinicId
        it.setFields(b)
        it[createdAt] = System.currentTimeMillis()
    }[Branches.id]

    private fun UpdateBuilder<*>.setFields(b: Branch) {
        this[Branches.name] = b.name
        this[Branches.address] = b.address
        this[Branches.city] = b.city
        this[Branches.phone] = b.phone
        this[Branches.typology] = b.typology?.name
        this[Branches.ruesCode] = b.ruesCode
        this[Branches.permitExpiresOn] = b.permitExpiresOn?.toString()
        this[Branches.province] = b.province?.name
    }

    /** Fills in each clinic's branches, oldest first, in one query. */
    private fun withBranches(clinics: List<Clinic>): List<Clinic> {
        if (clinics.isEmpty()) return clinics
        val byClinic = Branches.selectAll().where { Branches.clinicId inList clinics.map { it.id } }
            .orderBy(Branches.createdAt to SortOrder.ASC, Branches.id to SortOrder.ASC)
            .groupBy({ it[Branches.clinicId] }) {
                Branch(
                    it[Branches.id], it[Branches.name], it[Branches.address], it[Branches.city], it[Branches.phone],
                    it[Branches.typology]?.let { t -> Typology.entries.firstOrNull { e -> e.name == t } },
                    it[Branches.ruesCode], it[Branches.permitExpiresOn]?.let(LocalDate::parse),
                    it[Branches.province]?.let { p -> Province.entries.firstOrNull { e -> e.name == p } },
                    it[Branches.uid],
                )
            }
        return clinics.map { it.copy(branches = byClinic[it.id].orEmpty()) }
    }

    private fun toClinic(r: ResultRow) = Clinic(
        id = r[Clinics.id],
        name = r[Clinics.name],
        logo = r[Clinics.logo],
        logoHash = r[Clinics.logo]?.let(::logoHash),
        sharePatients = r[Clinics.sharePatients],
        taxId = r[Clinics.taxId],
        phone = r[Clinics.phone],
        email = r[Clinics.email],
        myStaffType = StaffType.valueOf(r[Clinics.ownerStaffType]),
        uid = r[Clinics.uid],
    )
}

/** A13: what `/clinics` answers carry: the [Clinic.logoHash], not the logo, which `GET /clinics/{id}/logo` serves. */
internal fun Clinic.answered() = copy(logo = null)

/**
 * SHA-256 hex of the stored Base64 [logo]'s bytes: its ETag, and what the sync compares. Of the bytes, not the text, so
 * a copy re-encoded on another server hashes the same.
 * ponytail: hashed on every read; a logo_hash column if clinics number in the hundreds.
 */
internal fun logoHash(logo: String): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(logo)))

internal val ApplicationCall.owner: String get() = principal<UserIdPrincipal>()!!.name

/** Clinics of the signed-in account, and the patients of each one under /clinics/{id}/patients. */
fun Route.clinicRoutes(clinics: ClinicService, patients: PatientService, members: MemberService, consultations: ConsultationService) {
    authenticate(AUTH_BEARER) {
        route("/clinics") {
            get { call.respond(clinics.list(call.owner).map { it.answered() }) }
            post {
                val clinic = call.receive<Clinic>().cleaned()
                requireValidUids(clinic.uid, *clinic.branches.map { it.uid }.toTypedArray())
                val errors = clinic.validate()
                if (errors.isNotEmpty()) return@post call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
                when (val created = retryingUidRace { clinics.create(call.owner, clinic) }) {
                    is ClinicService.Created.New -> call.respond(HttpStatusCode.Created, created.clinic.answered())
                    is ClinicService.Created.Existing -> call.respond(created.clinic.answered())
                    ClinicService.Created.Taken -> call.respond(HttpStatusCode.Conflict)
                }
            }
            route("/{id}") {
                put {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@put call.respond(HttpStatusCode.NotFound)
                    val clinic = call.receive<Clinic>().cleaned().copy(id = id)
                    requireValidUids(*clinic.branches.map { it.uid }.toTypedArray())
                    val errors = clinic.validate()
                    if (errors.isNotEmpty()) return@put call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
                    if (clinics.branchUidTaken(id, clinic)) return@put call.respond(HttpStatusCode.Conflict)
                    val stored = clinics.update(call.owner, id, clinic) ?: return@put call.respond(HttpStatusCode.NotFound)
                    call.respond(stored.answered())
                }
                delete {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@delete call.respond(HttpStatusCode.NotFound)
                    call.respond(clinics.delete(call.owner, id)?.answered() ?: return@delete call.respond(HttpStatusCode.NotFound))
                }
                post("/restore") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.NotFound)
                    call.respond(clinics.restore(call.owner, id)?.answered() ?: return@post call.respond(HttpStatusCode.NotFound))
                }
                // A13: any member may read it; the ETag (its hash) lets the app skip it when unchanged.
                get("/logo") {
                    val clinic = call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) }
                    val logo = clinic?.logo ?: return@get call.respond(HttpStatusCode.NotFound)
                    val etag = "\"${logoHash(logo)}\""
                    if (call.request.headers[HttpHeaders.IfNoneMatch] == etag) return@get call.respond(HttpStatusCode.NotModified)
                    val bytes = Base64.getDecoder().decode(logo)
                    call.response.header(HttpHeaders.ETag, etag)
                    // validate() only lets PNG or JPEG in.
                    call.respondBytes(bytes, if (bytes.firstOrNull() == 0x89.toByte()) ContentType.Image.PNG else ContentType.Image.JPEG)
                }
                delete("/logo") {
                    val id = call.parameters["id"]?.toLongOrNull() ?: return@delete call.respond(HttpStatusCode.NotFound)
                    call.respond(clinics.removeLogo(call.owner, id)?.answered() ?: return@delete call.respond(HttpStatusCode.NotFound))
                }
                // A clinic the account isn't in answers 404, same as one that doesn't exist.
                val scope = { call: ApplicationCall ->
                    val clinic = call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) }
                    clinic?.let { it to clinics.visibleIds(it) }
                }
                patientRoutes(patients, scope)
                consultationRoutes(consultations, scope)
                memberRoutes(members, clinics) { call -> call.parameters["id"]?.toLongOrNull()?.let { clinics.get(call.owner, it) } }
            }
        }
    }
}
