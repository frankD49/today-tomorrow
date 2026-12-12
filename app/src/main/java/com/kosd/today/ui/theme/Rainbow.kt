package com.kosd.today.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Semantic rainbow palette: colors carry meaning instead of cycling by position.
 * Category colors are sticky per activity type, status colors follow the block's state.
 */
object Rainbow {
    val Emerald = Color(0xFF2E7D32)   // completed
    val Amber = Color(0xFFF9A825)     // unfinished
    val Coral = Color(0xFFE53935)     // missed / unscheduled
    val Sky = Color(0xFF1E88E5)       // work / meetings
    val Indigo = Color(0xFF3949AB)    // fixed appointments
    val Teal = Color(0xFF00897B)      // study / reading
    val Orange = Color(0xFFFB8C00)    // gym / exercise
    val Purple = Color(0xFF8E24AA)    // travel
    val Green = Color(0xFF43A047)     // shopping / groceries
    val Pink = Color(0xFFEC407A)      // health / care
    val Cyan = Color(0xFF00ACC1)      // cleaning / chores
    val WarmRed = Color(0xFFF4511E)   // cooking / meals
    val Gold = Color(0xFFFDD835)      // misc / fallback variety

    private val variety = listOf(Green, Orange, Gold, Sky, Purple, Pink, Teal)

    /** Sticky color for an activity category, detected from its title. */
    fun categoryColor(title: String): Color {
        val t = title.lowercase()
        return when {
            Regex("shop|grocer|market").containsMatchIn(t) -> Green
            Regex("gym|workout|exercise|run|hike|yoga").containsMatchIn(t) -> Orange
            Regex("flight|travel|trip|airport|holiday|pack").containsMatchIn(t) -> Purple
            Regex("office|work|meeting|presentation|call|standup").containsMatchIn(t) -> Sky
            Regex("study|read|learn|course|book|review").containsMatchIn(t) -> Teal
            Regex("cook|dinner|lunch|breakfast|meal|eat").containsMatchIn(t) -> WarmRed
            Regex("clean|tidy|laundry|wash|chore").containsMatchIn(t) -> Cyan
            Regex("doctor|clinic|health|med|therapy|dentist").containsMatchIn(t) -> Pink
            else -> variety[kotlin.math.abs(title.hashCode()) % variety.size]
        }
    }

    /** Color for a block's status label. */
    fun statusColor(status: String): Color = when (status) {
        "Completed" -> Emerald
        "Unfinished" -> Amber
        "Missed", "Unscheduled" -> Coral
        else -> Sky
    }
}
