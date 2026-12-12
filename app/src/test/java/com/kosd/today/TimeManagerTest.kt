package com.kosd.today

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kosd.today.data.*
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TimeManagerTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Test fun goalsAndAssessmentSurviveRestartDailyClosureAndRollover() = runBlocking {
        val name = "weekly-persistence.db"
        context.deleteDatabase(name)
        var db = Room.databaseBuilder(context, TodayDatabase::class.java, name).build()
        try {
            var manager = TimeManagerRepository(db)
            val week = "2026-11-16"
            assertNull(manager.save(week, null, "Read", 3.0, "chapters", 2.0))
            assertNull(manager.save(week, null, "Exercise", 4.0, "sessions", 1.0))
            assertNull(manager.assess(week))
            assertEquals(46, manager.review(week).first()!!.score)
            val daily = TodayRepository(db, Clock.fixed(Instant.parse("2026-11-20T08:00:00Z"), ZoneOffset.UTC))
            val token = daily.begin()!!
            daily.add(token, "Task", 600, 30, false)
            daily.close(token)
            val tomorrow = TodayRepository(db, Clock.fixed(Instant.parse("2026-11-21T08:00:00Z"), ZoneOffset.UTC))
            tomorrow.refresh()
            assertEquals(2, manager.goals(week).first().size)
            db.close()
            db = Room.databaseBuilder(context, TodayDatabase::class.java, name).build()
            manager = TimeManagerRepository(db)
            assertEquals(46, manager.review(week).first()!!.score)
            val goal = manager.goals(week).first().first()
            assertNull(manager.save(week, goal.id, goal.title, goal.target, goal.unit, 3.0))
            assertNull(manager.review(week).first())
            assertTrue(manager.goals("2026-11-23").first().isEmpty())
            manager.assess(week)
            manager.delete(goal.id)
            assertNull(manager.review(week).first())
            assertEquals(1, manager.goals(week).first().size)
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun invalidInputAndWrongWeekEditsCannotChangeGoals() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, TodayDatabase::class.java).build()
        try {
            val manager = TimeManagerRepository(db)
            assertNotNull(manager.save("2026-11-17", null, "Read", 3.0, "chapters", 0.0))
            assertNotNull(manager.save("2026-11-16", null, "Read", Double.NaN, "chapters", 0.0))
            assertNotNull(manager.save("2026-11-16", null, "Read", 0.0, "chapters", 0.0))
            assertNotNull(manager.save("2026-11-16", null, "Read", 3.0, "chapters", -1.0))
            assertNotNull(manager.assess("2026-11-16"))
            manager.save("2026-11-16", null, "Read", 3.0, "chapters", 0.0)
            val goal = manager.goals("2026-11-16").first().single()
            assertNotNull(manager.save("2026-11-23", goal.id, "Moved", 3.0, "chapters", 3.0))
            assertEquals(0.0, manager.goals("2026-11-16").first().single().actual, 0.0)
        } finally { db.close() }
    }

    @Test fun versionOneMigrationPreservesPlansAndClosureWithoutMislabelingOldRatings() = runBlocking {
        val name = "migration-v1.db"
        context.deleteDatabase(name)
        val path = context.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            old.execSQL("CREATE TABLE daily_plan (id TEXT NOT NULL PRIMARY KEY, localDate TEXT NOT NULL, active INTEGER NOT NULL, draft TEXT NOT NULL)")
            old.execSQL("CREATE TABLE blocks (id TEXT NOT NULL PRIMARY KEY, planId TEXT NOT NULL, title TEXT NOT NULL, startMinute INTEGER NOT NULL, durationMinutes INTEGER NOT NULL, fixed INTEGER NOT NULL, state TEXT NOT NULL, FOREIGN KEY(planId) REFERENCES daily_plan(id) ON DELETE CASCADE)")
            old.execSQL("CREATE INDEX index_blocks_planId ON blocks(planId)")
            old.execSQL("CREATE TABLE daily_closure (singleton INTEGER NOT NULL PRIMARY KEY, localDate TEXT NOT NULL, selfAssessmentPercent INTEGER)")
            old.execSQL("INSERT INTO daily_plan VALUES ('plan', '2026-11-20', 1, 'Keep draft')")
            old.execSQL("INSERT INTO blocks VALUES ('block', 'plan', 'Keep activity', 600, 30, 0, 'PLANNED')")
            old.execSQL("INSERT INTO daily_closure VALUES (1, '2026-11-19', 70)")
            old.version = 1
        }
        val db = Room.databaseBuilder(context, TodayDatabase::class.java, name)
            .addMigrations(TodayDatabase.MIGRATION_1_2, TodayDatabase.MIGRATION_2_3, TodayDatabase.MIGRATION_3_4, TodayDatabase.MIGRATION_4_5, TodayDatabase.MIGRATION_5_6).build()
        try {
            assertEquals("Keep draft", db.todayDao().plan("2026-11-20")!!.draft)
            assertEquals("Keep activity", db.todayDao().allBlocks().single().title)
            assertEquals("2026-11-19", db.todayDao().closure()!!.localDate)
            assertNull(db.todayDao().closure()!!.selfAssessmentPercent)
            assertEquals("2026-11-19", db.todayDao().history().single().localDate)
            val manager = TimeManagerRepository(db)
            assertNull(manager.save("2026-11-16", null, "Read", 1.0, "chapter", 1.0))
            assertNull(manager.assess("2026-11-16"))
            assertEquals(100, manager.review("2026-11-16").first()!!.score)
        } finally { db.close(); context.deleteDatabase(name) }
    }
}
