package com.sh1vvy.companion

import com.sh1vvy.companion.cards.*
import com.sh1vvy.companion.standby.HomeLine
import com.sh1vvy.companion.standby.homeLine
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalTime
import java.time.ZonedDateTime

class DayClockTest {
    private val now = ZonedDateTime.parse("2026-12-27T16:40:17+05:30")
    private val today = TodayCard("agenda", now.toLocalDate(), listOf(
        TodayCard.Event(null, "Holiday"), TodayCard.Event(LocalTime.NOON, "Lunch"),
        TodayCard.Event(LocalTime.of(17, 30), "Walk"),
    ))

    @Test fun nextEventThenAllDay() {
        assertEquals("5:30 pm   Walk", homeLine(listOf(today), now, false, false, "")?.text)
        assertEquals("Holiday", homeLine(listOf(today), now.plusHours(1), true, false, "")?.text)
        assertNull(homeLine(listOf(today), now.plusDays(1), true, false, ""))
    }

    @Test fun shortUpdatesTakePriority() {
        val track = PlaybackCard(MUSE_SLOT, "Song", "Artist", 90, 0, now.toInstant().toEpochMilli(), true)
        assertEquals(Glyph.Music, homeLine(listOf(today, track), now, true, true, "")?.icon)
        assertNull(homeLine(listOf(track), now.plusMinutes(2), true, false, ""))
        val parcel = DeliveryCard(MUSE_SLOT, "Books", "By noon")
        assertEquals(HomeLine(Glyph.Parcel, "Books · By noon"), homeLine(listOf(today, parcel), now, true, true, ""))
    }

    @Test fun rotationAndPreferences() {
        val cards = listOf(today, DeliveryCard("local", "Books"))
        val icons = (0L..2L).map { homeLine(cards, now.plusMinutes(it), true, true, "Audio")?.icon }
        assertEquals(setOf(Glyph.Calendar, Glyph.Music, Glyph.Parcel), icons.toSet())
        assertNull(homeLine(deckOf(cards, CardPrefs(shown = emptySet())), now, true, false, ""))
        assertEquals(City.Contai, CardPrefs().weatherCity)
    }
}
