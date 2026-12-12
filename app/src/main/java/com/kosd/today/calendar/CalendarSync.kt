package com.kosd.today.calendar

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import com.kosd.today.data.ActivityBlock
import com.kosd.today.data.TodayDao
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Two-way sync between today's itinerary blocks and the device calendar.
 * Blocks carry externalId = "<calendarId>:<eventId>" once linked.
 * Calendar -> app: new events become fixed blocks, changed events update blocks,
 * deleted events remove still-planned blocks.
 * App -> calendar: unlinked planned blocks are pushed as new events, and linked
 * blocks push title/time changes back to their event.
 */
class CalendarSync(private val context: Context, private val dao: TodayDao) {
    private val zone get() = ZoneId.systemDefault()

    private data class CalEvent(val eventId: Long, val calendarId: Long, val title: String,
                                val startMinute: Int, val duration: Int)

    suspend fun sync(day: LocalDate = LocalDate.now()): String = withContext(Dispatchers.IO) {
        val plan = dao.plan(day.toString()) ?: return@withContext "Plan your day first, then sync."
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val events = queryEvents(dayStart, dayEnd)
        val keys = events.map { "${it.calendarId}:${it.eventId}" }.toSet()

        var imported = 0
        var calendarUpdated = 0
        var removed = 0
        val byKey = dao.blocks(plan.id).filter { it.externalId != null }.associateBy { it.externalId!! }

        for (event in events) {
            val key = "${event.calendarId}:${event.eventId}"
            val existing = byKey[key]
            if (existing != null) {
                if (existing.state == "PLANNED" &&
                    (existing.startMinute != event.startMinute || existing.durationMinutes != event.duration || existing.title != event.title)) {
                    dao.putBlock(existing.copy(title = event.title, startMinute = event.startMinute,
                        durationMinutes = event.duration, fixed = true))
                    calendarUpdated++
                }
            } else {
                dao.putBlock(ActivityBlock(UUID.randomUUID().toString(), plan.id, event.title.ifBlank { "Calendar event" },
                    event.startMinute, event.duration, true, externalId = key))
                imported++
            }
        }
        dao.blocks(plan.id).filter { it.externalId != null && it.state == "PLANNED" && it.externalId !in keys }
            .forEach { dao.deleteBlock(it.id); removed++ }

        var pushed = 0
        var pushUpdated = 0
        val writable = writableCalendars()
        for (block in dao.blocks(plan.id).filter { it.state == "PLANNED" }) {
            if (block.externalId == null) {
                val created = insertEvent(writable, block, day)
                if (created != null) {
                    dao.putBlock(block.copy(externalId = created)); pushed++
                }
            } else {
                val parts = block.externalId!!.split(":")
                if (parts.size == 2 && updateEvent(parts[0].toLongOrNull(), parts[1].toLongOrNull(), block, day)) pushUpdated++
            }
        }
        "Calendar synced: $imported added, $calendarUpdated updated, $removed removed, $pushed pushed, $pushUpdated pushed updates."
    }

    private fun queryEvents(dayStart: Long, dayEnd: Long): List<CalEvent> {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(dayStart.toString()).appendPath(dayEnd.toString()).build()
        val projection = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY)
        val events = mutableListOf<CalEvent>()
        val cursor = context.contentResolver.query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")
            ?: return emptyList()
        cursor.use {
            val idCol = it.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
            val titleCol = it.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
            val beginCol = it.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
            val endCol = it.getColumnIndexOrThrow(CalendarContract.Instances.END)
            val allDayCol = it.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
            while (it.moveToNext()) {
                if (it.getInt(allDayCol) == 1) continue
                val begin = it.getLong(beginCol)
                val end = it.getLong(endCol)
                val startMinute = ((begin - dayStart) / 60000L).toInt().coerceIn(0, 1440)
                val endMinute = ((end - dayStart) / 60000L).toInt().coerceIn(0, 1440)
                val duration = endMinute - startMinute
                if (duration <= 0) continue
                events += CalEvent(it.getLong(idCol), -1, it.getString(titleCol) ?: "", startMinute, duration)
            }
        }
        return events.map { event -> event.copy(calendarId = calendarIdFor(event.eventId)) }
            .filter { it.calendarId >= 0 }
    }

    private fun calendarIdFor(eventId: Long): Long {
        val uri = CalendarContract.Events.CONTENT_URI
        val projection = arrayOf(CalendarContract.Events.CALENDAR_ID)
        val cursor = context.contentResolver.query(uri, projection,
            "${CalendarContract.Events._ID} = ?", arrayOf(eventId.toString()), null) ?: return -1
        cursor.use { return if (it.moveToFirst()) it.getLong(0) else -1 }
    }

    private fun writableCalendars(): List<Long> {
        val uri = CalendarContract.Calendars.CONTENT_URI
        val projection = arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL)
        val ids = mutableListOf<Long>()
        val cursor = context.contentResolver.query(uri, projection,
            "${CalendarContract.Calendars.VISIBLE} = 1", null,
            "${CalendarContract.Calendars.IS_PRIMARY} DESC") ?: return emptyList()
        cursor.use {
            val idCol = it.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
            val accessCol = it.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL)
            while (it.moveToNext()) {
                if (it.getInt(accessCol) < CalendarsAccessEditor) continue
                ids += it.getLong(idCol)
            }
        }
        return ids
    }

    private fun eventTimes(block: ActivityBlock, day: LocalDate): Pair<Long, Long> {
        val base = day.atStartOfDay(zone)
        return base.plusMinutes(block.startMinute.toLong()).toInstant().toEpochMilli() to
            base.plusMinutes(block.endMinute.toLong()).toInstant().toEpochMilli()
    }

    private fun insertEvent(calendars: List<Long>, block: ActivityBlock, day: LocalDate): String? {
        val (begin, end) = eventTimes(block, day)
        val values = ContentValues().apply {
            put(CalendarContract.Events.TITLE, block.title)
            put(CalendarContract.Events.DTSTART, begin)
            put(CalendarContract.Events.DTEND, end)
            put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
        }
        for (calendarId in calendars) {
            val withCalendar = ContentValues(values).apply { put(CalendarContract.Events.CALENDAR_ID, calendarId) }
            val uri = runCatching { context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, withCalendar) }.getOrNull()
            val id = uri?.lastPathSegment?.toLongOrNull()
            if (id != null) return "$calendarId:$id"
        }
        return null
    }

    private fun updateEvent(calendarId: Long?, eventId: Long?, block: ActivityBlock, day: LocalDate): Boolean {
        if (calendarId == null || eventId == null) return false
        val (begin, end) = eventTimes(block, day)
        val values = ContentValues().apply {
            put(CalendarContract.Events.TITLE, block.title)
            put(CalendarContract.Events.DTSTART, begin)
            put(CalendarContract.Events.DTEND, end)
            put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
        }
        val updated = context.contentResolver.update(CalendarContract.Events.CONTENT_URI, values,
            "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events._ID} = ?",
            arrayOf(calendarId.toString(), eventId.toString()))
        return updated > 0
    }

    companion object {
        // CALENDAR_ACCESS_LEVEL_EDITOR: contributors may add but not necessarily edit events.
        private const val CalendarsAccessEditor = 500

        /** Deletes the calendar event linked to a block (app-side removal propagation). */
        suspend fun deleteEvent(context: Context, externalId: String) = withContext(Dispatchers.IO) {
            val parts = externalId.split(":")
            if (parts.size == 2) {
                context.contentResolver.delete(CalendarContract.Events.CONTENT_URI,
                    "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events._ID} = ?",
                    arrayOf(parts[0], parts[1]))
            }
        }
    }
}
