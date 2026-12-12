package com.kosd.today

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.kosd.today.data.*
import java.time.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TomorrowLifecycleTest {
    private lateinit var database: TodayDatabase
    private lateinit var repo: TodayRepository
    private val clock = MutableClock()
    private val observed = mutableListOf<TodayState>()
    private val alerts = object : DayAlerts {
        override suspend fun reconcile(state: TodayState) { observed += state }
        override fun transition(token: DayToken, block: ActivityBlock) { error("Expired transition was delivered") }
    }
    @Before fun setup() {
        clock.instantValue = Instant.parse("2026-11-19T08:00:00Z")
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TodayDatabase::class.java).build()
        repo = TodayRepository(database, clock, alerts)
    }
    @After fun cleanup() { database.close() }
    private suspend fun plan(): DayToken {
        val token = repo.begin()!!
        assertNull(repo.add(token, "Today activity", 600, 30, false).first)
        assertNull(repo.activate(token))
        return token
    }
    private suspend fun planTomorrow(): DayToken {
        val token = repo.beginTomorrow()!!
        assertNull(repo.add(token, "Tomorrow activity", 540, 30, false).first)
        return token
    }
    private fun nextDay() { clock.instantValue = clock.instantValue.plus(Duration.ofDays(1)) }

    @Test fun tomorrowPlanLeavesTodayUntouchedAndPromotesAtMidnight() = runBlocking {
        val today = plan()
        val tomorrow = planTomorrow()
        assertEquals("2026-11-19", repo.state.value.plan!!.localDate)
        assertEquals("2026-11-20", repo.state.value.tomorrow!!.localDate)
        assertEquals("Today activity", repo.state.value.blocks.single().title)
        assertEquals("Tomorrow activity", repo.state.value.tomorrowBlocks.single().title)
        nextDay()
        repo.refresh()
        // The drafted plan keeps its identity and blocks when it becomes today.
        assertEquals(tomorrow.planId, repo.state.value.plan!!.id)
        assertEquals("2026-11-20", repo.state.value.plan!!.localDate)
        assertEquals("Tomorrow activity", repo.state.value.blocks.single().title)
        assertNull(repo.state.value.tomorrow)
        assertNull(repo.state.value.closure)
        assertNotNull(repo.close(today))
        assertNull(repo.activate(repo.state.value.token!!))
        assertTrue(repo.state.value.plan!!.active)
    }

    @Test fun secondBeginTomorrowReopensTheSamePlan() = runBlocking {
        val first = planTomorrow()
        val again = repo.beginTomorrow()!!
        assertEquals(first.planId, again.planId)
        assertEquals(1, repo.state.value.tomorrowBlocks.size)
    }

    @Test fun todayAndTomorrowCanCoexistAndTodayNeedNotExist() = runBlocking {
        val tomorrow = planTomorrow()
        assertNull(repo.state.value.plan)
        val today = repo.begin()!!
        assertNotEquals(today.planId, tomorrow.planId)
        assertEquals(2, database.todayDao().allPlans().size)
    }

    @Test fun tomorrowIsEditableAfterTodayCloses() = runBlocking {
        val today = plan()
        val tomorrow = planTomorrow()
        assertNull(repo.close(today))
        assertTrue(repo.state.value.closed)
        assertNull(repo.state.value.plan)
        assertNotNull(repo.state.value.tomorrow)
        assertNull(repo.add(tomorrow, "Evening idea", 660, 30, false).first)
        assertEquals(2, repo.state.value.tomorrowBlocks.size)
        nextDay()
        repo.refresh()
        assertEquals(2, repo.state.value.blocks.size)
    }

    @Test fun tomorrowAddIgnoresTodaysClockAndOccupancy() = runBlocking {
        clock.instantValue = Instant.parse("2026-11-19T20:00:00Z")
        val tomorrow = repo.beginTomorrow()!!
        // 08:00 is in the past today but perfectly valid for tomorrow.
        assertNull(repo.add(tomorrow, "Early start", 480, 30, false).first)
        assertNotNull(repo.add(tomorrow, "Overlap", 490, 30, false).first)
        // Today's blocks do not constrain tomorrow's.
        val today = repo.begin()!!
        assertNull(repo.add(today, "Same hour", 480, 30, false).first)
        assertNull(repo.add(tomorrow, "Also early", 520, 30, false).first)
    }

    @Test fun tomorrowDraftPacksFromStartOfDay() = runBlocking {
        clock.instantValue = Instant.parse("2026-11-19T20:00:00Z")
        val tomorrow = repo.beginTomorrow()!!
        assertNull(repo.draft(tomorrow, "First\nSecond"))
        assertNull(repo.addDraft(tomorrow))
        val starts = repo.state.value.tomorrowBlocks.map { it.startMinute }
        assertEquals(listOf(0, 30), starts)
    }

    @Test fun tomorrowDraftPacksFromTheConfiguredMorningStart() = runBlocking {
        clock.instantValue = Instant.parse("2026-11-19T20:00:00Z")
        val tomorrow = repo.beginTomorrow()!!
        repo.draft(tomorrow, "First\nSecond")
        assertNull(repo.addDraft(tomorrow, tomorrowStart = 480))
        assertEquals(listOf(480, 510), repo.state.value.tomorrowBlocks.map { it.startMinute })
    }

    @Test fun staleTokensCannotMutateThePromotedPlan() = runBlocking {
        val today = plan()
        val tomorrow = planTomorrow()
        nextDay()
        repo.refresh()
        assertNotNull(repo.add(today, "Ghost", 600, 30, false).first)
        assertNotNull(repo.add(DayToken(tomorrow.planId, "2026-11-19"), "Wrong date", 700, 30, false).first)
        assertNotNull(repo.add(DayToken("future", "2026-11-21"), "Too early", 700, 30, false).first)
        // The same token keeps working across the rollover.
        assertNull(repo.add(tomorrow, "Morning addition", 700, 30, false).first)
        assertEquals(2, repo.state.value.blocks.size)
    }

    @Test fun closingTodayPreservesTheDraftedTomorrow() = runBlocking {
        val today = plan()
        val tomorrow = planTomorrow()
        assertNull(repo.close(today))
        assertEquals(tomorrow.planId, repo.state.value.tomorrow!!.id)
        assertEquals("Tomorrow activity", repo.state.value.tomorrowBlocks.single().title)
        nextDay()
        repo.refresh()
        assertEquals(tomorrow.planId, repo.state.value.plan!!.id)
        assertEquals("Tomorrow activity", repo.state.value.blocks.single().title)
    }

    @Test fun carryOverCopiesUnfinishedAndUnscheduledAtChosenTimes() = runBlocking {
        val today = plan()
        repo.add(today, "Loose end", 700, 30, false)
        val unfinished = repo.state.value.blocks.first { it.title == "Today activity" }
        val loose = repo.state.value.blocks.first { it.title == "Loose end" }
        assertNull(repo.applyReplan(today, emptyList(), listOf(loose.id)))
        assertNull(repo.setState(today, unfinished.id, "UNFINISHED"))
        repo.saveChecklistItems(unfinished.id, listOf("Pack the thing" to true))

        val tomorrow = repo.beginTomorrow()!!
        assertNull(repo.carryOver(tomorrow, listOf(unfinished.id to 480, loose.id to 510)))
        val carried = repo.state.value.tomorrowBlocks
        assertEquals(listOf("Today activity", "Loose end"), carried.map { it.title })
        assertEquals(listOf(480, 510), carried.map { it.startMinute })
        assertTrue(carried.all { it.state == "PLANNED" && it.planId == tomorrow.planId && it.externalId == null })
        assertNotEquals(carried.first().id, unfinished.id)
        assertEquals(listOf("Pack the thing" to true), repo.checklistItems(carried.first().id))
        // Today keeps its blocks and their accounting.
        assertEquals(2, repo.state.value.blocks.size)
        assertEquals("UNFINISHED", repo.state.value.blocks.first { it.id == unfinished.id }.state)
        // Carrying the same source again is a no-op, not a duplicate.
        assertEquals("Those activities are already in tomorrow's plan.",
            repo.carryOver(tomorrow, listOf(unfinished.id to 700)))
        assertEquals(2, repo.state.value.tomorrowBlocks.size)
        nextDay()
        repo.refresh()
        assertEquals(2, repo.state.value.blocks.size)
    }

    @Test fun carryOverValidatesTimesAndNeverHalfWrites() = runBlocking {
        val today = plan()
        val block = repo.state.value.blocks.single()
        repo.setState(today, block.id, "UNFINISHED")
        val tomorrow = planTomorrow() // "Tomorrow activity" occupies 540–570.
        assertNotNull(repo.carryOver(tomorrow, listOf(block.id to 550)))
        assertNotNull(repo.carryOver(tomorrow, listOf(block.id to 1420))) // 30 min spills past midnight
        assertEquals("Nothing to carry over.", repo.carryOver(tomorrow, listOf("missing" to 600)))
        assertEquals(1, repo.state.value.tomorrowBlocks.size)
    }
}

