package com.kosd.today.wear

import android.content.Context
import com.google.android.gms.wearable.DataMap
import java.time.LocalTime

/** Last schedule snapshot pushed by the phone, persisted so the tile/complication work offline. */
object WearStateStore {
    private const val PREFS = "wear_state"

    data class State(
        val updatedAt: Long = 0,
        val closed: Boolean = false,
        val hasPlan: Boolean = false,
        val currentTitle: String = "",
        val currentStart: Int = -1,
        val currentEnd: Int = -1,
        val nowMinute: Int = -1,
        val nextTitle: String = "",
        val nextStart: Int = -1,
        val actionResult: String = "",
        val actionResultAt: Long = 0L
    ) {
        /** True when the phone hasn't pushed a fresh snapshot recently. */
        val stale get() = updatedAt == 0L || System.currentTimeMillis() - updatedAt > 90_000

        /** Phone's reply to the last Done/+10 tap, shown briefly after it arrives. */
        fun actionMessage(): String? =
            actionResult.takeIf { it.isNotEmpty() && System.currentTimeMillis() - actionResultAt < 120_000 }

        fun detail(): String {
            val minute = LocalTime.now().let { it.hour * 60 + it.minute }
            return when {
                stale -> "Phone offline"
                closed -> "Day closed"
                currentTitle.isNotEmpty() -> "${(currentEnd - minute).coerceAtLeast(0)}m left"
                nextStart >= 0 -> "${(nextStart - minute).coerceAtLeast(0)}m free · $nextTitle"
                hasPlan -> "Free time"
                else -> "Plan your day"
            }
        }

        fun headline(): String = when {
            stale -> "Last synced schedule"
            closed -> "Today is closed"
            currentTitle.isNotEmpty() -> currentTitle
            nextStart >= 0 -> nextTitle
            hasPlan -> "A little breathing room"
            else -> "ToDo Today"
        }

        /** Fraction of the running activity elapsed (0..1) for progress rings; null when idle/stale. */
        fun progress(): Float? {
            if (stale || currentTitle.isEmpty() || currentStart < 0 || currentEnd <= currentStart) return null
            val minute = LocalTime.now().let { it.hour * 60 + it.minute }
            return ((minute - currentStart).toFloat() / (currentEnd - currentStart)).coerceIn(0f, 1f)
        }

        /** Eyebrow/status word shown above the headline. */
        fun statusWord(): String = when {
            stale -> "OFFLINE"
            closed -> "CLOSED"
            currentTitle.isNotEmpty() -> "NOW"
            nextStart >= 0 -> "NEXT"
            hasPlan -> "FREE"
            else -> "PLAN"
        }

        /** "Next · Team meeting at 09:30" — shown alongside the running activity. */
        fun nextLine(): String? {
            if (stale || closed || nextTitle.isEmpty() || nextStart < 0) return null
            if (currentTitle.isNotEmpty()) {
                val hhmm = "%02d:%02d".format(nextStart / 60, nextStart % 60)
                return "Next · $nextTitle at $hhmm"
            }
            return null
        }
    }

    fun read(context: Context): State {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return State(
            updatedAt = p.getLong("updatedAt", 0),
            closed = p.getBoolean("closed", false),
            hasPlan = p.getBoolean("hasPlan", false),
            currentTitle = p.getString("currentTitle", "") ?: "",
            currentStart = p.getInt("currentStart", -1),
            currentEnd = p.getInt("currentEnd", -1),
            nowMinute = p.getInt("nowMinute", -1),
            nextTitle = p.getString("nextTitle", "") ?: "",
            nextStart = p.getInt("nextStart", -1),
            actionResult = p.getString("actionResult", "") ?: "",
            actionResultAt = p.getLong("actionResultAt", 0L)
        )
    }

    fun write(context: Context, map: DataMap) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("updatedAt", map.getLong("updatedAt"))
            .putBoolean("closed", map.getBoolean("closed"))
            .putBoolean("hasPlan", map.getBoolean("hasPlan"))
            .putString("currentTitle", map.getString("currentTitle"))
            .putInt("currentStart", map.getInt("currentStart"))
            .putInt("currentEnd", map.getInt("currentEnd"))
            .putInt("nowMinute", map.getInt("nowMinute"))
            .putString("nextTitle", map.getString("nextTitle"))
            .putInt("nextStart", map.getInt("nextStart"))
            .putString("actionResult", map.getString("actionResult"))
            .putLong("actionResultAt", map.getLong("actionResultAt"))
            .apply()
    }
}
