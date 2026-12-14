package io.github.aleqsanbr.mywidgets

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgendaWindowTest {
    private fun millis(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test
    fun allDayRemainsVisibleUntilLocalMidnightAcrossSpringDst() {
        val now = ZonedDateTime.parse("2026-03-08T23:30:00-04:00[America/New_York]")
        val window = AgendaWindow(now)
        val begin = millis("2026-03-08T00:00:00Z")
        val end = millis("2026-03-09T00:00:00Z")
        val event = checkNotNull(window.occurrence(42, "  Holiday  ", begin, end, true))
        assertTrue(window.queryStart < end)
        assertEquals("Holiday", event.title)
        assertEquals(now.toLocalDate(), event.start.toLocalDate())
        assertEquals(23L, Duration.between(event.start, event.finish).toHours())
        assertEquals(begin, event.begin)
        assertEquals(end, event.end)
        assertNull(AgendaWindow(event.finish).occurrence(42, "Holiday", begin, end, true))
    }

    @Test
    fun sevenLocalDatesIncludeTheLastMinuteButExcludeTheNextMidnight() {
        val zone = ZoneId.of("Europe/Belgrade")
        val now = LocalDate.of(2026, 10, 23).atTime(17, 0).atZone(zone)
        val window = AgendaWindow(now)
        // The extra hour on October 25 belongs to the window.
        val limit = millis("2026-10-29T23:00:00Z")
        assertTrue(window.queryEnd >= limit)
        assertNotNull(window.occurrence(1, null, limit - 60_000, limit + 60_000, false))
        assertNull(window.occurrence(2, null, limit, limit + 60_000, false))
    }

    @Test
    fun easternTimeZoneUsesCalendarDatesForMultiDayEntries() {
        val now = ZonedDateTime.parse("2026-12-14T00:15:00+14:00")
        val window = AgendaWindow(now)
        val begin = millis("2026-12-13T00:00:00Z")
        val end = millis("2026-12-15T00:00:00Z")
        val event = checkNotNull(window.occurrence(5, null, begin, end, true))
        assertEquals("", event.title)
        assertEquals(now.toLocalDate().minusDays(1), event.start.toLocalDate())
        assertEquals(now.toLocalDate().plusDays(1), event.finish.toLocalDate())
        assertEquals(0, event.start.hour)
        assertNull(window.occurrence(6, null, begin, millis("2026-12-14T00:00:00Z"), true))
    }

    @Test
    fun sortsOngoingMeetingsBeforeAllDayAndKeepsBothRecurringInstances() {
        val now = ZonedDateTime.parse("2026-12-14T12:00:00+03:00")
        val window = AgendaWindow(now)
        val t = now.toInstant().toEpochMilli()
        val hour = 3_600_000L
        val events = listOfNotNull(
            window.occurrence(7, "Standup", t + 24 * hour, t + 25 * hour, false),
            window.occurrence(8, "Birthday", millis("2026-12-14T00:00:00Z"), millis("2026-12-15T00:00:00Z"), true),
            window.occurrence(9, "Finished", t - hour, t, false),
            window.occurrence(7, "Standup", t - hour / 2, t + hour / 2, false),
            window.occurrence(10, "Lunch", t + hour, t + 2 * hour, false),
        ).sortedWith(window.order)
        assertEquals(listOf(7L, 8L, 10L, 7L), events.map { it.id })
        assertEquals(11, events.first().start.hour)
        assertEquals(30, events.first().start.minute)
    }
}
