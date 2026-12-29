package com.sh1vvy.companion.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.Form
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class WordLayoutsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 27, 9, 10, 0, 0, zone)
    private val say = Say { id, args -> "s$id" + args.joinToString(" ", prefix = " ") }

    private fun row(i: Int) = AnswerCard.Row("Row $i", AnswerCard.When.At(LocalTime.of(9 + i, 0)), note = "$i km", pick = i == 6)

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
        AlarmCard("a", now.plusDays(1), "Weekdays", canSkip = true),
        DeliveryCard("d", "Out for delivery", "Books · Arriving by 6 pm", listOf(DeliveryCard.Step("Next stop", "Front desk", done = false))),
        MovieCard("m", "Past Lives", "INOX Junction", LocalDate.of(2026, 12, 27), listOf(LocalTime.of(19, 30)), "IMAX", "G12, G13", "Audi 2"),
        MovieCard("m", "Pather Panchali"),
        Brief(false, LocalDate.of(2026, 12, 27), listOf(Glyph.Sun to "Contai · 23°")),
        WeatherCard("w", "Contai", 21, "Rain", 26, 18, listOf(WeatherCard.Hour(LocalTime.of(9, 0), 22), WeatherCard.Hour(LocalTime.of(11, 0), 24))),
        WeatherCard("w", "Contai", 21, "Partly cloudy", 26, 18),
        MovieCard("m", "In the Mood for Love", timings = listOf(LocalTime.of(14, 15), LocalTime.of(17, 30)), format = "2D"),
        JournalCard("j", LocalDate.of(2026, 12, 27), emptyList(), evening = true),
        TodayCard("t", LocalDate.of(2026, 12, 27), listOf(
            TodayCard.Event(LocalTime.of(17, 30), "Review", LocalTime.of(19, 30)), TodayCard.Event(LocalTime.of(19, 30), "Dinner", LocalTime.of(17, 30)), TodayCard.Event(null, "Break"),
        )),
        TodayCard("t", LocalDate.of(2026, 12, 27), listOf(TodayCard.Event(LocalTime.of(20, 30), "Dinner", LocalTime.of(19, 30)))),
        MovieCard("m", "Past Lives", date = LocalDate.of(2026, 12, 27), timings = List(6) { LocalTime.of(8 + 2 * it, 0) }),
    ) + Form.entries.map { AnswerCard(MUSE_SLOT, "An answer", look = it, rows = List(8) { i -> row(i) }) } + listOf(
        AnswerCard(MUSE_SLOT, "An answer", "Topic", "And a note", List(6, ::row), listOf(AnswerCard.Fact("Gate", "4"))),
        AnswerCard(MUSE_SLOT, "An answer", rows = List(3) { row(it).copy(label = null, times = List(6) { h -> LocalTime.of(10 + 2 * h, 15) }) }),
        AnswerCard(MUSE_SLOT, "Film today", "Topic", "And a note", listOf(AnswerCard.Row("Regal", times = List(6) { h -> LocalTime.of(10 + 2 * h, 15) }))),
        AnswerCard(MUSE_SLOT, "Film", rows = listOf(AnswerCard.Row("Regal", times = List(2) { h -> LocalTime.of(10 + 2 * h, 15) }))),
        AnswerCard(MUSE_SLOT, "An answer", "Topic", "And a note", List(3) { row(it).copy(text = "A name as long as forty letters can be, $it", label = null, times = List(4) { h -> LocalTime.of(10 + 3 * h, 15) }) }),
        AnswerCard(MUSE_SLOT, "Moved", rows = listOf(row(6).copy(was = AnswerCard.When.Words("Room 2")))),
        AnswerCard(MUSE_SLOT, "Won by 6", "Final", "A note", facts = List(4) { AnswerCard.Fact("Name $it", "$it") }),
        AnswerCard(MUSE_SLOT, "Won by 6", facts = List(1) { AnswerCard.Fact("Name $it", "$it") }),
        AnswerCard(MUSE_SLOT, "Canberra", note = "Halfway between"),
        JournalCard("j", LocalDate.of(2026, 12, 27), List(5) { JournalCard.Line(LocalTime.of(9 + it, 0), "Boat $it", "Blue") }),
    )

    private fun words(card: Card, tall: Boolean = false, page: Int = 0) = composeWords(card, now, 0L, false, Locale.UK, say, tall, page)

    /** Room for Muse as it's drawn, as shares of the screen. */
    private fun body(m: MuseSpot, aspect: Float): Zone {
        val r = m.radius(aspect)
        return Zone(m.x - r * m.form.side / aspect, m.y - r * m.form.up, m.x + r * m.form.side / aspect, m.y + r * m.form.down)
    }

    @Test fun nothingOverlapsEitherWayUp() {
        for (card in cards) for (tall in listOf(false, true)) for (page in 0 until words(card, tall).pages) {
            val c = words(card, tall, page)
            val frame = Frame(tall)
            val rooms = c.pieces.map { it.zone } + listOfNotNull(c.track?.zone)
            rooms.forEach { z ->
                assertTrue("$card $tall $z on screen", z.left >= 0.05f && z.right <= 0.95f && z.top >= 0.05f && z.bottom <= 0.96f && z.width > 0f && z.height > 0f)
                assertFalse("$card $tall $z clears the clock", z.overlaps(frame.clock))
                if (c.actions.isNotEmpty() || c.status != null) assertTrue("$card $tall $z clears the touches", z.bottom <= frame.actionY - (if (tall) .03f else .058f))
            }
            for (i in rooms.indices) for (j in i + 1 until rooms.size) assertFalse("$card $tall ${rooms[i]} / ${rooms[j]}", rooms[i].overlaps(rooms[j]))
            for (aspect in if (tall) listOf(1080f / 2340f) else listOf(2340f / 1080f, 16f / 10f)) {
                val muse = body(museFor(card, now, tall), aspect)
                assertTrue("$card $tall Muse on screen $muse", muse.left >= 0f && muse.right <= 1.001f && muse.top >= 0f)
                rooms.forEach { assertFalse("$card $tall Muse $muse clears $it", muse.overlaps(it.copy(top = it.top + .012f, right = it.right - .001f))) }
            }
        }
    }

    @Test fun bigWordsStartOnOneEdge() {
        for (card in cards) for (tall in listOf(false, true)) {
            val big = words(card, tall).pieces.filter { it.voice == Voice.Loud || it.voice == Voice.Quiet }
            assertEquals("$card", setOf(Frame(tall).left), big.map { it.zone.left }.toSet())
        }
    }

    @Test fun museTurnsIntoWhatTheCardIsAbout() {
        fun form(card: Card, at: ZonedDateTime = now) = museFor(card, at, false).form
        val night = now.withHour(23)
        assertEquals(Sky.entries, listOf("Clear", "Partly cloudy", "Cloudy", "Foggy", "Drizzle", "Rain", "Snow", "Thunderstorms", "").map(::skyFor))
        assertEquals(
            listOf(Form.Sun, Form.Partly, Form.Cloud, Form.Cloud, Form.Rain, Form.Rain, Form.Snow, Form.Storm, Form.Cloud),
            listOf("Clear", "Partly cloudy", "Cloudy", "Foggy", "Drizzle", "Rain", "Snow", "Thunderstorms", "").map { form(WeatherCard("w", "Contai", 21, it)) },
        )
        assertEquals("no sun at night", Form.Moon, form(WeatherCard("w", "Contai", 21, "Clear"), night))
        assertEquals(Form.Moon, form(cards.first { it is TodayCard }, night))
        assertEquals(
            listOf(Form.Record, Form.Timer, Form.Bell, Form.Parcel, Form.Reel, Form.Page, Form.Cloud),
            listOf(cards[2], cards[4], AlarmCard("a", now), DeliveryCard("d", "x"), MovieCard("m", "x"), JournalCard("j", now.toLocalDate(), emptyList()), Push("", "x")).map { form(it) },
        )
    }

    @Test fun theTimerRunsOutOverTheLastHour() {
        fun left(minutes: Long) = museFor(ReminderCard("r", "x", now.plusMinutes(minutes)), now, false).level
        assertEquals(1f, left(600), 0f)
        assertEquals(.5f, left(30), 1e-3f)
        assertEquals(0f, left(0), 0f)
        assertEquals(0f, left(-90), 0f)
    }

    @Test fun theLineMeasuresAndKeepsItsLength() {
        val z = Zone(0f, 0f, 1f, 1f)
        for (at in listOf(0f, .3f, 1f, 7f)) for (n in listOf(2, 15, 90)) {
            val line = Track(z, at).cells(n)
            assertEquals(n, line.length)
            assertEquals(1, line.count { it == '#' })
        }
        assertEquals("====#-----", Track(z, .45f).cells(10))
        assertEquals("o--o------", Track(z, null, stops = listOf(0f, 1f / 3)).cells(10))
        assertEquals("where it is wins over a stop", "o==#--o---", Track(z, 1f / 3, stops = listOf(0f, 1f / 3, 2f / 3)).cells(10))
        assertEquals("", Track(z, 0f).cells(0))
        assertEquals(0f, dayShare(LocalTime.of(3, 0)), 0f)
        assertEquals(.5f, dayShare(LocalTime.of(15, 0)), 1e-4f)
    }

    @Test fun atMostOneThingIsRed() {
        for (card in cards) for (tall in listOf(false, true)) {
            val c = words(card, tall)
            // An hour and its "am" are one thing.
            val red = c.pieces.count { p -> p.bits.any { it.accent } } + if (c.track?.red == true) 1 else 0
            assertTrue("$card has $red accents", red <= 1)
        }
    }

    @Test fun theDaysLineOnlyMarksNowOnceTheDayHasStarted() {
        val day = cards.first { it is TodayCard }
        fun mark(hour: Int) = composeWords(day, now.withHour(hour), 0L, true, Locale.UK, say).track!!.at
        assertNull(mark(2))
        assertEquals(0f, mark(6)!!, .01f)
    }

    @Test fun tomorrowsHighHasItsOwnLabel() {
        val card = WeatherCard("w", "Contai", 21, "Cloudy", dailyHighs = mapOf(now.toLocalDate().plusDays(1) to 27))
        for (tall in listOf(false, true)) {
            val (name, value) = words(card, tall).pieces.takeLast(2)
            assertEquals(Voice.Label to Voice.Value, name.voice to value.voice)
            assertEquals("27°", value.text)
            assertEquals(name.zone.left, value.zone.left, 0f)
            assertTrue(name.zone.bottom < value.zone.top)
        }
    }

    @Test fun listsKeepLabelsAndWordsInTheirColumns() {
        for (card in cards.filter { it is TodayCard || it is Brief || it is JournalCard }) for (tall in listOf(false, true)) {
            val lines = words(card, tall).pieces.filter { it.voice == Voice.Entry }
            assertTrue("$card", lines.map { it.zone.left }.toSet().size <= 1)
        }
    }

    private fun texts(card: Card, tall: Boolean = false) = words(card, tall).pieces.map { it.text }

    @Test fun aLongListTurnsThroughAllOfItAndSaysWhereItIs() {
        for (count in listOf(5, 8, 11, 24)) for (tall in listOf(false, true)) {
            val card = AnswerCard(MUSE_SLOT, "An answer", rows = List(count) { row(it % 12).copy(text = "Row $it") })
            val pages = List(words(card, tall).pages) { words(card, tall, it) }
            assertEquals(List(count) { "Row $it" }, pages.flatMap { p -> p.pieces.map { it.text } }.filter { it.startsWith("Row ") })
            assertTrue(pages.all { it.pages == pages.size })
            if (pages.size > 1) assertTrue(pages.all { it.pieces.first().text.startsWith("s") })
            // Nothing jumps between pages: the title and the first line keep their places.
            assertEquals(1, pages.map { p -> p.pieces.single { it.voice == Voice.Loud }.zone }.toSet().size)
            assertEquals(1, pages.map { p -> p.pieces.first { it.text == "Row ${pages.indexOf(p) * (pages[0].pieces.count { it.text.startsWith("Row ") })}" }.zone.bottom }.toSet().size)
            assertEquals(words(card, tall).pieces, words(card, tall, pages.size).pieces)
        }
        assertEquals(1, words(AnswerCard(MUSE_SLOT, "An answer", rows = List(3, ::row))).pages)
    }

    @Test fun aLongDayAndManyShowingsTurnTooWithOneRedThingAtMost() {
        val day = TodayCard("t", now.toLocalDate(), List(16) { TodayCard.Event(LocalTime.of(8, 0).plusMinutes(50L * it), "Event $it") })
        val film = MovieCard("m", "Past Lives", date = now.toLocalDate(), timings = List(12) { LocalTime.of(10 + it, 0) })
        val one = AnswerCard(MUSE_SLOT, "Film today", rows = listOf(AnswerCard.Row("Regal", times = List(12) { LocalTime.of(10 + it, 0) })))
        for (card in listOf(day, film, one)) for (tall in listOf(false, true)) {
            val pages = List(words(card, tall).pages) { words(card, tall, it) }
            assertTrue("$card", pages.size > 1)
            for (p in pages) assertTrue("$card", p.pieces.flatMap { it.bits }.count { it.accent } <= 1)
        }
    }

    @Test fun aSwapSaysWhatEachTimeWas() {
        val at = LocalTime.of(17, 30) to LocalTime.of(19, 30)
        fun day(vararg e: TodayCard.Event) = TodayCard("t", now.toLocalDate(), e.toList())
        val swap = day(TodayCard.Event(at.second, "Dinner", at.first), TodayCard.Event(at.first, "Review", at.second))
        assertEquals(listOf("5:30 pm", "Review", "s${R.string.words_was} 7:30 pm", "7:30 pm", "Dinner", "s${R.string.words_was} 5:30 pm"), texts(swap).drop(2))
        assertTrue(texts(swap)[1].startsWith("s${R.string.words_swapped}"))
        val moved = day(TodayCard.Event(at.second, "Dinner", LocalTime.of(20, 0)), TodayCard.Event(at.first, "Review", at.second))
        assertTrue("only a true exchange is a swap", texts(moved)[1].startsWith("s${R.string.words_moved}"))
        assertEquals(Form.Swap, museFor(swap, now, false).form)
        val same = day(TodayCard.Event(at.first, "Review", at.first))
        assertTrue("nothing moved", same.moved.isEmpty() && museFor(same, now, false).form == Form.Sun)
    }

    @Test fun tonightsShowtimesLeaveOutTheOnesThatHaveStarted() {
        val card = MovieCard("m", "Past Lives", date = now.toLocalDate(), timings = List(6) { LocalTime.of(8 + 2 * it, 0) })
        val shown = words(card).pieces.filter { it.voice == Voice.Value }
        assertEquals(listOf("10am", "12pm", "2pm", "4pm"), shown.map { it.text })
        assertTrue(shown.first().bits.single().accent)
        val tomorrow = words(card.copy(date = now.toLocalDate().plusDays(1))).pieces.filter { it.voice == Voice.Value }
        assertEquals("8am", tomorrow.first().text)
    }

    @Test fun longNamesKeepAllOfThemselvesAndTheirTimes() {
        val names = listOf("Regal City Centre, Longtown", "Odeon Garden Mall, Middleham", "Plaza Junction, Middleham")
        val rows = names.map { AnswerCard.Row(it, times = List(4) { h -> LocalTime.of(9 + 3 * h, 45) }) }
        for (tall in listOf(false, true)) {
            val shown = texts(AnswerCard(MUSE_SLOT, "Film today", rows = rows), tall)
            assertTrue("$shown", shown.containsAll(names) && shown.none { "…" in it })
        }
    }

    @Test fun theNextShowingOfAllIsRedAndTheOnesThatHaveStartedStepBack() {
        fun row(name: String, vararg hours: Int) = AnswerCard.Row(name, times = hours.map { LocalTime.of(it, 30) })
        val card = AnswerCard(MUSE_SLOT, "Film today", rows = listOf(row("Regal City Centre, Longtown", 8, 17), row("Odeon Garden Mall, Middleham", 10, 20)))
        val times = words(card, tall = true).pieces.filter { it.voice == Voice.Entry }.flatMap { it.bits }
        assertEquals("10:30 am", times.single { it.accent }.text)
        assertEquals("8:30 am", times.single { it.soft }.text)
        val tomorrow = words(card.copy(title = "Film tomorrow"), tall = true).pieces.flatMap { it.bits }
        assertTrue(tomorrow.none { it.accent || it.soft })
    }

    @Test fun oneThingWithSeveralTimesShowsThemBig() {
        val card = AnswerCard(MUSE_SLOT, "Film today", rows = listOf(AnswerCard.Row("Regal", times = List(6) { LocalTime.of(7 + 2 * it, 0) })))
        val values = words(card).pieces.filter { it.voice == Voice.Value }
        assertEquals(4, values.size)
        assertEquals("the next one is the red one", "11am", values.flatMap { it.bits }.single { it.accent }.text)
        val whenever = words(card.copy(title = "Film tomorrow")).pieces.filter { it.voice == Voice.Value }
        assertTrue("only today has a next one", whenever.first().text == "7am" && whenever.none { it.bits.any(Bit::accent) })
    }

    @Test fun aMessageNeverBreaksBetweenTwoFigures() {
        assertEquals("Regal Hindi 3D 11am, 5:20pm." to "No English shows today.", splitMessage("Regal Hindi 3D 11am, 5:20pm. No English shows today."))
        assertEquals("Regal Hindi 3D at 11am, 5:20pm and then nothing" to null, splitMessage("Regal Hindi 3D at 11am, 5:20pm and then nothing"))
    }

    @Test fun aRowOfTimesSaysAmAndPmOnce() {
        val times = listOf(LocalTime.of(10, 0), LocalTime.of(11, 15), LocalTime.of(14, 15), LocalTime.of(20, 0))
        assertEquals("10  11:15 am  2:15  8 pm", timesLine(times, false))
        assertEquals("10:00  11:15  14:15  20:00", timesLine(times, true))
        assertEquals("", timesLine(emptyList(), false))
    }

    @Test fun shortKeepsWholeCharacters() {
        assertEquals("Tea", short("Tea", 3))
        assertEquals("Te…", short("Teas", 3))
        assertEquals("🌙…", short("🌙🌙🌙", 2))
    }

    @Test fun touchesMatchWhatTheCardsAllowed() {
        assertTrue("Muse's music is display only", words(cards[2]).actions.isEmpty())
        assertEquals(listOf(CardAction.PlayPause, CardAction.Previous, CardAction.Next), words(cards[3]).actions.map { it.action })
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
            assertTrue(json, words(card).pieces.isNotEmpty())
        }
    }
}
