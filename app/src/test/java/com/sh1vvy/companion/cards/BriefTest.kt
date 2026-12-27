package com.sh1vvy.companion.cards

import com.sh1vvy.companion.R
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
    private val words = BriefWords(
        alarmAt = { "Alarm at $it" },
        allDay = "All day",
        highOf = { place, temp -> "$place · High of $temp°" },
        overdue = "Overdue",
    )

    private fun brief(
        now: ZonedDateTime, prefs: CardPrefs, cards: List<Card>, alarm: ZonedDateTime?, h24: Boolean,
    ) = briefFor(now, prefs, cards, alarm, h24, words)

    @Test fun boundaries() {
        val later = prefs.copy(bedtime = LocalTime.of(23, 0))
        assertFalse(isNight(night.toLocalTime(), later.bedtime))
        assertTrue(scheduled(later.bedtime.plusSeconds(59), later))
        assertFalse(scheduled(later.bedtime.plusMinutes(1), later))
        assertTrue(scheduled(night.toLocalTime(), prefs))
        assertTrue(scheduled(dawn, prefs))
        assertFalse(scheduled(dawn, prefs.copy(windDown = false)))
        assertNull(brief(night, prefs.copy(windDown = false), cards, morning, false))
        assertNull(brief(morning.plusHours(1), prefs, cards, null, false))
    }

    @Test fun sameMorningAcrossMidnight() {
        val before = brief(night, prefs, cards, morning, true)!!
        assertEquals("Alarm at 05:00", before.line)
        assertEquals(before, brief(morning.minusSeconds(1), prefs, cards, morning, true))
        assertEquals("12 pm · Lunch", brief(night, prefs, cards, morning.plusDays(1), false)?.line)
        assertEquals("Contai · High of 27°", brief(night, CardPrefs(), cards, null, false)?.line)
        assertNull(brief(night, prefs, listOf(weather.copy(dailyHighs = emptyMap())), null, false)?.line)
    }

    @Test fun privateAndHiddenStayOut() {
        assertEquals(listOf(Glyph.Sun), brief(morning, CardPrefs(), cards, null, false)!!.rows.map { it.first })
        assertEquals(listOf(Glyph.Sun, Glyph.Calendar, Glyph.Bell),
            brief(morning, prefs, cards, null, false)!!.rows.map { it.first })
        assertTrue(brief(night, prefs.copy(shown = emptySet()), cards, morning, false)!!.rows.isEmpty())
        assertTrue(brief(morning, prefs, listOf(reminder.copy(done = true), today.copy(day = day.minusDays(1))),
            null, false)!!.rows.isEmpty())
    }

    @Test fun forecastAcrossKolkataMidnight() {
        val midnight = ZonedDateTime.parse("2027-01-01T00:00+05:30[Asia/Kolkata]")
        val data = parseWeather(City.Contai, """{"timezone":"Asia/Kolkata","utc_offset_seconds":19800,
            "current":{"time":"2026-12-31T23:45","temperature_2m":19,"weather_code":0},
            "daily":{"time":["2026-12-31","2027-01-01"],"temperature_2m_max":[30,26]}}""")
        val forecast = listOf(weatherCard(data) { "Clear" })
        for (now in listOf(midnight.minusSeconds(1), midnight)) {
            assertEquals("Contai · High of 26°", brief(now, prefs, forecast, null, false)?.line)
        }
    }

    @Test fun datedForecast() {
        assertEquals(City.Contai, CardPrefs().weatherCity)
        val data = parseWeather(City.Contai, """{"current":{"temperature_2m":19,"weather_code":0},
            "daily":{"time":["2026-12-27","2026-12-28"],"temperature_2m_max":[null,26.9]}}""")
        assertEquals(mapOf(day to 27), data.highs)
    }

    @Test fun windowBoundariesLabelsAndIds() {
        // Just before bedtime is daytime (null); at bedtime is Wind down for tomorrow.
        assertNull(brief(night.minusSeconds(1), prefs, cards, morning, false))
        val evening = brief(night, prefs, cards, morning, false)!!
        assertTrue(evening.evening)
        assertEquals(R.string.brief_evening_label, evening.labelRes)
        assertEquals(R.string.brief_evening_title, evening.titleRes)
        assertEquals("brief-true-$day", evening.id)
        assertEquals(CardKind.Generic, evening.kind)

        // Midnight stays Wind down for the same upcoming morning.
        val midnight = day.atTime(0, 0).atZone(night.zone)
        assertEquals(evening.id, brief(midnight, prefs, cards, morning, false)!!.id)
        // 04:59:59 is still Wind down; 05:00 is Morning brief; 05:59:59 is Morning brief; 06:00 is null.
        assertTrue(brief(morning.minusSeconds(1), prefs, cards, morning, false)!!.evening)
        val dawnBrief = brief(morning, prefs, cards, morning, false)!!
        assertFalse(dawnBrief.evening)
        assertEquals(R.string.brief_morning_label, dawnBrief.labelRes)
        assertEquals(R.string.brief_morning_title, dawnBrief.titleRes)
        assertEquals("brief-false-$day", dawnBrief.id)
        assertNotNull(brief(morning.plusMinutes(59).plusSeconds(59), prefs, cards, null, false))
        assertNull(brief(morning.plusHours(1), prefs, cards, null, false))

        // Custom earliest/latest bedtimes.
        val early = prefs.copy(bedtime = LocalTime.of(20, 0))
        assertNull(brief(night.withHour(19).withMinute(59), early, cards, null, false))
        assertNotNull(brief(night.withHour(20).withMinute(0), early, cards, null, false))
    }

    @Test fun alarmWeatherEventAndReminderFilteringRules() {
        // Alarm hidden when showAlarm=false, when Alarm kind hidden, when alarm <= now, or in morning brief.
        assertTrue(brief(night, prefs.copy(showAlarm = false), emptyList(), morning, true)!!.rows.isEmpty())
        assertTrue(brief(night, prefs.copy(shown = prefs.shown - CardKind.Alarm), emptyList(), morning, true)!!.rows.isEmpty())
        assertTrue(brief(night, prefs, emptyList(), night, true)!!.rows.isEmpty())
        assertTrue(brief(morning, prefs, emptyList(), morning.plusHours(1), true)!!.rows.isEmpty())
        // Alarm in UTC converts to now's zone for date & display.
        val utcAlarm = morning.withZoneSameInstant(java.time.ZoneOffset.UTC)
        assertEquals("Alarm at 05:00", brief(night, prefs, emptyList(), utcAlarm, true)!!.line)

        // Weather ignores Muse-pushed weather card; morning omits blank summary cleanly.
        val museWeather = WeatherCard(MUSE_SLOT, "Durgapur", 25, "Hot", dailyHighs = mapOf(day to 30))
        assertTrue(brief(morning, prefs, listOf(museWeather), null, false)!!.rows.isEmpty())
        assertEquals("Contai · 19°", brief(morning, prefs, listOf(weather.copy(summary = "")), null, false)!!.line)

        // Events: past timed events skipped after midnight/morning; all-day kept with "All day · ...".
        val mixedToday = TodayCard(TODAY_CARD, day, listOf(
            TodayCard.Event(LocalTime.of(4, 30), "Too early"),
            TodayCard.Event(null, "Holiday"),
            TodayCard.Event(LocalTime.of(10, 0), "Walk"),
        ))
        assertEquals("All day · Holiday", brief(morning, prefs, listOf(mixedToday), null, false)!!.line)
        val timedOnly = TodayCard(TODAY_CARD, day, listOf(
            TodayCard.Event(LocalTime.of(4, 30), "Past"),
            TodayCard.Event(LocalTime.of(5, 0), "At dawn"),
        ))
        assertEquals("5 am · At dawn", brief(morning, prefs, listOf(timedOnly), null, false)!!.line)

        // Reminders: only in morning brief; overdue labelled "Overdue"; earliest pending wins; tomorrow excluded.
        val overdue = ReminderCard("r0", "Pay bill", morning.minusHours(3))
        val later = ReminderCard("r1", "Stretch", morning.plusHours(4))
        val tomorrowRem = ReminderCard("r2", "Next day", morning.plusDays(1))
        assertTrue(brief(night, prefs, listOf(overdue, later), null, false)!!.rows.isEmpty())
        assertEquals("Overdue · Pay bill", brief(morning, prefs, listOf(later, overdue, tomorrowRem), null, false)!!.line)
        assertEquals("9 am · Stretch", brief(morning, prefs, listOf(later, tomorrowRem), null, false)!!.line)
        assertTrue(brief(morning, prefs, listOf(tomorrowRem), null, false)!!.rows.isEmpty())
        assertTrue(brief(morning, prefs.copy(shown = prefs.shown - CardKind.Reminder), listOf(later), null, false)!!.rows.isEmpty())
    }
}
