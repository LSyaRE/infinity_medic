package com.luminesway.infinityclinic.agenda

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime

/** The slot lengths offered (D6); [DEFAULT_SLOT_MINUTES] among them. */
internal val SLOT_LENGTHS = listOf(10, 15, 20, 30, 40, 45, 60)

/** Monday to Friday: «Días laborables» of «Copiar a…» and the typical week. */
internal val WORKDAYS = DayOfWeek.entries.take(5).toSet()

private val QUARTERS = (0 until 24 * 4).map { LocalTime(it / 4, it % 4 * 15) }

/**
 * A typed time, 24 h: «8», «14» (whole hours), «830», «1430» (no separator), «8:30», «08:30», «8.30» or «8h30». Null
 * when it isn't a time of the day.
 */
fun parseTime(text: String): LocalTime? {
    val t = text.trim().replace('.', ':').replace('h', ':').replace('H', ':')
    val (h, m) = if (':' in t) {
        val parts = t.split(':')
        if (parts.size != 2 || parts[0].length !in 1..2 || parts[1].length != 2) return null
        parts[0] to parts[1]
    } else when (t.length) {
        1, 2 -> t to "00"
        3 -> t.take(1) to t.drop(1)
        4 -> t.take(2) to t.drop(2)
        else -> return null
    }
    if (!(h + m).all { it.isDigit() }) return null
    val hour = h.toInt()
    val minute = m.toInt()
    return if (hour in 0..23 && minute in 0..59) LocalTime(hour, minute) else null
}

/** Quarter hours that start the way [text] does («8» → 08:00, 08:15…; «143» → 14:30), at most [limit]. */
fun timeSuggestions(text: String, limit: Int = 8): List<LocalTime> {
    val t = text.trim()
    if (t.isEmpty()) return emptyList()
    // One or two digits are an hour («14» is 14:xx, not 1:45).
    if (t.length <= 2 && t.all { it.isDigit() }) return QUARTERS.filter { it.hour == t.toInt() }
    return QUARTERS.filter { q ->
        val hh = q.hour.toString().padStart(2, '0')
        val mm = q.minute.toString().padStart(2, '0')
        listOf("${q.hour}:$mm", "$hh:$mm", "${q.hour}$mm", "$hh$mm").any { it.startsWith(t) }
    }.take(limit)
}

/** The slot length most of [hours] use, the one new ranges get; [DEFAULT_SLOT_MINUTES] without any. */
fun commonSlot(hours: List<WorkingHours>): Int =
    hours.groupingBy { it.slotMinutes }.eachCount().maxByOrNull { it.value }?.key ?: DEFAULT_SLOT_MINUTES

/** «Citas de [n min]» changed: the ranges of [branchId] that used [from] now use [to]; overrides stay. */
fun List<WorkingHours>.withSlot(branchId: Long, from: Int, to: Int): List<WorkingHours> =
    map { if (it.branchId == branchId && it.slotMinutes == from) it.copy(slotMinutes = to) else it }

/** «Copiar a…»: each day of [to] in [branchId] gets [from]'s ranges instead of its own. Other branches stay. */
fun List<WorkingHours>.copyDay(branchId: Long, from: DayOfWeek, to: Set<DayOfWeek>): List<WorkingHours> {
    val source = filter { it.branchId == branchId && it.day == from }
    val targets = to - from
    return filterNot { it.branchId == branchId && it.day in targets } + targets.sorted().flatMap { d -> source.map { it.copy(day = d) } }
}

/** «Usar horario típico»: Monday to Friday, 08:00–12:00 and 14:00–18:00, in [branchId], slots of [slot]. */
fun typicalWeek(branchId: Long, slot: Int): List<WorkingHours> = WORKDAYS.sorted().flatMap { d ->
    listOf(WorkingHours(branchId, d, LocalTime(8, 0), LocalTime(12, 0), slot), WorkingHours(branchId, d, LocalTime(14, 0), LocalTime(18, 0), slot))
}

/** One of core's errors pinned to a range; for an overlap, [other] is the index of the range it crosses. */
data class RangeIssue(val error: ScheduleError, val other: Int? = null)

/**
 * Core's hour errors ([validate]) pinned to the ranges that cause them, by index in [hours]: an invalid range or slot
 * on that range, an overlap on both ranges. Checked with core's own rule on each range and each pair, so a range is
 * marked exactly when core would refuse it.
 */
fun rangeIssues(hours: List<WorkingHours>, branchIds: Set<Long>): Map<Int, List<RangeIssue>> {
    val out = mutableMapOf<Int, MutableList<RangeIssue>>()
    hours.forEachIndexed { i, h ->
        ProfessionalSchedule("", listOf(h)).validate(branchIds).forEach { out.getOrPut(i) { mutableListOf() } += RangeIssue(it) }
    }
    for (i in hours.indices) for (j in i + 1 until hours.size) {
        if (hours[i].day != hours[j].day) continue
        if (ScheduleError.HOURS_OVERLAP in ProfessionalSchedule("", listOf(hours[i], hours[j])).validate(branchIds)) {
            out.getOrPut(i) { mutableListOf() } += RangeIssue(ScheduleError.HOURS_OVERLAP, j)
            out.getOrPut(j) { mutableListOf() } += RangeIssue(ScheduleError.HOURS_OVERLAP, i)
        }
    }
    return out
}

/** Consecutive days [first]..[last] with the same [ranges]; [slotsPerDay] appointments fit in each of them. */
data class DayGroup(val first: DayOfWeek, val last: DayOfWeek, val ranges: List<WorkingHours>, val slotsPerDay: Int)

/**
 * The week under the editor, «Lun–Vie 08:00–12:00 · 14:00–18:00 · 24 citas por día»: consecutive days (Monday first)
 * with identical ranges grouped, days off left out. [hours] are one branch's.
 */
fun weekSummary(hours: List<WorkingHours>): List<DayGroup> {
    fun rangesOf(d: DayOfWeek) = hours.filter { it.day == d }.sortedBy { it.start }
    fun key(d: DayOfWeek) = rangesOf(d).map { Triple(it.start, it.end, it.slotMinutes) }
    val groups = mutableListOf<DayGroup>()
    for (d in DayOfWeek.entries) {
        val ranges = rangesOf(d)
        if (ranges.isEmpty()) continue
        val last = groups.lastOrNull()
        if (last != null && last.last.ordinal == d.ordinal - 1 && key(last.first) == key(d)) {
            groups[groups.lastIndex] = last.copy(last = d)
        } else {
            val slots = ranges.sumOf { r ->
                val minutes = (r.end.toSecondOfDay() - r.start.toSecondOfDay()) / 60
                if (minutes > 0 && r.slotMinutes > 0) minutes / r.slotMinutes else 0
            }
            groups += DayGroup(d, d, ranges, slots)
        }
    }
    return groups
}
