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

    @Test fun windowBoundariesLabelsAndIds() {
        // Just before bedtime is daytime (null); at bedtime is Wind down for tomorrow.
        assertNull(briefFor(night.minusSeconds(1), prefs, cards, morning, false))
        val evening = briefFor(night, prefs, cards, morning, false)!!
        assertTrue(evening.evening)
        assertEquals("Wind down", evening.label)
        assertEquals("brief-true-$day", evening.id)
        assertEquals(CardKind.Generic, evening.kind)

        // Midnight stays Wind down for the same upcoming morning.
        val midnight = day.atTime(0, 0).atZone(night.zone)
        assertEquals(evening.id, briefFor(midnight, prefs, cards, morning, false)!!.id)
        // 04:59:59 is still Wind down; 05:00 is Morning brief; 05:59:59 is Morning brief; 06:00 is null.
        assertTrue(briefFor(morning.minusSeconds(1), prefs, cards, morning, false)!!.evening)
        val dawnBrief = briefFor(morning, prefs, cards, morning, false)!!
        assertFalse(dawnBrief.evening)
        assertEquals("Morning brief", dawnBrief.label)
        assertEquals("brief-false-$day", dawnBrief.id)
        assertNotNull(briefFor(morning.plusMinutes(59).plusSeconds(59), prefs, cards, null, false))
        assertNull(briefFor(morning.plusHours(1), prefs, cards, null, false))

        // Custom earliest/latest bedtimes.
        val early = prefs.copy(bedtime = LocalTime.of(20, 0))
        assertNull(briefFor(night.withHour(19).withMinute(59), early, cards, null, false))
        assertNotNull(briefFor(night.withHour(20).withMinute(0), early, cards, null, false))
    }

    @Test fun alarmWeatherEventAndReminderFilteringRules() {
        // Alarm hidden when showAlarm=false, when Alarm kind hidden, when alarm <= now, or in morning brief.
        assertTrue(briefFor(night, prefs.copy(showAlarm = false), emptyList(), morning, true)!!.rows.isEmpty())
        assertTrue(briefFor(night, prefs.copy(shown = prefs.shown - CardKind.Alarm), emptyList(), morning, true)!!.rows.isEmpty())
        assertTrue(briefFor(night, prefs, emptyList(), night, true)!!.rows.isEmpty())
        assertTrue(briefFor(morning, prefs, emptyList(), morning.plusHours(1), true)!!.rows.isEmpty())
        // Alarm in UTC converts to now's zone for date & display.
        val utcAlarm = morning.withZoneSameInstant(java.time.ZoneOffset.UTC)
        assertEquals("Alarm at 05:00", briefFor(night, prefs, emptyList(), utcAlarm, true)!!.line)

        // Weather ignores Muse-pushed weather card; morning omits blank summary cleanly.
        val museWeather = WeatherCard(MUSE_SLOT, "Durgapur", 25, "Hot", dailyHighs = mapOf(day to 30))
        assertTrue(briefFor(morning, prefs, listOf(museWeather), null, false)!!.rows.isEmpty())
        assertEquals("Contai · 19°", briefFor(morning, prefs, listOf(weather.copy(summary = "")), null, false)!!.line)

        // Events: past timed events skipped after midnight/morning; all-day kept with "All day · ...".
        val mixedToday = TodayCard(TODAY_CARD, day, listOf(
            TodayCard.Event(LocalTime.of(4, 30), "Too early"),
            TodayCard.Event(null, "Holiday"),
            TodayCard.Event(LocalTime.of(10, 0), "Walk"),
        ))
        assertEquals("All day · Holiday", briefFor(morning, prefs, listOf(mixedToday), null, false)!!.line)
        val timedOnly = TodayCard(TODAY_CARD, day, listOf(
            TodayCard.Event(LocalTime.of(4, 30), "Past"),
            TodayCard.Event(LocalTime.of(5, 0), "At dawn"),
        ))
        assertEquals("5 am · At dawn", briefFor(morning, prefs, listOf(timedOnly), null, false)!!.line)

        // Reminders: only in morning brief; overdue labelled "Overdue"; earliest pending wins; tomorrow excluded.
        val overdue = ReminderCard("r0", "Pay bill", morning.minusHours(3))
        val later = ReminderCard("r1", "Stretch", morning.plusHours(4))
        val tomorrowRem = ReminderCard("r2", "Next day", morning.plusDays(1))
        assertTrue(briefFor(night, prefs, listOf(overdue, later), null, false)!!.rows.isEmpty())
        assertEquals("Overdue · Pay bill", briefFor(morning, prefs, listOf(later, overdue, tomorrowRem), null, false)!!.line)
        assertEquals("9 am · Stretch", briefFor(morning, prefs, listOf(later, tomorrowRem), null, false)!!.line)
        assertTrue(briefFor(morning, prefs, listOf(tomorrowRem), null, false)!!.rows.isEmpty())
        assertTrue(briefFor(morning, prefs.copy(shown = prefs.shown - CardKind.Reminder), listOf(later), null, false)!!.rows.isEmpty())
    }
}
