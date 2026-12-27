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
    }

    @Test fun remindersIncludeOverdueAndStopAtLocalMidnight() {
        val now = ZonedDateTime.parse("2026-12-27T23:59:59+05:30")
        val time = now.toInstant().toEpochMilli()
        val rows = setOf("${time + 1000}|later", "$time|a|b", "${time - 86400000}|pending", "bad")
        assertEquals(listOf("pending", "a|b"), todayReminders(rows + setOf("$time", "$time| ", "$time|" + "a".repeat(161)), now).map { it.text })
    }

    @Test fun replacementAndClear() {
        Cards.show(Push("", "first"))
        Cards.show(Push("Today", "second"))
        assertEquals(Push("Today", "second"), Cards.pushed.value?.card)
        Cards.clear()
        assertNull(Cards.pushed.value?.card)
    }
}
