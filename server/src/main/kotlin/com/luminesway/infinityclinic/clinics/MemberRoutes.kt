package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.Members
import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.MemberChange
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.auth.normalizeEmail
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/**
 * A clinic's team: heads and workers by branch. Permissions are checked by the routes, with Clinic.canManage.
 * Every change is logged with who made it ([by]) in the access log, as a MEMBER_ action ([AccessAction]): a role or
 * staff type decides who sees clinical records (R-21, R-22), so the line also keeps what they were given ([MemberChange]).
 */
class MemberService(private val db: Database) {

    /** The clinic's members, by branch then by when they were added. */
    fun list(clinicId: Long): List<Member> = transaction(db) {
        // Open accounts and their names: the team shows who someone is, not only their e-mail.
        val registered = Users.selectAll().where { Users.deletedAt.isNull() }.associate { it[Users.email] to (it[Users.name] to it[Users.title]) }
        Members.join(Branches, JoinType.INNER, Members.branchId, Branches.id)
            .selectAll().where { (Members.clinicId eq clinicId) and Members.deletedAt.isNull() }
            .orderBy(Members.branchId to SortOrder.ASC, Members.createdAt to SortOrder.ASC)
            .map { r -> registered[r[Members.email]].let { toMember(r, it != null, it?.first, it?.second) } }
    }

    /** False if that e-mail is already in the clinic (one place per person and clinic). Someone removed comes back. */
    fun add(clinicId: Long, m: Member, by: String): Boolean = transaction(db) {
        val inserted = Members.insertIgnore {
            it[Members.clinicId] = clinicId
            it[email] = m.email
            it[role] = m.role.name
            it[branchId] = m.branchId
            it[staffType] = m.staffType.name
            it[createdAt] = System.currentTimeMillis()
        }.insertedCount == 1
        (inserted || Members.update({ (Members.clinicId eq clinicId) and (Members.email eq m.email) and Members.deletedAt.isNotNull() }) {
            it[role] = m.role.name
            it[branchId] = m.branchId
            it[staffType] = m.staffType.name
            it[createdAt] = System.currentTimeMillis()
            it[deletedAt] = null
        } == 1).also {
            if (it) logAccess(by, clinicId, "", AccessAction.MEMBER_ADD, member = m.email, change = MemberChange(m.role, branchName(m.branchId), m.staffType))
        }
    }

    /**
     * Changes a live member's role, branch and staff type (R-21); the e-mail stays. False if there is no such member.
     * Logged as MEMBER_UPDATE only if one of them changed, as a patient save that changes nothing isn't logged either,
     * with the old and new value of each field that did (R-21, R-22).
     */
    fun update(clinicId: Long, m: Member, by: String): Boolean = transaction(db) {
        val where = { (Members.clinicId eq clinicId) and (Members.email eq m.email) and Members.deletedAt.isNull() }
        val row = Members.selectAll().where(where).singleOrNull() ?: return@transaction false
        if (listOf(row[Members.role], row[Members.branchId], row[Members.staffType]) == listOf(m.role.name, m.branchId, m.staffType.name)) {
            return@transaction true
        }
        Members.update(where) {
            it[role] = m.role.name
            it[branchId] = m.branchId
            it[staffType] = m.staffType.name
        }
        val oldRole = Role.valueOf(row[Members.role]).takeIf { it != m.role }
        val oldBranch = row[Members.branchId].takeIf { it != m.branchId }
        val oldStaffType = StaffType.valueOf(row[Members.staffType]).takeIf { it != m.staffType }
        val change = MemberChange(
            role = m.role.takeIf { oldRole != null }, branch = oldBranch?.let { branchName(m.branchId) },
            staffType = m.staffType.takeIf { oldStaffType != null },
            oldRole = oldRole, oldBranch = oldBranch?.let(::branchName), oldStaffType = oldStaffType,
        )
        logAccess(by, clinicId, "", AccessAction.MEMBER_UPDATE, member = m.email, change = change)
        true
    }

    fun find(clinicId: Long, email: String): Member? = list(clinicId).firstOrNull { it.email == email }

    /** Soft: they lose access at once; the row stays (see [Members.deletedAt]). */
    fun remove(clinicId: Long, email: String, by: String): Boolean = transaction(db) {
        (Members.update({ (Members.clinicId eq clinicId) and (Members.email eq email) and Members.deletedAt.isNull() }) {
            it[deletedAt] = System.currentTimeMillis()
        } == 1).also { if (it) logAccess(by, clinicId, "", AccessAction.MEMBER_REMOVE, member = email) }
    }

    private fun branchName(id: Long) = Branches.selectAll().where { Branches.id eq id }.single()[Branches.name]

    private fun toMember(r: ResultRow, registered: Boolean, name: String? = null, title: String? = null) = Member(
        email = r[Members.email],
        role = Role.valueOf(r[Members.role]),
        branchId = r[Members.branchId],
        branchName = r[Branches.name],
        registered = registered,
        name = name,
        title = title,
        staffType = StaffType.valueOf(r[Members.staffType]),
    )
}

/**
 * /clinics/{id}/members. The administrator sees and manages everyone; a branch head the people of their branch
 * (adding, editing and removing only its workers); a worker gets 403. [access] gives the clinic as the caller sees it, or null (404).
 */
fun Route.memberRoutes(service: MemberService, clinics: ClinicService, access: (ApplicationCall) -> Clinic?) {
    route("/members") {
        get {
            val clinic = access(call) ?: return@get call.respond(HttpStatusCode.NotFound)
            if (!clinic.managesTeam) return@get call.respond(HttpStatusCode.Forbidden)
            call.respond(service.list(clinic.id).filter { clinic.isAdmin || it.branchId == clinic.myBranchId })
        }
        post {
            val clinic = access(call) ?: return@post call.respond(HttpStatusCode.NotFound)
            val sent = call.receive<Member>()
            val member = sent.copy(email = normalizeEmail(sent.email), branchName = null, registered = false)
            val errors = member.validate(clinic).toMutableSet()
            if (member.email == clinics.ownerOf(clinic.id)) errors += MemberError.IS_ADMIN
            when {
                MemberError.NOT_ALLOWED in errors -> call.respond(HttpStatusCode.Forbidden, listOf(MemberError.NOT_ALLOWED.name))
                errors.isNotEmpty() -> call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
                !service.add(clinic.id, member, call.owner) -> call.respond(HttpStatusCode.Conflict, listOf(MemberError.ALREADY_MEMBER.name))
                else -> call.respond(HttpStatusCode.Created, service.find(clinic.id, member.email)!!)
            }
        }
        // Someone the caller can't manage answers 404, as on delete; the new role and branch must be manageable too.
        put("/{email}") {
            val clinic = access(call) ?: return@put call.respond(HttpStatusCode.NotFound)
            val email = normalizeEmail(call.parameters["email"].orEmpty())
            service.find(clinic.id, email)?.takeIf { clinic.canManage(it.role, it.branchId) }
                ?: return@put call.respond(HttpStatusCode.NotFound)
            val member = call.receive<Member>().copy(email = email)
            if (MemberError.NOT_ALLOWED in member.validate(clinic)) {
                return@put call.respond(HttpStatusCode.Forbidden, listOf(MemberError.NOT_ALLOWED.name))
            }
            service.update(clinic.id, member, call.owner)
            call.respond(service.find(clinic.id, email)!!)
        }
        delete("/{email}") {
            val clinic = access(call) ?: return@delete call.respond(HttpStatusCode.NotFound)
            val email = normalizeEmail(call.parameters["email"].orEmpty())
            // Someone the caller can't manage answers 404 too, so a head can't probe other branches.
            val target = service.find(clinic.id, email)?.takeIf { clinic.canManage(it.role, it.branchId) }
                ?: return@delete call.respond(HttpStatusCode.NotFound)
            service.remove(clinic.id, email, call.owner)
            call.respond(target)
        }
    }
}
