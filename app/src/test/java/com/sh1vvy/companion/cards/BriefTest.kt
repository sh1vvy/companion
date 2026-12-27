package com.sh1vvy.companion.cards

import com.sh1vvy.companion.standby.isNight
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalTime
import java.time.ZonedDateTime

class BriefTest {
    private val night = ZonedDateTime.parse("2026-12-27T22:30+05:30")
    private val day = night.toLocalDate().plusDays(1)
    private val morning = day.atTime(5, 0).atZone(night.zone)
    private val prefs = CardPrefs(privateBriefs = true)
    private val weather = WeatherCard(WEATHER_CARD, "Contai", 19, "Clear", dailyHighs = mapOf(day to 27))
    private val today = TodayCard(TODAY_CARD, day, listOf(TodayCard.Event(LocalTime.NOON, "Lunch")))
    private val reminder = ReminderCard("r", "Water plants", morning.plusHours(2))
    private val cards = listOf(weather, today, reminder)

    @Test fun boundaries() {
        val later = prefs.copy(bedtime = LocalTime.of(23, 0))
        assertFalse(isNight(night.toLocalTime(), later.bedtime))
        assertTrue(scheduled(later.bedtime.plusSeconds(59), later))
        assertFalse(scheduled(later.bedtime.plusMinutes(1), later))
        assertTrue(scheduled(night.toLocalTime(), prefs))
        assertTrue(scheduled(dawn, prefs))
        assertFalse(scheduled(dawn, prefs.copy(windDown = false)))
        assertNull(briefFor(night, prefs.copy(windDown = false), cards, morning, false))
        assertNull(briefFor(morning.plusHours(1), prefs, cards, null, false))
    }

    @Test fun sameMorningAcrossMidnight() {
        val before = briefFor(night, prefs, cards, morning, true)!!
        assertEquals("Alarm at 05:00", before.line)
        assertEquals(before, briefFor(morning.minusSeconds(1), prefs, cards, morning, true))
        assertEquals("12 pm · Lunch", briefFor(night, prefs, cards, morning.plusDays(1), false)?.line)
        assertEquals("Contai · High of 27°", briefFor(night, CardPrefs(), cards, null, false)?.line)
        assertNull(briefFor(night, prefs, listOf(weather.copy(dailyHighs = emptyMap())), null, false)?.line)
    }

    @Test fun privateAndHiddenStayOut() {
        assertEquals(listOf(Glyph.Sun), briefFor(morning, CardPrefs(), cards, null, false)!!.rows.map { it.first })
        assertEquals(listOf(Glyph.Sun, Glyph.Calendar, Glyph.Bell),
            briefFor(morning, prefs, cards, null, false)!!.rows.map { it.first })
        assertTrue(briefFor(night, prefs.copy(shown = emptySet()), cards, morning, false)!!.rows.isEmpty())
        assertTrue(briefFor(morning, prefs, listOf(reminder.copy(done = true), today.copy(day = day.minusDays(1))),
            null, false)!!.rows.isEmpty())
    }

    @Test fun datedForecast() {
        assertEquals(City.Contai, CardPrefs().weatherCity)
        val data = parseWeather(City.Contai, """{"current":{"temperature_2m":19,"weather_code":0},
            "daily":{"time":["2026-12-27","2026-12-28"],"temperature_2m_max":[null,26.9]}}""")
        assertEquals(mapOf(day to 27), data.highs)
    }
}
