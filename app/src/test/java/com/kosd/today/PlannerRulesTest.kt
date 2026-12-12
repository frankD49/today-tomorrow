package com.kosd.today

import com.kosd.today.domain.PlannerRules
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class PlannerRulesTest {
    @Test fun calendarWeeksCoverEveryDayExactlyOnceIncludingLeapYears() {
        for (year in 2024..2028) for (month in 1..12) {
            val selected = YearMonth.of(year, month)
            val weeks = PlannerRules.weeks(selected)
            val dates = weeks.flatMap { week -> generateSequence(week.start) { it.plusDays(1) }.takeWhile { it <= week.end }.toList() }
            assertEquals(selected.lengthOfMonth(), dates.size)
            assertEquals(dates.size, dates.toSet().size)
            assertEquals(selected.atDay(1), dates.first())
            assertEquals(selected.atEndOfMonth(), dates.last())
            assertTrue(weeks.drop(1).all { it.start.dayOfWeek.value == 1 })
            assertTrue(weeks.dropLast(1).all { it.end.dayOfWeek.value == 7 })
        }
        assertEquals(6, PlannerRules.weeks(YearMonth.of(2026, 11)).size)
    }

    @Test fun completionCountsAllActivitiesAndRoundsToAWholePercent() {
        assertEquals(75, PlannerRules.completion(6, 8))
        assertEquals(67, PlannerRules.completion(2, 3))
        assertEquals(0, PlannerRules.completion(0, 4))
        assertNull(PlannerRules.completion(0, 0))
    }

    @Test fun weeklyAttainmentWeightsGoalsEquallyAndCapsOverachievement() {
        assertEquals(46, PlannerRules.attainment(listOf(2.0 to 3.0, 1.0 to 4.0)))
        assertEquals(50, PlannerRules.attainment(listOf(20.0 to 3.0, 0.0 to 4.0)))
        assertEquals(100, PlannerRules.attainment(listOf(20.0 to 3.0)))
        assertNull(PlannerRules.attainment(emptyList()))
    }
}
