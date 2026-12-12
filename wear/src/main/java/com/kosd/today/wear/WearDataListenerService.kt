package com.kosd.today.wear

import android.content.ComponentName
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester

/** Receives the phone's schedule snapshots and caches them locally. */
class WearDataListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (i in 0 until events.count) {
            val event = events.get(i)
            if (event.type == DataEvent.TYPE_CHANGED &&
                event.dataItem.uri.path == "/today/state") {
                WearStateStore.write(this, DataMapItem.fromDataItem(event.dataItem).dataMap)
                requestRefreshes()
            }
        }
    }

    /** Ask the tile and watch-face complication to re-render with the fresh snapshot. */
    private fun requestRefreshes() {
        runCatching {
            TileService.getUpdater(this).requestUpdate(TodayTileService::class.java)
        }
        runCatching {
            ComplicationDataSourceUpdateRequester
                .create(this, ComponentName(this, TodayComplicationService::class.java))
                .requestUpdateAll()
        }
    }
}
