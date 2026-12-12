package com.kosd.today.wear

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.kosd.today.TodayApplication
import kotlinx.coroutines.launch

/** Receives Done / +10 min taps from the watch tile and applies them to today's plan. */
class WearListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WearSync.ACTION_PATH) return
        val action = String(event.data)
        // The application scope outlives this service, so the work survives return.
        val app = applicationContext as TodayApplication
        app.scope.launch {
            val result = WearSync.handleAction(applicationContext, action)
            val message = result ?: when (action) {
                "done" -> "Marked done"
                "plus10" -> "+10 min applied"
                else -> null
            }
            // Push the resulting state back so the watch confirms only applied changes —
            // and surfaces the message (e.g. a fixed-appointment conflict) when it failed.
            WearSync.push(applicationContext, app.repository.state.value, message)
        }
    }
}
