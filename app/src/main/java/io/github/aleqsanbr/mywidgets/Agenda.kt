package io.github.aleqsanbr.mywidgets

import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime

data class AgendaEvent(
    val id: Long,
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val start: ZonedDateTime,
    val finish: ZonedDateTime,
)

data class Agenda(val events: List<AgendaEvent>, val hasCalendars: Boolean)

/** Today and the next six local calendar dates, including events already in progress. */
internal class AgendaWindow(private val now: ZonedDateTime) {
    private val today = now.toLocalDate()
    private val until = today.plusDays(7)
    private val endExclusive = until.atStartOfDay(now.zone)

    // CalendarProvider encodes all-day dates at midnight UTC. Cover both timelines
    // in the query, then check the exact local interval after converting each row.
    val queryStart = minOf(now.toInstant(), today.atStartOfDay(ZoneOffset.UTC).toInstant()).toEpochMilli()
    val queryEnd = maxOf(endExclusive.toInstant(), until.atStartOfDay(ZoneOffset.UTC).toInstant()).toEpochMilli()

    fun occurrence(id: Long, title: String?, begin: Long, end: Long, allDay: Boolean): AgendaEvent? {
        fun localTime(millis: Long): ZonedDateTime {
            val instant = Instant.ofEpochMilli(millis)
            return if (allDay) {
                instant.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(now.zone)
            } else {
                instant.atZone(now.zone)
            }
        }

        val start = localTime(begin)
        val finish = localTime(end)
        if (!finish.isAfter(now) || !start.isBefore(endExclusive) || finish.isBefore(start)) return null
        return AgendaEvent(id, title.orEmpty().trim(), begin, end, allDay, start, finish)
    }

    // An ongoing meeting takes precedence over a holiday or another all-day entry.
    val order = compareBy<AgendaEvent> { it.allDay || it.start.isAfter(now) }
        .thenBy { it.start }
        .thenBy { it.id }
}
