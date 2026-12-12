package com.kosd.today.wear

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.ResourceBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class TodayTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val state = WearStateStore.read(this)
        return Futures.immediateFuture(buildTile(state))
    }

    override fun onResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        return Futures.immediateFuture(ResourceBuilders.Resources.Builder().setVersion("1").build())
    }

    private fun buildTile(state: WearStateStore.State): TileBuilders.Tile {
        val title = LayoutElementBuilders.Text.Builder()
            .setText(state.headline())
            .setMaxLines(2)
            .build()

        val subtitle = LayoutElementBuilders.Text.Builder()
            .setText(state.detail())
            .build()

        val actionNote = state.actionMessage()?.let { message ->
            LayoutElementBuilders.Text.Builder()
                .setText(message)
                .build()
        }

        val nextNote = state.nextLine()?.let { line ->
            LayoutElementBuilders.Text.Builder()
                .setText(line)
                .build()
        }

        val done = LayoutElementBuilders.Text.Builder()
            .setText("Done")
            .setModifiers(clickable("done", "com.kosd.today.wear.DoneActivity"))
            .build()

        val plus = LayoutElementBuilders.Text.Builder()
            .setText("+10 min")
            .setModifiers(clickable("plus10", "com.kosd.today.wear.PlusTenActivity"))
            .build()

        val buttons = LayoutElementBuilders.Row.Builder()
            .setWidth(DimensionBuilders.expand())
            .addContent(done)
            .addContent(plus)
            .build()

        val column = LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(title)
            .addContent(subtitle)
            .apply { nextNote?.let { addContent(it) } }
            .apply { actionNote?.let { addContent(it) } }
            .addContent(buttons)
            .build()

        return TileBuilders.Tile.Builder()
            .setResourcesVersion("1")
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(column))
            .build()
    }

    private fun clickable(id: String, className: String): ModifiersBuilders.Modifiers {
        val action = ActionBuilders.launchAction(
            ComponentName(packageName, className))
        return ModifiersBuilders.Modifiers.Builder()
            .setClickable(ModifiersBuilders.Clickable.Builder()
                .setId(id)
                .setOnClick(action)
                .build())
            .build()
    }
}
