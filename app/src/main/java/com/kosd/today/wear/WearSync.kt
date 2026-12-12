package com.kosd.today.wear

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.kosd.today.data.TodayState
import java.time.LocalTime
import kotlinx.coroutines.tasks.await

/** Pushes a compact schedule snapshot to the watch over the Wear Data Layer. */
object WearSync {
    const val STATE_PATH = "/today/state"
    const val ACTION_PATH = "/today/action"
    private const val RESULT_TTL_MS = 120_000L

    /** Last watch-action reply, re-sent with each push until it goes stale. */
    @Volatile private var lastAction: Pair<String, Long>? = null

    /** Latest schedule snapshot for the tile/complication. Call on every state change and minute tick. */
    suspend fun push(context: Context, state: TodayState, actionResult: String? = null) {
        if (actionResult != null) lastAction = actionResult to System.currentTimeMillis()
        val fresh = lastAction?.takeIf { System.currentTimeMillis() - it.second < RESULT_TTL_MS }
        val now = LocalTime.now()
        val minute = now.hour * 60 + now.minute
        val planned = state.blocks.filter { it.state == "PLANNED" }
        val current = planned.firstOrNull { minute >= it.startMinute && minute < it.endMinute }
        val next = planned.firstOrNull { it.startMinute > minute }

        val data = PutDataMapRequest.create(STATE_PATH).apply {
            dataMap.putLong("updatedAt", System.currentTimeMillis())
            dataMap.putBoolean("closed", state.closed)
            dataMap.putBoolean("hasPlan", state.plan != null)
            dataMap.putString("currentTitle", current?.title ?: "")
            dataMap.putInt("currentStart", current?.startMinute ?: -1)
            dataMap.putInt("currentEnd", current?.endMinute ?: -1)
            dataMap.putInt("nowMinute", minute)
            dataMap.putString("nextTitle", next?.title ?: "")
            dataMap.putInt("nextStart", next?.startMinute ?: -1)
            dataMap.putString("actionResult", fresh?.first ?: "")
            dataMap.putLong("actionResultAt", fresh?.second ?: 0L)
        }.asPutDataRequest().setUrgent()
        runCatching { Wearable.getDataClient(context).putDataItem(data).await() }
    }

    /** Handles Done / +10 min taps relayed from the watch. Returns an error message or null. */
    suspend fun handleAction(context: Context, action: String): String? {
        val app = context.applicationContext as com.kosd.today.TodayApplication
        val state = app.repository.state.value
        val token = state.token ?: return "No plan today."
        val now = LocalTime.now()
        val minute = now.hour * 60 + now.minute
        val current = state.blocks.firstOrNull {
            it.state == "PLANNED" && minute >= it.startMinute && minute < it.endMinute
        } ?: return "Nothing is running right now."
        return when (action) {
            "done" -> app.repository.setState(token, current.id, "COMPLETED")
            "plus10" -> app.repository.extend(token, current.id, 10)
            else -> "Unknown action."
        }
    }
}
