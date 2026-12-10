package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.AppointmentEvents
import com.luminesway.infinityclinic.Appointments
import com.luminesway.infinityclinic.Branches
import com.luminesway.infinityclinic.Clinics
import com.luminesway.infinityclinic.PatientDocuments
import com.luminesway.infinityclinic.Patients
import com.luminesway.infinityclinic.ScheduleBlocks
import com.luminesway.infinityclinic.Specialties
import com.luminesway.infinityclinic.WorkingHoursTable
import com.luminesway.infinityclinic.Users
import com.luminesway.infinityclinic.audit.AccessAction
import com.luminesway.infinityclinic.audit.logAccess
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ExportedAgenda
import com.luminesway.infinityclinic.clinics.ExportedAppointment
import com.luminesway.infinityclinic.clinics.ExportedSpecialty
import com.luminesway.infinityclinic.clinics.clinic
import com.luminesway.infinityclinic.clinics.owner
import com.luminesway.infinityclinic.clinics.visibleClinics
import com.luminesway.infinityclinic.patients.PatientService
import com.luminesway.infinityclinic.pdf.branchZone
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toKotlinLocalDateTime
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.andWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.select
import java.time.Instant

/** The longest range `GET /appointments` answers without a patient: a month of agenda. */
const val MAX_AGENDA_DAYS = 31

/**
 * F8: appointments of a clinic. Every booking, reschedule and status change runs in one transaction with its
 * [AppointmentEvents] line and a SCHEDULE access-log line for the patient (R-22). SERIALIZABLE (the default of both
 * databases here, with Exposed's retries) makes a second booking of the same slot see the first and get a conflict.
 * "Now" is the branch's local time ([branchZone], R-44); [now] is a parameter so tests can move the clock.
 */
class AppointmentService(private val db: Database) {
    private val schedules = ScheduleService(db)
    private val patients = PatientService(db)

    sealed interface Outcome {
        data class Done(val appointment: Appointment) : Outcome
        data class Rejected(val errors: Set<AppointmentError>) : Outcome
        /** The slot is in the professional's hours but someone else took it. */
        data object Conflict : Outcome
        data object NotAllowed : Outcome
        data object NotFound : Outcome
    }

    /**
     * The appointments of [clinic] from [from] to [to] (both included) that [me] may see ([seesAppointment], R-21),
     * by start; only [professional]'s or [document]'s if given. With [document] (a patient's appointments section)
     * logs one READ for that patient (R-22); the day's agenda doesn't log per patient, like the patient list.
     */
    fun list(clinic: Clinic, clinicIds: List<Long>, me: String, from: LocalDate?, to: LocalDate?, professional: String? = null, asked: String? = null): List<Appointment> =
        transaction(db) {
            val document = asked?.let { currentDocument(clinicIds, it) ?: it } // A16: an earlier document finds them too
            val query = Appointments.selectAll().where { Appointments.clinicId eq clinic.id }
            from?.let { d -> query.andWhere { Appointments.start greaterEq d.atTime(0, 0).stored() } }
            to?.let { d -> query.andWhere { Appointments.start less d.plus(1, DateTimeUnit.DAY).atTime(0, 0).stored() } }
            professional?.let { p -> query.andWhere { Appointments.professionalEmail eq p } }
            document?.let { d -> query.andWhere { Appointments.document eq d } }
            val rows = query.orderBy(Appointments.start to SortOrder.ASC, Appointments.id to SortOrder.ASC).toList()
            if (document != null) logAccess(me, patientClinic(clinicIds, document) ?: clinic.id, document, AccessAction.READ)
            withNames(rows.map(::toAppointment), clinicIds).filter { clinic.seesAppointment(it, me) }
        }

    /** The free slots of [professional] in [branchId] on [date], from now on in that branch; empty if they have no agenda here. */
    fun availability(clinic: Clinic, professional: String, branchId: Long, date: LocalDate, now: Long = System.currentTimeMillis()): List<Slot> = transaction(db) {
        if (schedules.professional(clinic.id, professional) == null) return@transaction emptyList()
        val branch = Branches.selectAll().where { (Branches.id eq branchId) and (Branches.clinicId eq clinic.id) }.singleOrNull()
            ?: return@transaction emptyList()
        freeSlots(date, branchId, schedules.read(clinic.id, professional), bookedOn(clinic.id, professional, date), localNow(branch, now))
    }

    /**
     * Books [a] by [by]: the patient must be live among [clinicIds], the professional have an agenda here, [by] be
     * allowed ([seesAppointment]) and the slot be exactly one of the free ones. A slot in the hours but taken is a
     * [Outcome.Conflict]; anything else that doesn't fit, SLOT_UNAVAILABLE. Writes nothing unless it succeeds.
     */
    fun book(clinic: Clinic, clinicIds: List<Long>, a: Appointment, by: String, now: Long = System.currentTimeMillis()): Outcome = transaction(db) {
        val errors = a.validate()
        if (errors.isNotEmpty()) return@transaction Outcome.Rejected(errors)
        val sent = a.copy(clinicId = clinic.id, status = AppointmentStatus.SCHEDULED, note = a.note?.trim()?.ifEmpty { null })
        if (!clinic.seesAppointment(sent, by)) return@transaction Outcome.NotAllowed
        val patientClinic = livePatientClinic(clinicIds, a.document) ?: return@transaction Outcome.Rejected(setOf(AppointmentError.PATIENT_NOT_FOUND))
        if (schedules.professional(clinic.id, a.professionalEmail) == null) return@transaction Outcome.Rejected(setOf(AppointmentError.PROFESSIONAL_NOT_FOUND))
        val branch = Branches.selectAll().where { (Branches.id eq a.branchId) and (Branches.clinicId eq clinic.id) }.singleOrNull()
            ?: return@transaction Outcome.Rejected(setOf(AppointmentError.SLOT_UNAVAILABLE))
        slotProblem(clinic.id, sent, branch, now)?.let { return@transaction it }
        val at = System.currentTimeMillis()
        val id = Appointments.insert {
            it[clinicId] = clinic.id
            it[branchId] = sent.branchId
            it[document] = sent.document
            it[professionalEmail] = sent.professionalEmail
            it[specialtyId] = sent.specialtyId
            it[start] = sent.start.stored()
            it[end] = sent.end.stored()
            it[status] = AppointmentStatus.SCHEDULED.name
            it[note] = sent.note
            it[createdBy] = by
            it[createdAt] = at
        }[Appointments.id]
        event(id, by, at, null, AppointmentStatus.SCHEDULED)
        logAccess(by, patientClinic, sent.document, AccessAction.SCHEDULE, at)
        Outcome.Done(read(id, clinicIds))
    }

    /** Moves appointment [id] as [change] says, if [by] may ([mayMove]) and the move is allowed now ([checkChange]). */
    fun change(clinic: Clinic, clinicIds: List<Long>, id: Long, change: StatusChange, by: String, now: Long = System.currentTimeMillis()): Outcome = transaction(db) {
        val (a, branch) = find(clinic, id, by) ?: return@transaction Outcome.NotFound
        if (!clinic.mayMove(a, change.status, by)) return@transaction Outcome.NotAllowed
        val errors = a.checkChange(change, localNow(branch, now))
        if (errors.isNotEmpty()) return@transaction Outcome.Rejected(errors)
        val reason = change.reason?.trim()?.takeIf { change.status == AppointmentStatus.CANCELLED }
        Appointments.update({ Appointments.id eq id }) {
            it[status] = change.status.name
            if (reason != null) it[cancelReason] = reason
        }
        val at = System.currentTimeMillis()
        event(id, by, at, a.status, change.status, reason = reason)
        logAccess(by, patientClinic(clinicIds, a.document) ?: clinic.id, a.document, AccessAction.SCHEDULE, at)
        Outcome.Done(read(id, clinicIds))
    }

    /** Moves appointment [id] to [r]'s slot (same professional and branch), back to SCHEDULED. Only from SCHEDULED or CONFIRMED. */
    fun reschedule(clinic: Clinic, clinicIds: List<Long>, id: Long, r: Reschedule, by: String, now: Long = System.currentTimeMillis()): Outcome = transaction(db) {
        val (a, branch) = find(clinic, id, by) ?: return@transaction Outcome.NotFound
        if (!clinic.mayMove(a, AppointmentStatus.SCHEDULED, by)) return@transaction Outcome.NotAllowed
        if (a.status != AppointmentStatus.SCHEDULED && a.status != AppointmentStatus.CONFIRMED) {
            return@transaction Outcome.Rejected(setOf(AppointmentError.TRANSITION_NOT_ALLOWED))
        }
        val moved = a.copy(start = r.start, end = r.end, status = AppointmentStatus.SCHEDULED)
        moved.validate().takeIf { it.isNotEmpty() }?.let { return@transaction Outcome.Rejected(it) }
        if (schedules.professional(clinic.id, a.professionalEmail) == null) return@transaction Outcome.Rejected(setOf(AppointmentError.PROFESSIONAL_NOT_FOUND))
        slotProblem(clinic.id, moved, branch, now, ignoring = id)?.let { return@transaction it }
        Appointments.update({ Appointments.id eq id }) {
            it[start] = moved.start.stored()
            it[end] = moved.end.stored()
            it[status] = AppointmentStatus.SCHEDULED.name
        }
        val at = System.currentTimeMillis()
        event(id, by, at, a.status, AppointmentStatus.SCHEDULED, oldStart = a.start, oldEnd = a.end)
        logAccess(by, patientClinic(clinicIds, a.document) ?: clinic.id, a.document, AccessAction.SCHEDULE, at)
        Outcome.Done(read(id, clinicIds))
    }

    /** Appointment [id]'s trail, oldest first; null if [me] can't see it. */
    fun events(clinic: Clinic, id: Long, me: String): List<AppointmentEvent>? = transaction(db) {
        find(clinic, id, me) ?: return@transaction null
        trail(id)
    }

    /** R-33: every appointment of [clinicId] with its trail, for the clinic export; runs in the caller's transaction. */
    internal fun exported(clinicId: Long): List<ExportedAppointment> =
        Appointments.selectAll().where { Appointments.clinicId eq clinicId }.orderBy(Appointments.id).map(::toAppointment)
            .map { ExportedAppointment(it, trail(it.id)) }

    private fun trail(id: Long) = AppointmentEvents.selectAll().where { AppointmentEvents.appointmentId eq id }.orderBy(AppointmentEvents.id).map {
        AppointmentEvent(
            it[AppointmentEvents.at], it[AppointmentEvents.by], it[AppointmentEvents.fromStatus]?.let(AppointmentStatus::valueOf),
            AppointmentStatus.valueOf(it[AppointmentEvents.toStatus]), it[AppointmentEvents.oldStart]?.let(LocalDateTime::parse),
            it[AppointmentEvents.oldEnd]?.let(LocalDateTime::parse), it[AppointmentEvents.reason],
        )
    }

    /** SLOT_UNAVAILABLE if [a] isn't a slot of the hours (blocked, past, odd length…), Conflict if it is but is taken; else null. */
    private fun slotProblem(clinicId: Long, a: Appointment, branch: ResultRow, now: Long, ignoring: Long? = null): Outcome? {
        val schedule = schedules.read(clinicId, a.professionalEmail)
        val slot = Slot(a.start, a.end)
        val localNow = localNow(branch, now)
        if (!isBookable(slot, a.branchId, schedule, emptyList(), localNow)) return Outcome.Rejected(setOf(AppointmentError.SLOT_UNAVAILABLE))
        val booked = bookedOn(clinicId, a.professionalEmail, a.start.date).filter { it.id != ignoring }
        return if (isBookable(slot, a.branchId, schedule, booked, localNow)) null else Outcome.Conflict
    }

    /** [professional]'s non-cancelled appointments of [date] in [clinicId], in the caller's transaction. */
    private fun bookedOn(clinicId: Long, professional: String, date: LocalDate): List<Appointment> {
        return Appointments.selectAll().where {
            (Appointments.clinicId eq clinicId) and (Appointments.professionalEmail eq professional) and
                (Appointments.start greaterEq date.atTime(0, 0).stored()) and
                (Appointments.start less date.plus(1, DateTimeUnit.DAY).atTime(0, 0).stored()) and
                (Appointments.status neq AppointmentStatus.CANCELLED.name)
        }.map(::toAppointment)
    }

    /** Appointment [id] of [clinic] with its branch row, if [me] may see it. */
    private fun find(clinic: Clinic, id: Long, me: String): Pair<Appointment, ResultRow>? {
        val row = Appointments.selectAll().where { (Appointments.id eq id) and (Appointments.clinicId eq clinic.id) }.singleOrNull() ?: return null
        val a = toAppointment(row).takeIf { clinic.seesAppointment(it, me) } ?: return null
        return a to Branches.selectAll().where { Branches.id eq a.branchId }.single()
    }

    private fun read(id: Long, clinicIds: List<Long>): Appointment =
        withNames(listOf(toAppointment(Appointments.selectAll().where { Appointments.id eq id }.single())), clinicIds).single()

    private fun event(
        id: Long, by: String, at: Long, from: AppointmentStatus?, to: AppointmentStatus,
        oldStart: LocalDateTime? = null, oldEnd: LocalDateTime? = null, reason: String? = null,
    ) = AppointmentEvents.insert {
        it[appointmentId] = id
        it[AppointmentEvents.at] = at
        it[AppointmentEvents.by] = by
        it[fromStatus] = from?.name
        it[toStatus] = to.name
        it[AppointmentEvents.oldStart] = oldStart?.stored()
        it[AppointmentEvents.oldEnd] = oldEnd?.stored()
        it[AppointmentEvents.reason] = reason
    }

    /** A16: the live document of the patient who has or had [document] among [clinicIds]; null if nobody did. */
    private fun currentDocument(clinicIds: List<Long>, document: String): String? {
        val uid = PatientDocuments.selectAll().where { (PatientDocuments.clinicId inList clinicIds) and (PatientDocuments.document eq document) }
            .firstOrNull()?.get(PatientDocuments.patientUid) ?: return null
        return Patients.selectAll().where { Patients.uid eq uid }.firstOrNull()?.get(Patients.document)
    }

    /** The clinic among [clinicIds] holding [document], deleted or not (an old appointment still names its patient). */
    private fun patientClinic(clinicIds: List<Long>, document: String): Long? =
        Patients.selectAll().where { (Patients.clinicId inList clinicIds) and (Patients.document eq document) }.firstOrNull()?.get(Patients.clinicId)

    private fun livePatientClinic(clinicIds: List<Long>, document: String): Long? =
        Patients.selectAll().where { (Patients.clinicId inList clinicIds) and (Patients.document eq document) and Patients.deletedAt.isNull() }
            .firstOrNull()?.get(Patients.clinicId)

    /** R-08: each patient by their displayLabel (the document for a catastrophic disease), each professional by name. */
    private fun withNames(list: List<Appointment>, clinicIds: List<Long>): List<Appointment> {
        if (list.isEmpty()) return list
        val labels = patients.patientRows.selectAll()
            .where { (Patients.clinicId inList clinicIds) and (Patients.document inList list.map { it.document }.distinct()) }
            .associate { it[Patients.document] to patients.toPatient(it).displayLabel }
        val names = Users.selectAll().where { Users.email inList list.map { it.professionalEmail }.distinct() }
            .associate { it[Users.email] to it[Users.name]?.trim()?.ifEmpty { null } }
        return list.map { it.copy(patientLabel = labels[it.document] ?: it.document, professionalName = names[it.professionalEmail]) }
    }

    private fun localNow(branch: ResultRow, now: Long): LocalDateTime =
        java.time.LocalDateTime.ofInstant(Instant.ofEpochMilli(now), branchZone(branch)).toKotlinLocalDateTime()

    private fun toAppointment(r: ResultRow) = Appointment(
        branchId = r[Appointments.branchId],
        document = r[Appointments.document],
        professionalEmail = r[Appointments.professionalEmail],
        start = LocalDateTime.parse(r[Appointments.start]),
        end = LocalDateTime.parse(r[Appointments.end]),
        note = r[Appointments.note],
        specialtyId = r[Appointments.specialtyId],
        status = AppointmentStatus.valueOf(r[Appointments.status]),
        cancelReason = r[Appointments.cancelReason],
        id = r[Appointments.id],
        clinicId = r[Appointments.clinicId],
        createdBy = r[Appointments.createdBy],
        createdAt = r[Appointments.createdAt],
    )
}

/**
 * A16 (R-02): a patient of [clinicId] had their document corrected from [old] to [new]. Their appointments move to
 * [new]: unlike clinical records (R-12), which keep the document they were written with, appointments are
 * administrative and are listed, labelled and booked by the live document. They may have been booked from any clinic
 * that shares patients with [clinicId] (R-03: one document per patient there), so those move too. Runs in the
 * caller's transaction; the patient update logs the change (R-22).
 */
internal fun moveAppointments(clinicId: Long, old: String, new: String) {
    val clinic = Clinics.selectAll().where { Clinics.id eq clinicId }.single()
    val group = if (!clinic[Clinics.sharePatients]) listOf(clinicId) else Clinics.select(Clinics.id)
        .where { (Clinics.ownerEmail eq clinic[Clinics.ownerEmail]) and (Clinics.sharePatients eq true) }.map { it[Clinics.id] }
    Appointments.update({ (Appointments.clinicId inList group) and (Appointments.document eq old) }) { it[document] = new }
}

/**
 * R-33: the clinic's `horarios.json`: every specialty, removed ones too, and every stored schedule, also of people
 * since removed from the team. Runs in the caller's transaction.
 */
internal fun exportedAgenda(clinicId: Long, schedules: ScheduleService): ExportedAgenda {
    val specialties = Specialties.selectAll().where { Specialties.clinicId eq clinicId }.orderBy(Specialties.id)
        .map { ExportedSpecialty(it[Specialties.id], it[Specialties.name], it[Specialties.deletedAt]) }
    val emails = (WorkingHoursTable.select(WorkingHoursTable.email).where { WorkingHoursTable.clinicId eq clinicId }.map { it[WorkingHoursTable.email] } +
        ScheduleBlocks.select(ScheduleBlocks.email).where { ScheduleBlocks.clinicId eq clinicId }.map { it[ScheduleBlocks.email] }).distinct().sorted()
    return ExportedAgenda(specialties, emails.map { schedules.read(clinicId, it) })
}

private suspend fun ApplicationCall.respondOutcome(outcome: AppointmentService.Outcome, created: Boolean = false) = when (outcome) {
    is AppointmentService.Outcome.Done -> respond(if (created) HttpStatusCode.Created else HttpStatusCode.OK, outcome.appointment)
    is AppointmentService.Outcome.Rejected -> respond(HttpStatusCode.BadRequest, outcome.errors.map { it.name })
    AppointmentService.Outcome.Conflict -> respond(HttpStatusCode.Conflict, listOf(AppointmentError.SLOT_UNAVAILABLE.name))
    AppointmentService.Outcome.NotAllowed -> respond(HttpStatusCode.Forbidden, listOf(AppointmentError.NOT_ALLOWED.name))
    AppointmentService.Outcome.NotFound -> respond(HttpStatusCode.NotFound)
}

private fun Parameters.date(name: String): LocalDate? = this[name]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/**
 * Under `/clinics/{id}`: `GET /appointments?from=&to=&professional=&document=` (a range of at most [MAX_AGENDA_DAYS]
 * days; with `document` the range is optional), `GET /availability?professional=&branchId=&date=`,
 * `POST /appointments` (201; 400 with the errors; 409 when the slot was just taken), `POST /appointments/{aid}/status`,
 * `POST /appointments/{aid}/reschedule` and `GET /appointments/{aid}/events`. Who sees and moves what is core's
 * [seesAppointment] and [mayMove] (R-21); an appointment the caller can't see is 404. Administrative data (R-21: the
 * note isn't clinical), so reception uses it: not inside `clinical { }`. R-46: nothing here notifies the patient.
 */
fun Route.appointmentRoutes(service: AppointmentService) {
    get("/availability") {
        val q = call.request.queryParameters
        val branchId = q["branchId"]?.toLongOrNull()
        val date = q.date("date")
        val professional = q["professional"]
        if (branchId == null || date == null || professional == null) return@get call.respond(HttpStatusCode.BadRequest)
        call.respond(service.availability(call.clinic, professional, branchId, date))
    }
    route("/appointments") {
        get {
            val q = call.request.queryParameters
            val document = q["document"]?.takeIf { it.isNotBlank() }
            val from = q.date("from")
            val to = q.date("to")
            val bounded = from != null && to != null && from.daysUntil(to) in 0 until MAX_AGENDA_DAYS
            if (!bounded && (document == null || from != null || to != null)) return@get call.respond(HttpStatusCode.BadRequest)
            call.respond(service.list(call.clinic, call.visibleClinics, call.owner, from, to, q["professional"], document))
        }
        post {
            call.respondOutcome(service.book(call.clinic, call.visibleClinics, call.receive<Appointment>(), call.owner), created = true)
        }
        post("/{aid}/status") {
            val id = call.parameters["aid"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.NotFound)
            call.respondOutcome(service.change(call.clinic, call.visibleClinics, id, call.receive<StatusChange>(), call.owner))
        }
        post("/{aid}/reschedule") {
            val id = call.parameters["aid"]?.toLongOrNull() ?: return@post call.respond(HttpStatusCode.NotFound)
            call.respondOutcome(service.reschedule(call.clinic, call.visibleClinics, id, call.receive<Reschedule>(), call.owner))
        }
        get("/{aid}/events") {
            val id = call.parameters["aid"]?.toLongOrNull() ?: return@get call.respond(HttpStatusCode.NotFound)
            call.respond(service.events(call.clinic, id, call.owner) ?: return@get call.respond(HttpStatusCode.NotFound))
        }
    }
}
