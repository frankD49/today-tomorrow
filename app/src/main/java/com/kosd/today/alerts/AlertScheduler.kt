package com.kosd.today.alerts

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kosd.today.MainActivity
import com.kosd.today.R
import com.kosd.today.data.*
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first

class AlertScheduler(
    private val context: Context,
    private val preferences: Preferences,
    private val nowProvider: () -> ZonedDateTime = { ZonedDateTime.now() }
) : DayAlerts {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = NotificationManagerCompat.from(context)
    init {
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Today reminders", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    private fun pending(code: Int, intent: Intent) = PendingIntent.getBroadcast(
        context, code, intent.setClass(context, TodayReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun schedule(code: Int, time: ZonedDateTime, intent: Intent) {
        // Inexact alarms work without special exact-alarm access. Android may delay delivery.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time.toInstant().toEpochMilli(), pending(code, intent))
    }

    override suspend fun reconcile(state: TodayState) {
        val prefs = preferences.flow.first()
        val now = nowProvider()
        alarms.cancel(pending(TRANSITION, Intent(ACTION_TRANSITION)))
        if (state.plan?.active != true || state.closed || !prefs.notifications) notifications.cancel(TRANSITION)
        if (state.plan != null || state.closed || !prefs.notifications) notifications.cancel(MORNING)
        schedule(ROLLOVER, now.toLocalDate().plusDays(1).atStartOfDay(now.zone), Intent(ACTION_ROLLOVER))
        schedule(WIDGET, now.plusMinutes(1), Intent(ACTION_WIDGET))
        com.kosd.today.widget.TodayWidgetProvider.updateFromState(context, state)
        com.kosd.today.wear.WearSync.push(context, state)
        alarms.cancel(pending(MORNING, Intent(ACTION_MORNING)))
        alarms.cancel(pending(REMINDER, Intent(ACTION_REMINDER)))
        alarms.cancel(pending(SUMMARY, Intent(ACTION_SUMMARY)))
        if (prefs.notifications) {
            var morning = now.toLocalDate().atTime(prefs.morningMinute / 60, prefs.morningMinute % 60).atZone(now.zone)
            // morning() decides the message at fire time, so a plan existing never defers the alarm.
            if (!morning.isAfter(now) || state.closed) morning = morning.plusDays(1)
            schedule(MORNING, morning, Intent(ACTION_MORNING).putExtra("date", morning.toLocalDate().toString()))
            var evening = now.toLocalDate().atTime(prefs.summaryMinute / 60, prefs.summaryMinute % 60).atZone(now.zone)
            if (!evening.isAfter(now)) evening = evening.plusDays(1)
            schedule(SUMMARY, evening, Intent(ACTION_SUMMARY).putExtra("date", evening.toLocalDate().toString()))
        }
        if (prefs.notifications && state.plan?.active == true && !state.closed) {
            val next = state.blocks.filter { it.state == "PLANNED" }.flatMap { block ->
                listOf(block.startMinute, block.endMinute).map { minute -> block to minute }
            }.filter { (_, minute) ->
                minute < 1440 && state.date.atTime(minute / 60, minute % 60).atZone(now.zone).isAfter(now)
            }.minByOrNull { it.second }
            next?.let { (block, minute) ->
                schedule(TRANSITION, state.date.atTime(minute / 60, minute % 60).atZone(now.zone),
                    Intent(ACTION_TRANSITION).putExtra("plan", state.plan.id).putExtra("date", state.plan.localDate)
                        .putExtra("block", block.id).putExtra("boundary", minute))
            }
            state.blocks.filter { it.state == "PLANNED" && it.startMinute < 1440 }
                .map { block -> block to (block.startMinute - prefs.leadMinutes) }
                .filter { (block, remindAt) ->
                    remindAt >= 0 && block.startMinute > minuteOfDay(now) &&
                        state.date.atTime(remindAt / 60, remindAt % 60).atZone(now.zone).isAfter(now)
                }
                .minByOrNull { it.second }
                ?.let { (block, remindAt) ->
                    schedule(REMINDER, state.date.atTime(remindAt / 60, remindAt % 60).atZone(now.zone),
                        Intent(ACTION_REMINDER).putExtra("plan", state.plan.id).putExtra("date", state.plan.localDate)
                            .putExtra("block", block.id))
                }
        }
    }

    private fun minuteOfDay(time: ZonedDateTime) = time.hour * 60 + time.minute

    private fun canNotify() = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
        context, Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED

    private fun openIntent(code: Int, token: DayToken? = null, block: String? = null): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        token?.let {
            intent.data = Uri.parse("today://plan/${it.localDate}/${it.planId}/$block")
            intent.putExtra("plan", it.planId).putExtra("date", it.localDate).putExtra("block", block)
        }
        return PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    @SuppressLint("MissingPermission") // canNotify() checks the runtime permission before posting.
    override fun transition(token: DayToken, block: ActivityBlock) {
        if (!canNotify()) return
        val doneIntent = Intent(ACTION_DONE).setData(Uri.parse("today://done/${token.localDate}/${token.planId}/${block.id}")).putExtra("plan", token.planId).putExtra("date", token.localDate).putExtra("block", block.id)
        notifications.notify(TRANSITION, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_today_notification).setContentTitle("Time to switch")
            .setContentText(block.title).setContentIntent(openIntent(TRANSITION, token, block.id))
            .addAction(0, "Completed", pending(DONE, doneIntent))
            .addAction(0, "Switch", openIntent(TRANSITION, token, block.id))
            .setAutoCancel(true).build())
    }

    @SuppressLint("MissingPermission") // canNotify() checks the runtime permission before posting.
    fun morning(state: TodayState, expectedDate: String) {
        if (!canNotify() || expectedDate != nowProvider().toLocalDate().toString() || state.closed) return
        val plan = state.plan
        if (plan != null && (plan.active || state.blocks.isEmpty())) return
        notifications.notify(MORNING, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_today_notification)
            .setContentTitle(if (plan == null) "Plan today" else "Today's plan is ready")
            .setContentText(if (plan == null) "Let's make every second count for you!"
                else "You planned ahead — tap to review and start the day.")
            .setContentIntent(openIntent(MORNING)).setAutoCancel(true).build())
    }

    @SuppressLint("MissingPermission") // canNotify() checks the runtime permission before posting.
    fun reminder(state: TodayState, blockId: String?) {
        if (!canNotify() || state.closed || state.plan?.active != true) return
        val block = state.blocks.find { it.id == blockId && it.state == "PLANNED" } ?: return
        val token = DayToken(state.plan.id, state.plan.localDate)
        notifications.notify(REMINDER, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_today_notification).setContentTitle("Up next")
            .setContentText("${block.title} · ${timeLabel(block.startMinute)}")
            .setContentIntent(openIntent(REMINDER, token, block.id)).setAutoCancel(true).build())
    }

    @SuppressLint("MissingPermission") // canNotify() checks the runtime permission before posting.
    fun summary(state: TodayState, expectedDate: String) {
        if (!canNotify() || expectedDate != nowProvider().toLocalDate().toString() || state.closed || state.plan == null) return
        val completed = state.blocks.count { it.state == "COMPLETED" }
        val score = com.kosd.today.domain.PlannerRules.completion(completed, state.blocks.size)
        val recap = score?.let { "You completed $completed of ${state.blocks.size} activities · $it%." }
            ?: "No activities were planned today."
        notifications.notify(SUMMARY, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_today_notification).setContentTitle("Today's recap")
            .setContentText(if (state.tomorrow == null) "$recap Tap to plan tomorrow." else recap)
            .setContentIntent(openIntent(SUMMARY)).setAutoCancel(true).build())
    }

    private fun timeLabel(minute: Int) = if (minute == 1440) "24:00" else "%02d:%02d".format(minute / 60, minute % 60)

    fun dismissTransition() = notifications.cancel(TRANSITION)

    companion object {
        const val CHANNEL = "today_reminders"
        const val TRANSITION = 100
        const val MORNING = 101
        const val ROLLOVER = 102
        const val DONE = 103
        const val REMINDER = 104
        const val SUMMARY = 105
        const val WIDGET = 106
        const val ACTION_TRANSITION = "com.kosd.today.TRANSITION"
        const val ACTION_MORNING = "com.kosd.today.MORNING"
        const val ACTION_ROLLOVER = "com.kosd.today.ROLLOVER"
        const val ACTION_DONE = "com.kosd.today.DONE"
        const val ACTION_REMINDER = "com.kosd.today.REMINDER"
        const val ACTION_SUMMARY = "com.kosd.today.SUMMARY"
        const val ACTION_WIDGET = "com.kosd.today.WIDGET"
    }
}
