package com.kosd.today.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class RainbowTest {

    @Test
    fun `category colors are sticky per activity type`() {
        assertEquals(Rainbow.Green, Rainbow.categoryColor("Grocery shopping"))
        assertEquals(Rainbow.Green, Rainbow.categoryColor("Market run"))
        assertEquals(Rainbow.Orange, Rainbow.categoryColor("Gym session"))
        assertEquals(Rainbow.Sky, Rainbow.categoryColor("Team meeting"))
        assertEquals(Rainbow.Purple, Rainbow.categoryColor("Flight to Lagos"))
        assertEquals(Rainbow.Teal, Rainbow.categoryColor("Study biology"))
        assertEquals(Rainbow.Pink, Rainbow.categoryColor("Clinic morning"))
    }

    @Test
    fun `unknown titles fall back to a stable hash color`() {
        val first = Rainbow.categoryColor("Water the plants")
        val second = Rainbow.categoryColor("Water the plants")
        assertEquals(first, second)
    }

    @Test
    fun `status colors follow state`() {
        assertEquals(Rainbow.Emerald, Rainbow.statusColor("Completed"))
        assertEquals(Rainbow.Amber, Rainbow.statusColor("Unfinished"))
        assertEquals(Rainbow.Coral, Rainbow.statusColor("Missed"))
        assertEquals(Rainbow.Coral, Rainbow.statusColor("Unscheduled"))
    }
}
