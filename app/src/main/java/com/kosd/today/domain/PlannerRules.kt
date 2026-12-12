package com.kosd.today.domain

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

data class PlannerWeek(val start: LocalDate, val end: LocalDate)

object PlannerRules {
    /** Monday–Sunday weeks, clipped to the selected month. */
    fun weeks(month: YearMonth): List<PlannerWeek> = buildList {
        var start = month.atDay(1)
        while (YearMonth.from(start) == month) {
            val end = minOf(start.plusDays((7 - start.dayOfWeek.value).toLong()), month.atEndOfMonth())
            add(PlannerWeek(start, end))
            start = end.plusDays(1)
        }
    }

    fun completion(completed: Int, total: Int): Int? {
        require(total >= 0 && completed in 0..total)
        return if (total == 0) null else (completed.toDouble() / total * 100).roundToInt()
    }

    fun attainment(progress: List<Pair<Double, Double>>): Int? {
        require(progress.all { (actual, target) -> actual.isFinite() && actual >= 0 && target.isFinite() && target > 0 })
        return if (progress.isEmpty()) null else
            (progress.map { (actual, target) -> (actual / target).coerceAtMost(1.0) }.average() * 100).roundToInt()
    }
}
