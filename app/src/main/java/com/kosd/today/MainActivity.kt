package com.kosd.today

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.kosd.today.calendar.CalendarSync
import com.kosd.today.data.*
import com.kosd.today.domain.DayRules
import com.kosd.today.domain.PlannerRules
import com.kosd.today.ui.TimeManagerScreen
import com.kosd.today.ui.VoiceInputButton
import com.kosd.today.widget.TodayWidgetProvider
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.repeatOnLifecycle
import com.kosd.today.ui.theme.Rainbow
import com.kosd.today.ui.theme.TodayTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var notificationIntent by mutableStateOf<Intent?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        notificationIntent = intent
        enableEdgeToEdge()
        val app = application as TodayApplication
        setContent {
            val preferences by app.preferences.flow.collectAsState(AppPreferences())
            TodayTheme(timeManager = preferences.timeManager) { TodayApp(app, notificationIntent, lifecycle) }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notificationIntent = intent
    }
}

private fun timeLabel(minute: Int): String = if (minute == 1440) "24:00" else "%02d:%02d".format(minute / 60, minute % 60)
private fun greeting(hour: Int): String = when {
    hour < 12 -> "Good morning, Boss"
    hour < 17 -> "Good afternoon, Boss"
    else -> "Good evening, Boss"
}
private fun spanLabel(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}
private fun parseTime(value: String): Int? {
    val match = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(value.trim()) ?: return null
    val h = match.groupValues[1].toInt()
    val m = match.groupValues[2].toInt()
    return if (h in 0..23 && m in 0..59) h * 60 + m else null
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TodayApp(app: TodayApplication, notificationIntent: Intent?, lifecycle: Lifecycle) {
    val repo = app.repository
    val state by repo.state.collectAsState()
    val history by repo.history.collectAsState()
    val prefs by app.preferences.flow.collectAsState(AppPreferences())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    var templatesOpen by remember { mutableStateOf(false) }
    var routinesOpen by remember { mutableStateOf(false) }
    var destination by rememberSaveable { mutableIntStateOf(if (prefs.timeManager) 1 else 0) }
    var navTouched by remember { mutableStateOf(false) }
    LaunchedEffect(prefs.timeManager) { if (!navTouched) destination = if (prefs.timeManager) 1 else 0 }
    var overview by rememberSaveable(state.date.toString(), state.plan?.id) { mutableStateOf(false) }
    var add by remember(state.plan?.id) { mutableStateOf(false) }
    var addInitialTitle by remember { mutableStateOf("") }
    var pendingQuickStart by remember { mutableStateOf<String?>(null) }
    var settings by remember { mutableStateOf(false) }
    var paywall by remember { mutableStateOf(false) }
    var replanPreview by remember { mutableStateOf<ReplanPreview?>(null) }
    var replanDialog by remember { mutableStateOf(false) }
    var freeFitPreview by remember { mutableStateOf<FreeFitPreview?>(null) }
    var freeFitDialog by remember { mutableStateOf(false) }
    var freePromptDismissed by remember(state.plan?.id) { mutableStateOf(false) }
    var addError by remember { mutableStateOf<String?>(null) }
    var moveError by remember(state.plan?.id) { mutableStateOf<String?>(null) }
    var switchId by remember(state.plan?.id) { mutableStateOf<String?>(null) }
    var tomorrowOpen by rememberSaveable(state.date.toString(), state.tomorrow?.id) { mutableStateOf(false) }
    var tomorrowAdd by remember { mutableStateOf(false) }
    var tomorrowAddError by remember { mutableStateOf<String?>(null) }
    var tomorrowMoveError by remember(state.tomorrow?.id) { mutableStateOf<String?>(null) }
    var tomorrowSwitchId by remember(state.tomorrow?.id) { mutableStateOf<String?>(null) }
    var carryDialog by remember { mutableStateOf(false) }
    var carryError by remember(state.tomorrow?.id) { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(LocalTime.now()) }
    val token = state.token
    val tomorrowToken = state.tomorrowToken
    val tomorrowLabel = if (state.tomorrow == null) "Plan tomorrow"
        else "Tomorrow is planned · ${state.tomorrowBlocks.size} ${if (state.tomorrowBlocks.size == 1) "activity" else "activities"}"
    LaunchedEffect(token, pendingQuickStart) {
        if (token != null && pendingQuickStart != null) {
            addInitialTitle = pendingQuickStart!!
            pendingQuickStart = null
            add = true
        }
    }
    val listState = rememberLazyListState()
    val collapsed by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 2 ||
                (listState.firstVisibleItemIndex == 2 && listState.firstVisibleItemScrollOffset > 150)
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { u -> scope.launch { snackbar.showSnackbar(Backup.export(context, u) ?: "Backup exported") } }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { u -> scope.launch { snackbar.showSnackbar(Backup.import(context, u) ?: "Backup imported") } }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun permissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && prefs.notifications) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    suspend fun syncCalendar() {
        repo.begin()
        val message = CalendarSync(context, app.database.todayDao()).sync()
        repo.refresh()
        snackbar.showSnackbar(message)
    }
    var syncTomorrowPending by remember { mutableStateOf(false) }
    suspend fun syncTomorrowCalendar() {
        repo.beginTomorrow()
        val message = CalendarSync(context, app.database.todayDao()).sync(repo.state.value.date.plusDays(1))
        repo.refresh()
        snackbar.showSnackbar(message)
    }
    fun calendarGranted() = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.all { it }) scope.launch { if (syncTomorrowPending) syncTomorrowCalendar() else syncCalendar() }
        else scope.launch { snackbar.showSnackbar("Calendar access is needed to sync.") }
    }
    fun syncCalendarIfAllowed(tomorrow: Boolean = false) {
        syncTomorrowPending = tomorrow
        if (calendarGranted()) scope.launch { if (tomorrow) syncTomorrowCalendar() else syncCalendar() }
        else calendarPermission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
    }
    fun perform(action: suspend () -> String?) { scope.launch { action()?.let { snackbar.showSnackbar(it) } } }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { repo.refresh() }
                TodayWidgetProvider.updateAll(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        repo.refresh()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = LocalTime.now()
                if (repo.state.value.date != LocalDate.now()) repo.refresh()
                delay(1000)
            }
        }
    }
    LaunchedEffect(notificationIntent) {
        repo.refresh()
        val current = repo.state.value
        if (notificationIntent?.getStringExtra("plan") == current.plan?.id &&
            notificationIntent?.getStringExtra("date") == current.date.toString()) {
            app.preferences.setMode(false)
            switchId = notificationIntent?.getStringExtra("block")
        }
        // A stale notification simply opens the current day.
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(title = { Text(when (destination) { 1 -> "Time Manager"; 2 -> "Guide"; else -> "Today" }) }, actions = {
                IconButton(onClick = { settings = true }) { Icon(Icons.Filled.Settings, contentDescription = "Preferences") }
            })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = destination == 0,
                    onClick = { navTouched = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress); destination = 0; scope.launch { app.preferences.setMode(false) } },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Rainbow.Orange, selectedTextColor = Rainbow.Orange, indicatorColor = Rainbow.Orange.copy(alpha = 0.15f)),
                    icon = { Icon(painterResource(R.drawable.ic_nav_today), contentDescription = null) }, label = { Text("Today") })
                NavigationBarItem(selected = prefs.timeManager,
                    onClick = { navTouched = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress); destination = 1; scope.launch { app.preferences.setMode(true) } },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Rainbow.Purple, selectedTextColor = Rainbow.Purple, indicatorColor = Rainbow.Purple.copy(alpha = 0.15f)),
                    icon = { Icon(painterResource(R.drawable.ic_nav_manager), contentDescription = null) }, label = { Text("Time Manager") })
                NavigationBarItem(selected = destination == 2,
                    onClick = { navTouched = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress); destination = 2; scope.launch { app.preferences.setMode(false) } },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Rainbow.Green, selectedTextColor = Rainbow.Green, indicatorColor = Rainbow.Green.copy(alpha = 0.15f)),
                    icon = { Icon(painterResource(R.drawable.ic_nav_guide), contentDescription = null) }, label = { Text("Guide") })
            }
        }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).pointerInput(Unit) {
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onHorizontalDrag = { _, amount -> total += amount },
                onDragEnd = {
                    val next = when {
                        total < -150 -> (destination + 1).coerceAtMost(2)
                        total > 150 -> (destination - 1).coerceAtLeast(0)
                        else -> destination
                    }
                    if (next != destination) {
                        navTouched = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        destination = next
                        scope.launch { app.preferences.setMode(next == 1) }
                    }
                },
                onDragCancel = {})
        }) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            if (destination == 0) item {
                val headerShape = RoundedCornerShape(16.dp)
                val gold = Color(0xFF9C8F3A)
                var headerShown by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { headerShown = true }
                val headerAlpha by animateFloatAsState(if (headerShown) 1f else 0f, tween(500), label = "headerAlpha")
                val headerOffset by animateFloatAsState(if (headerShown) 0f else 28f, tween(500), label = "headerOffset")
                val shimmerTransition = rememberInfiniteTransition(label = "headerShimmer")
                val shimmerPhase by shimmerTransition.animateFloat(0f, 1f,
                    infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart), label = "shimmerPhase")
                val pulseAlpha by shimmerTransition.animateFloat(0.35f, 1f,
                    infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse), label = "pulseAlpha")
                val clockRainbow = listOf(Rainbow.Green, Rainbow.Gold, Rainbow.Sky, Rainbow.Purple, Rainbow.Pink)
                Card(Modifier.fillMaxWidth().graphicsLayer { alpha = headerAlpha; translationY = headerOffset },
                    shape = headerShape, border = BorderStroke(2.dp, Brush.linearGradient(clockRainbow)),
                    colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
                    Box(Modifier.fillMaxWidth().clip(headerShape).background(
                        Brush.linearGradient(clockRainbow.map { it.copy(alpha = 0.16f) },
                            start = Offset.Zero, end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)))) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(8.dp).graphicsLayer { alpha = pulseAlpha }.background(MaterialTheme.colorScheme.primary, CircleShape))
                                    Crossfade(targetState = greeting(now.hour), label = "greeting") { text ->
                                        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Text(state.date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")), style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(now.format(DateTimeFormatter.ofPattern("HH:mm")),
                                    style = (if (prefs.timeManager) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium)
                                        .copy(brush = Brush.horizontalGradient(clockRainbow)),
                                    fontFamily = FontFamily.Monospace)
                                if (prefs.showSeconds) Text(now.format(DateTimeFormatter.ofPattern(":ss")),
                                    style = if (prefs.timeManager) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace,
                                    color = Rainbow.Purple, modifier = Modifier.padding(bottom = 5.dp))
                            }
                            val dayProgress by animateFloatAsState(now.toSecondOfDay() / 86400f, label = "dayProgress")
                            LinearProgressIndicator(progress = { dayProgress }, modifier = Modifier.fillMaxWidth().height(3.dp)
                                .semantics { contentDescription = "Progress through the day" },
                                color = Rainbow.Sky, trackColor = Rainbow.Sky.copy(alpha = 0.25f))
                            Text("${spanLabel((1440 - (now.hour * 60 + now.minute)).coerceAtLeast(0))} left today",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box(Modifier.matchParentSize().graphicsLayer {
                            translationX = (shimmerPhase * 2f - 1f) * 1600f
                        }.background(Brush.linearGradient(
                            colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.30f), Color.Transparent),
                            start = Offset.Zero, end = Offset(700f, 350f))))
                    }
                }
            }
            when {
                destination == 1 -> item {
                    TimeManagerScreen(app.timeManager, prefs.plusEntitled) { snackbar.showSnackbar(it) }
                }
                destination == 2 -> item { GuidePage() }
                !state.loaded -> item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                tomorrowOpen && tomorrowToken != null && state.tomorrow != null -> item {
                    TomorrowPage(plan = state.tomorrow!!, blocks = state.tomorrowBlocks,
                        carryCount = state.blocks.count { it.state == "UNFINISHED" || it.state == "UNSCHEDULED" },
                        onCarryOver = { carryDialog = true },
                        onSyncCalendar = { syncCalendarIfAllowed(tomorrow = true) },
                        onBack = { tomorrowOpen = false },
                        onTemplates = { templatesOpen = true },
                        onRoutines = { if (prefs.plusEntitled) routinesOpen = true else paywall = true },
                        onDraft = { text -> scope.launch { repo.draft(tomorrowToken, text) } },
                        onAddDraft = { perform { repo.addDraft(tomorrowToken, prefs.morningMinute) } },
                        onAdd = { tomorrowAdd = true },
                        checklist = { id -> repo.checklistItems(id) },
                        onBlockClick = { block -> tomorrowSwitchId = block.id; tomorrowMoveError = null },
                        onError = { scope.launch { snackbar.showSnackbar(it) } })
                }
                state.closed -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Spacer(Modifier.height(48.dp))
                        Text("Today is closed", style = MaterialTheme.typography.headlineLarge)
                        Text("Your day is done. Start fresh tomorrow.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.tomorrow != null) {
                            Text("Tomorrow is planned · ${state.tomorrowBlocks.size} " +
                                if (state.tomorrowBlocks.size == 1) "activity" else "activities",
                                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        TomorrowCtaButton(if (state.tomorrow == null) "Plan tomorrow" else "Review tomorrow's plan") {
                            scope.launch { if (repo.beginTomorrow() != null) tomorrowOpen = true }
                        }
                    }
                }
                overview && token != null -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        TextButton(onClick = { overview = false }) { Text("← Back to today") }
                        Overview(state, history, onClose = { mood ->
                            val planSnapshot = state.plan
                            val blocksSnapshot = state.blocks
                            scope.launch {
                                repo.close(token, mood)?.let { snackbar.showSnackbar(it); return@launch }
                                if (snackbar.showSnackbar("Day closed", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed && planSnapshot != null) {
                                    repo.reopen(token, planSnapshot, blocksSnapshot)?.let { snackbar.showSnackbar(it) }
                                }
                            }
                        })
                    }
                }
                state.plan == null -> item {
                    BlankDay(state.previousScore, tomorrowPlanned = state.tomorrow != null,
                        onPlan = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); scope.launch { repo.begin() } },
                        onPlanTomorrow = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            scope.launch { if (repo.beginTomorrow() != null) tomorrowOpen = true }
                        },
                        onQuickStart = { suggestion ->
                            pendingQuickStart = suggestion
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            scope.launch { repo.begin() }
                        })
                }
                state.plan?.active == false && token != null -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            PlanToolButton(Icons.Filled.Dashboard, Rainbow.Purple, "Today's overview") { overview = true }
                            PlanToolButton(Icons.Filled.ContentCopy, Rainbow.Teal, "Templates") { templatesOpen = true }
                            PlanToolButton(Icons.Filled.Repeat, Rainbow.Pink, "Routines") {
                                if (prefs.plusEntitled) routinesOpen = true else paywall = true
                            }
                        }
                        RainbowHeroCard {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Plan today", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                                PreviousScore(state.previousScore)
                                Text("Let's make every second count for you!", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        DraftEntry(state.plan!!, onDraft = { text -> scope.launch { repo.draft(token, text) } },
                            onAdd = { perform { repo.addDraft(token) } }, onError = { scope.launch { snackbar.showSnackbar(it) } })
                        Button(onClick = { add = true }, modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Rainbow.Sky, contentColor = Color.White)) { Text("Add activity with a time") }
                        ItineraryTimeline(state.blocks, now, { id -> repo.checklistItems(id) }) { block -> switchId = block.id; moveError = null }
                        OutlinedButton(onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            permissionIfNeeded()
                            scope.launch {
                                if (calendarGranted()) syncCalendar()
                                repo.activate(token)?.let { snackbar.showSnackbar(it) }
                            }
                        },
                            enabled = state.blocks.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Rainbow.Emerald),
                            border = BorderStroke(1.dp, Rainbow.Emerald)) { Text("Start today") }
                        if (state.blocks.isEmpty()) Text("Add at least one activity to start your day.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TomorrowCtaButton(tomorrowLabel) {
                            scope.launch { if (repo.beginTomorrow() != null) tomorrowOpen = true }
                        }
                    }
                }
                token != null -> {
                    val minute = now.hour * 60 + now.minute
                    val planned = state.blocks.filter { it.state == "PLANNED" }
                    val current = planned.firstOrNull { minute >= it.startMinute && minute < it.endMinute }
                    val next = planned.firstOrNull { it.startMinute > minute }
                    val freeGaps = DayRules.freeGaps(planned.map { it.startMinute until it.endMinute }, minute)
                        .filter { it.last - it.first + 1 >= 15 }
                    val freeMinutes = freeGaps.sumOf { it.last - it.first + 1 }
                    val unscheduledBlocks = state.blocks.filter { it.state == "UNSCHEDULED" }
                    val showFreePrompt = freeMinutes >= 20 && !freePromptDismissed
                    item {
                        RainbowHeroCard {
                            Text("Make room for today.", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            PlanToolButton(Icons.Filled.Dashboard, Rainbow.Purple, "Today's overview") { overview = true }
                            if (prefs.plusEntitled) {
                                PlanToolButton(Icons.Filled.Refresh, Rainbow.Orange, "Replan the rest of today") {
                                    scope.launch { replanPreview = repo.replanPreview(); replanDialog = true }
                                }
                            } else {
                                PlanToolButton(Icons.Filled.Refresh, Rainbow.Orange, "Replan — Plus") { paywall = true }
                            }
                            PlanToolButton(Icons.Filled.ContentCopy, Rainbow.Teal, "Templates") { templatesOpen = true }
                            PlanToolButton(Icons.Filled.Repeat, Rainbow.Pink, "Routines") {
                                if (prefs.plusEntitled) routinesOpen = true else paywall = true
                            }
                        }
                    }
                    stickyHeader {
                        NowNextCard(current, next, now, collapsed,
                            onAdd = { add = true },
                            onComplete = { block ->
                                scope.launch {
                                    val error = repo.setState(token, block.id, "COMPLETED")
                                    if (error != null) snackbar.showSnackbar(error)
                                    else if (snackbar.showSnackbar("Activity completed", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                                        repo.setState(token, block.id, "PLANNED")?.let { snackbar.showSnackbar(it) }
                                    }
                                }
                            },
                            onAdjust = { block -> switchId = block.id; moveError = null })
                    }
                    if (showFreePrompt) item {
                        FreeSpaceCard(freeMinutes = freeMinutes, unscheduledCount = unscheduledBlocks.size,
                            plusEntitled = prefs.plusEntitled,
                            onFit = {
                                if (prefs.plusEntitled) scope.launch {
                                    val preview = repo.unscheduledFitPreview()
                                    if (preview.placements.isEmpty()) snackbar.showSnackbar("No gap fits them — they stay unscheduled.")
                                    else { freeFitPreview = preview; freeFitDialog = true }
                                } else paywall = true
                            },
                            onAdd = { add = true },
                            onDismiss = { freePromptDismissed = true })
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.primary)
                                    Text("Today's itinerary", style = MaterialTheme.typography.titleLarge)
                                }
                                FilledTonalButton(onClick = { add = true },
                                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = Rainbow.Sky.copy(alpha = 0.18f), contentColor = Rainbow.Sky)) { Text("+ Add") }
                            }
                            ItineraryTimeline(state.blocks, now, { id -> repo.checklistItems(id) }) { block -> switchId = block.id; moveError = null }
                        }
                    }
                    item {
                        TomorrowCtaButton(tomorrowLabel) {
                            scope.launch { if (repo.beginTomorrow() != null) tomorrowOpen = true }
                        }
                    }
                }
            }
        }
        }
    }
    if (add && token != null) AddActivityDialog(state.blocks, if (state.plan?.active == true) now.hour * 60 + now.minute else 0,
        error = addError, initialTitle = addInitialTitle, onDismiss = { add = false; addError = null }, onAdd = { title, start, duration, fixed, items ->
        scope.launch {
            val (error, block) = repo.add(token, title, start, duration, fixed)
            if (error == null) {
                add = false; addError = null
                block?.let { b -> if (items.isNotEmpty()) repo.saveChecklistItems(b.id, items.map { it to true }) }
            } else addError = error
        }
    })
    // Templates and routines write into whichever day's draft is being edited.
    val dialogToken = if (tomorrowOpen) tomorrowToken else token
    val dialogDraft = (if (tomorrowOpen) state.tomorrow else state.plan)?.draft.orEmpty()
    val dialogBlocks = if (tomorrowOpen) state.tomorrowBlocks else state.blocks
    if (routinesOpen && dialogToken != null) RoutinesDialog(app.preferences, dialogBlocks.map { it.title },
        onInsert = { routine ->
            routinesOpen = false
            val combined = listOf(dialogDraft, routine.items.joinToString("\n"))
                .filter(String::isNotBlank).joinToString("\n")
            scope.launch { repo.draft(dialogToken, combined) }
        }, onDismiss = { routinesOpen = false })
    if (templatesOpen && dialogToken != null) TemplatesDialog(app.preferences, dialogDraft, dialogBlocks,
        onUse = { template ->
            templatesOpen = false
            val combined = listOf(dialogDraft, template).filter(String::isNotBlank).joinToString("\n")
            scope.launch { repo.draft(dialogToken, combined) }
        }, onDismiss = { templatesOpen = false })
    if (tomorrowAdd && tomorrowToken != null) AddActivityDialog(state.tomorrowBlocks, earliestStart = prefs.morningMinute,
        error = tomorrowAddError, onDismiss = { tomorrowAdd = false; tomorrowAddError = null },
        onAdd = { title, start, duration, fixed, items ->
            scope.launch {
                val (error, block) = repo.add(tomorrowToken, title, start, duration, fixed)
                if (error == null) {
                    tomorrowAdd = false; tomorrowAddError = null
                    block?.let { b -> if (items.isNotEmpty()) repo.saveChecklistItems(b.id, items.map { it to true }) }
                } else tomorrowAddError = error
            }
        })
    state.tomorrowBlocks.find { it.id == tomorrowSwitchId }?.let { block ->
        if (tomorrowToken != null) SwitchDialog(block, draft = true, error = tomorrowMoveError, repo = repo,
            backLabel = "Back to tomorrow",
            onDismiss = { tomorrowSwitchId = null; tomorrowMoveError = null },
            onComplete = { tomorrowSwitchId = null },
            onUnfinished = { tomorrowSwitchId = null },
            onRemove = {
                val snapshot = block
                tomorrowSwitchId = null
                scope.launch {
                    if (repo.remove(tomorrowToken, snapshot.id) == null &&
                        snackbar.showSnackbar("Activity removed", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                        repo.restore(tomorrowToken, snapshot)?.let { snackbar.showSnackbar(it) }
                    }
                }
            },
            onMove = { duration ->
                val previous = block
                scope.launch {
                    val result = repo.reschedule(tomorrowToken, block.id, duration)
                    if (result == null) {
                        tomorrowSwitchId = null; tomorrowMoveError = null
                        if (snackbar.showSnackbar("Activity rescheduled", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                            repo.restore(tomorrowToken, previous)?.let { snackbar.showSnackbar(it) }
                        }
                    } else tomorrowMoveError = result
                }
            })
    }
    state.blocks.find { it.id == switchId }?.let { block ->
        if (token != null && !state.closed) SwitchDialog(block, draft = state.plan?.active == false, error = moveError, repo = repo,
            onDismiss = { switchId = null; moveError = null },
            onComplete = { switchId = null; perform { repo.setState(token, block.id, "COMPLETED") } },
            onUnfinished = { switchId = null; perform { repo.setState(token, block.id, "UNFINISHED") } },
            onRemove = {
                val snapshot = block
                switchId = null
                scope.launch {
                    snapshot.externalId?.let { CalendarSync.deleteEvent(context, it) }
                    if (repo.remove(token, snapshot.id) == null &&
                        snackbar.showSnackbar("Activity removed", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                        // The linked calendar event was deleted, so restore as an unlinked block.
                        repo.restore(token, if (snapshot.externalId != null) snapshot.copy(externalId = null) else snapshot)
                            ?.let { snackbar.showSnackbar(it) }
                    }
                }
            },
            onMove = { duration ->
                val previous = block
                scope.launch {
                    val result = repo.reschedule(token, block.id, duration)
                    if (result == null) {
                        switchId = null; moveError = null
                        if (snackbar.showSnackbar("Activity rescheduled", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                            repo.restore(token, previous)?.let { snackbar.showSnackbar(it) }
                        }
                    } else moveError = result
                }
            })
    }
    if (carryDialog && tomorrowToken != null) {
        val candidates = state.blocks.filter { it.state == "UNFINISHED" || it.state == "UNSCHEDULED" }
        CarryOverDialog(candidates, state.tomorrowBlocks, morningMinute = prefs.morningMinute, error = carryError,
            onConfirm = { selections ->
                scope.launch {
                    val result = repo.carryOver(tomorrowToken, selections)
                    if (result == null) { carryDialog = false; carryError = null }
                    else carryError = result
                }
            },
            onDismiss = { carryDialog = false; carryError = null })
    }
    if (paywall) PaywallDialog(app, onDismiss = { paywall = false })
    if (replanDialog && replanPreview != null && token != null) {
        val preview = replanPreview!!
        ReplanDialog(preview,
            onConfirm = {
                val originals = state.blocks.filter { b ->
                    preview.moves.any { it.first.id == b.id } || preview.unscheduled.any { it.id == b.id }
                }
                scope.launch {
                    val error = repo.applyReplan(token,
                        preview.moves.map { it.first.id to it.second },
                        preview.unscheduled.map { it.id })
                    replanDialog = false
                    if (error == null) {
                        if (snackbar.showSnackbar("Day replanned", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                            originals.forEach { repo.restore(token, it) }
                        }
                    } else snackbar.showSnackbar(error)
                }
            },
            onDismiss = { replanDialog = false })
    }
    if (freeFitDialog && freeFitPreview != null && token != null) {
        val preview = freeFitPreview!!
        FreeFitDialog(preview,
            onConfirm = {
                val originals = state.blocks.filter { b -> preview.placements.any { it.first.id == b.id } }
                scope.launch {
                    val error = repo.applyReplan(token,
                        preview.placements.map { it.first.id to it.second },
                        preview.remaining.map { it.id })
                    freeFitDialog = false
                    if (error == null) {
                        if (snackbar.showSnackbar("Itinerary fixed in your free space", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                            originals.forEach { repo.restore(token, it) }
                        }
                    } else snackbar.showSnackbar(error)
                }
            },
            onDismiss = { freeFitDialog = false })
    }
    if (settings) PreferencesDialog(prefs, onDismiss = { settings = false }, onSyncCalendar = { syncCalendarIfAllowed() }, onPlus = { paywall = true },
        onExport = { exportLauncher.launch("todotoday-backup.json") }, onImport = { importLauncher.launch(arrayOf("application/json", "text/*")) }, onSave = {
        scope.launch {
            app.preferences.save(it)
            repo.refresh()
            settings = false
            if (it.notifications && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    })
}

@Composable
private fun GuideSection(title: String, icon: ImageVector, tint: Color, vararg lines: String) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = tint.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun GuidePage() {
    Text("Guide", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
    val sections = listOf(
        Triple("Plan your day", Icons.Filled.Edit, Rainbow.Sky) to listOf(
            "Each morning you get a prompt to plan. Type or dictate activities into the draft — one per line — and each gets a 30-minute flexible slot.",
            "Use Templates to save a draft and reuse it on another day.",
            "Add activity with a time places a fixed or flexible block at a chosen start time. Free slots are suggested automatically.",
            "The calendar tool drafts tomorrow's itinerary tonight — it quietly becomes today's plan at midnight.",
            "Inside Plan tomorrow you can carry over unfinished activities at times you choose, and sync tomorrow's calendar."),
        Triple("During the day", Icons.Filled.PlayArrow, Rainbow.Orange) to listOf(
            "The pinned card shows what is happening now and what is next, with live countdowns.",
            "Mark completed when you finish — you can undo from the snackbar. Adjust activity reschedules a flexible block into the next free slot.",
            "Fixed appointments keep their time; flexible activities can move."),
        Triple("Closing the day", Icons.Filled.Done, Rainbow.Emerald) to listOf(
            "Today's overview groups activities by status and shows your completion score, mood check-in, streak, and a 14-day history strip.",
            "Closing clears the itinerary; you can undo it from the snackbar."),
        Triple("Time Manager", Icons.Filled.Star, Rainbow.Purple) to listOf(
            "Plan your month across Monday–Sunday weeks. Add weekly goals with a measurable target, log progress, and assess each week.",
            "Each goal has equal weight and progress is capped at 100% per goal. Editing a goal clears that week's assessment."),
        Triple("Notifications & widget", Icons.Filled.Notifications, Rainbow.Pink) to listOf(
            "Preferences control the morning prompt, a reminder before each activity, an evening day summary, ticking seconds, and notifications.",
            "The home-screen widget shows your current or next activity with a live countdown."))
    sections.forEach { (section, lines) ->
        GuideSection(section.first, section.second, section.third, *lines.toTypedArray())
    }
}

@Composable
private fun PreviousScore(score: Int?) {
    if (score != null) Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
        Text("Yesterday’s completion · $score%", Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RainbowCtaButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val rainbow = listOf(Rainbow.Green, Rainbow.Gold, Rainbow.Sky, Rainbow.Purple, Rainbow.Pink)
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(50))
        .background(if (enabled) Brush.horizontalGradient(rainbow) else Brush.horizontalGradient(rainbow.map { it.copy(alpha = 0.35f) }))
        .clickable(enabled = enabled, onClick = onClick)
        .padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TomorrowCtaButton(text: String, onClick: () -> Unit) {
    // Theme primary keeps the button on the screen's color temperature in every mode.
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PlanToolButton(icon: ImageVector, tint: Color, description: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp),
        color = tint.copy(alpha = 0.14f), border = BorderStroke(1.dp, tint.copy(alpha = 0.40f)),
        modifier = Modifier.size(52.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun RainbowHeroCard(content: @Composable () -> Unit) {    val rainbow = listOf(Rainbow.Pink, Rainbow.Purple, Rainbow.Sky, Rainbow.Gold, Rainbow.Green)
    Card(border = BorderStroke(2.dp, Brush.linearGradient(rainbow)),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
        Box(Modifier.background(Brush.linearGradient(rainbow.map { it.copy(alpha = 0.10f) })).padding(20.dp)) {
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BlankDay(previousScore: Int?, tomorrowPlanned: Boolean, onPlan: () -> Unit, onPlanTomorrow: () -> Unit, onQuickStart: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Spacer(Modifier.height(16.dp))
        RainbowHeroCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(painterResource(R.drawable.illustration_plan), contentDescription = null, modifier = Modifier.size(80.dp), tint = Color.Unspecified)
                Text("One day.\nRoom for what matters.", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                PreviousScore(previousScore)
                Text("Let's make every second count for you!", style = MaterialTheme.typography.titleMedium)
            }
        }
        RainbowCtaButton("Plan today", onClick = onPlan)
        TomorrowCtaButton(if (tomorrowPlanned) "Tomorrow is planned — review it" else "Or get ahead: plan tomorrow", onPlanTomorrow)
        Text("A fresh itinerary, every morning.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Or start with something familiar:", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple("Work", "Team meeting", Rainbow.Sky),
                Triple("Gym", "Gym session", Rainbow.Orange),
                Triple("Shopping", "Grocery shopping", Rainbow.Green),
                Triple("Study", "Study session", Rainbow.Teal),
                Triple("Health", "Clinic visit", Rainbow.Pink),
                Triple("Cooking", "Cook dinner", Rainbow.WarmRed)
            ).forEach { (label, suggestion, color) ->
                Surface(onClick = { onQuickStart(suggestion) }, shape = RoundedCornerShape(50),
                    color = color.copy(alpha = 0.14f), border = BorderStroke(1.dp, color.copy(alpha = 0.5f))) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(8.dp).background(color, CircleShape))
                        Text(label, color = color, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TomorrowPage(plan: DailyPlan, blocks: List<ActivityBlock>,
                         carryCount: Int, onCarryOver: () -> Unit, onSyncCalendar: () -> Unit,
                         onBack: () -> Unit, onTemplates: () -> Unit, onRoutines: () -> Unit,
                         onDraft: (String) -> Unit, onAddDraft: () -> Unit, onAdd: () -> Unit,
                         checklist: suspend (String) -> List<Pair<String, Boolean>>,
                         onBlockClick: (ActivityBlock) -> Unit, onError: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        TextButton(onClick = onBack) { Text("← Back to today") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            PlanToolButton(Icons.Filled.ContentCopy, Rainbow.Teal, "Templates") { onTemplates() }
            PlanToolButton(Icons.Filled.Repeat, Rainbow.Pink, "Routines") { onRoutines() }
        }
        RainbowHeroCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Plan tomorrow", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
                Text(runCatching { LocalDate.parse(plan.localDate) }.getOrNull()
                    ?.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")).orEmpty(),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Draft tomorrow's itinerary tonight — it becomes your day at midnight.",
                    style = MaterialTheme.typography.titleMedium)
            }
        }
        DraftEntry(plan, prompt = "What would you like to do tomorrow?",
            onDraft = onDraft, onAdd = onAddDraft, onError = onError)
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Rainbow.Sky, contentColor = Color.White)) { Text("Add activity with a time") }
        if (carryCount > 0) OutlinedButton(onClick = onCarryOver, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Rainbow.Pink),
            border = BorderStroke(1.dp, Rainbow.Pink.copy(alpha = 0.6f))) {
            Text("Carry over $carryCount unfinished ${if (carryCount == 1) "activity" else "activities"} from today")
        }
        OutlinedButton(onClick = onSyncCalendar, modifier = Modifier.fillMaxWidth()) { Text("Sync tomorrow's calendar") }
        ItineraryTimeline(blocks, LocalTime.MIDNIGHT, checklist, onBlockClick)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CarryOverDialog(candidates: List<ActivityBlock>, tomorrowBlocks: List<ActivityBlock>,
                            morningMinute: Int,
                            error: String?,
                            onConfirm: (List<Pair<String, Int>>) -> Unit, onDismiss: () -> Unit) {
    var selected by remember { mutableStateOf(candidates.map { it.id }.toSet()) }
    val times = remember {
        mutableStateMapOf<String, String>().apply {
            // Prefill with the original time, or the next free slot after the morning start if it clashes.
            val occupied = tomorrowBlocks.filter { it.state == "PLANNED" }
                .map { it.startMinute until it.endMinute }.toMutableList()
            candidates.forEach { block ->
                val start = if (occupied.none { block.startMinute <= it.last && block.endMinute > it.first }) block.startMinute
                    else DayRules.firstSlot(morningMinute, block.durationMinutes, occupied) ?: block.startMinute
                occupied += start until start + block.durationMinutes
                put(block.id, timeLabel(start))
            }
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Carry over to tomorrow") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Choose what carries over and when it starts. Checklists come along.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            candidates.forEach { block ->
                val checked = block.id in selected
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(checked = checked,
                        onCheckedChange = { selected = if (checked) selected - block.id else selected + block.id })
                    Column(Modifier.weight(1f)) {
                        Text(block.title, style = MaterialTheme.typography.titleSmall)
                        Text("${block.durationMinutes} min · was ${timeLabel(block.startMinute)} today",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedTextField(times[block.id].orEmpty(), { times[block.id] = it },
                        label = { Text("Start") }, singleLine = true, enabled = checked,
                        modifier = Modifier.width(96.dp))
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton(onClick = {
            onConfirm(selected.toList().map { it to (parseTime(times[it].orEmpty()) ?: -1) })
        }, enabled = selected.isNotEmpty() && selected.all { parseTime(times[it].orEmpty()) != null },
            colors = ButtonDefaults.textButtonColors(contentColor = Rainbow.Green)) { Text("Carry over") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftEntry(plan: DailyPlan, prompt: String = "What would you like to do today?",
                      onDraft: (String) -> Unit, onAdd: () -> Unit, onError: (String) -> Unit) {
    var draftText by remember(plan.id) { mutableStateOf(plan.draft) }
    LaunchedEffect(plan.draft) { if (plan.draft.isEmpty()) draftText = "" }
    fun update(text: String) { draftText = text; onDraft(text) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (draftText.isNotBlank()) {
            Text(draftText, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("One activity per line. Each starts with 30 minutes; you can adjust the time.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VoiceInputButton(label = "Dictate activities", prompt = prompt,
                containerColor = Color(0xFF2263A5), contentColor = Color.White,
                onResult = { update(listOf(draftText, it).filter(String::isNotBlank).joinToString("\n")) },
                onUnavailable = { onError("Dictation is unavailable. You can type your itinerary.") })
            TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                tooltip = { PlainTooltip { Text("Add to itinerary") } }, state = rememberTooltipState()) {
                FilledIconButton(onClick = onAdd, enabled = draftText.isNotBlank(), modifier = Modifier.size(52.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary)) {
                    Icon(painterResource(R.drawable.ic_playlist_add), contentDescription = "Add to itinerary", modifier = Modifier.size(28.dp))
                }
            }
        }
    }
}

private fun status(block: ActivityBlock, now: LocalTime): String = when (block.state) {
    "COMPLETED" -> "Completed"
    "UNFINISHED" -> "Unfinished"
    "UNSCHEDULED" -> "Unscheduled"
    else -> if (block.endMinute <= now.hour * 60 + now.minute) "Missed" else "Scheduled"
}

private fun isCurrent(block: ActivityBlock, now: LocalTime): Boolean {
    val minute = now.hour * 60 + now.minute
    return block.state == "PLANNED" && minute >= block.startMinute && minute < block.endMinute
}

@Composable
private fun blockAccent(block: ActivityBlock, now: LocalTime): Color {
    val scheme = MaterialTheme.colorScheme
    return when {
        block.state == "COMPLETED" -> Rainbow.Emerald
        isCurrent(block, now) -> scheme.primary
        status(block, now) == "Missed" -> Rainbow.Coral
        block.state == "UNSCHEDULED" -> Rainbow.Amber
        block.state == "PLANNED" -> scheme.outline
        else -> scheme.onSurfaceVariant
    }
}

private val entryColors = listOf(
    Rainbow.Coral, Rainbow.Orange, Rainbow.Gold, Rainbow.Green,
    Rainbow.Sky, Rainbow.Purple, Rainbow.Pink
)

@Composable
private fun ItineraryTimeline(blocks: List<ActivityBlock>, now: LocalTime,
                              checklist: suspend (String) -> List<Pair<String, Boolean>>,
                              onBlockClick: (ActivityBlock) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().drawBehind {
        val x = 20.dp.toPx()
        drawLine(scheme.outlineVariant, Offset(x, 20.dp.toPx()), Offset(x, size.height), strokeWidth = 2.dp.toPx())
    }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        blocks.forEachIndexed { index, block ->
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.width(40.dp), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.padding(top = 22.dp).size(10.dp)
                        .background(blockAccent(block, now), CircleShape)
                        .border(2.dp, scheme.background, CircleShape))
                }
                Box(Modifier.weight(1f)) {
                    BlockCard(block, now, Rainbow.categoryColor(block.title), checklist) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onBlockClick(block)
                    }
                }
            }
            val following = blocks.getOrNull(index + 1)
            if (following != null && following.startMinute > block.endMinute) {
                Text("${timeLabel(block.endMinute)}–${timeLabel(following.startMinute)} · ${following.startMinute - block.endMinute} min breathing room",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 40.dp))
            }
        }
    }
}

@Composable
private fun BlockCard(block: ActivityBlock, now: LocalTime, tint: Color,
                      checklist: suspend (String) -> List<Pair<String, Boolean>>, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = blockAccent(block, now)
    val completed = block.state == "COMPLETED"
    var items by remember(block.id) { mutableStateOf<List<Pair<String, Boolean>>?>(null) }
    LaunchedEffect(block.id) { items = checklist(block.id) }
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth().alpha(if (completed) 0.65f else 1f),
        colors = CardDefaults.outlinedCardColors(containerColor = tint.copy(alpha = 0.15f))) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.width(58.dp)) {
                Text(timeLabel(block.startMinute), fontWeight = FontWeight.SemiBold)
                Text("${block.durationMinutes} min", style = MaterialTheme.typography.bodySmall)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(block.title, style = MaterialTheme.typography.titleMedium)
                val st = status(block, now)
                Text("${if (block.fixed) "Fixed" else "Flexible"} · $st", style = MaterialTheme.typography.bodySmall,
                    color = if (st == "Scheduled" || st == "Unfinished") scheme.onSurfaceVariant else Rainbow.statusColor(st))
                items?.takeIf { it.isNotEmpty() }?.let { list ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        list.forEach { (name, checked) ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (checked) Icon(Icons.Filled.CheckCircle, contentDescription = null,
                                    tint = accent, modifier = Modifier.size(14.dp))
                                else Box(Modifier.size(10.dp).border(1.5.dp, scheme.onSurfaceVariant, CircleShape))
                                Text(name, style = MaterialTheme.typography.bodySmall,
                                    color = if (checked) scheme.onSurface else scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowNextCard(current: ActivityBlock?, next: ActivityBlock?, now: LocalTime,
                         collapsed: Boolean,
                         onAdd: () -> Unit,
                         onComplete: (ActivityBlock) -> Unit, onAdjust: (ActivityBlock) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val minute = now.hour * 60 + now.minute
    val deepOlive = Color(0xFF37431F)
    val offWhite = Color(0xFFFAF7EA)
    val mutedOlive = Color(0xFFB7C19B)
    val accent = Color(0xFFC9D68D)
    val seconds = current?.let { it.endMinute * 60 - now.toSecondOfDay() } ?: 0
    val remainingMin = ((seconds + 59) / 60).coerceAtLeast(0)
    val freeMin = next?.let { (it.startMinute - minute).coerceAtLeast(0) } ?: (1440 - minute).coerceAtLeast(0)
    val nextLabel = next?.let { "${timeLabel(it.startMinute)} · ${it.title}" } ?: "No more scheduled activities"
    Card(Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = deepOlive)) {
        if (collapsed) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (current != null) {
                    Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, color = offWhite,
                        modifier = Modifier.weight(1f, fill = false))
                    Text("· ${remainingMin}m left", maxLines = 1,
                        style = MaterialTheme.typography.bodyMedium, color = mutedOlive)
                    next?.let {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                            tint = mutedOlive, modifier = Modifier.size(18.dp))
                        Text("${timeLabel(it.startMinute)} · ${it.title}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = mutedOlive, modifier = Modifier.weight(1f))
                    }
                } else {
                    Text("${spanLabel(freeMin)} free", maxLines = 1,
                        style = MaterialTheme.typography.bodyMedium, color = accent, modifier = Modifier.weight(1f, fill = false))
                    next?.let {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                            tint = mutedOlive, modifier = Modifier.size(18.dp))
                        Text("${timeLabel(it.startMinute)} · ${it.title}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = mutedOlive, modifier = Modifier.weight(1f))
                    }
                    TextButton(onClick = onAdd, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("Add", color = offWhite)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(8.dp).background(accent, CircleShape))
                    Text("NOW", style = MaterialTheme.typography.labelLarge, color = mutedOlive)
                }
                Text(current?.title ?: "A little breathing room", style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold, color = offWhite)
                if (current != null) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${seconds / 60}m ${"%02d".format(seconds % 60)}s", style = MaterialTheme.typography.titleLarge,
                            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = offWhite)
                        Text("remaining", style = MaterialTheme.typography.bodyMedium, color = mutedOlive,
                            modifier = Modifier.padding(bottom = 2.dp))
                    }
                    val activityProgress by animateFloatAsState(
                        (1f - seconds.toFloat() / (current.durationMinutes * 60)).coerceIn(0f, 1f), label = "activityProgress")
                    LinearProgressIndicator(progress = { activityProgress },
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                            .semantics { contentDescription = "Activity progress" },
                        color = accent, trackColor = deepOlive)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onComplete(current)
                        }, colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = deepOlive)) {
                            Text("Mark completed")
                        }
                        TextButton(onClick = { onAdjust(current) }) { Text("Adjust", color = offWhite) }
                    }
                } else {
                    Text("${spanLabel(freeMin)} free", style = MaterialTheme.typography.titleMedium, color = accent)
                    Text(if (next != null) "until ${timeLabel(next.startMinute)}" else "until the end of the day",
                        style = MaterialTheme.typography.bodyMedium, color = mutedOlive)
                    OutlinedButton(onClick = onAdd,
                        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = offWhite)) {
                        Text("Add activity")
                    }
                }
                HorizontalDivider(color = offWhite.copy(alpha = 0.2f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("NEXT", style = MaterialTheme.typography.labelMedium, color = mutedOlive)
                    Text(nextLabel, style = MaterialTheme.typography.bodyMedium, color = offWhite.copy(alpha = 0.8f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ScoreDonut(percent: Int?) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val arcColor = MaterialTheme.colorScheme.primary
    Box(Modifier.size(88.dp).semantics { contentDescription = "Completion score ${percent?.let { "$it%" } ?: "none"}" },
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 10.dp.toPx()
            drawArc(trackColor, -90f, 360f, false, style = Stroke(stroke))
            if (percent != null) drawArc(arcColor, -90f, 360f * percent / 100f, false, style = Stroke(stroke))
        }
        Text(percent?.let { "$it%" } ?: "—", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Overview(state: TodayState, history: List<ClosureRecord>, onClose: (Int?) -> Unit) {
    Text("Today's overview", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
    Text("Take a moment to reflect on your plan.")
    val now = LocalTime.now()
    listOf("Completed", "Unfinished", "Missed", "Scheduled").forEach { group ->
        val blocks = state.blocks.filter { status(it, now) == group }
        Text("$group · ${blocks.size}", style = MaterialTheme.typography.titleMedium)
        blocks.forEach { Text("${timeLabel(it.startMinute)}  ${it.title}", style = MaterialTheme.typography.bodyMedium) }
    }
    HorizontalDivider()
    val completed = state.blocks.count { it.state == "COMPLETED" }
    val score = PlannerRules.completion(completed, state.blocks.size)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Completion score", style = MaterialTheme.typography.titleLarge)
    }
    ScoreDonut(score)
    val scoreProgress by animateFloatAsState((score ?: 0) / 100f, label = "scoreProgress")
    LinearProgressIndicator(progress = { scoreProgress }, modifier = Modifier.fillMaxWidth()
        .semantics { contentDescription = "Completion progress" })
    Text("$completed of ${state.blocks.size} activities completed. Unfinished and missed activities count as incomplete.")

    var mood by remember { mutableIntStateOf(0) }
    Text("How was today? (optional)", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Rough", "Okay", "Good", "Great", "Amazing").forEachIndexed { index, label ->
            FilterChip(selected = mood == index + 1, onClick = { mood = if (mood == index + 1) 0 else index + 1 }, label = { Text(label) })
        }
    }

    val closedDays = remember(history) {
        history.mapNotNull { runCatching { LocalDate.parse(it.localDate) }.getOrNull() }.toSet()
    }
    val streak = DayRules.streak(closedDays, state.date)
    if (streak > 0) Text("$streak-day streak", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    val byDate = remember(history) { history.associateBy { it.localDate } }
    Text("Last 14 days", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        (0 until 14).map { state.date.minusDays((13 - it).toLong()) }.forEach { day ->
            val record = byDate[day.toString()]
            val percent = record?.percent
            val color = when {
                record == null -> MaterialTheme.colorScheme.surfaceContainerHighest
                percent == null -> MaterialTheme.colorScheme.surfaceContainerHigh
                else -> Color(0xFF43A047).copy(alpha = (0.2f + 0.8f * percent / 100f).coerceIn(0.2f, 1f))
            }
            Box(Modifier.size(16.dp).background(color, RoundedCornerShape(4.dp))
                .semantics { contentDescription = "${day}: ${percent?.let { "$it%" } ?: "no record"}" })
        }
    }

    Text("Closing clears today's itinerary. Weekly goals remain in Time Manager.", style = MaterialTheme.typography.bodySmall)
    Button(onClick = { onClose(if (mood == 0) null else mood) }, modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = Rainbow.Emerald, contentColor = Color.White)) { Text("Save and close today") }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun AddActivityDialog(blocks: List<ActivityBlock>, earliestStart: Int, error: String?, initialTitle: String = "", onDismiss: () -> Unit, onAdd: (String, Int, Int, Boolean, List<String>) -> Unit) {
    var title by remember { mutableStateOf(initialTitle) }
    var time by remember { mutableStateOf(timeLabel((LocalTime.now().hour * 60 + LocalTime.now().minute + 1).coerceAtMost(1439))) }
    var duration by remember { mutableIntStateOf(30) }
    var durationMenu by remember { mutableStateOf(false) }
    var fixed by remember { mutableStateOf(true) }
    var showPicker by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    val detected = checklistCategory(title)
    var checkItems by remember(detected) { mutableStateOf(detected?.map { it to false }) }
    var checkNew by remember { mutableStateOf("") }
    var entryItems by remember { mutableStateOf<List<String>>(emptyList()) }
    fun addDialogItem(raw: String) {
        val name = raw.trim()
        val items = checkItems ?: return
        if (name.isEmpty() || items.any { it.first.equals(name, ignoreCase = true) }) return
        checkItems = items + (name to true); checkNew = ""
    }
    val start = parseTime(time)
    val occupied = blocks.filter { it.state == "PLANNED" }.map { it.startMinute until it.endMinute }.sortedBy { it.first }
    val gaps = mutableListOf<IntRange>()
    var cursor = earliestStart.coerceIn(0, 1440)
    for (range in occupied) {
        if (range.first > cursor) gaps += cursor until minOf(range.first, 1440)
        cursor = maxOf(cursor, range.last + 1)
    }
    if (cursor < 1440) gaps += cursor until 1440
    val suggestions = gaps.filter { it.last - it.first + 1 >= 30 }.take(3).map { it.first }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add activity") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title, { title = it; voiceError = null }, label = { Text("Activity") }, singleLine = true,
                trailingIcon = {
                    VoiceInputButton(label = "Dictate activity", prompt = "What activity would you like to add?",
                        onResult = { spoken -> title = listOf(title, spoken).filter(String::isNotBlank).joinToString(" "); voiceError = null },
                        onUnavailable = { voiceError = "Dictation is unavailable. You can type the activity name." })
                })
            if (detected != null) {
                Text("Checklist", style = MaterialTheme.typography.titleSmall)
                checkItems?.forEachIndexed { index, (name, checked) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = checked, onCheckedChange = { value ->
                            checkItems = checkItems!!.toMutableList().also { it[index] = name to value }
                        })
                        Text(name, modifier = Modifier.weight(1f))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(checkNew, { checkNew = it }, label = { Text("Add your own item") }, singleLine = true,
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = { addDialogItem(checkNew) }, enabled = checkNew.isNotBlank()) {
                        Icon(Icons.Filled.Add, contentDescription = "Add item")
                    }
                }
                OutlinedButton(onClick = {
                    entryItems = checkItems!!.filter { it.second }.map { it.first }
                }, enabled = checkItems?.any { it.second } == true, modifier = Modifier.fillMaxWidth()) { Text("Save checklist") }
                if (entryItems.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Will be added to the itinerary:", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        entryItems.forEach { Text("· $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            OutlinedTextField(time, { time = it }, label = { Text("Start · HH:mm") }, singleLine = true)
            TextButton(onClick = { showPicker = true }) { Text("Pick a time") }
            if (suggestions.isNotEmpty()) {
                Text("Free slots", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestions.forEach { slot ->
                        FilterChip(selected = time == timeLabel(slot), onClick = { time = timeLabel(slot) }, label = { Text(timeLabel(slot)) })
                    }
                }
            }
            Box {
                OutlinedButton(onClick = { durationMenu = true }, modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))) {
                    Text("Duration · $duration min")
                }
                DropdownMenu(expanded = durationMenu, onDismissRequest = { durationMenu = false }) {
                    listOf(15, 30, 45, 60, 90, 120, 180, 240).forEach { value ->
                        DropdownMenuItem(text = { Text("$value min") }, onClick = { duration = value; durationMenu = false })
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Fixed appointment", Modifier.padding(top = 12.dp)); Switch(fixed, { fixed = it })
            }
            Text(if (fixed) "Keep this appointment at its chosen time." else "Move this activity to a free slot if needed.", style = MaterialTheme.typography.bodySmall)
            voiceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton(onClick = {
            onAdd(title, start!!, duration, fixed, checkItems?.filter { it.second }?.map { it.first } ?: emptyList())
        }, enabled = title.isNotBlank() && start != null && start + duration <= 1440,
            colors = ButtonDefaults.textButtonColors(contentColor = Rainbow.Green)) { Text("Add") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
    if (showPicker) {
        val pickerState = rememberTimePickerState(
            initialHour = (start ?: LocalTime.now().hour * 60 + LocalTime.now().minute) / 60,
            initialMinute = (start ?: LocalTime.now().hour * 60 + LocalTime.now().minute) % 60)
        AlertDialog(onDismissRequest = { showPicker = false }, confirmButton = {
            TextButton(onClick = {
                time = "%02d:%02d".format(pickerState.hour, pickerState.minute)
                showPicker = false
            }) { Text("OK") }
        }, dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancel") } },
            text = { TimePicker(state = pickerState) })
    }
}

private fun checklistCategory(title: String): List<String>? = when {
    Regex("(?i)shop|grocer|market").containsMatchIn(title) ->
        listOf("Milk", "Bread", "Eggs", "Fruit", "Vegetables", "Chicken", "Rice", "Pasta", "Soap", "Shampoo")
    Regex("(?i)gym|workout|exercise|run|hike").containsMatchIn(title) ->
        listOf("Gym bag", "Water bottle", "Towel", "Sneakers", "Deodorant", "Keys", "Lock")
    Regex("(?i)flight|travel|trip|airport|holiday").containsMatchIn(title) ->
        listOf("Passport", "Tickets", "Charger", "Adapter", "Medication", "Snacks", "Umbrella")
    Regex("(?i)office|work|meeting|presentation").containsMatchIn(title) ->
        listOf("Laptop", "Charger", "Notebook", "Water bottle", "Badge", "Keys")
    else -> null
}

private fun checklistPresets(title: String): List<String> = checklistCategory(title)
    ?: listOf("Water", "Snack", "Keys", "Phone", "Wallet", "Charger", "Bag", "Umbrella")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwitchDialog(block: ActivityBlock, draft: Boolean, error: String?, repo: TodayRepository,
                         backLabel: String = "Back to today",
                         onDismiss: () -> Unit, onComplete: () -> Unit,
                         onUnfinished: () -> Unit, onRemove: () -> Unit, onMove: (Int) -> Unit) {
    var duration by remember(block.id) { mutableStateOf(block.durationMinutes.toString()) }
    val scope = rememberCoroutineScope()
    var checkItems by remember(block.id) { mutableStateOf<List<Pair<String, Boolean>>?>(null) }
    var checkNew by remember(block.id) { mutableStateOf("") }
    LaunchedEffect(block.id) { checkItems = repo.checklistItems(block.id) }
    fun addCheckItem(raw: String) {
        val name = raw.trim()
        val items = checkItems ?: return
        if (name.isEmpty() || items.any { it.first.equals(name, ignoreCase = true) }) return
        val updated = items + (name to true)
        checkItems = updated; checkNew = ""
        scope.launch { repo.saveChecklistItems(block.id, updated) }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(block.title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${timeLabel(block.startMinute)}–${timeLabel(block.endMinute)} · ${if (block.fixed) "Fixed appointment" else "Flexible activity"}")
            if (checkItems != null) {
                Text("Checklist", style = MaterialTheme.typography.titleSmall)
                if (checkItems!!.isEmpty()) Text("No items yet — add what you need.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                checkItems!!.forEachIndexed { index, (name, checked) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = checked, onCheckedChange = { value ->
                            val updated = checkItems!!.toMutableList().also { it[index] = name to value }
                            checkItems = updated
                            scope.launch { repo.saveChecklistItems(block.id, updated) }
                        })
                        Text(name, modifier = Modifier.weight(1f), maxLines = 2)
                        IconButton(onClick = {
                            val updated = checkItems!!.filterIndexed { i, _ -> i != index }
                            checkItems = updated
                            scope.launch { repo.saveChecklistItems(block.id, updated) }
                        }) { Icon(Icons.Filled.Clear, contentDescription = "Remove item", modifier = Modifier.size(18.dp)) }
                    }
                }
                val presets = checklistPresets(block.title)
                    .filter { p -> checkItems!!.none { it.first.equals(p, ignoreCase = true) } }
                if (presets.isNotEmpty()) {
                    Text("Suggestions", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { preset ->
                            FilterChip(selected = false, onClick = { addCheckItem(preset) }, label = { Text(preset) })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(checkNew, { checkNew = it }, label = { Text("Add your own item") }, singleLine = true,
                        modifier = Modifier.weight(1f))
                    IconButton(onClick = { addCheckItem(checkNew) }, enabled = checkNew.isNotBlank()) {
                        Icon(Icons.Filled.Add, contentDescription = "Add item")
                    }
                }
            }
            OutlinedTextField(duration, { duration = it }, label = { Text("Time needed · minutes") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedButton(onClick = { duration.toIntOrNull()?.let(onMove) }, enabled = (duration.toIntOrNull() ?: 0) > 0) {
                Text(if (block.fixed) "Move to a free slot" else "Find next free slot today")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (!draft) {
                Button(onClick = onComplete, modifier = Modifier.fillMaxWidth()) { Text("Mark completed") }
                OutlinedButton(onClick = onUnfinished, modifier = Modifier.fillMaxWidth()) { Text("Leave unfinished") }
            } else TextButton(onClick = onRemove) { Text("Remove activity") }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text(backLabel) } })
}

@Composable
private fun TemplatesDialog(prefs: Preferences, draft: String, blocks: List<ActivityBlock>, onUse: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<String>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { items = prefs.templates(); loaded = true }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Templates") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (draft.isNotBlank()) OutlinedButton(onClick = {
                scope.launch { prefs.addTemplate(draft); items = prefs.templates() }
            }) { Text("Save draft as template") }
            if (blocks.isNotEmpty()) OutlinedButton(onClick = {
                scope.launch {
                    prefs.addTemplate(blocks.joinToString("\n") { it.title })
                    items = prefs.templates()
                }
            }) { Text("Save today's plan as template") }
            if (loaded && items.isEmpty()) Text("No templates yet. Save your draft to reuse it on another day.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            items.forEachIndexed { index, template ->
                val lines = template.lines()
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(lines.first(), style = MaterialTheme.typography.titleSmall)
                    if (lines.size > 1) Text(lines.drop(1).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onUse(template) }) { Text("Use") }
                        TextButton(onClick = { scope.launch { prefs.removeTemplate(index); items = prefs.templates() } }) { Text("Delete") }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

@Composable
private fun PreferencesDialog(prefs: AppPreferences, onDismiss: () -> Unit, onSyncCalendar: () -> Unit, onPlus: () -> Unit, onExport: () -> Unit, onImport: () -> Unit, onSave: (AppPreferences) -> Unit) {
    var time by remember { mutableStateOf(timeLabel(prefs.morningMinute)) }
    var summary by remember { mutableStateOf(timeLabel(prefs.summaryMinute)) }
    var lead by remember { mutableStateOf(prefs.leadMinutes.toString()) }
    var notifications by remember { mutableStateOf(prefs.notifications) }
    var showSeconds by remember { mutableStateOf(prefs.showSeconds) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Preferences") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(time, { time = it }, label = { Text("Plan today prompt · HH:mm") }, singleLine = true)
            OutlinedTextField(summary, { summary = it }, label = { Text("Day summary · HH:mm") }, singleLine = true)
            OutlinedTextField(lead, { lead = it.filter(Char::isDigit).take(3) }, label = { Text("Remind before activity · minutes") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Notifications", Modifier.padding(top = 12.dp)); Switch(notifications, { notifications = it })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Show ticking seconds", Modifier.padding(top = 12.dp)); Switch(showSeconds, { showSeconds = it })
            }
            OutlinedButton(onClick = onPlus, modifier = Modifier.fillMaxWidth()) {
                Text(if (prefs.plusEntitled) "ToDo TODAY Plus · unlocked" else "ToDo TODAY Plus · unlock")
            }
            OutlinedButton(onClick = onSyncCalendar, modifier = Modifier.fillMaxWidth()) { Text("Sync with calendar") }
            Text("Imports today's events as fixed activities and pushes your plan back to the calendar.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onExport) { Text("Export backup") }
                OutlinedButton(onClick = onImport) { Text("Import backup") }
            }
            Text("Backup includes your plan, history, goals and settings. Import replaces current data.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("You can always plan today when you open the app.", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = {
        onSave(prefs.copy(morningMinute = parseTime(time)!!, summaryMinute = parseTime(summary)!!,
            leadMinutes = (lead.toIntOrNull() ?: prefs.leadMinutes).coerceIn(0, 120), notifications = notifications, showSeconds = showSeconds))
    }, enabled = parseTime(time) != null && parseTime(summary) != null && lead.toIntOrNull() != null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun PaywallDialog(app: TodayApplication, onDismiss: () -> Unit) {
    val entitled by app.billing.entitled.collectAsState()
    val price by app.billing.price.collectAsState()
    val status by app.billing.status.collectAsState()
    val context = LocalContext.current
    AlertDialog(onDismissRequest = onDismiss, title = { Text("ToDo TODAY Plus") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (entitled) {
                Text("Plus is unlocked — thank you!", style = MaterialTheme.typography.bodyLarge)
            } else {
                Text("Pay once · no account needed", style = MaterialTheme.typography.titleSmall)
                Text("• Replan a busy day in one tap\n• Routine packs\n• Wear OS tile & complication\n• Weekly review narrative\n• Backup & export",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            status?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = {
        if (entitled) TextButton(onClick = onDismiss) { Text("Done") }
        else TextButton(onClick = { (context as? Activity)?.let { app.billing.purchase(it) } }) {
            Text("Unlock Plus${price?.let { " · $it" } ?: ""}")
        }
    }, dismissButton = {
        Row {
            if (!entitled) TextButton(onClick = { app.scope.launch { app.billing.refreshOwnership() } }) { Text("Restore purchase") }
            TextButton(onClick = onDismiss) { Text("Not now") }
        }
    })
}

@Composable
private fun ReplanDialog(preview: ReplanPreview, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Replan the rest of today") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (preview.moves.isEmpty() && preview.unscheduled.isEmpty()) {
                Text("Nothing to move — every flexible activity already fits.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            preview.moves.forEach { (block, start) ->
                Text("• ${block.title} — ${timeLabel(start)} (was ${timeLabel(block.startMinute)})",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (preview.unscheduled.isNotEmpty()) {
                Text("Won't fit today:", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error)
                preview.unscheduled.forEach {
                    Text("• ${it.title}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("Fixed appointments keep their time.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = {
        TextButton(onClick = onConfirm,
            enabled = preview.moves.isNotEmpty() || preview.unscheduled.isNotEmpty()) { Text("Apply replan") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun FreeSpaceCard(freeMinutes: Int, unscheduledCount: Int, plusEntitled: Boolean,
    onFit: () -> Unit, onAdd: () -> Unit, onDismiss: () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Rainbow.Teal.copy(alpha = 0.10f)),
        border = BorderStroke(1.dp, Rainbow.Teal.copy(alpha = 0.40f))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Star, contentDescription = null, tint = Rainbow.Gold, modifier = Modifier.size(22.dp))
                Text("A little breathing room", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Text(
                if (unscheduledCount > 0)
                    "You've got about ${spanLabel(freeMinutes)} of open space today, and $unscheduledCount activit${if (unscheduledCount == 1) "y" else "ies"} didn't find a place. Want me to fit ${if (unscheduledCount == 1) "it" else "them"} in?"
                else
                    "You've got about ${spanLabel(freeMinutes)} of open space left today. Add something light, or simply enjoy the pause.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (unscheduledCount > 0) {
                    Button(onClick = onFit,
                        colors = ButtonDefaults.buttonColors(containerColor = Rainbow.Teal, contentColor = Color.White)) {
                        Text(if (plusEntitled) "Fit them in" else "Unlock Plus")
                    }
                } else {
                    Button(onClick = onAdd,
                        colors = ButtonDefaults.buttonColors(containerColor = Rainbow.Sky, contentColor = Color.White)) { Text("Add something") }
                }
                TextButton(onClick = onDismiss) { Text("Not now") }
            }
        }
    }
}

@Composable
private fun FreeFitDialog(preview: FreeFitPreview, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Use your free space") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            preview.placements.forEach { (block, start) ->
                Text("• ${block.title} — ${timeLabel(start)}", style = MaterialTheme.typography.bodySmall)
            }
            if (preview.remaining.isNotEmpty()) {
                Text("Still won't fit:", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                preview.remaining.forEach {
                    Text("• ${it.title}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("Nothing already planned will move.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = {
        TextButton(onClick = onConfirm, enabled = preview.placements.isNotEmpty()) { Text("Fit them in") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } })
}

@Composable
private fun RoutinesDialog(prefs: Preferences, blockTitles: List<String>, onInsert: (Routine) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<Routine>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { items = prefs.routines(); loaded = true }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Routine packs") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (blockTitles.isNotEmpty()) {
                OutlinedTextField(name, { name = it }, label = { Text("Routine name") }, singleLine = true)
                OutlinedButton(onClick = {
                    scope.launch { prefs.saveRoutine(name, blockTitles); items = prefs.routines(); name = "" }
                }, enabled = name.isNotBlank()) { Text("Save today's plan as routine") }
            }
            if (loaded && items.isEmpty()) Text("No routines yet. Save today's plan as a routine, then insert it on any day.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            items.forEachIndexed { index, routine ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(routine.name, style = MaterialTheme.typography.titleSmall)
                    Text(routine.items.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onInsert(routine) }) { Text("Insert into draft") }
                        TextButton(onClick = { scope.launch { prefs.removeRoutine(index); items = prefs.routines() } }) { Text("Delete") }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}
