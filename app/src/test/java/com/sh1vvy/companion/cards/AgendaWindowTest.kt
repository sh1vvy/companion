package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class AgendaWindowTest {
    private val now = ZonedDateTime.parse("2026-12-27T09:00+05:30[Asia/Kolkata]")
    private val window = AgendaWindow(now)
    private val start = now.toLocalDate().atStartOfDay(now.zone).toInstant().toEpochMilli()

    @Test fun partialOrReversedRowsCannotInventAnEvent() {
        assertTrue(window.item("x", null, start + 1, 0) == null)
        assertTrue(window.item("x", start, null, 0) == null)
        assertTrue(window.item("x", start, start - 1, 0) == null)
        assertTrue(window.item("x", start, start + 1, null) == null)
        assertTrue(window.item("x", start, start + 1, 2) == null)
    }

    @Test fun invisibleRowsDoNotUseUpTheAgenda() {
        val titles = List(32) { if (it % 2 == 0) null else " \u202e\n\u0000" } + "x"
        val items = titles.asSequence().mapNotNull { window.item(it, start, start, 0) }.take(32)
        assertEquals(1, items.count())
    }

    @Test fun midnightAndOvernightKeepDistinctDisplayTimes() {
        assertTrue(window.item("x", start - 1, start, 0) == null)
        val midnight = window.item("x", start, start, 0)!!
        val overnight = window.item("x", start - 1, start + 1, 0)!!
        val events = todayCard(now.toLocalDate(), listOf(midnight, overnight), now.zone).events
        assertEquals(listOf(null, LocalTime.MIDNIGHT), events.map { it.at })
    }

    @Test fun allDayUsesUtcOnBothSidesOfTheDateLine() {
        val utc = Instant.parse("2026-12-27T00:00:00Z").toEpochMilli()
        val next = utc + 86_400_000
        for (offset in listOf(-11, 14)) {
            val local = now.withZoneSameLocal(ZoneOffset.ofHours(offset))
            val range = AgendaWindow(local)
            assertTrue(range.queryStart <= utc && range.queryEnd >= next)
            assertTrue(range.item("x", utc - 86_400_000, utc, 1) == null)
            assertTrue(range.item("x", next, next + 86_400_000, 1) == null)
            val item = range.item("x", utc, next, 1)!!
            assertNull(todayCard(local.toLocalDate(), listOf(item), local.zone).events.single().at)
        }
    }

    @Test fun timedEndsAtNextLocalMidnightEvenOnShortAndLongDays() {
        val zone = ZoneId.of("America/New_York")
        for (day in listOf(LocalDate.of(2026, 3, 8), LocalDate.of(2026, 11, 1))) {
            val range = AgendaWindow(day.atStartOfDay(zone))
            val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            assertEquals(end, range.queryEnd)
            assertTrue(range.item("x", end - 1, end, 0) != null)
            assertTrue(range.item("x", end, end + 1, 0) == null)
        }
    }

    @Test fun oversizedTitleKeepsSourceAndClipsBeforeSplitEmoji() {
        val title = "a".repeat(198) + "🌙" + "b".repeat(50000)
        val item = window.item(title, start, start, 0)!!
        assertTrue(item.title === title)
        val event = todayCard(now.toLocalDate(), listOf(item), now.zone).events.single()
        assertTrue(event.title == "a".repeat(198) + "…")
    }
}
