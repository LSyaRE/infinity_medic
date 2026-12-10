package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.clinics.MAX_CLINIC_NAME
import com.luminesway.infinityclinic.clinics.StaffType
import com.luminesway.infinityclinic.patients.cleanName
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.serializers.DayOfWeekSerializer
import kotlinx.serialization.Serializable

/** Default length of a slot (D6), changeable in each [WorkingHours] range. */
const val DEFAULT_SLOT_MINUTES = 20

/** R-21 (D7): an appointment's [Appointment.note] is short and not clinical; the clinical reason goes in the consultation. */
const val MAX_APPOINTMENT_NOTE = 120

/** An administrative reason of a [ScheduleBlock] (vacation, course…), never clinical. */
const val MAX_BLOCK_REASON = 80

private val SLOT_RANGE = 5..240

/** One entry of a clinic's specialty catalog, offered when booking and on [WorkingHours]. Removing one is soft. */
@Serializable
data class Specialty(val id: Long = 0, val name: String)

/**
 * A weekly range in which a professional sees patients in branch [branchId], cut into slots of [slotMinutes]
 * ([DEFAULT_SLOT_MINUTES] by default, D6). Times are the branch's local time (R-44). [specialtyId]: what is offered in
 * that range, if the clinic uses its catalog.
 */
@Serializable
data class WorkingHours(
    val branchId: Long,
    @Serializable(with = DayOfWeekSerializer::class) val day: DayOfWeek,
    val start: LocalTime,
    val end: LocalTime,
    val slotMinutes: Int = DEFAULT_SLOT_MINUTES,
    val specialtyId: Long? = null,
)

/** Time off (vacation, absence) from [from] to [to], local time; no slot that touches it is offered. [reason] is administrative. */
@Serializable
data class ScheduleBlock(val id: Long = 0, val from: LocalDateTime, val to: LocalDateTime, val reason: String? = null)

/**
 * A professional's weekly [hours] and [blocks], keyed by their e-mail in the clinic. [name], [staffType] and
 * [branchId] (their branch in the team; null for the administrator, see [mayEditSchedule]) are filled in by the server
 * and ignored when sent.
 */
@Serializable
data class ProfessionalSchedule(
    val email: String,
    val hours: List<WorkingHours> = emptyList(),
    val blocks: List<ScheduleBlock> = emptyList(),
    val name: String? = null,
    val staffType: StaffType? = null,
    val branchId: Long? = null,
)

/** R-21: staff who see patients themselves and so have an agenda. Statistics sees records but books no one. */
val StaffType.attendsPatients: Boolean get() = when (this) {
    StaffType.MEDICINA, StaffType.ODONTOLOGIA, StaffType.PSICOLOGIA, StaffType.OBSTETRICIA, StaffType.ENFERMERIA,
    StaffType.TRABAJO_SOCIAL -> true
    StaffType.ESTADISTICA, StaffType.RECEPCION, StaffType.ADMINISTRACION -> false
}

enum class ScheduleError { HOURS_INVALID, SLOT_INVALID, HOURS_OVERLAP, BLOCK_INVALID, REASON_TOO_LONG, SPECIALTY_NAME_REQUIRED, SPECIALTY_NAME_TOO_LONG }

/**
 * Shared by the app's editor and the server. A range must end after it starts, in one of [branchIds], with a slot of
 * 5 to 240 minutes that fits at least once. Two ranges of one day may not overlap, even in different branches: the
 * professional can't be in two places.
 */
fun ProfessionalSchedule.validate(branchIds: Set<Long>): Set<ScheduleError> = buildSet {
    for (h in hours) {
        if (h.end <= h.start || h.branchId !in branchIds) add(ScheduleError.HOURS_INVALID)
        else if (h.slotMinutes !in SLOT_RANGE || h.end.toSecondOfDay() - h.start.toSecondOfDay() < h.slotMinutes * 60) add(ScheduleError.SLOT_INVALID)
    }
    if (hours.size > 1 && hours.groupBy { it.day }.values.any { day ->
            day.sortedBy { it.start }.zipWithNext().any { (a, b) -> b.start < a.end }
        }
    ) add(ScheduleError.HOURS_OVERLAP)
    for (b in blocks) {
        if (b.to <= b.from) add(ScheduleError.BLOCK_INVALID)
        if ((b.reason?.trim()?.length ?: 0) > MAX_BLOCK_REASON) add(ScheduleError.REASON_TOO_LONG)
    }
}

fun Specialty.validate(): Set<ScheduleError> = buildSet {
    val cleaned = cleanName(name)
    if (cleaned.isEmpty()) add(ScheduleError.SPECIALTY_NAME_REQUIRED)
    if (cleaned.length > MAX_CLINIC_NAME) add(ScheduleError.SPECIALTY_NAME_TOO_LONG)
}
