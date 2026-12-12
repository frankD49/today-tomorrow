package com.kosd.today

import com.kosd.today.domain.DayRules
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DayRulesTest {
    private val today = LocalDate.of(2026, 11, 19)
    @Test fun onlyYesterdayCanSupplyAScoreIncludingZero() {
        assertEquals(70, DayRules.previousScore("2026-11-18", 70, today))
        assertEquals(0, DayRules.previousScore("2026-11-18", 0, today))
        assertNull(DayRules.previousScore("2026-11-18", null, today))
        assertNull(DayRules.previousScore("2026-11-17", 70, today))
        assertNull(DayRules.previousScore("2026-11-19", 70, today))
    }
    @Test fun firstSlotPreservesAppointmentsAndNeverSpillsPastMidnight() {
        assertEquals(660, DayRules.firstSlot(600, 60, listOf(600 until 660, 750 until 800)))
        assertEquals(660, DayRules.firstSlot(630, 90, listOf(600 until 660, 750 until 800)))
        assertNull(DayRules.firstSlot(1380, Int.MAX_VALUE, emptyList()))
        assertNull(DayRules.firstSlot(1380, 61, emptyList()))
        assertNull(DayRules.firstSlot(1380, 30, listOf(1380 until 1440)))
        assertEquals(1380, DayRules.firstSlot(1380, 60, emptyList()))
    }
    @Test fun freeGapsFindsUncoveredIntervalsAfterNow() {
        val occupied = listOf(540 until 600, 720 until 780)
        val gaps = DayRules.freeGaps(occupied, 600)
        assertEquals(listOf(600 until 720, 780 until 1440), gaps)
        // A block spanning `fromMinute` is treated as occupied until it ends.
        assertEquals(listOf(610 until 720, 780 until 1440),
            DayRules.freeGaps(listOf(590 until 610, 720 until 780), 600))
        assertTrue(DayRules.freeGaps(listOf(0 until 1440), 0).isEmpty())
        assertEquals(listOf(0 until 1440), DayRules.freeGaps(emptyList(), 0))
    }
    @Test fun notificationMustMatchBothPlanAndLocalDate() {
        assertTrue(DayRules.isCurrent("new", today.toString(), "new", today.toString(), today))
        assertFalse(DayRules.isCurrent("new", today.toString(), "old", "2026-11-18", today))
        assertFalse(DayRules.isCurrent("old", "2026-11-18", "old", "2026-11-18", today))
        assertFalse(DayRules.isCurrent(null, null, "old", today.toString(), today))
    }
}
