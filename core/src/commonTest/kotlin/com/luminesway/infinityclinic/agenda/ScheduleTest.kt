package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.clinics.StaffType
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScheduleTest {
    private val mon = WorkingHours(1, DayOfWeek.MONDAY, LocalTime(8, 0), LocalTime(12, 0))

    @Test fun validScheduleHasNoErrors() =
        assertEquals(emptySet(), ProfessionalSchedule("a@b.c", listOf(mon)).validate(setOf(1)))

    @Test fun endMustBeAfterStartAndBranchMustExist() {
        assertEquals(setOf(ScheduleError.HOURS_INVALID), ProfessionalSchedule("a@b.c", listOf(mon.copy(end = LocalTime(8, 0)))).validate(setOf(1)))
        assertEquals(setOf(ScheduleError.HOURS_INVALID), ProfessionalSchedule("a@b.c", listOf(mon)).validate(setOf(2)))
    }

    @Test fun slotMustFitBetween5And240Minutes() {
        assertEquals(setOf(ScheduleError.SLOT_INVALID), ProfessionalSchedule("a@b.c", listOf(mon.copy(slotMinutes = 4))).validate(setOf(1)))
        assertEquals(setOf(ScheduleError.SLOT_INVALID), ProfessionalSchedule("a@b.c", listOf(mon.copy(slotMinutes = 241))).validate(setOf(1)))
        assertEquals(setOf(ScheduleError.SLOT_INVALID), ProfessionalSchedule("a@b.c", listOf(mon.copy(end = LocalTime(8, 10)))).validate(setOf(1)))
    }

    @Test fun sameDayRangesMayNotOverlapEvenAcrossBranches() {
        val other = WorkingHours(2, DayOfWeek.MONDAY, LocalTime(11, 0), LocalTime(14, 0))
        assertEquals(setOf(ScheduleError.HOURS_OVERLAP), ProfessionalSchedule("a@b.c", listOf(mon, other)).validate(setOf(1, 2)))
        assertEquals(emptySet(), ProfessionalSchedule("a@b.c", listOf(mon, other.copy(start = LocalTime(12, 0)))).validate(setOf(1, 2)))
    }

    @Test fun blockNeedsFromBeforeTo() {
        val block = ScheduleBlock(from = LocalDateTime(2027, 1, 5, 10, 0), to = LocalDateTime(2027, 1, 5, 9, 0))
        assertEquals(setOf(ScheduleError.BLOCK_INVALID), ProfessionalSchedule("a@b.c", blocks = listOf(block)).validate(setOf(1)))
        val longReason = block.copy(to = LocalDateTime(2027, 1, 5, 11, 0), reason = "x".repeat(81))
        assertEquals(setOf(ScheduleError.REASON_TOO_LONG), ProfessionalSchedule("a@b.c", blocks = listOf(longReason)).validate(setOf(1)))
    }

    @Test fun specialtyNeedsAName() {
        assertEquals(setOf(ScheduleError.SPECIALTY_NAME_REQUIRED), Specialty(name = "  ").validate())
        assertEquals(emptySet(), Specialty(name = "Pediatría").validate())
    }

    @Test fun onlyTheHealthChainAttendsPatients() {
        assertTrue(StaffType.MEDICINA.attendsPatients)
        assertFalse(StaffType.RECEPCION.attendsPatients)
        assertFalse(StaffType.ESTADISTICA.attendsPatients)
    }
}
