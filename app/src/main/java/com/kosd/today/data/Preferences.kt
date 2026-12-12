package com.kosd.today.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.preferences by preferencesDataStore("today_preferences")

/** A named, reusable group of activities (Plus "routine pack"). */
data class Routine(val name: String, val items: List<String>)
data class AppPreferences(
    val morningMinute: Int = 8 * 60,
    val notifications: Boolean = true,
    val showSeconds: Boolean = true,
    val timeManager: Boolean = false,
    val leadMinutes: Int = 15,
    val summaryMinute: Int = 21 * 60,
    val templates: String = "[]",
    val plusEntitled: Boolean = false
)
class Preferences(context: Context) {
    private val store = context.preferences
    private val morning = intPreferencesKey("morning_minute")
    private val notifications = booleanPreferencesKey("notifications")
    private val seconds = booleanPreferencesKey("show_seconds")
    private val manager = booleanPreferencesKey("time_manager")
    private val lead = intPreferencesKey("lead_minutes")
    private val summary = intPreferencesKey("summary_minute")
    private val templatesKey = stringPreferencesKey("templates")
    private val plusKey = booleanPreferencesKey("plus_entitled")
    private val routinesKey = stringPreferencesKey("routines")
    val flow = store.data.map {
        AppPreferences(it[morning] ?: 480, it[notifications] ?: true, it[seconds] ?: true, it[manager] ?: false,
            it[lead] ?: 15, it[summary] ?: 21 * 60, it[templatesKey] ?: "[]", it[plusKey] ?: false)
    }
    suspend fun setMode(enabled: Boolean) { store.edit { it[manager] = enabled } }

    /** Cached Plus entitlement — survives offline use until Play is reachable again. */
    suspend fun setPlusEntitled(value: Boolean) { store.edit { it[plusKey] = value } }
    suspend fun save(value: AppPreferences) {
        require(value.morningMinute in 0..1439 && value.summaryMinute in 0..1439 && value.leadMinutes in 0..120)
        store.edit {
            it[morning] = value.morningMinute; it[notifications] = value.notifications; it[seconds] = value.showSeconds
            it[lead] = value.leadMinutes; it[summary] = value.summaryMinute
        }
    }

    suspend fun templates(): List<String> = runCatching {
        val array = JSONArray(flow.first().templates)
        (0 until array.length()).map { array.getString(it) }
    }.getOrDefault(emptyList())

    suspend fun addTemplate(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        store.edit { prefs ->
            val array = JSONArray(prefs[templatesKey] ?: "[]")
            array.put(trimmed)
            prefs[templatesKey] = array.toString()
        }
    }

    suspend fun routines(): List<Routine> = runCatching {
        val array = JSONArray(store.data.first()[routinesKey] ?: "[]")
        (0 until array.length()).map { i ->
            val obj = array.getJSONObject(i)
            val items = obj.getJSONArray("items")
            Routine(obj.getString("n"), (0 until items.length()).map { items.getString(it) })
        }
    }.getOrDefault(emptyList())

    suspend fun saveRoutine(name: String, items: List<String>) {
        val trimmed = name.trim()
        val clean = items.map(String::trim).filter(String::isNotEmpty)
        if (trimmed.isEmpty() || clean.isEmpty()) return
        store.edit { prefs ->
            val array = JSONArray(prefs[routinesKey] ?: "[]")
            array.put(JSONObject().put("n", trimmed).put("items", JSONArray(clean)))
            prefs[routinesKey] = array.toString()
        }
    }

    /** Restores settings/templates/routines from a backup. Plus entitlement is never touched. */
    suspend fun restoreBackup(value: AppPreferences, templates: List<String>, routines: List<Routine>) {
        store.edit {
            it[morning] = value.morningMinute; it[notifications] = value.notifications; it[seconds] = value.showSeconds
            it[manager] = value.timeManager; it[lead] = value.leadMinutes; it[summary] = value.summaryMinute
            it[templatesKey] = JSONArray(templates).toString()
            it[routinesKey] = JSONArray(routines.map { r ->
                JSONObject().put("n", r.name).put("items", JSONArray(r.items))
            }).toString()
        }
    }

    suspend fun removeRoutine(index: Int) {
        store.edit { prefs ->
            val array = JSONArray(prefs[routinesKey] ?: "[]")
            val kept = JSONArray()
            (0 until array.length()).filter { it != index }.forEach { kept.put(array.get(it)) }
            prefs[routinesKey] = kept.toString()
        }
    }

    suspend fun removeTemplate(index: Int) {
        store.edit { prefs ->
            val array = JSONArray(prefs[templatesKey] ?: "[]")
            val kept = JSONArray()
            (0 until array.length()).filter { it != index }.forEach { kept.put(array.getString(it)) }
            prefs[templatesKey] = kept.toString()
        }
    }

}
