package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Role
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** The seven days, Monday to Sunday, of the week that holds [date]. */
fun weekOf(date: LocalDate): List<LocalDate> {
    val monday = date.minus(DatePeriod(days = date.dayOfWeek.isoDayNumber - 1))
    return (0..6).map { monday.plus(DatePeriod(days = it)) }
}

/** [appointments] of each of [days], by start; cancelled ones last, as they no longer take the slot. */
fun byDay(appointments: List<Appointment>, days: List<LocalDate>): Map<LocalDate, List<Appointment>> {
    val grouped = appointments.groupBy { it.start.date }
    return days.associateWith { day ->
        grouped[day].orEmpty().sortedWith(compareBy({ it.status == AppointmentStatus.CANCELLED }, { it.start }))
    }
}

/**
 * The statuses the app offers [me] for this appointment [now] (the branch's local time): the server's rule, from
 * [canBecome], [checkChange] and [mayMove] (R-21), so nothing offered is refused. Cancelling is offered without its
 * reason, which the dialog asks for.
 */
fun Appointment.actionsFor(clinic: Clinic, me: String, now: LocalDateTime): List<AppointmentStatus> =
    AppointmentStatus.entries.filter { to ->
        clinic.mayMove(this, to, me) &&
            checkChange(StatusChange(to, reason = "-"), now).isEmpty()
    }

/** R-21: whether [me] may book [professional] in [branchId]: [seesAppointment] of such an appointment, whatever its time. */
fun Clinic.mayBook(professional: String, branchId: Long, me: String): Boolean =
    seesAppointment(Appointment(branchId, "", professional, LocalDateTime(2000, 1, 1, 0, 0), LocalDateTime(2000, 1, 1, 0, 1)), me)

/**
 * The booking dialog's state: each step fills one field, in order. [toAppointment] is null while something is
 * missing; [errors] are core's checks on what was typed (the note, R-21).
 */
data class BookingDraft(
    val document: String? = null,
    val professional: String? = null,
    val branchId: Long? = null,
    val date: LocalDate? = null,
    val slot: Slot? = null,
    val note: String = "",
) {
    fun toAppointment(): Appointment? {
        val slot = slot ?: return null
        return Appointment(
            branchId ?: return null, document ?: return null, professional ?: return null, slot.start, slot.end,
            note = note.trim().ifEmpty { null }, specialtyId = slot.specialtyId,
        )
    }

    /** Before a slot is picked, the times are a valid placeholder, so only what was typed can be wrong. */
    fun errors(): Set<AppointmentError> =
        (toAppointment() ?: Appointment(0, "", "", LocalDateTime(2000, 1, 1, 0, 0), LocalDateTime(2000, 1, 1, 0, 1), note = note)).validate()
}

/** The schedule editor's errors: core's validation against the clinic's [branches]. */
fun scheduleErrorsFor(s: ProfessionalSchedule, branches: List<Branch>): Set<ScheduleError> = s.validate(branches.map { it.id }.toSet())

/**
 * R-21: whether the account may edit some schedule here, so the agenda shows its «Horario» tab: the administrator and
 * branch heads (their people, themselves), anyone else who sees patients (their own). See [mayEditSchedule].
 */
val Clinic.editsSchedules: Boolean get() = isAdmin || role == Role.BRANCH_HEAD || myStaffType.attendsPatients
