package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.Members
import com.luminesway.infinityclinic.ScheduleBlocks
import com.luminesway.infinityclinic.Specialties
import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.WorkingHoursTable
import com.luminesway.infinityclinic.auth.normalizeEmail
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.clinics.clinic
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.patients.cleanName
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

/** Someone who sees patients in a clinic: their e-mail, kind of staff and branch (null: the administrator). */
internal data class Professional(val email: String, val staffType: StaffType, val branchId: Long?)

/** Stored to the minute, so the text sorts and compares like the time (F8). */
internal fun LocalDateTime.stored(): String = LocalDateTime(date, LocalTime(hour, minute)).toString()

/**
 * F8: a clinic's specialty catalog and its professionals' schedules. Editing either clears [Clinics.exportedAt], as
 * editing the clinic does, so a termination needs an export that carries them (R-33).
 */
class ScheduleService(private val db: Database) {

    fun specialties(clinicId: Long): List<Specialty> = transaction(db) {
        Specialties.selectAll().where { (Specialties.clinicId eq clinicId) and Specialties.deletedAt.isNull() }
            .orderBy(Specialties.name).map { Specialty(it[Specialties.id], it[Specialties.name]) }
    }

    fun addSpecialty(clinicId: Long, s: Specialty): Specialty = transaction(db) {
        val name = cleanName(s.name)
        val id = Specialties.insert { it[Specialties.clinicId] = clinicId; it[Specialties.name] = name }[Specialties.id]
        exportIsStale(clinicId)
        Specialty(id, name)
    }

    /** Soft: hours and appointments that name it keep its id. False if there is no such live specialty. */
    fun removeSpecialty(clinicId: Long, id: Long): Boolean = transaction(db) {
        (Specialties.update({ (Specialties.id eq id) and (Specialties.clinicId eq clinicId) and Specialties.deletedAt.isNull() }) {
            it[deletedAt] = System.currentTimeMillis()
        } == 1).also { if (it) exportIsStale(clinicId) }
    }

    /**
     * Who has an agenda in [clinicId] (R-21, [attendsPatients]): the administrator if their staff type sees patients,
     * then the live members who do. Someone removed from the team is not here, so nobody can book them.
     */
    internal fun professionals(clinicId: Long): List<Professional> = transaction(db) {
        val clinic = Clinics.selectAll().where { Clinics.id eq clinicId }.single()
        val owner = Professional(clinic[Clinics.ownerEmail], StaffType.valueOf(clinic[Clinics.ownerStaffType]), null)
        val members = Members.selectAll().where { (Members.clinicId eq clinicId) and Members.deletedAt.isNull() }
            .orderBy(Members.createdAt)
            .map { Professional(it[Members.email], StaffType.valueOf(it[Members.staffType]), it[Members.branchId]) }
        (listOf(owner) + members).filter { it.staffType.attendsPatients }
    }

    internal fun professional(clinicId: Long, email: String): Professional? = professionals(clinicId).firstOrNull { it.email == email }

    /** Every professional's schedule, with their name from the profile. */
    fun schedules(clinicId: Long): List<ProfessionalSchedule> = transaction(db) {
        val pros = professionals(clinicId)
        val names = Users.selectAll().where { Users.email inList pros.map { it.email } }.associate { it[Users.email] to it[Users.name] }
        pros.map { read(clinicId, it.email).copy(name = names[it.email], staffType = it.staffType, branchId = it.branchId) }
    }

    fun schedule(clinicId: Long, email: String): ProfessionalSchedule? = schedules(clinicId).firstOrNull { it.email == email }

    /** Replaces all of [s]'s hours and blocks in one transaction; [s] is already validated. */
    fun replace(clinicId: Long, s: ProfessionalSchedule): Unit = transaction(db) {
        WorkingHoursTable.deleteWhere { (WorkingHoursTable.clinicId eq clinicId) and (WorkingHoursTable.email eq s.email) }
        ScheduleBlocks.deleteWhere { (ScheduleBlocks.clinicId eq clinicId) and (ScheduleBlocks.email eq s.email) }
        for (h in s.hours) WorkingHoursTable.insert {
            it[WorkingHoursTable.clinicId] = clinicId
            it[email] = s.email
            it[branchId] = h.branchId
            it[day] = h.day.name
            it[start] = LocalTime(h.start.hour, h.start.minute).toString()
            it[end] = LocalTime(h.end.hour, h.end.minute).toString()
            it[slotMinutes] = h.slotMinutes
            it[specialtyId] = h.specialtyId
        }
        for (b in s.blocks) ScheduleBlocks.insert {
            it[ScheduleBlocks.clinicId] = clinicId
            it[email] = s.email
            it[from] = b.from.stored()
            it[to] = b.to.stored()
            it[reason] = b.reason?.trim()?.ifEmpty { null }
        }
        exportIsStale(clinicId)
    }

    /** [email]'s stored hours and blocks, in the caller's transaction. */
    internal fun read(clinicId: Long, email: String) = ProfessionalSchedule(
        email,
        WorkingHoursTable.selectAll().where { (WorkingHoursTable.clinicId eq clinicId) and (WorkingHoursTable.email eq email) }
            .map {
                WorkingHours(
                    it[WorkingHoursTable.branchId], DayOfWeek.valueOf(it[WorkingHoursTable.day]),
                    LocalTime.parse(it[WorkingHoursTable.start]), LocalTime.parse(it[WorkingHoursTable.end]),
                    it[WorkingHoursTable.slotMinutes], it[WorkingHoursTable.specialtyId],
                )
            }.sortedWith(compareBy({ it.day }, { it.start })),
        ScheduleBlocks.selectAll().where { (ScheduleBlocks.clinicId eq clinicId) and (ScheduleBlocks.email eq email) }
            .orderBy(ScheduleBlocks.from)
            .map {
                ScheduleBlock(it[ScheduleBlocks.id], LocalDateTime.parse(it[ScheduleBlocks.from]), LocalDateTime.parse(it[ScheduleBlocks.to]), it[ScheduleBlocks.reason])
            },
    )

    private fun exportIsStale(clinicId: Long) {
        Clinics.update({ Clinics.id eq clinicId }) { it[exportedAt] = null }
    }
}

/**
 * `GET|POST /clinics/{id}/specialties`, `DELETE …/specialties/{sid}` (writes: the administrator only, else 403), and
 * `GET /clinics/{id}/schedules`, `GET|PUT …/schedules/{email}`. Anyone in the clinic reads them: reception books
 * from them. Editing follows [mayEditSchedule] (R-21), else 403; someone without an agenda here is 404. Not clinical
 * data, so not inside `clinical { }`. Mounted inside clinicScope.
 */
fun Route.scheduleRoutes(service: ScheduleService) {
    route("/specialties") {
        get { call.respond(service.specialties(call.clinic.id)) }
        post {
            if (!call.clinic.isAdmin) return@post call.respond(HttpStatusCode.Forbidden)
            val sent = call.receive<Specialty>()
            val errors = sent.validate()
            if (errors.isNotEmpty()) return@post call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
            call.respond(HttpStatusCode.Created, service.addSpecialty(call.clinic.id, sent))
        }
        delete("/{sid}") {
            if (!call.clinic.isAdmin) return@delete call.respond(HttpStatusCode.Forbidden)
            val id = call.parameters["sid"]?.toLongOrNull()
            if (id == null || !service.removeSpecialty(call.clinic.id, id)) return@delete call.respond(HttpStatusCode.NotFound)
            call.respond(service.specialties(call.clinic.id)) // what is left, so the app needs no second call
        }
    }
    route("/schedules") {
        get { call.respond(service.schedules(call.clinic.id)) }
        get("/{email}") {
            val email = normalizeEmail(call.parameters["email"].orEmpty())
            call.respond(service.schedule(call.clinic.id, email) ?: return@get call.respond(HttpStatusCode.NotFound))
        }
        put("/{email}") {
            val clinic = call.clinic
            val email = normalizeEmail(call.parameters["email"].orEmpty())
            val pro = service.professional(clinic.id, email) ?: return@put call.respond(HttpStatusCode.NotFound)
            if (!clinic.mayEditSchedule(email, pro.branchId, call.owner)) return@put call.respond(HttpStatusCode.Forbidden)
            val sent = call.receive<ProfessionalSchedule>().copy(email = email, name = null, staffType = null, branchId = null)
            val errors = sent.validate(clinic.branches.map { it.id }.toSet())
            if (errors.isNotEmpty()) return@put call.respond(HttpStatusCode.BadRequest, errors.map { it.name })
            service.replace(clinic.id, sent)
            call.respond(service.schedule(clinic.id, email)!!)
        }
    }
}
