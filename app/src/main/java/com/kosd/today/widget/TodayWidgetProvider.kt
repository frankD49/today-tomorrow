package com.kosd.today.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.kosd.today.MainActivity
import com.kosd.today.R
import com.kosd.today.TodayApplication
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

class TodayWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val app = context.applicationContext as TodayApplication
        app.scope.launch {
            try {
                refresh(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun updateAll(context: Context) {
            val app = context.applicationContext as? TodayApplication ?: return
            app.scope.launch { refresh(context.applicationContext) }
        }

        /** Re-render widgets from an already-published state (no repository round-trip). */
        fun updateFromState(context: Context, state: com.kosd.today.data.TodayState) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = renderViews(context, state)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private suspend fun refresh(context: Context) {
            val app = context.applicationContext as TodayApplication
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidgetProvider::class.java))
            if (ids.isEmpty()) return
            try { app.repository.refresh() } catch (_: Exception) {}
            val views = renderViews(context, app.repository.state.value)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun renderViews(context: Context, state: com.kosd.today.data.TodayState): RemoteViews {
            val now = LocalTime.now()
            val minute = now.hour * 60 + now.minute
            val planned = state.blocks.filter { it.state == "PLANNED" }
            val current = planned.firstOrNull { minute >= it.startMinute && minute < it.endMinute }
            val next = planned.firstOrNull { it.startMinute > minute }

            val views = RemoteViews(context.packageName, R.layout.widget_today)
            views.setTextViewText(R.id.widget_date, state.date.format(DateTimeFormatter.ofPattern("EEE, d MMM")))
            views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))

            // Day progress stands in wherever no activity countdown is showing.
            val dayProgress = (now.toSecondOfDay() * 100 / 86_400).coerceIn(0, 100)
            when {
                state.closed -> {
                    views.setTextViewText(R.id.widget_title, "Today is closed")
                    views.setTextViewText(R.id.widget_detail, "See you tomorrow")
                    views.setProgressBar(R.id.widget_progress, 100, 100, false)
                }
                current != null -> {
                    views.setTextViewText(R.id.widget_title, current.title)
                    val seconds = current.endMinute * 60 - now.toSecondOfDay()
                    views.setTextViewText(R.id.widget_detail, "${seconds / 60}m ${seconds % 60}s remaining")
                    val progress = ((1f - seconds.toFloat() / (current.durationMinutes * 60)) * 100).toInt().coerceIn(0, 100)
                    views.setProgressBar(R.id.widget_progress, 100, progress, false)
                }
                next != null -> {
                    views.setTextViewText(R.id.widget_title, next.title)
                    val gap = next.startMinute - minute
                    views.setTextViewText(R.id.widget_detail,
                        "${gap} min free · starts ${timeLabel(next.startMinute)}")
                    views.setProgressBar(R.id.widget_progress, 100, dayProgress, false)
                }
                else -> {
                    views.setTextViewText(R.id.widget_title, if (state.plan == null) "Plan your day" else "A little breathing room")
                    val free = 1440 - minute
                    views.setTextViewText(R.id.widget_detail,
                        if (state.plan == null) "Let's make every second count for you!" else "${free / 60}h ${free % 60}m free")
                    views.setProgressBar(R.id.widget_progress, 100, dayProgress, false)
                }
            }
            return views
        }

        private fun timeLabel(minute: Int): String = if (minute == 1440) "24:00" else "%02d:%02d".format(minute / 60, minute % 60)
    }
}
