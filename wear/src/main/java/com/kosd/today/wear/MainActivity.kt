package com.kosd.today.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Deep-olive night palette — the phone's NOW-card hues on a near-black watch face.
private val NowColors = darkColorScheme(
    primary = Color(0xFFC9D68D),
    onPrimary = Color(0xFF2F3A1B),
    background = Color(0xFF171D0C),
    onBackground = Color(0xFFFAF7EA),
    surface = Color(0xFF171D0C),
    onSurface = Color(0xFFFAF7EA),
    surfaceVariant = Color(0xFF3A4423),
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

    val colors = MaterialTheme.colorScheme
    val progress = state.progress()

    Box(Modifier.fillMaxSize()) {
        // Edge progress ring: elapsed share of the running activity, 12-o'clock start.
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val stroke = 4.dp.toPx()
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(stroke / 2, stroke / 2)
            drawArc(
                color = colors.onSurface.copy(alpha = 0.12f),
                startAngle = -90f, sweepAngle = 360f, useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                size = arcSize, topLeft = topLeft
            )
            if (progress != null) drawArc(
                color = colors.primary,
                startAngle = -90f, sweepAngle = 360f * progress, useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                size = arcSize, topLeft = topLeft
            )
        }
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(5.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                Text(state.statusWord(), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(state.headline(), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Text(state.detail(), style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp))
            }
            state.nextLine()?.let {
                Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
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
                    }, colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary, contentColor = colors.onPrimary)) {
                        Text("Done")
                    }
                    Button(onClick = {
                        scope.launch {
                            WearActions.send(context, "plus10")
                            sent = "Sent — waiting for phone"
                        }
                    }, colors = ButtonDefaults.buttonColors(
                        containerColor = colors.surfaceVariant, contentColor = colors.onSurface)) {
                        Text("+10")
                    }
                }
            }
        }
    }
}
