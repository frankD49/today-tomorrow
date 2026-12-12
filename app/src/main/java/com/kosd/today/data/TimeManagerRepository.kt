package com.kosd.today.data

import androidx.room.*
import com.kosd.today.domain.PlannerRules
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "weekly_goals")
data class WeeklyGoal(
    @PrimaryKey val id: String,
    val weekStart: String,
    val title: String,
    val target: Double,
    val unit: String,
    val actual: Double = 0.0
)

@Entity(tableName = "weekly_reviews")
data class WeeklyReview(@PrimaryKey val weekStart: String, val score: Int, val assessedAt: Long)

@Dao
interface TimeManagerDao {
    @Query("SELECT * FROM weekly_goals WHERE weekStart = :week ORDER BY rowid")
    fun observeGoals(week: String): Flow<List<WeeklyGoal>>
    @Query("SELECT * FROM weekly_goals WHERE weekStart = :week")
    suspend fun goals(week: String): List<WeeklyGoal>
    @Query("SELECT * FROM weekly_goals WHERE id = :id") suspend fun goal(id: String): WeeklyGoal?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putGoal(goal: WeeklyGoal)
    @Query("DELETE FROM weekly_goals WHERE id = :id") suspend fun deleteGoal(id: String)
    @Query("SELECT * FROM weekly_reviews WHERE weekStart = :week") fun observeReview(week: String): Flow<WeeklyReview?>
    @Query("DELETE FROM weekly_reviews WHERE weekStart = :week") suspend fun clearReview(week: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putReview(review: WeeklyReview)
    @Query("SELECT * FROM weekly_goals") suspend fun allGoals(): List<WeeklyGoal>
    @Query("SELECT * FROM weekly_reviews") suspend fun allReviews(): List<WeeklyReview>
    @Query("DELETE FROM weekly_goals") suspend fun clearGoals()
    @Query("DELETE FROM weekly_reviews") suspend fun clearReviews()
}

class TimeManagerRepository(private val database: TodayDatabase) {
    private val dao = database.timeManagerDao()
    fun goals(week: String) = dao.observeGoals(week)
    fun review(week: String) = dao.observeReview(week)

    suspend fun save(week: String, id: String?, title: String, target: Double, unit: String, actual: Double): String? {
        val date = runCatching { LocalDate.parse(week) }.getOrNull()
        if (date == null || PlannerRules.weeks(YearMonth.from(date)).none { it.start == date }) return "Choose a valid week."
        if (title.isBlank() || unit.isBlank()) return "Enter a goal and its unit."
        if (!target.isFinite() || target <= 0 || !actual.isFinite() || actual < 0) return "Use a positive target and a non-negative achievement."
        return database.withTransaction {
            if (id != null && dao.goal(id)?.weekStart != week) return@withTransaction "This goal is no longer available."
            dao.putGoal(WeeklyGoal(id ?: UUID.randomUUID().toString(), week, title.trim(), target, unit.trim(), actual))
            dao.clearReview(week)
            null
        }
    }

    suspend fun delete(id: String) = database.withTransaction {
        dao.goal(id)?.let { dao.deleteGoal(id); dao.clearReview(it.weekStart) }
    }

    suspend fun assess(week: String): String? = database.withTransaction {
        val score = PlannerRules.attainment(dao.goals(week).map { it.actual to it.target })
            ?: return@withTransaction "Add a goal before assessing this week."
        dao.putReview(WeeklyReview(week, score, System.currentTimeMillis()))
        null
    }
}
