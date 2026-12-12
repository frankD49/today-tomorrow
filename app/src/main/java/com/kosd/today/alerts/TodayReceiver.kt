package com.kosd.today.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.kosd.today.TodayApplication
import com.kosd.today.data.DayToken
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

class TodayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as TodayApplication
        app.scope.launch {
            try {
                val repo = app.repository
                repo.refresh() // Always expire before reading an alarm or action payload.
                val plan = intent.getStringExtra("plan")
                val date = intent.getStringExtra("date")
                val block = intent.getStringExtra("block")
                when (intent.action) {
                    AlertScheduler.ACTION_DONE -> {
                        if (plan != null && date != null && block != null) repo.setState(DayToken(plan, date), block, "COMPLETED")
                        app.alerts.dismissTransition()
                    }
                    AlertScheduler.ACTION_TRANSITION -> if (plan != null && date != null && block != null && app.preferences.flow.first().notifications) {
                        repo.deliverTransition(DayToken(plan, date), block, intent.getIntExtra("boundary", -1))
                    }
                    AlertScheduler.ACTION_MORNING -> if (app.preferences.flow.first().notifications) {
                        app.alerts.morning(repo.state.value, date.orEmpty())
                    }
                    AlertScheduler.ACTION_REMINDER -> if (app.preferences.flow.first().notifications) {
                        app.alerts.reminder(repo.state.value, block)
                    }
                    AlertScheduler.ACTION_SUMMARY -> if (app.preferences.flow.first().notifications) {
                        app.alerts.summary(repo.state.value, date.orEmpty())
                    }
                    AlertScheduler.ACTION_WIDGET -> {
                        com.kosd.today.widget.TodayWidgetProvider.updateAll(context)
                        com.kosd.today.wear.WearSync.push(context, repo.state.value)
                    }
                }
            } finally { pending.finish() }
        }
    }
}
