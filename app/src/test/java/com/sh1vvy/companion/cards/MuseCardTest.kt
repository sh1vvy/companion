package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

class MuseCardTest {
    private val now = ZonedDateTime.parse("2026-12-27T23:30:00+05:30")
    private fun decode(body: String) = museCard(body, now)

    @Test fun clippedTitleKeepsWholeCharacters() {
        val prefix = "a".repeat(38)
        val card = decode("""{"title":"${prefix}🌙x","text":"Tonight"}""") as Push
        assertEquals("$prefix…", card.title)
    }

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
        val movieTicket = decode("""{"component":"movie","title":"Past Lives","cinema":"INOX Junction","date":"2026-12-28","timings":["19:30"],"format":"IMAX","seats":"G12, G13","screen":"Audi 2"}""")
        assertEquals(
            MovieCard(
                MUSE_SLOT, "Past Lives", "INOX Junction", LocalDate.of(2026, 12, 28),
                listOf(LocalTime.of(19, 30)), "IMAX", "G12, G13", "Audi 2",
            ),
            movieTicket,
        )
        val movieShowtimes = decode("""{"component":"movie","title":"In the Mood for Love","timings":["14:15","18:30","21:45"]}""")
        assertEquals(
            MovieCard(
                MUSE_SLOT, "In the Mood for Love",
                timings = listOf(LocalTime.of(14, 15), LocalTime.of(18, 30), LocalTime.of(21, 45)),
            ),
            movieShowtimes,
        )
        assertEquals(MovieCard(MUSE_SLOT, "Pather Panchali"), decode("""{"component":"movie","title":"Pather Panchali"}"""))
        assertEquals(Push("", "Stretch"), decode("""{"component":"generic","text":"Stretch"}"""))
    }

    @Test fun gracefulFallbackForUnknownAndOversizedPayloads() {
        // Unknown component with readable text falls back to a generic Push card.
        assertEquals(
            Push("IndiGo 6E", "Boarding at Gate 4"),
            decode("""{"component":"flight","title":"IndiGo 6E","text":"Boarding at Gate 4"}"""),
        )
        assertEquals(
            Push("Sports", "India 248/4 at stumps"),
            decode("""{"component":"sports","summary":"India 248/4 at stumps"}"""),
        )
        // Partial structured component missing required numeric field still falls back to generic text.
        assertEquals(
            Push("Weather", "Light rain expected tonight"),
            decode("""{"component":"weather","city":"Contai","summary":"Light rain expected tonight"}"""),
        )
        // Explicit JSON null optional fields never turn into literal "null".
        val movieNulls = decode("""{"component":"movie","title":"Past Lives","cinema":null,"seats":null,"timings":["10:00","13:00","16:00","19:00","22:00","bad"]}""") as MovieCard
        assertNull(movieNulls.cinema)
        assertNull(movieNulls.seats)
        assertEquals(4, movieNulls.timings.size)
        // Oversized strings and lists are capped cleanly.
        val longTitle = "Out for delivery today from the regional distribution hub"
        val longDetail = "Package with books and stationery arriving before noon at the front porch reception desk today"
        val delivery = decode("""{"component":"delivery","title":"$longTitle","detail":"$longDetail","steps":[
            {"when":"08:00","what":"Step 1"},{"when":"09:00","what":"Step 2"},
            {"when":"10:00","what":"Step 3"},{"when":"11:00","what":"Step 4"}]}""") as DeliveryCard
        assertTrue(delivery.title.length <= 40 && delivery.title.endsWith("…"))
        val detail = requireNotNull(delivery.detail)
        assertTrue(detail.length <= 80 && detail.endsWith("…"))
        assertEquals(3, delivery.steps.size)
        // Oversized generic text and playback position clamp cleanly.
        val longGeneric = decode("""{"component":"generic","title":null,"text":"${"word ".repeat(50)}"}""") as Push
        assertEquals("", longGeneric.title)
        assertTrue(longGeneric.text.length <= 160 && longGeneric.text.endsWith("…"))
        val playback = decode("""{"component":"playback","title":"Daybreak","artist":"June","length_s":180,"position_s":240,"playing":true}""") as PlaybackCard
        assertEquals(180, playback.positionS)
        // Completely empty payload still throws rather than showing a blank card.
        assertTrue(runCatching { decode("""{}""") }.isFailure)
        assertTrue(runCatching { decode("""{"component":"other"}""") }.isFailure)
    }

    @Test fun moviePrefsUpgradeAndVisibility() {
        val movie = MovieCard(MUSE_SLOT, "Past Lives", timings = listOf(LocalTime.of(19, 30)))
        assertTrue(arrivalShows(movie, CardPrefs(), engaged = true))
        assertFalse(arrivalShows(movie, CardPrefs(shown = CardKind.entries.toSet() - CardKind.Movie), engaged = true))
        // Saved prefs from before Movie existed should still show Movie while keeping previous choices.
        val migrated = resolveShown(hidden = null, legacyShown = setOf("Weather", "Today"))
        assertEquals(setOf(CardKind.Weather, CardKind.Today, CardKind.Movie, CardKind.Journal), migrated)
        val explicitlyHidden = resolveShown(hidden = setOf("Movie", "Delivery"), legacyShown = setOf("Weather"))
        assertFalse(CardKind.Movie in explicitlyHidden)
        assertFalse(CardKind.Delivery in explicitlyHidden)
        assertTrue(CardKind.Weather in explicitlyHidden)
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
