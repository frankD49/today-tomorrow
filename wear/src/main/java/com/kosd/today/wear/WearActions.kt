package com.kosd.today.wear

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

object WearActions {
    /** Sends a Done / +10 min action to the paired phone over the Data Layer. */
    suspend fun send(context: Context, action: String) {
        val nodes = runCatching { Wearable.getNodeClient(context).connectedNodes.await() }
            .getOrDefault(emptyList())
        nodes.forEach { node ->
            runCatching {
                Wearable.getMessageClient(context)
                    .sendMessage(node.id, "/today/action", action.toByteArray()).await()
            }
        }
    }
}

/** Tile button trampoline: sends "done" then closes. */
class DoneActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { WearActions.send(this@DoneActivity, "done"); finish() }
    }
}

/** Tile button trampoline: sends "plus10" then closes. */
class PlusTenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { WearActions.send(this@PlusTenActivity, "plus10"); finish() }
    }
}
