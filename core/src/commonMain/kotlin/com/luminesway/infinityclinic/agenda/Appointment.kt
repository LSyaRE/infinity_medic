package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Role
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.Serializable

/** Longest cancellation reason; it is administrative, like the note. */
const val MAX_CANCEL_REASON = 200

/** Where an appointment is. [isFinal] ones never change again. */
@Serializable
enum class AppointmentStatus {
    SCHEDULED, CONFIRMED, IN_PROGRESS, COMPLETED, CANCELLED, NO_SHOW;

    val isFinal: Boolean get() = this == COMPLETED || this == CANCELLED || this == NO_SHOW
}

/** The only moves an appointment may make (F8): booked or confirmed → started, cancelled or missed; started → completed. */
fun AppointmentStatus.canBecome(next: AppointmentStatus): Boolean = when (this) {
    AppointmentStatus.SCHEDULED -> next in setOf(AppointmentStatus.CONFIRMED, AppointmentStatus.IN_PROGRESS, AppointmentStatus.CANCELLED, AppointmentStatus.NO_SHOW)
    AppointmentStatus.CONFIRMED -> next in setOf(AppointmentStatus.IN_PROGRESS, AppointmentStatus.CANCELLED, AppointmentStatus.NO_SHOW)
    AppointmentStatus.IN_PROGRESS -> next == AppointmentStatus.COMPLETED
    AppointmentStatus.COMPLETED, AppointmentStatus.CANCELLED, AppointmentStatus.NO_SHOW -> false
}

/**
 * A patient's appointment with a professional in a branch, from [start] to [end] in the branch's local time (R-44).
 *
 * It is administrative, not a clinical record: R-12 doesn't apply to the row, which changes status and time in place;
 * that is why there is no `replacesId`. Its trace lives in [AppointmentEvent], insert-only, with who and when. It is
 * never deleted: it is cancelled with a reason.
 *
 * R-21 (D7): [note] is a short text for reception, not clinical (at most [MAX_APPOINTMENT_NOTE]); the clinical reason
 * goes in the consultation. R-08: the server names the patient only by [patientLabel], the patient's displayLabel (the
 * document for a catastrophic disease). The server ignores and fills [status], [id], [clinicId], [createdBy],
 * [createdAt], [patientLabel] and [professionalName] when they are sent.
 */
@Serializable
data class Appointment(
    val branchId: Long,
    val document: String,
    val professionalEmail: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val note: String? = null,
    val specialtyId: Long? = null,
    val status: AppointmentStatus = AppointmentStatus.SCHEDULED,
    val cancelReason: String? = null,
    val id: Long = 0,
    val clinicId: Long = 0,
    val createdBy: String = "",
    val createdAt: Long = 0,
    val patientLabel: String? = null,
    val professionalName: String? = null,
)

/** A request to move an appointment to [status]; [reason] is required to cancel. */
@Serializable
data class StatusChange(val status: AppointmentStatus, val reason: String? = null)

/** A request to move an appointment to another slot of the same professional and branch. */
@Serializable
data class Reschedule(val start: LocalDateTime, val end: LocalDateTime)

/**
 * One line of an appointment's trail: who ([by]) moved it from [from] to [to] at [at] (epoch millis). A reschedule
 * carries the times it left ([oldStart], [oldEnd]); a cancellation its [reason]. The first line has a null [from].
 */
@Serializable
data class AppointmentEvent(
    val at: Long,
    val by: String,
    val from: AppointmentStatus?,
    val to: AppointmentStatus,
    val oldStart: LocalDateTime? = null,
    val oldEnd: LocalDateTime? = null,
    val reason: String? = null,
)

enum class AppointmentError {
    TIMES_INVALID, NOTE_TOO_LONG, SLOT_UNAVAILABLE, TRANSITION_NOT_ALLOWED, REASON_REQUIRED, NOT_YET_STARTED, NOT_ALLOWED,
    PATIENT_NOT_FOUND, PROFESSIONAL_NOT_FOUND,
}

/** Shape only: it ends after it starts, on the same day, and the note fits. Whether the slot is free is [isBookable]'s. */
fun Appointment.validate(): Set<AppointmentError> = buildSet {
    if (end <= start || end.date != start.date) add(AppointmentError.TIMES_INVALID)
    if ((note?.trim()?.length ?: 0) > MAX_APPOINTMENT_NOTE) add(AppointmentError.NOTE_TOO_LONG)
}

/**
 * Whether [change] may happen [now] (the branch's local time): an allowed move ([canBecome]), a reason (at most
 * [MAX_CANCEL_REASON]) to cancel, and a no-show only once the start has passed. Who may do it is [mayMove]'s.
 */
fun Appointment.checkChange(change: StatusChange, now: LocalDateTime): Set<AppointmentError> = buildSet {
    if (!status.canBecome(change.status)) add(AppointmentError.TRANSITION_NOT_ALLOWED)
    if (change.status == AppointmentStatus.CANCELLED) {
        val reason = change.reason?.trim().orEmpty()
        if (reason.isEmpty() || reason.length > MAX_CANCEL_REASON) add(AppointmentError.REASON_REQUIRED)
    }
    if (change.status == AppointmentStatus.NO_SHOW && now < start) add(AppointmentError.NOT_YET_STARTED)
}

/** Half-open `[start, end)`: back-to-back appointments don't overlap, and a cancelled one overlaps nothing. */
fun Appointment.overlaps(other: Appointment): Boolean =
    status != AppointmentStatus.CANCELLED && other.status != AppointmentStatus.CANCELLED && start < other.end && other.start < end

/**
 * R-21: whether the account [me] sees, books, confirms, cancels or marks missed [a] in this clinic. The administrator
 * everything; a branch head and reception or administration staff their branch; health staff only their own
 * appointments (everyone sees their own). The server's rule, which the app mirrors to offer only what will work.
 */
fun Clinic.seesAppointment(a: Appointment, me: String): Boolean =
    isAdmin || a.professionalEmail == me || (a.branchId == myBranchId && (role == Role.BRANCH_HEAD || !myStaffType.seesClinical))

/** R-21: whether [me] may move [a] to [to]. Starting and completing are for the appointment's professional only. */
fun Clinic.mayMove(a: Appointment, to: AppointmentStatus, me: String): Boolean = when (to) {
    AppointmentStatus.IN_PROGRESS, AppointmentStatus.COMPLETED -> a.professionalEmail == me
    else -> seesAppointment(a, me)
}

/**
 * R-21: whether [me] may edit the schedule of [of], whose branch here is [branchOf] (null: the administrator). The
 * administrator anyone's; a branch head their branch's people and their own; anyone else only their own, if they
 * see patients themselves.
 */
fun Clinic.mayEditSchedule(of: String, branchOf: Long?, me: String): Boolean = when (role) {
    Role.ADMIN -> true
    Role.BRANCH_HEAD -> of == me || (branchOf != null && branchOf == myBranchId)
    Role.WORKER -> of == me && myStaffType.attendsPatients
}
