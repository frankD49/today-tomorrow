package com.kosd.today.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Match the phone's NowNextCard palette, including explicit content colors.
private val NowColors = darkColorScheme(
    primary = Color(0xFFC9D68D),
    onPrimary = Color(0xFF37431F),
    background = Color(0xFF37431F),
    onBackground = Color(0xFFFAF7EA),
    surface = Color(0xFF37431F),
    onSurface = Color(0xFFFAF7EA),
    onSurfaceVariant = Color(0xFFB7C19B)
)

/** The phone's NOW card, adapted for a round watch display. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = NowColors) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    WearApp()
                }
            }
        }
    }
}

@Composable
private fun WearApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(WearStateStore.read(context)) }
    var sent by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            state = WearStateStore.read(context)
            delay(15_000)
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            Text("NOW", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(state.headline(), style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(state.detail(), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        state.nextLine()?.let {
            Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (state.stale) Text("Last synced — phone offline", style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center)
        (state.actionMessage() ?: sent)?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
        if (!state.stale && !state.closed && state.currentTitle.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    scope.launch {
                        WearActions.send(context, "done")
                        sent = "Sent — waiting for phone"
                    }
                }) { Text("Done") }
                Button(onClick = {
                    scope.launch {
                        WearActions.send(context, "plus10")
                        sent = "Sent — waiting for phone"
                    }
                }) { Text("+10 min") }
            }
        }
      }
    }
}
