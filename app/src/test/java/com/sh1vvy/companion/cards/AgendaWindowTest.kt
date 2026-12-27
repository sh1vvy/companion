package com.sh1vvy.companion.cards

import android.database.Cursor
import java.lang.reflect.Proxy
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

    @Test fun repeatedHourKeepsInstantOrderInTodayAndEveningBrief() {
        val night = ZonedDateTime.parse("2026-10-31T22:30-04:00[America/New_York]")
        val day = night.plusDays(1)
        val range = AgendaWindow(day)
        fun event(time: String): AgendaItem {
            val ms = Instant.parse("2026-11-01T${time}Z").toEpochMilli()
            return range.item(time, ms, ms, 0)!!
        }
        val card = todayCard(day.toLocalDate(), listOf(event("06:10:00"), event("05:50:00")), day.zone)
        val words = BriefWords({ it }, "All day", { place, _ -> place }, "Overdue")
        val brief = briefFor(night, CardPrefs(privateBriefs = true), listOf(card), null, true, words)!!
        assertEquals("01:50 · 05:50:00", brief.line)
        assertEquals(listOf(LocalTime.of(1, 50), LocalTime.of(1, 10)), card.events.map { it.at })
    }

    @Test fun multiDaySpansCrossBothLocalAndUtcMidnight() {
        val utc = Instant.parse("2026-12-27T00:00:00Z").toEpochMilli()
        val span = Duration.ofDays(2).toMillis()
        val items = listOf(window.item("days", utc - span, utc + span, 1)!!,
            window.item("overnight", start - span, start + span, 0)!!)
        assertEquals(listOf(null, null), todayCard(now.toLocalDate(), items, now.zone).events.map { it.at })
    }

    @Test fun cancelledAndDuplicateInstancesCannotCrowdOutRealEvents() {
        fun row(id: Long, at: Long = start, status: Long? = null) =
            listOf("Same", at, at + 1, 0L, status, id)
        val rows = List(40) { row(1, status = 2) } + List(40) { row(2) } +
            listOf(row(3, status = 1)) + List(1000) { row(2, start + it + 1) }
        var index = -1
        val cursor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Cursor::class.java)) { _, method, args ->
            if (method.name == "moveToNext") return@newProxyInstance ++index < rows.size
            val value = rows[index][args!![0] as Int]
            when (method.name) {
                "getType" -> when (value) {
                    null -> Cursor.FIELD_TYPE_NULL
                    is String -> Cursor.FIELD_TYPE_STRING
                    else -> Cursor.FIELD_TYPE_INTEGER
                }
                "getString", "getLong" -> value
                else -> error(method.name)
            }
        } as Cursor
        val items = window.items(cursor)
        assertEquals(32, items.size)
        // Two distinct events can look alike, and one recurring event can start twice.
        assertEquals(listOf(0L, 0L, 1L, 2L), items.take(4).map { it.start.toEpochMilli() - start })
        assertEquals(110, index)
    }
}
