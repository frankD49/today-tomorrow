package com.kosd.today

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.kosd.today.alerts.AlertScheduler
import com.kosd.today.data.*
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlertLifecycleTest {
    @Test fun closureCancelsTransitionAlarmAndDismissesPostedNotifications() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val now = ZonedDateTime.parse("2026-11-19T08:00:00Z")
        val preferences = Preferences(context)
        preferences.save(AppPreferences(morningMinute = 11 * 60))
        val scheduler = AlertScheduler(context, preferences) { now }
        val plan = DailyPlan("plan", "2026-11-19", active = true)
        val block = ActivityBlock("block", plan.id, "Private activity", 600, 30, false)
        val state = TodayState(true, now.toLocalDate(), plan, listOf(block))
        val manager = context.getSystemService(NotificationManager::class.java)
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        scheduler.reconcile(state)
        scheduler.transition(DayToken(plan.id, plan.localDate), block)
        assertEquals(1, manager.activeNotifications.size)
        assertTrue(alarms.scheduledAlarms.any {
            val operation = it.operation
            operation != null && shadowOf(operation).savedIntent.action == AlertScheduler.ACTION_TRANSITION
        })
        scheduler.reconcile(TodayState(true, now.toLocalDate(), closure = DailyClosure(localDate = plan.localDate, selfAssessmentPercent = 70)))
        assertTrue(manager.activeNotifications.isEmpty())
        assertFalse(alarms.scheduledAlarms.any {
            val operation = it.operation
            operation != null && shadowOf(operation).savedIntent.action == AlertScheduler.ACTION_TRANSITION
        })
        val morningIntent = alarms.scheduledAlarms.mapNotNull { alarm ->
            alarm.operation?.let { shadowOf(it).savedIntent }
        }.single { it.action == AlertScheduler.ACTION_MORNING }
        assertEquals("2026-11-20", morningIntent.getStringExtra("date"))
    }

    @Test fun eveningRecapNudgesPlanningTomorrowOnlyWhenTomorrowIsUnplanned() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val now = ZonedDateTime.parse("2026-11-19T21:00:00Z")
        val scheduler = AlertScheduler(context, Preferences(context)) { now }
        val plan = DailyPlan("plan", "2026-11-19", active = true)
        val block = ActivityBlock("block", plan.id, "Activity", 600, 30, false)
        val manager = context.getSystemService(NotificationManager::class.java)
        scheduler.summary(TodayState(true, now.toLocalDate(), plan, listOf(block)), "2026-11-19")
        val nudged = manager.activeNotifications.single().notification.extras
            .getString(android.app.Notification.EXTRA_TEXT)!!
        assertTrue(nudged.endsWith("Tap to plan tomorrow."))
        manager.cancelAll()
        val planned = TodayState(true, now.toLocalDate(), plan, listOf(block),
            tomorrow = DailyPlan("tomorrow", "2026-11-20"))
        scheduler.summary(planned, "2026-11-19")
        val quiet = manager.activeNotifications.single().notification.extras
            .getString(android.app.Notification.EXTRA_TEXT)!!
        assertFalse(quiet.contains("plan tomorrow"))
    }

    @Test fun morningGreetsAPrePlannedDayInsteadOfPlanningPrompt() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val now = ZonedDateTime.parse("2026-11-20T08:00:00Z")
        val scheduler = AlertScheduler(context, Preferences(context)) { now }
        val manager = context.getSystemService(NotificationManager::class.java)
        val plan = DailyPlan("plan", "2026-11-20", active = false)
        val block = ActivityBlock("block", plan.id, "Pre-planned", 600, 30, false)
        scheduler.morning(TodayState(true, now.toLocalDate(), plan, listOf(block)), "2026-11-20")
        val posted = manager.activeNotifications.single()
        assertEquals("Today's plan is ready", posted.notification.extras.getString(android.app.Notification.EXTRA_TITLE))
        // An empty drafted plan still gets no prompt, and neither does a running day.
        manager.cancelAll()
        scheduler.morning(TodayState(true, now.toLocalDate(), plan), "2026-11-20")
        assertTrue(manager.activeNotifications.isEmpty())
        scheduler.morning(TodayState(true, now.toLocalDate(), plan.copy(active = true), listOf(block)), "2026-11-20")
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun morningAlarmSurvivesAnEarlyPeekAtAPrePlannedDay() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // 06:00, the day was planned last night: a reconcile here must not push the
        // 08:00 alarm to tomorrow — morning() now picks the message at fire time.
        val now = ZonedDateTime.parse("2026-11-20T06:00:00Z")
        val preferences = Preferences(context)
        preferences.save(AppPreferences(morningMinute = 8 * 60))
        val scheduler = AlertScheduler(context, preferences) { now }
        val plan = DailyPlan("plan", "2026-11-20", active = false)
        val block = ActivityBlock("block", plan.id, "Pre-planned", 600, 30, false)
        scheduler.reconcile(TodayState(true, now.toLocalDate(), plan, listOf(block)))
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        val morningIntent = alarms.scheduledAlarms.mapNotNull { alarm ->
            alarm.operation?.let { shadowOf(it).savedIntent }
        }.single { it.action == AlertScheduler.ACTION_MORNING }
        assertEquals("2026-11-20", morningIntent.getStringExtra("date"))
    }

    @Test fun oldNotificationActionsKeepTheirOriginalPlanIdentity() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val scheduler = AlertScheduler(context, Preferences(context))
        val manager = context.getSystemService(NotificationManager::class.java)
        val old = DayToken("old", "2026-11-18")
        scheduler.transition(old, ActivityBlock("old-block", old.planId, "Yesterday", 600, 30, false))
        val oldAction = manager.activeNotifications.single().notification.actions.first().actionIntent
        val fresh = DayToken("new", "2026-11-19")
        scheduler.transition(fresh, ActivityBlock("new-block", fresh.planId, "Today", 600, 30, false))
        val newAction = manager.activeNotifications.single().notification.actions.first().actionIntent
        assertNotEquals(oldAction, newAction)
        assertEquals("old", shadowOf(oldAction).savedIntent.getStringExtra("plan"))
        assertEquals("2026-11-18", shadowOf(oldAction).savedIntent.getStringExtra("date"))
    }
}
