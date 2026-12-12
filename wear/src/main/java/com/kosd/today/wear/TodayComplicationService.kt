package com.kosd.today.wear

import android.app.PendingIntent
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

/** Watch-face complication: shows the running (or next) activity and time left. */
class TodayComplicationService : SuspendingComplicationDataSourceService() {

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        val state = WearStateStore.read(this)
        val text = when {
            state.stale -> "Offline"
            state.closed -> "Closed"
            state.currentTitle.isNotEmpty() -> state.currentTitle
            state.nextStart >= 0 -> state.nextTitle
            state.hasPlan -> "Free time"
            else -> "Plan day"
        }
        val detail = state.detail()
        val tap = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val short = PlainComplicationText.Builder(text.take(5)).build()
        val long = PlainComplicationText.Builder(if (text.length > 5) "$text · $detail" else detail).build()
        val content = PlainComplicationText.Builder("ToDo Today").build()

        return when (request.complicationType) {
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(short, content).setTapAction(tap).build()
            ComplicationType.LONG_TEXT ->
                LongTextComplicationData.Builder(long, content).setTapAction(tap).build()
            else -> NoDataComplicationData()
        }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData = NoDataComplicationData()
}
