package com.kosd.today.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import com.kosd.today.ui.theme.Rainbow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kosd.today.data.*
import com.kosd.today.domain.PlannerRules
import java.time.LocalDate
import java.time.YearMonth
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private fun quantity(value: Double) = java.text.DecimalFormat("0.##").format(value)

/** Plus weekly review narrative — a plain-language read on the week's goal attainment. */
private fun weeklyNarrative(goals: List<WeeklyGoal>, score: Int): String {
    if (goals.isEmpty()) return ""
    val reached = goals.count { it.actual >= it.target }
    val missed = goals.filter { it.actual < it.target }
    val strongest = goals.maxByOrNull { PlannerRules.attainment(listOf(it.actual to it.target)) ?: -1 }
    val parts = mutableListOf<String>()
    parts += if (score >= 80) "A strong week" else if (score >= 50) "A steady week" else "A tough week"
    parts += " — $reached of ${goals.size} targets reached (${score}%)."
    strongest?.let {
        val pct = PlannerRules.attainment(listOf(it.actual to it.target)) ?: 0
        parts += " Strongest: ${it.title} at $pct%."
    }
    if (missed.isNotEmpty()) {
        parts += " Watch: ${missed.joinToString(", ") { g -> "${g.title} (${PlannerRules.attainment(listOf(g.actual to g.target)) ?: 0}%)" }}."
    }
    return parts.joinToString("")
}

@Composable
fun TimeManagerScreen(repository: TimeManagerRepository, plus: Boolean, onError: suspend (String) -> Unit) {
    var monthText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(monthText)
    val weeks = remember(month) { PlannerRules.weeks(month) }
    var weekIndex by rememberSaveable(monthText) {
        mutableIntStateOf(weeks.indexOfFirst { LocalDate.now() in it.start..it.end }.coerceAtLeast(0))
    }
    val week = weeks[weekIndex.coerceIn(weeks.indices)]
    val key = week.start.toString()
    val goalsFlow = remember(key) { repository.goals(key) }
    val reviewFlow = remember(key) { repository.review(key) }
    // Keyed composition prevents displaying the previous week's flow snapshot while loading.
    key(key) {
        val goals by goalsFlow.collectAsState(initial = emptyList())
        val review by reviewFlow.collectAsState(initial = null)
        val scope = rememberCoroutineScope()
        var adding by remember { mutableStateOf(false) }
        var editing by remember { mutableStateOf<WeeklyGoal?>(null) }
        var deleting by remember { mutableStateOf<WeeklyGoal?>(null) }
        val headerShape = RoundedCornerShape(16.dp)
        var headerShown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { headerShown = true }
        val headerAlpha by animateFloatAsState(if (headerShown) 1f else 0f, tween(500), label = "headerAlpha")
        val headerOffset by animateFloatAsState(if (headerShown) 0f else 28f, tween(500), label = "headerOffset")
        val shimmerTransition = rememberInfiniteTransition(label = "headerShimmer")
        val shimmerPhase by shimmerTransition.animateFloat(0f, 1f,
            infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart), label = "shimmerPhase")
        val today = LocalDate.now()
        val isCurrentMonth = month == YearMonth.from(today)
        val monthProgress by animateFloatAsState(
            (if (isCurrentMonth) today.dayOfMonth.toFloat() / month.lengthOfMonth()
             else (week.start.dayOfMonth - 1).toFloat() / month.lengthOfMonth()).coerceIn(0f, 1f),
            label = "monthProgress")
        Card(Modifier.fillMaxWidth().graphicsLayer { alpha = headerAlpha; translationY = headerOffset },
            shape = headerShape,
            border = BorderStroke(2.dp, Brush.linearGradient(listOf(Rainbow.Green, Rainbow.Gold, Rainbow.Sky, Rainbow.Purple, Rainbow.Pink))),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
            Box(Modifier.fillMaxWidth().clip(headerShape).background(
                Brush.linearGradient(listOf(Rainbow.Green, Rainbow.Gold, Rainbow.Sky, Rainbow.Purple, Rainbow.Pink).map { it.copy(alpha = 0.10f) },
                    start = Offset.Zero, end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)))) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("TIME MANAGER", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 1.5.sp)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { monthText = month.minusMonths(1).toString() }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                        }
                        IconButton(onClick = { monthText = YearMonth.now().toString(); weekIndex = PlannerRules.weeks(YearMonth.now()).indexOfFirst { LocalDate.now() in it.start..it.end }.coerceAtLeast(0) }) {
                            Icon(Icons.Filled.DateRange, contentDescription = "This month", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { monthText = month.plusMonths(1).toString() }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                        }
                    }
                    Crossfade(targetState = month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), label = "month") { text ->
                        Text(text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    var weekMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { weekMenu = true }, modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, Rainbow.Purple.copy(alpha = 0.5f))) {
                            Text("Week ${weekIndex + 1} · ${week.start.format(DateTimeFormatter.ofPattern("d MMM"))} – ${week.end.format(DateTimeFormatter.ofPattern("d MMM"))}",
                                color = Rainbow.Purple)
                        }
                        DropdownMenu(expanded = weekMenu, onDismissRequest = { weekMenu = false }) {
                            weeks.forEachIndexed { index, item ->
                                DropdownMenuItem(text = { Text("Week ${index + 1} · ${item.start.dayOfMonth}–${item.end.dayOfMonth}") },
                                    onClick = { weekIndex = index; weekMenu = false })
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).background(if (review != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape))
                        Text(review?.let { "Week assessed · ${it.score}%" } ?: "Not assessed yet",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LinearProgressIndicator(progress = { monthProgress }, modifier = Modifier.fillMaxWidth().height(3.dp)
                        .semantics { contentDescription = "Progress through the month" },
                        color = Rainbow.Purple, trackColor = Color(0xFFD5C2DD))
                    Text(if (isCurrentMonth) "${month.lengthOfMonth() - today.dayOfMonth} days left this month" else "Week ${weekIndex + 1} of ${weeks.size}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box(Modifier.matchParentSize().graphicsLayer {
                    translationX = (shimmerPhase * 2f - 1f) * 1600f
                }.background(Brush.linearGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.30f), Color.Transparent),
                    start = Offset.Zero, end = Offset(700f, 350f))))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Weekly goals", style = MaterialTheme.typography.titleLarge)
            }
            TextButton(onClick = { adding = true }, colors = ButtonDefaults.textButtonColors(contentColor = Rainbow.Sky)) { Text("+ Goal") }
        }
        if (goals.isEmpty()) Text("No goals yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        goals.forEach { goal ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(goal.title, style = MaterialTheme.typography.titleMedium)
                    val score = PlannerRules.attainment(listOf(goal.actual to goal.target))!!
                    Text("${quantity(goal.actual)} / ${quantity(goal.target)} ${goal.unit} · $score%")
                    val goalProgress by animateFloatAsState((goal.actual / goal.target).coerceIn(0.0, 1.0).toFloat(), label = "goalProgress")
                    LinearProgressIndicator(progress = { goalProgress }, modifier = Modifier.fillMaxWidth())
                    Text(if (goal.actual >= goal.target) "Target reached" else "In progress", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { editing = goal }, colors = ButtonDefaults.textButtonColors(contentColor = Rainbow.Teal)) { Text("Update / edit") }
                        TextButton(onClick = { deleting = goal }, colors = ButtonDefaults.textButtonColors(contentColor = Rainbow.Coral)) { Text("Delete") }
                    }
                }
            }
        }
        Button(onClick = { scope.launch { repository.assess(key)?.let { onError(it) } } },
            enabled = goals.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Rainbow.Emerald, contentColor = Color.White)) { Text("Assess this week") }
        review?.let {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Weekly goal attainment", style = MaterialTheme.typography.titleMedium)
                    Text("${it.score}%", style = MaterialTheme.typography.displaySmall)
                    Text("${goals.count { goal -> goal.actual >= goal.target }} of ${goals.size} targets reached")
                    Text("Assessed ${Instant.ofEpochMilli(it.assessedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm"))}", style = MaterialTheme.typography.bodySmall)
                    if (plus) Text(weeklyNarrative(goals, it.score), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (adding || editing != null) GoalDialog(key, editing, repository,
            onDismiss = { adding = false; editing = null })
        deleting?.let { goal ->
            AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete this goal?") },
                text = { Text("${goal.title} and its recorded progress will be removed. You can reassess the remaining goals.") },
                confirmButton = { TextButton(onClick = { scope.launch { repository.delete(goal.id); deleting = null } }) { Text("Delete") } },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
        }
    }
}

@Composable
private fun GoalDialog(week: String, goal: WeeklyGoal?, repository: TimeManagerRepository, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(goal?.title ?: "") }
    var target by remember { mutableStateOf(goal?.target?.toString() ?: "") }
    var unit by remember { mutableStateOf(goal?.unit ?: "") }
    var actual by remember { mutableStateOf(goal?.actual?.toString() ?: "0") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val parsedTarget = target.toDoubleOrNull()
    val parsedActual = actual.toDoubleOrNull()
    val valid = title.isNotBlank() && unit.isNotBlank() && parsedTarget != null && parsedTarget.isFinite() && parsedTarget > 0 &&
        parsedActual != null && parsedActual.isFinite() && parsedActual >= 0
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, title = { Text(if (goal == null) "Add weekly goal" else "Update weekly goal") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text("Goal") }, modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    VoiceInputButton(label = "Dictate weekly goal", prompt = "What would you like to achieve this week?", enabled = !saving,
                        onResult = { spoken -> title = listOf(title, spoken).filter(String::isNotBlank).joinToString(" "); error = null },
                        onUnavailable = { error = "Dictation is unavailable. You can type your weekly goal." })
                }, supportingText = { Text("Type your goal or tap the microphone.") })
            OutlinedTextField(target, { target = it }, label = { Text("Target") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(unit, { unit = it }, label = { Text("Unit · chapters, sessions…") }, singleLine = true)
            OutlinedTextField(actual, { actual = it }, label = { Text("Achieved so far") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            Text("Use a positive target and zero or more achieved. For a one-off goal, use a target of 1.", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(enabled = valid && !saving, onClick = {
        saving = true
        scope.launch {
            try {
                error = repository.save(week, goal?.id, title, parsedTarget!!, unit, parsedActual!!)
                if (error == null) onDismiss()
            } finally { saving = false }
        }
    }) { Text("Save goal", color = Rainbow.Green) } }, dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel") } })
}
