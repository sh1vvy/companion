package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

class MuseCardTest {
    private val now = ZonedDateTime.parse("2026-12-27T23:30:00+05:30")
    private fun decode(body: String) = museCard(body, now, "Playback")

    @Test fun oversizedPayloadsStayWithinCardTextAndRowLimits() {
        val long = "x".repeat(100_000)
        val generic = decode("""{"title":"$long","text":"$long"}""") as Push
        assertEquals(40, generic.title.length)
        assertEquals(160, generic.text.length)

        val rows = List(10_000) { """{"title":"event $it"}""" }.joinToString(",")
        val today = decode("""{"component":"today","events":[null,{},$rows]}""") as TodayCard
        assertEquals(List(16) { "event $it" }, today.events.map { it.title })
        assertEquals(MUSE_SLOT, today.id)
    }

    @Test fun answersDecodeByTheirParts() {
        val card = decode("""{"component":"answer","title":"Two films","topic":"INOX","look":"Reel","note":"n","rows":[
            {"text":"Past Lives","times":["19:30","x","22:15"],"pick":true},{"label":"no text"},{"text":"Gym","at":"19:30","was":"18:00"},{"text":"Milk","label":"1 cup","was":"2 cups"}],
            "facts":[{"label":"Screen","value":"2"},{"label":"empty"}]}""") as AnswerCard
        assertEquals(com.sh1vvy.companion.face.Form.Reel, card.look)
        assertEquals(listOf("Past Lives", "Gym", "Milk"), card.rows.map { it.text })
        assertEquals(listOf(LocalTime.of(19, 30), LocalTime.of(22, 15)), card.rows[0].times)
        assertEquals(AnswerCard.When.At(LocalTime.of(18, 0)), card.rows[1].was)
        assertEquals(AnswerCard.When.Words("1 cup"), card.rows[2].label)
        assertEquals(listOf(AnswerCard.Fact("Screen", "2")), card.facts)
        assertNull((decode("""{"component":"answer","title":"A","look":"dragon"}""") as AnswerCard).look)
        val rows = List(500) { """{"text":"r","times":[${List(500) { "\"10:00\"" }.joinToString(",")}]}""" }.joinToString(",")
        val huge = decode("""{"component":"answer","title":"A","rows":[$rows]}""") as AnswerCard
        assertTrue(huge.rows.size == 24 && huge.rows.all { it.times.size == 12 })
    }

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
        assertEquals(5, movieNulls.timings.size)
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

    @Test fun clipTextHandlesExactLimitWhitespacePunctuationAndMidWord() {
        assertEquals("exact", clipText("exact", 5))
        // Leading/trailing whitespace pushes length over limit, but trimmed fits without ellipsis.
        assertEquals("fits", clipText("  fits  ", 5))
        // Word boundary at or past 3/5 of limit trims cleanly on space and strips trailing punctuation.
        assertEquals("Hello world…", clipText("Hello world, more words here", 15))
        assertEquals("Alpha beta…", clipText("Alpha beta: gamma delta", 13))
        // Space before 3/5 of limit falls back to cutting mid-word.
        val mid = clipText("Hi supercalifragilistic", 10)
        assertEquals("Hi superc…", mid)
        assertEquals(10, mid.length)
        // All-punctuation prefix falls back to the raw cut instead of empty string.
        assertEquals("---------…", clipText("---------------", 10))
    }

    @Test fun weatherDecodingEnforcesRangesStrictTypesAndHourLimit() {
        // Temperature bounds -100..70 inclusive.
        val low = decode("""{"component":"WEATHER","city":"Contai","now_c":-100,"summary":"Frigid","high_c":70,"low_c":-100}""") as WeatherCard
        assertEquals(-100, low.nowC)
        assertEquals(70, low.highC)
        assertEquals(-100, low.lowC)
        // Out-of-range optional high/low become null without breaking the card.
        val badOpt = decode("""{"component":"weather","city":"Contai","now_c":23,"summary":"Clear","high_c":71,"low_c":-101}""") as WeatherCard
        assertNull(badOpt.highC)
        assertNull(badOpt.lowC)
        // Out-of-range or non-integer now_c falls back to generic Push using summary.
        for (badTemp in listOf("-101", "71", "23.5", "true", "\"23\"")) {
            val fallback = decode("""{"component":"weather","city":"Contai","now_c":$badTemp,"summary":"Humid"}""")
            assertEquals(Push("Weather", "Humid"), fallback)
        }
        // Invalid hour entries are skipped while valid entries up to 5 are kept.
        val hours = decode("""{"component":"weather","city":"Contai","now_c":24,"summary":"Clear","hours":[
            "bad", {"at":"bad","c":20}, {"at":"01:00","c":20.5}, {"at":"01:00","c":71},
            {"at":"02:00","c":21}, {"at":"03:00","c":22}, {"at":"04:00","c":23},
            {"at":"05:00","c":24}, {"at":"06:00","c":25}, {"at":"07:00","c":26}]}""") as WeatherCard
        assertEquals(5, hours.hours.size)
        assertEquals(LocalTime.of(2, 0), hours.hours.first().at)
        assertEquals(LocalTime.of(6, 0), hours.hours.last().at)
    }

    @Test fun todayAlarmReminderAndPlaybackEdgeCases() {
        // Today: empty events is valid; invalid date falls back to today; bad rows skipped; bad time becomes null.
        assertEquals(
            TodayCard(MUSE_SLOT, now.toLocalDate(), emptyList()),
            decode("""{"component":"today","date":"2026-02-29","events":[]}"""),
        )
        val today = decode("""{"component":"today","date":"2026-12-30","events":[
            "skip", {"at":"09:00"}, {"at":"bad","title":"First"},
            {"at":"10:00","title":"Second"}, {"at":"11:00","title":"Third"}, {"at":"12:00","title":"Fourth"}]}""") as TodayCard
        assertEquals(LocalDate.of(2026, 12, 30), today.day)
        assertEquals(
            listOf(TodayCard.Event(null, "First"), TodayCard.Event(LocalTime.of(10, 0), "Second"), TodayCard.Event(LocalTime.of(11, 0), "Third"), TodayCard.Event(LocalTime.of(12, 0), "Fourth")),
            today.events,
        )

        // Alarm: future time stays today, exact-now rolls to tomorrow, explicit past date stays on that date.
        val laterToday = decode("""{"component":"alarm","at":"23:45","repeats":"Weekdays"}""") as AlarmCard
        assertEquals(now.withHour(23).withMinute(45), laterToday.at)
        assertEquals("Weekdays", laterToday.repeats)
        val exactNowRolls = decode("""{"component":"alarm","at":"23:30"}""") as AlarmCard
        assertEquals(now.plusDays(1), exactNowRolls.at)
        val explicitPast = decode("""{"component":"alarm","at":"06:00","date":"2026-12-27"}""") as AlarmCard
        assertEquals(now.withHour(6).withMinute(0), explicitPast.at)

        // Reminder: without date stays on today even if time is earlier today; invalid date falls back to today.
        val rem = decode("""{"component":"reminder","title":"Call","at":"08:00","date":"bad"}""") as ReminderCard
        assertEquals(now.withHour(8).withMinute(0), rem.at)
        assertEquals(Push("Reminder", "Call"), decode("""{"component":"reminder","title":"Call","at":"bad"}"""))

        // Playback: boundaries 1..86400, negative position clamps to 0, strict bool/int, default/custom service.
        val pb = decode("""{"component":"playback","title":"Song","artist":"Artist","length_s":86400,"position_s":-10,"playing":false,"service":"   "}""") as PlaybackCard
        assertEquals(0, pb.positionS)
        assertEquals(86400, pb.lengthS)
        assertFalse(pb.playing)
        assertEquals("Playback", pb.service)
        val customService = decode("""{"component":"playback","title":"Song","artist":"Artist","length_s":1,"position_s":1,"playing":true,"service":"TIDAL"}""") as PlaybackCard
        assertEquals("TIDAL", customService.service)
        for (bad in listOf(
            """{"component":"playback","title":"Song","artist":"A","length_s":0,"position_s":0,"playing":true}""",
            """{"component":"playback","title":"Song","artist":"A","length_s":86401,"position_s":0,"playing":true}""",
            """{"component":"playback","title":"Song","artist":"A","length_s":180,"position_s":0,"playing":"true"}""",
            """{"component":"playback","title":"Song","artist":"A","length_s":180.5,"position_s":0,"playing":true}""",
        )) {
            assertEquals(Push("Playback", "Song"), decode(bad))
        }
    }

    @Test fun deliveryMovieAndFallbackPushEdgeCases() {
        // Delivery: omitted steps -> empty, done defaults true including when non-boolean, incomplete steps skipped.
        val del = decode("""{"component":"delivery","title":"Parcel","steps":[
            {"when":"Now"}, {"when":"08:00","what":"Packed"}, {"when":"09:00","what":"Shipped","done":"no"}]}""") as DeliveryCard
        assertEquals(
            listOf(DeliveryCard.Step("08:00", "Packed", true), DeliveryCard.Step("09:00", "Shipped", true)),
            del.steps,
        )

        // Movie: trimmed timings, non-string/null skipped, capped at 4.
        val mov = decode("""{"component":"movie","title":"Past Lives","timings":[null,123," 14:15 ","bad","18:30"]}""") as MovieCard
        assertEquals(listOf(LocalTime.of(14, 15), LocalTime.of(18, 30)), mov.timings)

        // Fallback priority, non-string component -> generic, underscore/hyphen labels, title/body deduplication, control chars.
        assertEquals(Push("", "Hello world"), decode("""{"component":123,"text":"Hello\r\n\tworld"}"""))
        assertEquals(Push("", "Only title"), decode("""{"title":"Only title"}"""))
        assertEquals(Push("Heading", "Detail line"), decode("""{"component":"flight_status","heading":"Heading","detail":"Detail line","message":"Ignored"}"""))
        assertEquals(Push("Flight status", "Boarding"), decode("""{"component":"flight_status","name":"Boarding"}"""))
        assertEquals(Push("", "Flight status"), decode("""{"component":"flight-status","name":"Flight status"}"""))
        assertEquals(Push("Train", "Platform 2"), decode("""{"component":"train","subtitle":"Platform 2"}"""))
    }

    @Test fun clearInvalidatesExpiryEvenWhenTheSameCardInstanceReturns() {
        val card = Push("", "Stretch")
        try {
            Cards.show(card)
            val old = checkNotNull(Cards.pushed.value)
            Cards.clear()
            assertNull(Cards.pushed.value)
            Cards.show(card)
            val current = checkNotNull(Cards.pushed.value)
            Cards.expire(old)
            assertSame(current, Cards.pushed.value)
            Cards.expire(current)
            Cards.expire(current)
            assertNull(Cards.pushed.value)
        } finally {
            Cards.clear()
        }
    }

    @Test fun malformedFallbackFieldsAreSkippedWithoutStringifyingNestedValues() {
        assertEquals(Push("Train", "Platform 2"), decode("""
            {"component":"train","title":{},"text":["ignored"],"detail":false,"message":"Platform 2"}
        """))
        assertThrows(IllegalStateException::class.java) {
            decode("""{"component":"train","name":null,"body":{"text":"nested"},"subtitle":42}""")
        }
    }
}
