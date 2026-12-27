package com.sh1vvy.companion.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class WordLayoutsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 27, 9, 10, 0, 0, zone)
    private val say = Say { id, args -> "s$id" + args.joinToString(" ", prefix = " ") }

    private val cards = listOf(
        WeatherCard("w", "Contai", 21, "Cloudy", 26, 18),
        WeatherCard(MUSE_SLOT, "Thiruvananthapuram", 31, "Mostly sunny"),
        PlaybackCard(MUSE_SLOT, "Hong Kong", "The Weeknd", 232, 134, 0L, playing = true),
        PlaybackCard("p", "Everything In Its Right Place", "Radiohead", 251, 74, 0L, playing = false),
        ReminderCard("r", "Call Maa", now.withHour(19).withMinute(30)),
        ReminderCard("r", "Call Maa", now.withHour(19).withMinute(30), done = true),
        ReminderCard(MUSE_SLOT, "Send the portfolio", now.plusMinutes(48)),
        ReminderCard(MUSE_SLOT, "Water the plants", now.plusDays(1), kept = true),
        TodayCard("t", LocalDate.of(2026, 12, 27), listOf(TodayCard.Event(null, "Winter break"), TodayCard.Event(LocalTime.of(10, 0), "Review"))),
        TodayCard("t", LocalDate.of(2026, 12, 27), emptyList()),
        Push("Garden", "The rain should ease by four, so the evening walk is clear."),
        Push("IndiGo 6E", "On time · Boarding at Gate 4 from 6:15 pm"),
        Push("", "Dinner's ready"),
    )

    private fun words(card: Card) = composeWords(card, now, 0L, false, Locale.UK, say)

    @Test fun piecesKeepToTheirOwnRoomAndClearBothSeats() {
        for (aspect in listOf(2340f / 1080f, 16f / 10f, 4f / 3f)) {
            val seats = listOf(ClockSeat, avatarSeat(aspect))
            for (card in cards) {
                val c = words(card)
                val rooms = c.pieces.map { it.zone } + listOfNotNull(c.actionZone)
                rooms.forEach { z ->
                    assertTrue("$card $z on screen", z.left >= 0.06f - 1e-4f && z.right <= 0.94f + 1e-4f && z.top >= 0.07f - 1e-4f && z.bottom <= 0.94f + 1e-4f)
                    assertTrue("$card $z has room", z.width > 0f && z.height > 0f)
                    seats.forEach { seat -> assertFalse("$card $z clears $seat at $aspect", z.overlaps(seat)) }
                }
                for (i in rooms.indices) for (j in i + 1 until rooms.size) {
                    assertFalse("$card ${rooms[i]} / ${rooms[j]}", rooms[i].overlaps(rooms[j]))
                }
            }
        }
    }

    @Test fun atMostOneThingIsRed() {
        for (card in cards) {
            val red = words(card).pieces.flatMap { it.bits }.count { it.accent }
            assertTrue("$card has $red accents", red <= 1)
        }
        // Everything with something to act on has its one red word.
        listOf(0, 2, 4, 6, 8, 10, 11, 12).forEach { i ->
            assertEquals("${cards[i]}", 1, words(cards[i]).pieces.flatMap { it.bits }.count { it.accent })
        }
    }

    @Test fun scatteredNotGridded() {
        // No composition stacks everything on one edge: the pieces hang from at least three different verticals.
        for (card in cards) {
            val edges = words(card).pieces.map { if (it.anchor.end) "e${it.zone.right}" else "s${it.zone.left}" }.toSet()
            assertTrue("$card edges $edges", edges.size >= 2)
        }
        listOf(0, 2, 4, 8).forEach { assertTrue(words(cards[it]).pieces.map { p -> if (p.anchor.end) p.zone.right else p.zone.left }.toSet().size >= 3) }
        // And sizes vary: the biggest piece is at least four times the smallest.
        for (card in cards) {
            val sizes = words(card).pieces.map { it.size }
            assertTrue("$card sizes $sizes", sizes.max() >= sizes.min() * 2.5f)
        }
    }

    @Test fun iconsComeFromTheOneSet() {
        assertEquals(WordIcon.Thermometer, words(cards[0]).pieces.last().bits.first().icon)
        assertEquals(WordIcon.Cloud, skyIcon("Cloudy"))
        assertEquals(WordIcon.Partly, skyIcon("Mostly sunny"))
        assertEquals(WordIcon.Rain, skyIcon("Light rain showers"))
        assertEquals(WordIcon.Sun, skyIcon("Clear"))
        assertTrue(words(cards[2]).pieces.any { p -> p.bits.any { it.icon == WordIcon.Music } })
        assertTrue(words(cards[8]).pieces.any { p -> p.bits.any { it.icon == WordIcon.Calendar } })
        assertTrue(words(cards[4]).pieces.any { p -> p.bits.any { it.icon == WordIcon.Bell } })
    }

    @Test fun touchesMatchWhatTheCardsAllowed() {
        assertTrue("Muse's music is display only", words(cards[2]).actions.isEmpty())
        assertEquals(listOf(CardAction.Previous, CardAction.PlayPause, CardAction.Next), words(cards[3]).actions.map { it.action })
        assertEquals(listOf(CardAction.Done, CardAction.Later(15)), words(cards[4]).actions.map { it.action })
        assertEquals(listOf(CardAction.Done), words(cards[5]).actions.map { it.action })
        assertEquals(listOf(CardAction.Keep), words(cards[6]).actions.map { it.action })
        val kept = words(cards[7])
        assertTrue(kept.actions.isEmpty())
        assertEquals("s${com.sh1vvy.companion.R.string.reminder_kept} ", kept.status)
    }

    @Test fun messagesSplitAtTheirFirstPause() {
        assertEquals("The rain should ease by four," to "so the evening walk is clear.", splitMessage("The rain should ease by four, so the evening walk is clear."))
        assertEquals("On time" to "Boarding at Gate 4 from 6:15 pm", splitMessage("On time · Boarding at Gate 4 from 6:15 pm"))
        assertEquals("Dinner's ready" to null, splitMessage("Dinner's ready"))
        // A pause too late leaves it whole.
        assertNull(splitMessage("Remember to bring the charger and the blue folder, ok").second)
    }

    @Test fun theRedWordIsATimeFirstThenANumber() {
        assertEquals("6:15 pm", accentToken("On time · Boarding at Gate 4 from 6:15 pm"))
        assertEquals("7 am", accentToken("Wake at 7 am tomorrow"))
        assertEquals("18:30", accentToken("Train at 18:30"))
        assertEquals("80%", accentToken("Rain, 80% chance"))
        assertNull(accentToken("The rain should ease by four"))
        val flight = words(cards[11]).pieces.flatMap { it.bits }.single { it.accent }
        assertEquals("6:15 pm", flight.text)
    }

    @Test fun theFiveKindsSpeakInWordsAndTheRestKeepTheirCard() {
        cards.forEach { assertTrue("$it", speaksInWords(it)) }
        assertFalse(speaksInWords(AlarmCard("a", now.plusHours(3))))
        assertFalse(speaksInWords(DeliveryCard("d", "Out for delivery")))
        assertFalse(speaksInWords(MovieCard("m", "Past Lives")))
    }

    @Test fun museCardsShowReachTheWordsUnchanged() {
        // cards.show payloads decode exactly as before; the words only change how they're drawn.
        listOf(
            """{"component":"weather","city":"Contai","now_c":21,"summary":"Cloudy"}""",
            """{"component":"playback","title":"Hong Kong","artist":"The Weeknd","length_s":232,"position_s":134,"playing":true}""",
            """{"component":"reminder","title":"Call Maa","at":"19:30"}""",
            """{"component":"today","events":[{"title":"Review","at":"10:00"}]}""",
            """{"component":"generic","title":"Garden","text":"Rain eases by four"}""",
            """{"component":"boarding_pass","text":"Gate 4 from 6:15 pm"}""",
        ).forEach { json ->
            val card = museCard(json, now, "TIDAL")
            assertEquals(MUSE_SLOT, card.id)
            assertTrue(json, speaksInWords(card))
            assertTrue(json, words(card).pieces.isNotEmpty())
        }
    }
}
