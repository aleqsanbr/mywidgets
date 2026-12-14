package io.github.aleqsanbr.mywidgets

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import java.time.ZonedDateTime

object AgendaRepository {
    /** Blocking call. Permission and provider failures are reported to the caller. */
    fun load(context: Context, now: ZonedDateTime): Agenda {
        val resolver = context.contentResolver
        val calendarIds = visibleGoogleCalendars(resolver)
        if (calendarIds.isEmpty()) return Agenda(emptyList(), hasCalendars = false)

        val window = AgendaWindow(now)
        val uri = Instances.CONTENT_URI.buildUpon().apply {
            ContentUris.appendId(this, window.queryStart)
            ContentUris.appendId(this, window.queryEnd)
        }.build()
        val columns = arrayOf(Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY)
        val placeholders = calendarIds.joinToString(",") { "?" }
        val selection = """
            ${Instances.CALENDAR_ID} IN ($placeholders)
            AND (${Instances.STATUS} IS NULL OR ${Instances.STATUS} != ?)
            AND (${Instances.SELF_ATTENDEE_STATUS} IS NULL OR ${Instances.SELF_ATTENDEE_STATUS} != ?)
        """.trimIndent()
        val args = calendarIds + Events.STATUS_CANCELED.toString() + Attendees.ATTENDEE_STATUS_DECLINED.toString()
        val events = mutableListOf<AgendaEvent>()
        val cursor = resolver.query(uri, columns, selection, args.toTypedArray(), null)
        checkNotNull(cursor) { "Calendar instances unavailable" }.use { rows ->
            while (rows.moveToNext()) {
                val event = window.occurrence(
                    id = rows.getLong(0),
                    title = rows.getString(1),
                    begin = rows.getLong(2),
                    end = rows.getLong(3),
                    allDay = rows.getInt(4) != 0,
                )
                if (event != null) events.add(event)
            }
        }
        events.sortWith(window.order)
        return Agenda(events, hasCalendars = true)
    }

    private fun visibleGoogleCalendars(resolver: ContentResolver): List<String> {
        val cursor = resolver.query(
            Calendars.CONTENT_URI,
            arrayOf(Calendars._ID),
            "${Calendars.ACCOUNT_TYPE} = ? AND ${Calendars.VISIBLE} = 1",
            arrayOf("com.google"),
            null,
        )
        return checkNotNull(cursor) { "Calendar list unavailable" }.use { rows ->
            buildList {
                while (rows.moveToNext()) add(rows.getLong(0).toString())
            }
        }
    }
}
