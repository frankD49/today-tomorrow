package com.kosd.today.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.kosd.today.TodayApplication
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** JSON export/import of the full local dataset (plan, blocks, checklists, history, goals, prefs). */
object Backup {
    private const val VERSION = 1

    suspend fun export(context: Context, uri: Uri): String? {
        val app = context.applicationContext as TodayApplication
        val dao = app.database.todayDao()
        val managerDao = app.database.timeManagerDao()
        val prefs = app.preferences.flow.first()

        val checklists = JSONObject()
        dao.allChecklistItems().groupBy { it.blockId }.forEach { (blockId, items) ->
            checklists.put(blockId, JSONArray(items.sortedBy { it.position }.map {
                JSONArray().put(it.name).put(it.checked)
            }))
        }

        val today = LocalDate.now()
        val todayPlan = dao.plan(today.toString())
        val tomorrowPlan = dao.plan(today.plusDays(1).toString())
        val root = JSONObject()
            .put("version", VERSION)
            .put("exportedAt", Instant.now().toString())
            .put("plan", todayPlan?.let { planJson(it) } ?: JSONObject.NULL)
            .put("blocks", JSONArray((todayPlan?.let { dao.blocks(it.id) } ?: emptyList()).map(::blockJson)))
            .put("tomorrowPlan", tomorrowPlan?.let { planJson(it) } ?: JSONObject.NULL)
            .put("tomorrowBlocks", JSONArray((tomorrowPlan?.let { dao.blocks(it.id) } ?: emptyList()).map(::blockJson)))
            .put("checklists", checklists)
            .put("closure", dao.closure()?.let { closureJson(it) } ?: JSONObject.NULL)
            .put("history", JSONArray(dao.history().map(::recordJson)))
            .put("goals", JSONArray(managerDao.allGoals().map(::goalJson)))
            .put("reviews", JSONArray(managerDao.allReviews().map(::reviewJson)))
            .put("prefs", JSONObject()
                .put("morningMinute", prefs.morningMinute)
                .put("notifications", prefs.notifications)
                .put("showSeconds", prefs.showSeconds)
                .put("timeManager", prefs.timeManager)
                .put("leadMinutes", prefs.leadMinutes)
                .put("summaryMinute", prefs.summaryMinute)
                .put("templates", JSONArray(app.preferences.templates()))
                .put("routines", JSONArray(app.preferences.routines().map { r ->
                    JSONObject().put("n", r.name).put("items", JSONArray(r.items))
                })))

        return runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(root.toString(2).toByteArray()) }
                ?: return "Could not open the backup file."
            null
        }.getOrElse { "Export failed: ${it.message}" }
    }

    /** Replaces all local data with the backup contents. Returns an error message or null. */
    suspend fun import(context: Context, uri: Uri): String? {
        val app = context.applicationContext as TodayApplication
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
        }.getOrNull() ?: return "Could not read the backup file."
        val root = runCatching { JSONObject(text) }.getOrElse { return "Not a valid backup file." }
        if (root.optInt("version") != VERSION) return "Unsupported backup version."

        return runCatching {
            app.database.withTransaction {
                val dao = app.database.todayDao()
                val managerDao = app.database.timeManagerDao()
                dao.clearAllPlans()   // cascades blocks + checklist items
                dao.clearClosure()
                dao.clearHistory()
                managerDao.clearGoals()
                managerDao.clearReviews()

                root.optJSONObject("plan")?.let { dao.putPlan(planFromJson(it)) }
                root.optJSONArray("blocks")?.let { array ->
                    (0 until array.length()).forEach { dao.putBlock(blockFromJson(array.getJSONObject(it))) }
                }
                root.optJSONObject("tomorrowPlan")?.let { dao.putPlan(planFromJson(it)) }
                root.optJSONArray("tomorrowBlocks")?.let { array ->
                    (0 until array.length()).forEach { dao.putBlock(blockFromJson(array.getJSONObject(it))) }
                }
                root.optJSONObject("checklists")?.let { checklists ->
                    checklists.keys().forEach { blockId ->
                        val items = checklists.getJSONArray(blockId)
                        (0 until items.length()).forEach { i ->
                            val pair = items.getJSONArray(i)
                            dao.putChecklistItem(ChecklistItem(
                                blockId = blockId, name = pair.getString(0),
                                checked = pair.getBoolean(1), position = i))
                        }
                    }
                }
                root.optJSONObject("closure")?.let { dao.putClosure(closureFromJson(it)) }
                root.optJSONArray("history")?.let { array ->
                    (0 until array.length()).forEach { dao.putRecord(recordFromJson(array.getJSONObject(it))) }
                }
                root.optJSONArray("goals")?.let { array ->
                    (0 until array.length()).forEach { managerDao.putGoal(goalFromJson(array.getJSONObject(it))) }
                }
                root.optJSONArray("reviews")?.let { array ->
                    (0 until array.length()).forEach { managerDao.putReview(reviewFromJson(array.getJSONObject(it))) }
                }
            }
            val prefsJson = root.optJSONObject("prefs")
            if (prefsJson != null) {
                val templates = prefsJson.optJSONArray("templates")?.let { array ->
                    (0 until array.length()).map { array.getString(it) }
                } ?: emptyList()
                val routines = prefsJson.optJSONArray("routines")?.let { array ->
                    (0 until array.length()).map { i ->
                        val obj = array.getJSONObject(i)
                        val its = obj.getJSONArray("items")
                        Routine(obj.getString("n"), (0 until its.length()).map { its.getString(it) })
                    }
                } ?: emptyList()
                app.preferences.restoreBackup(AppPreferences(
                    morningMinute = prefsJson.optInt("morningMinute", 480),
                    notifications = prefsJson.optBoolean("notifications", true),
                    showSeconds = prefsJson.optBoolean("showSeconds", true),
                    timeManager = prefsJson.optBoolean("timeManager", false),
                    leadMinutes = prefsJson.optInt("leadMinutes", 15),
                    summaryMinute = prefsJson.optInt("summaryMinute", 1260),
                    templates = "[]",
                    plusEntitled = false
                ), templates, routines)
            }
            app.repository.refresh()
            app.alerts.reconcile(app.repository.state.value)
            null
        }.getOrElse { "Import failed: ${it.message}" }
    }

    private fun planJson(p: DailyPlan) = JSONObject()
        .put("id", p.id).put("localDate", p.localDate).put("active", p.active).put("draft", p.draft)
    private fun planFromJson(o: JSONObject) = DailyPlan(
        o.getString("id"), o.getString("localDate"), o.optBoolean("active"), o.optString("draft"))

    private fun blockJson(b: ActivityBlock) = JSONObject()
        .put("id", b.id).put("planId", b.planId).put("title", b.title)
        .put("startMinute", b.startMinute).put("durationMinutes", b.durationMinutes)
        .put("fixed", b.fixed).put("state", b.state)
        .put("externalId", b.externalId ?: JSONObject.NULL)
    private fun blockFromJson(o: JSONObject) = ActivityBlock(
        o.getString("id"), o.getString("planId"), o.getString("title"),
        o.getInt("startMinute"), o.getInt("durationMinutes"), o.getBoolean("fixed"),
        o.optString("state", "PLANNED"), if (o.isNull("externalId")) null else o.optString("externalId"))

    private fun closureJson(c: DailyClosure) = JSONObject()
        .put("localDate", c.localDate)
        .put("selfAssessmentPercent", c.selfAssessmentPercent ?: JSONObject.NULL)
        .put("mood", c.mood ?: JSONObject.NULL)
    private fun closureFromJson(o: JSONObject) = DailyClosure(
        localDate = o.getString("localDate"),
        selfAssessmentPercent = if (o.isNull("selfAssessmentPercent")) null else o.optInt("selfAssessmentPercent"),
        mood = if (o.isNull("mood")) null else o.optInt("mood"))

    private fun recordJson(r: ClosureRecord) = JSONObject()
        .put("localDate", r.localDate)
        .put("percent", r.percent ?: JSONObject.NULL)
        .put("mood", r.mood ?: JSONObject.NULL)
    private fun recordFromJson(o: JSONObject) = ClosureRecord(
        o.getString("localDate"),
        if (o.isNull("percent")) null else o.optInt("percent"),
        if (o.isNull("mood")) null else o.optInt("mood"))

    private fun goalJson(g: WeeklyGoal) = JSONObject()
        .put("id", g.id).put("weekStart", g.weekStart).put("title", g.title)
        .put("target", g.target).put("unit", g.unit).put("actual", g.actual)
    private fun goalFromJson(o: JSONObject) = WeeklyGoal(
        o.getString("id"), o.getString("weekStart"), o.getString("title"),
        o.getDouble("target"), o.getString("unit"), o.optDouble("actual"))

    private fun reviewJson(r: WeeklyReview) = JSONObject()
        .put("weekStart", r.weekStart).put("score", r.score).put("assessedAt", r.assessedAt)
    private fun reviewFromJson(o: JSONObject) = WeeklyReview(
        o.getString("weekStart"), o.getInt("score"), o.getLong("assessedAt"))
}
