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
class DailyLifecycleTest {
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
        assertNull(repo.draft(token, "Private draft"))
        assertNull(repo.add(token, "Private activity", 600, 30, false).first)
        assertNull(repo.activate(token))
        return token
    }
    private fun nextDay(days: Long = 1) { clock.instantValue = clock.instantValue.plus(Duration.ofDays(days)) }

    @Test fun ratingSurvivesOnlyIntoImmediatelyFollowingDayAndDetailsAreDeleted() = runBlocking {
        val token = plan()
        repo.setState(token, repo.state.value.blocks.single().id, "COMPLETED")
        repo.close(token)
        assertTrue(repo.state.value.closed)
        assertNull(database.todayDao().plan("2026-11-19"))
        assertTrue(database.todayDao().allBlocks().isEmpty())
        assertTrue(observed.last().closed)
        repo = TodayRepository(database, clock, alerts) // Process-style repository restart.
        repo.refresh()
        assertTrue(repo.state.value.closed)
        nextDay()
        repo.refresh()
        assertEquals(100, repo.state.value.previousScore)
        assertNull(repo.state.value.plan)
        nextDay()
        repo.refresh()
        assertNull(repo.state.value.previousScore)
        assertNull(database.todayDao().closure())
    }
    @Test fun zeroIsPreservedAndEmptyPlanClosureHasNoScore() = runBlocking {
        repo.close(plan())
        nextDay(); repo.refresh()
        assertEquals(0, repo.state.value.previousScore)
        repo.close(repo.begin()!!)
        assertTrue(repo.state.value.closed)
        assertNull(database.todayDao().closure()!!.selfAssessmentPercent)
        nextDay(); repo.refresh()
        assertNull(repo.state.value.previousScore)
    }
    @Test fun midnightExpiresOpenPlanAndOldActionsCannotTouchNewPlan() = runBlocking {
        val old = plan()
        val oldBlock = repo.state.value.blocks.single().id
        nextDay()
        repo.deliverTransition(old, oldBlock, 630)
        assertNull(repo.state.value.plan)
        assertTrue(repo.state.value.blocks.isEmpty())
        assertNull(repo.state.value.previousScore)
        val fresh = plan()
        assertNotNull(repo.setState(old, oldBlock, "COMPLETED"))
        assertNotNull(repo.close(old))
        assertEquals(fresh, repo.state.value.token)
        assertEquals("PLANNED", repo.state.value.blocks.single().state)
        assertNull(repo.state.value.closure)
    }
    @Test fun noSlotCanBeLeftUnfinishedUntilClosure() = runBlocking {
        val token = repo.begin()!!
        repo.add(token, "Flexible", 480, 30, false)
        repo.add(token, "Fixed appointment", 510, 930, true)
        repo.activate(token)
        clock.instantValue = Instant.parse("2026-11-19T08:40:00Z")
        val flexible = repo.state.value.blocks.first { !it.fixed }
        assertEquals("No free slot left in the day", repo.reschedule(token, flexible.id, 60))
        repo.setState(token, flexible.id, "UNFINISHED")
        assertEquals("UNFINISHED", repo.state.value.blocks.first { !it.fixed }.state)
        repo.close(token)
        assertTrue(repo.state.value.blocks.isEmpty())
    }
    @Test fun datesFollowTheLocalTimezoneRatherThanUtc() = runBlocking {
        val zone = ZoneId.of("Africa/Lagos")
        repo = TodayRepository(database, Clock.fixed(Instant.parse("2026-11-19T23:30:00Z"), zone), alerts)
        val token = repo.begin()!!
        assertEquals("2026-11-20", token.localDate)
        repo.add(token, "Read", 600, 30, false)
        repo.setState(token, repo.state.value.blocks.single().id, "COMPLETED")
        repo.close(token)
        repo = TodayRepository(database, Clock.fixed(Instant.parse("2026-11-20T23:30:00Z"), zone), alerts)
        repo.refresh()
        assertEquals(LocalDate.of(2026, 11, 21), repo.state.value.date)
        assertEquals(100, repo.state.value.previousScore)
    }
    @Test fun failedDeletionRollsBackClosureAndKeepsThePlan() = runBlocking {
        val token = plan()
        val beforeReconciles = observed.size
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_close BEFORE DELETE ON daily_plan BEGIN SELECT RAISE(ABORT, 'test rejection'); END"
        )
        var rejected = false
        try { repo.close(token) } catch (_: android.database.sqlite.SQLiteException) { rejected = true }
        assertTrue(rejected)
        assertNull(database.todayDao().closure())
        assertEquals(token.planId, database.todayDao().plan("2026-11-19")!!.id)
        assertEquals(1, database.todayDao().allBlocks().size)
        assertEquals(beforeReconciles, observed.size)
    }
    @Test fun openDraftExpiresWithoutCreatingAnAssessment() = runBlocking {
        val token = repo.begin()!!
        repo.draft(token, "A private transcript")
        nextDay(); repo.refresh()
        assertNull(database.todayDao().plan("2026-11-19"))
        assertNull(database.todayDao().plan("2026-11-20"))
        assertNull(database.todayDao().closure())
        assertNull(repo.state.value.previousScore)
    }
}
class MutableClock : Clock() {
    var instantValue = Instant.parse("2026-11-19T08:00:00Z")
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = Clock.fixed(instantValue, zone)
    override fun instant(): Instant = instantValue
}
