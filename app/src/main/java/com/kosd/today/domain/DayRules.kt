package com.kosd.today.domain

import java.time.LocalDate

object DayRules {
    fun previousScore(closureDate: String?, score: Int?, today: LocalDate): Int? =
        score?.takeIf { closureDate == today.minusDays(1).toString() }

    fun isCurrent(planId: String?, planDate: String?, expectedId: String, expectedDate: String, target: LocalDate) =
        planId == expectedId && planDate == expectedDate && expectedDate == target.toString()

    /** A plan may only exist for today or be drafted for tomorrow. */
    fun isPlannableDate(date: LocalDate, today: LocalDate) = date == today || date == today.plusDays(1)

    /** Half-open intervals; a slot must fit entirely before the end of this local day. */
    fun firstSlot(fromMinute: Int, duration: Int, occupied: List<IntRange>): Int? {
        if (duration !in 1..1440 || fromMinute >= 1440) return null
        var candidate = fromMinute.coerceAtLeast(0)
        for (range in occupied.sortedBy { it.first }) {
            if (range.last < candidate) continue
            if (candidate + duration <= range.first) break
            candidate = maxOf(candidate, range.last + 1)
        }
        return candidate.takeIf { it + duration <= 1440 }
    }

    /** Free intervals inside [fromMinute, untilMinute) not covered by occupied ranges. */
    fun freeGaps(occupied: List<IntRange>, fromMinute: Int, untilMinute: Int = 1440): List<IntRange> {
        val gaps = mutableListOf<IntRange>()
        var cursor = fromMinute.coerceIn(0, untilMinute)
        for (range in occupied.filter { it.last >= cursor }.sortedBy { it.first }) {
            val start = maxOf(range.first, cursor)
            val end = minOf(range.last + 1, untilMinute)
            if (start > cursor) gaps += cursor until start
            cursor = maxOf(cursor, end)
            if (cursor >= untilMinute) break
        }
        if (cursor < untilMinute) gaps += cursor until untilMinute
        return gaps
    }

    /** Consecutive closed days ending today, or yesterday if today is still open. */
    fun streak(closedDays: Set<LocalDate>, today: LocalDate): Int {
        var cursor = if (today in closedDays) today else today.minusDays(1)
        var count = 0
        while (cursor in closedDays) {
            count++
            cursor = cursor.minusDays(1)
        }
        return count
    }
}
