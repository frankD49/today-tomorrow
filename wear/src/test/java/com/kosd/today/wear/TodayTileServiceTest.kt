package com.kosd.today.wear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.testing.TestTileClient
import java.util.concurrent.Executor
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class TodayTileServiceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val now = System.currentTimeMillis()
        val minute = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        context.getSharedPreferences("wear_state", Context.MODE_PRIVATE).edit()
            .putLong("updatedAt", now)
            .putBoolean("closed", false)
            .putBoolean("hasPlan", true)
            .putString("currentTitle", "Review reports")
            .putInt("currentEnd", minute + 8)
            .putInt("nowMinute", minute)
            .putString("nextTitle", "Team meeting")
            .putInt("nextStart", minute + 30)
            .putString("actionResult", "")
            .putLong("actionResultAt", 0L)
            .commit()
    }

    private fun renderTile(): String {
        val client = TestTileClient(TodayTileService(), Executor { it.run() })
        val future = client.requestTile(RequestBuilders.TileRequest.Builder().build())
        // The tile service binds on the main looper, which Robolectric pauses —
        // pump it until the request completes.
        val deadline = System.currentTimeMillis() + 15_000
        while (!future.isDone && System.currentTimeMillis() < deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        val tile = future.get()
        return tile.tileTimeline?.toString() ?: ""
    }

    @Test
    fun `tile shows current activity and next`() {
        val proto = renderTile()
        assertTrue("expected current title, got: $proto", proto.contains("Review reports"))
        assertTrue("expected next title, got: $proto", proto.contains("Team meeting"))
        assertTrue("expected time-left detail, got: $proto", proto.contains("m left"))
    }

    @Test
    fun `tile shows action result when fresh`() {
        context.getSharedPreferences("wear_state", Context.MODE_PRIVATE).edit()
            .putString("actionResult", "Team meeting stays at 09:30 — review on phone.")
            .putLong("actionResultAt", System.currentTimeMillis())
            .commit()
        val proto = renderTile()
        assertTrue("expected action message, got: $proto", proto.contains("stays at"))
    }

    @Test
    fun `tile shows offline state when stale`() {
        context.getSharedPreferences("wear_state", Context.MODE_PRIVATE).edit()
            .putLong("updatedAt", System.currentTimeMillis() - 300_000)
            .commit()
        val proto = renderTile()
        assertTrue("expected stale headline, got: $proto", proto.contains("Last synced schedule"))
    }
}
