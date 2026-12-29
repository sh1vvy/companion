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
        val rotation = homeLine(listOf(today), now, false, false, "")
        assertEquals("Walk", rotation?.headline)
        assertEquals("5:30 pm", rotation?.detail)
        assertEquals("5:30 pm   Walk", homeLine(listOf(today), now, false, false, "")?.text)
        assertEquals("Holiday", homeLine(listOf(today), now.plusHours(1), true, false, "")?.text)
        assertNull(homeLine(listOf(today), now.plusDays(1), true, false, ""))
    }

    @Test fun shortUpdatesTakePriority() {
        val track = PlaybackCard(MUSE_SLOT, "Song", "Artist", 90, 0, now.toInstant().toEpochMilli(), true)
        assertEquals(Glyph.Music, homeLine(listOf(today, track), now, true, true, "")?.icon)
        assertNull(homeLine(listOf(track), now.plusMinutes(2), true, false, ""))
        val parcel = DeliveryCard(MUSE_SLOT, "Books", "By noon")
        assertEquals(HomeLine(Glyph.Parcel, "Books · By noon", "Books", "By noon"), homeLine(listOf(today, parcel), now, true, true, ""))
    }

    @Test fun rotationAndPreferences() {
        val cards = listOf(today, DeliveryCard("local", "Books"))
        val icons = (0L..2L).map { homeLine(cards, now.plusMinutes(it), true, true, "Audio")?.icon }
        assertEquals(setOf(Glyph.Calendar, Glyph.Music, Glyph.Parcel), icons.toSet())
        assertNull(homeLine(deckOf(cards, CardPrefs(shown = emptySet())), now, true, false, ""))
        assertEquals(City.Contai, CardPrefs().weatherCity)
    }

    @Test fun homeLineEdgeCasesForEventsPlaybackAndDelivery() {
        // Event at the current minute (16:40 when now is 16:40:17) is still included; 16:39 is dropped.
        val minuteEdge = TodayCard("t", now.toLocalDate(), listOf(
            TodayCard.Event(LocalTime.of(16, 39), "Gone"),
            TodayCard.Event(LocalTime.of(16, 40), "Now"),
            TodayCard.Event(LocalTime.of(16, 41), "   "),
        ))
        assertEquals("16:40   Now", homeLine(listOf(minuteEdge), now, true, false, "")?.text)

        // Paused playback is ignored (falls back to audio line if active); blank artist has no separator.
        val paused = PlaybackCard("local-playback", "Song", "Artist", 120, 10, now.toInstant().toEpochMilli(), false)
        assertNull(homeLine(listOf(paused), now, true, false, ""))
        assertEquals(HomeLine(Glyph.Music, "Playing"), homeLine(listOf(paused), now, true, true, "Playing"))
        val solo = PlaybackCard("local-playback", "Instrumental", "  ", 120, 10, 1000, true)
        assertEquals(HomeLine(Glyph.Music, "Instrumental"), homeLine(listOf(solo), now, true, false, "") { 2000 })

        // Delivery without detail uses last done step, or title alone if none are done.
        val stepped = DeliveryCard("d1", "Parcel", detail = "   ", steps = listOf(
            DeliveryCard.Step("8am", "Dispatched", done = true),
            DeliveryCard.Step("10am", "Out for delivery", done = true),
            DeliveryCard.Step("2pm", "Arriving", done = false),
        ))
        assertEquals(HomeLine(Glyph.Parcel, "Parcel · Out for delivery", "Parcel", "Out for delivery"), homeLine(listOf(stepped), now, true, false, ""))
        val pendingOnly = DeliveryCard("d2", "Parcel", steps = listOf(DeliveryCard.Step("Soon", "Packed", done = false)))
        assertEquals(HomeLine(Glyph.Parcel, "Parcel"), homeLine(listOf(pendingOnly), now, true, false, ""))

        // Muse playback preempts Muse delivery if both exist.
        val museTrack = PlaybackCard(MUSE_SLOT, "Song", "Artist", 90, 0, now.toInstant().toEpochMilli(), true)
        val museParcel = DeliveryCard(MUSE_SLOT, "Books", "By noon")
        assertEquals(Glyph.Music, homeLine(listOf(museTrack, museParcel), now, true, false, "")?.icon)
    }

    @Test fun localSongUsesTimeSinceBootEvenAfterWallClockChanges() {
        val track = PlaybackCard(LOCAL_PLAYBACK, "Winter", "June", 90, 10, 5000, true)
        assertEquals("Winter · June", homeLine(listOf(track), now.plusDays(1), true, true, "Audio") { 84000 }?.text)
        assertEquals("Audio", homeLine(listOf(track), now.minusDays(1), true, true, "Audio") { 85000 }?.text)
    }
}
