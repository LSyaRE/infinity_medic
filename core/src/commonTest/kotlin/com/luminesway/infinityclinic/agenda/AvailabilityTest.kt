package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.clinics.Province
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class AvailabilityTest {
    private val monday = LocalDate(2027, 1, 4)
    private val schedule = ProfessionalSchedule("doc@c.com", listOf(WorkingHours(1, DayOfWeek.MONDAY, LocalTime(8, 0), LocalTime(9, 0))))
    private val early = LocalDateTime(2027, 1, 1, 0, 0)

    @Test fun anHourOf20MinuteSlotsGivesThree() =
        assertEquals(listOf(LocalTime(8, 0), LocalTime(8, 20), LocalTime(8, 40)), freeSlots(monday, 1, schedule, emptyList(), early).map { it.start.time })

    @Test fun blockedAndOutOfHoursSlotsAreNotFree() {
        val blocked = schedule.copy(blocks = listOf(ScheduleBlock(from = LocalDateTime(2027, 1, 4, 8, 15), to = LocalDateTime(2027, 1, 4, 8, 25))))
        assertEquals(listOf(LocalTime(8, 40)), freeSlots(monday, 1, blocked, emptyList(), early).map { it.start.time })
        assertEquals(emptyList(), freeSlots(monday.plus(1, DateTimeUnit.DAY), 1, schedule, emptyList(), early))
        assertEquals(emptyList(), freeSlots(monday, 2, schedule, emptyList(), early)) // other branch
        assertFalse(isBookable(Slot(LocalDateTime(2027, 1, 4, 8, 10), LocalDateTime(2027, 1, 4, 8, 30)), 1, schedule, emptyList(), early))
        assertTrue(isBookable(Slot(LocalDateTime(2027, 1, 4, 8, 20), LocalDateTime(2027, 1, 4, 8, 40)), 1, schedule, emptyList(), early))
    }

    @Test fun cancelledAppointmentsFreeTheirSlot() {
        val booked = Appointment(1, "1", "doc@c.com", LocalDateTime(2027, 1, 4, 8, 0), LocalDateTime(2027, 1, 4, 8, 20))
        assertEquals(2, freeSlots(monday, 1, schedule, listOf(booked), early).size)
        assertEquals(3, freeSlots(monday, 1, schedule, listOf(booked.copy(status = AppointmentStatus.CANCELLED)), early).size)
    }

    @Test fun pastSlotsAreNotOffered() =
        assertEquals(listOf(LocalTime(8, 40)), freeSlots(monday, 1, schedule, emptyList(), LocalDateTime(2027, 1, 4, 8, 21)).map { it.start.time })

    @Test fun galapagosIsAnHourBehind() {
        val instant = Instant.parse("2027-01-05T05:30:00Z")
        assertEquals(LocalDateTime(2027, 1, 4, 23, 30), instant.toLocalDateTime(branchTimeZone(Province.GALAPAGOS)))
        assertEquals(LocalDateTime(2027, 1, 5, 0, 30), instant.toLocalDateTime(branchTimeZone(Province.PICHINCHA)))
        assertEquals(LocalDateTime(2027, 1, 5, 0, 30), instant.toLocalDateTime(branchTimeZone(null)))
    }
}
