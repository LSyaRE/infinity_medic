package com.luminesway.infinityclinic.agenda

import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppointmentTest {
    private val at10 = Appointment(1, "1700000001", "doc@c.com", LocalDateTime(2027, 1, 4, 10, 0), LocalDateTime(2027, 1, 4, 10, 20))

    @Test fun transitionsFollowTheTable() {
        assertTrue(AppointmentStatus.SCHEDULED.canBecome(AppointmentStatus.CONFIRMED))
        assertTrue(AppointmentStatus.CONFIRMED.canBecome(AppointmentStatus.IN_PROGRESS))
        assertTrue(AppointmentStatus.IN_PROGRESS.canBecome(AppointmentStatus.COMPLETED))
        assertFalse(AppointmentStatus.COMPLETED.canBecome(AppointmentStatus.CANCELLED))
        assertFalse(AppointmentStatus.IN_PROGRESS.canBecome(AppointmentStatus.CANCELLED))
        assertFalse(AppointmentStatus.CANCELLED.canBecome(AppointmentStatus.SCHEDULED))
        assertFalse(AppointmentStatus.SCHEDULED.canBecome(AppointmentStatus.SCHEDULED))
    }

    @Test fun cancelNeedsAReason() =
        assertEquals(setOf(AppointmentError.REASON_REQUIRED), at10.checkChange(StatusChange(AppointmentStatus.CANCELLED, " "), at10.start))

    @Test fun noShowOnlyAfterTheStart() {
        assertEquals(setOf(AppointmentError.NOT_YET_STARTED), at10.checkChange(StatusChange(AppointmentStatus.NO_SHOW), LocalDateTime(2027, 1, 4, 9, 59)))
        assertEquals(emptySet(), at10.checkChange(StatusChange(AppointmentStatus.NO_SHOW), at10.start))
    }

    @Test fun touchingAppointmentsDoNotOverlapAndCancelledOnesNever() {
        val at1020 = at10.copy(start = at10.end, end = LocalDateTime(2027, 1, 4, 10, 40))
        assertFalse(at10.overlaps(at1020))
        assertTrue(at10.overlaps(at10.copy(start = LocalDateTime(2027, 1, 4, 10, 10), end = LocalDateTime(2027, 1, 4, 10, 30))))
        assertFalse(at10.overlaps(at10.copy(status = AppointmentStatus.CANCELLED)))
    }

    @Test fun shapeChecks() {
        assertEquals(setOf(AppointmentError.TIMES_INVALID), at10.copy(end = at10.start).validate())
        assertEquals(setOf(AppointmentError.TIMES_INVALID), at10.copy(end = LocalDateTime(2027, 1, 5, 10, 0)).validate())
        assertEquals(setOf(AppointmentError.NOTE_TOO_LONG), at10.copy(note = "x".repeat(121)).validate())
    }
}
