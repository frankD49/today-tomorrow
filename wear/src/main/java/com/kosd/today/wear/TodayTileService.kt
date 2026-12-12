package com.kosd.today.wear

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.circularProgressIndicator
import androidx.wear.protolayout.material3.compactButton
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.ResourceBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class TodayTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val state = WearStateStore.read(this)
        val layout = materialScope(this, requestParams.deviceConfiguration!!) {
            val statusText = LayoutElementBuilders.Column.Builder()
                .setWidth(DimensionBuilders.wrap())
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(text(state.detail().layoutString, typography = Typography.BODY_MEDIUM))
                .apply {
                    state.nextLine()?.let {
                        addContent(text(it.layoutString, typography = Typography.LABEL_SMALL))
                    }
                    state.actionMessage()?.let {
                        addContent(text(it.layoutString, typography = Typography.LABEL_SMALL))
                    }
                }
                .build()

            val headline = text(state.headline().layoutString,
                typography = Typography.TITLE_MEDIUM, maxLines = 2)

            val center = state.progress()?.let { progress ->
                // Donut: elapsed share of the running activity around the status text.
                LayoutElementBuilders.Box.Builder()
                    .setWidth(DimensionBuilders.dp(124f))
                    .setHeight(DimensionBuilders.dp(124f))
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                    .addContent(circularProgressIndicator(
                        staticProgress = progress,
                        strokeWidth = 6f,
                        size = DimensionBuilders.expand()))
                    .addContent(LayoutElementBuilders.Column.Builder()
                        .setWidth(DimensionBuilders.wrap())
                        .setHeight(DimensionBuilders.wrap())
                        .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                        .addContent(headline)
                        .addContent(statusText)
                        .build())
                    .build()
            } ?: LayoutElementBuilders.Column.Builder()
                .setWidth(DimensionBuilders.wrap())
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(headline)
                .addContent(statusText)
                .build()

            primaryLayout(
                titleSlot = {
                    text(state.statusWord().layoutString, typography = Typography.LABEL_SMALL)
                },
                mainSlot = { center },
                bottomSlot = {
                    if (!state.stale && !state.closed && state.currentTitle.isNotEmpty()) {
                        buttonGroup {
                            buttonGroupItem {
                                compactButton(
                                    onClick = clickable("done", "com.kosd.today.wear.DoneActivity"),
                                    labelContent = { text("Done".layoutString) })
                            }
                            buttonGroupItem {
                                compactButton(
                                    onClick = clickable("plus10", "com.kosd.today.wear.PlusTenActivity"),
                                    labelContent = { text("+10".layoutString) })
                            }
                        }
                    } else {
                        text("ToDo Today".layoutString, typography = Typography.LABEL_SMALL)
                    }
                }
            )
        }
        return Futures.immediateFuture(
            TileBuilders.Tile.Builder()
                .setResourcesVersion("1")
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
                .build())
    }

    override fun onResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        return Futures.immediateFuture(ResourceBuilders.Resources.Builder().setVersion("1").build())
    }

    private fun clickable(id: String, className: String): ModifiersBuilders.Clickable {
        val action = ActionBuilders.launchAction(
            ComponentName(packageName, className))
        return ModifiersBuilders.Clickable.Builder()
            .setId(id)
            .setOnClick(action)
            .build()
    }
}
