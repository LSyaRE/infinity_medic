package com.luminesway.infinityclinic

import com.luminesway.infinityclinic.agenda.DayGroup
import com.luminesway.infinityclinic.agenda.ProfessionalSchedule
import com.luminesway.infinityclinic.agenda.RangeIssue
import com.luminesway.infinityclinic.agenda.ScheduleError
import com.luminesway.infinityclinic.agenda.WorkingHours
import com.luminesway.infinityclinic.agenda.commonSlot
import com.luminesway.infinityclinic.agenda.copyDay
import com.luminesway.infinityclinic.agenda.parseTime
import com.luminesway.infinityclinic.agenda.rangeIssues
import com.luminesway.infinityclinic.agenda.timeSuggestions
import com.luminesway.infinityclinic.agenda.typicalWeek
import com.luminesway.infinityclinic.agenda.validate
import com.luminesway.infinityclinic.agenda.weekSummary
import com.luminesway.infinityclinic.agenda.withSlot
import kotlinx.datetime.DayOfWeek.*
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ScheduleWeekTest {
    private fun t(h: Int, m: Int = 0) = LocalTime(h, m)
    private fun range(day: kotlinx.datetime.DayOfWeek, from: LocalTime, to: LocalTime, slot: Int = 20, branch: Long = 1) =
        WorkingHours(branch, day, from, to, slot)

    @Test
    fun typedTimesNormalise() {
        mapOf("8" to t(8), "08" to t(8), "14" to t(14), "830" to t(8, 30), "1430" to t(14, 30), "8:30" to t(8, 30),
            "08:30" to t(8, 30), " 8.15 " to t(8, 15), "9h45" to t(9, 45), "0" to t(0), "23:59" to t(23, 59),
        ).forEach { (typed, time) -> assertEquals(time, parseTime(typed), typed) }
        listOf("", "24", "860", "12345", "8:5", "a", "8:3a", "25:00", "1:2:3").forEach { assertNull(parseTime(it), it) }
    }

    @Test
    fun suggestionsAreQuarterHoursStartingAsTyped() {
        assertEquals(listOf(t(8), t(8, 15), t(8, 30), t(8, 45)), timeSuggestions("8"))
        assertEquals(listOf(t(14, 30)), timeSuggestions("143"))
        assertEquals(listOf(t(14), t(14, 15), t(14, 30), t(14, 45)), timeSuggestions("14"))
        assertEquals(listOf(t(14, 30)), timeSuggestions("14:30"))
        assertEquals(emptyList(), timeSuggestions(""))
        assertEquals(listOf(t(1), t(1, 15), t(1, 30), t(1, 45)), timeSuggestions("1"))
        assertEquals(listOf(t(10, 30)), timeSuggestions("10:3"))
    }

    @Test
    fun slotChangeMovesOnlyTheCommonOnesOfThatBranch() {
        val hours = listOf(range(MONDAY, t(8), t(12)), range(MONDAY, t(14), t(18), slot = 30), range(TUESDAY, t(8), t(12), branch = 2))
        assertEquals(20, commonSlot(hours))
        assertEquals(listOf(40, 30, 20), hours.withSlot(1, from = 20, to = 40).map { it.slotMinutes })
        assertEquals(20, commonSlot(emptyList()))
    }

    @Test
    fun copyDayReplacesTargetsInTheBranchOnly() {
        val hours = listOf(range(MONDAY, t(8), t(12)), range(TUESDAY, t(9), t(10)), range(WEDNESDAY, t(9), t(10), branch = 2))
        val copied = hours.copyDay(1, MONDAY, setOf(MONDAY, TUESDAY, WEDNESDAY))
        assertEquals(listOf(t(8)), copied.filter { it.branchId == 1L && it.day == TUESDAY }.map { it.start })
        assertEquals(listOf(t(8)), copied.filter { it.branchId == 1L && it.day == WEDNESDAY }.map { it.start })
        assertEquals(listOf(t(9)), copied.filter { it.branchId == 2L }.map { it.start })
        assertEquals(1, copied.count { it.day == MONDAY })
    }

    @Test
    fun issuesPinCoreErrorsToTheirRanges() {
        val hours = listOf(
            range(MONDAY, t(8), t(12)),
            range(MONDAY, t(11), t(13), branch = 2), // crosses the first, in another branch
            range(TUESDAY, t(10), t(9)), // ends before it starts
            range(WEDNESDAY, t(8), t(8, 10), slot = 20), // the slot doesn't fit
            range(THURSDAY, t(8), t(12)),
        )
        val issues = rangeIssues(hours, setOf(1, 2))
        assertEquals(listOf(RangeIssue(ScheduleError.HOURS_OVERLAP, 1)), issues[0])
        assertEquals(listOf(RangeIssue(ScheduleError.HOURS_OVERLAP, 0)), issues[1])
        assertEquals(listOf(RangeIssue(ScheduleError.HOURS_INVALID)), issues[2])
        assertEquals(listOf(RangeIssue(ScheduleError.SLOT_INVALID)), issues[3])
        assertNull(issues[4])
        // Nothing core refuses goes unmarked, and nothing is marked that core accepts.
        assertEquals(ProfessionalSchedule("a", hours).validate(setOf(1, 2)), issues.values.flatten().map { it.error }.toSet())
        assertEquals(emptyMap(), rangeIssues(typicalWeek(1, 20), setOf(1)))
    }

    @Test
    fun summaryGroupsConsecutiveIdenticalDays() {
        val week = typicalWeek(1, 20) + range(SATURDAY, t(8), t(12), slot = 30)
        assertEquals(
            listOf(
                DayGroup(MONDAY, FRIDAY, typicalWeek(1, 20).filter { it.day == MONDAY }, 24),
                DayGroup(SATURDAY, SATURDAY, listOf(range(SATURDAY, t(8), t(12), slot = 30)), 8),
            ),
            weekSummary(week),
        )
        // Wednesday off breaks the run.
        assertEquals(listOf(MONDAY to TUESDAY, THURSDAY to FRIDAY), weekSummary(typicalWeek(1, 20).filter { it.day != WEDNESDAY }).map { it.first to it.last })
    }
}
