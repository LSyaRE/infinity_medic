package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.clinics.Province
import kotlinx.datetime.FixedOffsetTimeZone
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.serialization.Serializable

/** A bookable stretch of a professional's day, local time; [specialtyId] from its [WorkingHours]. */
@Serializable
data class Slot(val start: LocalDateTime, val end: LocalDateTime, val specialtyId: Long? = null)

/**
 * The free slots of [schedule] on [date] in [branchId], in order: each matching [WorkingHours] range cut into its
 * slots, without those that overlap a block or a non-cancelled appointment of [booked], or start before [now] (the
 * branch's local time). Pure: the caller passes the clock.
 */
fun freeSlots(date: LocalDate, branchId: Long, schedule: ProfessionalSchedule, booked: List<Appointment>, now: LocalDateTime): List<Slot> =
    schedule.hours.filter { it.branchId == branchId && it.day == date.dayOfWeek }.sortedBy { it.start }.flatMap { h ->
        val step = h.slotMinutes * 60
        (h.start.toSecondOfDay()..(h.end.toSecondOfDay() - step) step step).map { s ->
            Slot(LocalDateTime(date, LocalTime.fromSecondOfDay(s)), LocalDateTime(date, LocalTime.fromSecondOfDay(s + step)), h.specialtyId)
        }
    }.filter { slot ->
        slot.start >= now &&
            schedule.blocks.none { slot.start < it.to && it.from < slot.end } &&
            booked.none { it.status != AppointmentStatus.CANCELLED && slot.start < it.end && it.start < slot.end }
    }

/** The server's check before booking: [slot] must be exactly one of [freeSlots] that day, so no odd lengths slip in. */
fun isBookable(slot: Slot, branchId: Long, schedule: ProfessionalSchedule, booked: List<Appointment>, now: LocalDateTime): Boolean =
    freeSlots(slot.start.date, branchId, schedule, booked, now).any { it.start == slot.start && it.end == slot.end }

/**
 * R-44: the time zone of a branch in [province], for the app's "today" and "already started": Galápagos is UTC-6,
 * the rest of Ecuador UTC-5. Ecuador has no daylight saving, and a fixed offset works on JS/Wasm without a zone
 * database. The server keeps its `branchZone(row)` as the source of truth, as it also guesses the zone of branches
 * without a province from their address; this helper is only for the app.
 */
fun branchTimeZone(province: Province?): TimeZone =
    FixedOffsetTimeZone(UtcOffset(hours = if (province == Province.GALAPAGOS) -6 else -5))
