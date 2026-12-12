package com.kosd.today.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "daily_plan", indices = [Index(value = ["localDate"], unique = true)])
data class DailyPlan(
    @PrimaryKey val id: String,
    val localDate: String,
    val active: Boolean = false,
    val draft: String = ""
)

@Entity(tableName = "blocks", foreignKeys = [ForeignKey(
    entity = DailyPlan::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = ForeignKey.CASCADE
)], indices = [Index("planId")])
data class ActivityBlock(
    @PrimaryKey val id: String,
    val planId: String,
    val title: String,
    val startMinute: Int,
    val durationMinutes: Int,
    val fixed: Boolean,
    val state: String = "PLANNED",
    val externalId: String? = null
) {
    val endMinute: Int get() = startMinute + durationMinutes
}

@Entity(tableName = "checklist_items", foreignKeys = [ForeignKey(
    entity = ActivityBlock::class, parentColumns = ["id"], childColumns = ["blockId"], onDelete = ForeignKey.CASCADE
)], indices = [Index("blockId")])
data class ChecklistItem(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val blockId: String,
    val name: String,
    val checked: Boolean,
    val position: Int
)

@Entity(tableName = "daily_closure")
data class DailyClosure(
    @PrimaryKey val singleton: Int = 1,
    val localDate: String,
    val selfAssessmentPercent: Int?,
    val mood: Int? = null
)

@Entity(tableName = "closure_history")
data class ClosureRecord(
    @PrimaryKey val localDate: String,
    val percent: Int?,
    val mood: Int? = null
)

@Dao
interface TodayDao {
    @Query("SELECT * FROM daily_plan WHERE localDate = :date") suspend fun plan(date: String): DailyPlan?
    @Query("SELECT * FROM daily_plan") suspend fun allPlans(): List<DailyPlan>
    @Query("SELECT * FROM blocks WHERE planId = :planId ORDER BY startMinute, id") suspend fun blocks(planId: String): List<ActivityBlock>
    @Query("SELECT * FROM blocks ORDER BY startMinute, id") suspend fun allBlocks(): List<ActivityBlock>
    @Query("SELECT * FROM daily_closure WHERE singleton = 1") suspend fun closure(): DailyClosure?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPlan(plan: DailyPlan)
    @Update suspend fun updatePlan(plan: DailyPlan)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putBlock(block: ActivityBlock)
    @Query("DELETE FROM blocks WHERE id = :id") suspend fun deleteBlock(id: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putClosure(closure: DailyClosure)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRecord(record: ClosureRecord)
    @Query("SELECT * FROM closure_history ORDER BY localDate") suspend fun history(): List<ClosureRecord>
    @Query("DELETE FROM closure_history WHERE localDate = :date") suspend fun deleteRecord(date: String)
    @Query("DELETE FROM daily_plan WHERE localDate = :date") suspend fun clearPlan(date: String)
    @Query("DELETE FROM daily_plan WHERE localDate < :date") suspend fun clearPlansBefore(date: String)
    @Query("DELETE FROM daily_plan WHERE localDate > :date") suspend fun clearPlansAfter(date: String)
    @Query("DELETE FROM daily_plan") suspend fun clearAllPlans()
    @Query("DELETE FROM daily_closure") suspend fun clearClosure()
    @Query("SELECT * FROM checklist_items WHERE blockId = :blockId ORDER BY position, id") suspend fun checklistItems(blockId: String): List<ChecklistItem>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putChecklistItem(item: ChecklistItem)
    @Query("DELETE FROM checklist_items WHERE blockId = :blockId") suspend fun clearChecklist(blockId: String)
    @Query("SELECT * FROM checklist_items") suspend fun allChecklistItems(): List<ChecklistItem>
    @Query("DELETE FROM closure_history") suspend fun clearHistory()
}

@Database(entities = [DailyPlan::class, ActivityBlock::class, ChecklistItem::class, DailyClosure::class, ClosureRecord::class, WeeklyGoal::class, WeeklyReview::class], version = 6, exportSchema = true)
abstract class TodayDatabase : RoomDatabase() {
    abstract fun todayDao(): TodayDao
    abstract fun timeManagerDao(): TimeManagerDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS weekly_goals (id TEXT NOT NULL PRIMARY KEY, weekStart TEXT NOT NULL, title TEXT NOT NULL, target REAL NOT NULL, unit TEXT NOT NULL, actual REAL NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS weekly_reviews (weekStart TEXT NOT NULL PRIMARY KEY, score INTEGER NOT NULL, assessedAt INTEGER NOT NULL)")
                // Retain closed-day status, but do not relabel an old subjective rating as completion.
                db.execSQL("UPDATE daily_closure SET selfAssessmentPercent = NULL")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE daily_closure ADD COLUMN mood INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS closure_history (localDate TEXT NOT NULL PRIMARY KEY, percent INTEGER, mood INTEGER)")
                db.execSQL("INSERT OR IGNORE INTO closure_history (localDate, percent, mood) SELECT localDate, selfAssessmentPercent, NULL FROM daily_closure")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE blocks ADD COLUMN externalId TEXT")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS checklist_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, blockId TEXT NOT NULL, name TEXT NOT NULL, checked INTEGER NOT NULL, position INTEGER NOT NULL, FOREIGN KEY(blockId) REFERENCES blocks(id) ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_checklist_items_blockId ON checklist_items(blockId)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // One plan per local day; at most today plus a drafted tomorrow may coexist.
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_daily_plan_localDate ON daily_plan(localDate)")
            }
        }
    }
}
