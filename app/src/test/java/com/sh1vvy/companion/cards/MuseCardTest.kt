package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalTime
import java.time.ZonedDateTime

class MuseCardTest {
    private val now = ZonedDateTime.parse("2026-12-27T23:30:00+05:30")
    private fun decode(body: String) = museCard(body, now)

    @Test fun publicComponents() {
        val weather = decode("""{"component":"weather","city":"Contai","now_c":23,"summary":"Clear","hours":[{"at":"01:00","c":20}]}""")
        assertEquals(WeatherCard(MUSE_SLOT, "Contai", 23, "Clear", hours = listOf(WeatherCard.Hour(LocalTime.of(1, 0), 20))), weather)
        val today = decode("""{"component":"today","events":[{"title":"Walk"}]}""")
        assertEquals(TodayCard(MUSE_SLOT, now.toLocalDate(), listOf(TodayCard.Event(null, "Walk"))), today)
        val alarm = decode("""{"component":"alarm","at":"05:00"}""")
        assertEquals(AlarmCard(MUSE_SLOT, now.plusDays(1).withHour(5).withMinute(0)), alarm)
        val reminder = decode("""{"component":"reminder","title":"Walk","at":"23:30","date":"2026-12-29"}""")
        assertEquals(ReminderCard(MUSE_SLOT, "Walk", now.plusDays(2)), reminder)
        val playback = decode("""{"component":"playback","title":"Daybreak","artist":"June","length_s":180,"position_s":12,"playing":true}""") as PlaybackCard
        assertEquals(15, playback.positionAt(now.toInstant().toEpochMilli() + 3000))
        val delivery = decode("""{"component":"delivery","title":"Parcel","steps":[{"when":"Soon","what":"Arrival","done":false}]}""")
        assertEquals(DeliveryCard(MUSE_SLOT, "Parcel", steps = listOf(DeliveryCard.Step("Soon", "Arrival", false))), delivery)
        assertEquals(Push("", "Stretch"), decode("""{"component":"generic","text":"Stretch"}"""))
    }

    @Test fun sameCardCanReturnDuringConversationButNeverOverridesRingingOrHiddenKinds() {
        val card = Push("", "Stretch")
        val prefs = CardPrefs()
        assertTrue(arrivalShows(card, prefs, engaged = false))
        assertTrue(arrivalShows(card, prefs, engaged = true))
        assertFalse(arrivalShows(card, prefs, engaged = true, ringing = true))
        assertFalse(arrivalShows(card, prefs.copy(shown = emptySet()), engaged = true))
        try {
            Cards.show(card)
            val first = checkNotNull(Cards.pushed.value)
            Cards.show(card.copy())
            val second = checkNotNull(Cards.pushed.value)
            assertNotSame(first, second)
            Cards.expire(first)
            assertSame(second, Cards.pushed.value)
            Cards.expire(second)
            assertNull(Cards.pushed.value)
        } finally {
            Cards.clear()
        }
    }
}
