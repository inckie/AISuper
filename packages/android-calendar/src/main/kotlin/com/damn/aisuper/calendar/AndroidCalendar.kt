package com.damn.aisuper.calendar

import android.Manifest
import android.content.Context
import android.provider.CalendarContract
import androidx.annotation.RequiresPermission
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
data class CalendarEvent(
    val id: String,
    val calendarId: String,
    val calendarName: String,
    val calendarColor: String,
    val accountName: String,
    val title: String,
    val description: String?,
    val location: String?,
    val startIso: String,
    val endIso: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val isAllDay: Boolean,
    val formattedDate: String,
    val formattedTime: String,
    val organizer: String,
    val responseStatus: String,
    val needsRsvp: Boolean,
    val meetLink: String?,
    val status: String
)

@Serializable
data class CalendarAccount(
    val name: String,
    val type: String,
    val calendarCount: Int,
    val calendarNames: List<String>,
    val color: String
)

/**
 * Stateless reads of the device calendar (`CalendarContract`), extracted from FluentOS so both apps can share it.
 * Consumers add this folder as a source dir. Calls block, and throw [SecurityException] without READ_CALENDAR.
 */
object AndroidCalendar {

    /** Accounts that own at least one visible calendar. */
    @RequiresPermission(Manifest.permission.READ_CALENDAR)
    fun accounts(context: Context): List<CalendarAccount> {
        val projection = arrayOf(
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR
        )
        val grouped = linkedMapOf<String, MutableList<Triple<String, String, String>>>()
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            "${CalendarContract.Calendars.VISIBLE}=1",
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val type = cursor.getString(1)?.trim().orEmpty()
                val name = cursor.getString(2)?.trim().orEmpty().ifBlank { "Calendar" }
                val account = cursor.getString(0)?.trim().orEmpty().ifBlank { name }
                grouped.getOrPut(account) { mutableListOf() }.add(Triple(type, name, colorHex(cursor.getInt(3))))
            }
        }
        return grouped.map { (account, calendars) ->
            CalendarAccount(
                name = account,
                type = calendars.firstOrNull { it.first.isNotBlank() }?.first ?: "local",
                calendarCount = calendars.size,
                calendarNames = calendars.map { it.second }.distinct(),
                color = calendars.first().third
            )
        }
    }

    /** Event occurrences overlapping [startMs, endMs), by start time. Recurring events are expanded. */
    @RequiresPermission(Manifest.permission.READ_CALENDAR)
    fun events(context: Context, startMs: Long, endMs: Long): List<CalendarEvent> {
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.CALENDAR_COLOR,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.ORGANIZER,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
            CalendarContract.Instances.STATUS
        )
        val events = mutableListOf<CalendarEvent>()
        CalendarContract.Instances.query(context.contentResolver, projection, startMs, endMs)?.use { cursor ->
            while (cursor.moveToNext()) {
                val status = if (cursor.isNull(13)) CalendarContract.Events.STATUS_CONFIRMED else cursor.getInt(13)
                if (status == CalendarContract.Events.STATUS_CANCELED) continue

                val calendarId = cursor.getLong(1).toString()
                val calendarName = cursor.getString(2) ?: "Calendar"
                val description = cursor.getString(6)?.trim()?.takeIf { it.isNotEmpty() }
                val location = cursor.getString(7)?.trim()?.takeIf { it.isNotEmpty() }
                val rawBegin = cursor.getLong(8)
                val rawEnd = cursor.getLong(9)
                val isAllDay = cursor.getInt(10) == 1
                val start = if (isAllDay) allDayUtcToLocal(rawBegin) else rawBegin
                val end = if (isAllDay) allDayUtcToLocal(rawEnd) else rawEnd
                // The provider matches all-day events in UTC, so neighbouring days can leak in
                if (start >= endMs || (end <= startMs && start < startMs)) continue

                val response = when (cursor.getInt(12)) {
                    CalendarContract.Attendees.ATTENDEE_STATUS_ACCEPTED -> "accepted"
                    CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED -> "declined"
                    CalendarContract.Attendees.ATTENDEE_STATUS_TENTATIVE -> "tentative"
                    CalendarContract.Attendees.ATTENDEE_STATUS_INVITED -> "needsAction"
                    else -> ""
                }
                events += CalendarEvent(
                    id = "$calendarId:${cursor.getLong(0)}:$rawBegin",
                    calendarId = calendarId,
                    calendarName = calendarName,
                    calendarColor = colorHex(cursor.getInt(3)),
                    accountName = cursor.getString(4).orEmpty().ifBlank { calendarName },
                    title = cursor.getString(5)?.takeIf { it.isNotBlank() } ?: "(Untitled Event)",
                    description = description?.take(600),
                    location = location,
                    startIso = isoLocal(start),
                    endIso = isoLocal(end),
                    startEpochMs = start,
                    endEpochMs = end,
                    isAllDay = isAllDay,
                    formattedDate = relativeDate(start),
                    formattedTime = if (isAllDay) "All day" else timeRange(start, end),
                    organizer = cursor.getString(11) ?: calendarName,
                    responseStatus = response,
                    needsRsvp = response == "needsAction",
                    meetLink = meetingLink(description) ?: meetingLink(location),
                    status = if (status == CalendarContract.Events.STATUS_TENTATIVE) "tentative" else "confirmed"
                )
            }
        }
        return events.distinctBy { it.id }.sortedBy { it.startEpochMs }
    }

    /** Local midnight [offsetDays] days from today. */
    fun dayStartMs(offsetDays: Int = 0): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, offsetDays)
    }.timeInMillis
}

private val meetingLinkRegex =
    Regex("https://(?:meet\\.google\\.com|[^\\s/]*zoom\\.us|teams\\.microsoft\\.com)/[^\\s<>\"]+")

internal fun meetingLink(text: String?): String? = text?.let { meetingLinkRegex.find(it)?.value }

/** All-day events are stored as UTC midnights; returns the local midnight of the same date. */
internal fun allDayUtcToLocal(utcMs: Long): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMs }
    return Calendar.getInstance().apply {
        clear()
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun colorHex(color: Int): String = String.format(Locale.US, "#%06X", 0xFFFFFF and color)

private fun isoLocal(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date(ms))

private fun relativeDate(ms: Long): String = when (ms) {
    in AndroidCalendar.dayStartMs() until AndroidCalendar.dayStartMs(1) -> "Today"
    in AndroidCalendar.dayStartMs(1) until AndroidCalendar.dayStartMs(2) -> "Tomorrow"
    else -> SimpleDateFormat("EEE, MMM d", Locale.US).format(Date(ms))
}

private fun timeRange(startMs: Long, endMs: Long): String {
    val format = SimpleDateFormat("h:mm a", Locale.US)
    val start = format.format(Date(startMs))
    return if (endMs > startMs) "$start - ${format.format(Date(endMs))}" else start
}
