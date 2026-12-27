package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class CardsTest {
    @Test fun weatherForBothCities() {
        for (city in City.entries) {
            assertEquals(Weather(city, 19.3, 61),
                parseWeather(city, """{"current":{"temperature_2m":19.3,"weather_code":61}}"""))
        }
        assertTrue(runCatching { parseWeather(City.Contai, "{}") }.isFailure)
        val invalid = """{"current":{"temperature_2m":"NaN","weather_code":0}}"""
        assertTrue(runCatching { parseWeather(City.Contai, invalid) }.isFailure)
        // Daily highs skip malformed dates, NaN/null temps, and handle shorter temperatures array + rounding.
        val partial = parseWeather(
            City.Contai,
            """{"current":{"temperature_2m":22.4,"weather_code":1},
                "daily":{"time":["bad-date","2026-12-27","2026-12-28","2026-12-29"],
                         "temperature_2m_max":[20.0,26.4,26.5]}}""",
        )
        assertEquals(
            mapOf(
                java.time.LocalDate.of(2026, 12, 27) to 26,
                java.time.LocalDate.of(2026, 12, 28) to 27,
            ),
            partial.highs,
        )
    }

    @Test fun remindersIncludeOverdueAndStopAtLocalMidnight() {
        val now = ZonedDateTime.parse("2026-12-27T23:59:59+05:30")
        val time = now.toInstant().toEpochMilli()
        val midnight = ZonedDateTime.parse("2026-12-28T00:00:00+05:30").toInstant().toEpochMilli()
        val rows = setOf(
            "${midnight}|next-day-exact",
            "${midnight - 1}|last-ms-today",
            "$time|a|b",
            "${time - 86400000}|pending",
            "bad",
            "$time",
            "$time|",
            "$time|   ",
            "$time|" + "a".repeat(161),
            "${time + 1000}|later",
        )
        assertEquals(listOf("pending", "a|b", "last-ms-today"), todayReminders(rows, now).map { it.text })
    }

    @Test fun replacementAndClear() {
        Cards.show(Push("", "first"))
        Cards.show(Push("Today", "second"))
        assertEquals(Push("Today", "second"), Cards.pushed.value?.card)
        Cards.clear()
        assertNull(Cards.pushed.value?.card)
    }
}
