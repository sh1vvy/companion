package com.sh1vvy.companion

import com.sh1vvy.companion.cards.AlarmCard
import com.sh1vvy.companion.cards.CardAction
import com.sh1vvy.companion.cards.CardKind
import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.DeckState
import com.sh1vvy.companion.cards.MovieCard
import com.sh1vvy.companion.cards.PHONE_ALARM
import com.sh1vvy.companion.cards.PlaybackCard
import com.sh1vvy.companion.cards.ReminderCard
import com.sh1vvy.companion.cards.Shelf
import com.sh1vvy.companion.cards.Swipe
import com.sh1vvy.companion.cards.TodayCard
import com.sh1vvy.companion.cards.WeatherCard
import com.sh1vvy.companion.cards.applied
import com.sh1vvy.companion.cards.arrivalShows
import com.sh1vvy.companion.cards.bigTime
import com.sh1vvy.companion.cards.cardDate
import com.sh1vvy.companion.cards.dayWord
import com.sh1vvy.companion.cards.deckOf
import com.sh1vvy.companion.cards.minutesAndSeconds
import com.sh1vvy.companion.cards.shortDate
import com.sh1vvy.companion.cards.spokenTime
import com.sh1vvy.companion.cards.stepFrom
import com.sh1vvy.companion.cards.swipeMeans
import com.sh1vvy.companion.cards.withPhoneAlarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class CardsTest {
    private val now = ZonedDateTime.of(2026, 12, 27, 9, 10, 0, 0, ZoneId.of("Asia/Kolkata"))
    private val weather = WeatherCard("w", "Contai", 23, "Mostly sunny")
    private val today = TodayCard("t", LocalDate.of(2026, 12, 27), emptyList())
    private val song = PlaybackCard("p", "Risk", "Gracie Abrams", 191, 71, 1_000L, playing = true)
    private val reminder = ReminderCard("r", "Send the portfolio", now)
    private val movie = MovieCard("m", "Past Lives", "INOX Junction", timings = listOf(LocalTime.of(19, 30)))

    @Test fun `cards sit in a fixed order and hidden kinds are left out`() {
        val all = listOf(movie, reminder, song, weather, today)
        assertEquals(listOf("w", "t", "p", "r", "m"), deckOf(all, CardPrefs()).map { it.id })
        val fewer = CardPrefs(shown = CardKind.entries.toSet() - CardKind.Playback - CardKind.Weather - CardKind.Movie)
        assertEquals(listOf("t", "r"), deckOf(all, fewer).map { it.id })
    }

    @Test fun `swiping goes round through standby`() {
        val deck = listOf(weather, today)
        assertEquals("w", stepFrom(deck, null, forward = true)?.id)
        assertEquals("t", stepFrom(deck, null, forward = false)?.id)
        assertEquals("t", stepFrom(deck, "w", forward = true)?.id)
        assertNull(stepFrom(deck, "t", forward = true))
        assertNull(stepFrom(deck, "w", forward = false))
        assertNull(stepFrom(emptyList(), null, forward = true))
        // A card that's gone counts as standby.
        assertEquals("w", stepFrom(deck, "gone", forward = true)?.id)
    }

    @Test fun `a swipe needs to mean it`() {
        assertEquals(Swipe.Forward, swipeMeans(-80f, 10f, 300))
        assertEquals(Swipe.Back, swipeMeans(80f, -10f, 300))
        assertEquals(Swipe.Down, swipeMeans(10f, 90f, 300))
        assertEquals(Swipe.None, swipeMeans(0f, -90f, 300))   // up does nothing
        assertEquals(Swipe.None, swipeMeans(30f, 0f, 400))    // a slow nudge
        assertEquals(Swipe.Forward, swipeMeans(-30f, 0f, 60)) // a flick
        assertEquals(Swipe.None, swipeMeans(20f, 30f, 300))   // a wobble
    }

    @Test fun `the phone's alarm becomes a card unless someone sent a better one`() {
        val alarm = now.plusHours(20)
        assertEquals(PHONE_ALARM, withPhoneAlarm(emptyList(), alarm, now).single().id)
        assertFalse((withPhoneAlarm(emptyList(), alarm, now).single() as AlarmCard).canSkip)
        assertTrue(withPhoneAlarm(emptyList(), now.plusHours(30), now).isEmpty())
        assertTrue(withPhoneAlarm(emptyList(), now.minusMinutes(1), now).isEmpty())
        assertTrue(withPhoneAlarm(emptyList(), null, now).isEmpty())
        val ours = AlarmCard("a", alarm, "Weekdays", canSkip = true)
        assertEquals(listOf(ours), withPhoneAlarm(listOf(ours), alarm, now))
    }

    @Test fun `a new card comes forward unless hidden or in a call`() {
        assertTrue(arrivalShows(weather, CardPrefs(), engaged = false))
        assertFalse(arrivalShows(weather, CardPrefs(), engaged = true))
        assertFalse(arrivalShows(weather, CardPrefs(shown = setOf(CardKind.Today)), engaged = false))
        assertFalse(arrivalShows(null, CardPrefs(), engaged = false))
    }

    @Test fun `the shelf replaces by id and only new cards arrive`() {
        val shelf = Shelf()
        shelf.put(weather)
        val first = shelf.arrival.value
        assertEquals("w", first?.id)
        shelf.put(weather.copy(nowC = 24))
        assertSame(first, shelf.arrival.value)
        assertEquals(24, (shelf.cards.value.single() as WeatherCard).nowC)
        shelf.put(today, quietly = true)
        assertSame(first, shelf.arrival.value)
        shelf.remove("w")
        assertEquals(listOf("t"), shelf.cards.value.map { it.id })
    }

    @Test fun `actions answer at once and are passed on`() {
        val shelf = Shelf()
        val heard = mutableListOf<CardAction>()
        shelf.onAction = { _, action -> heard += action }
        shelf.put(reminder)
        shelf.act(reminder, CardAction.Done)
        assertTrue((shelf.cards.value.single() as ReminderCard).done)
        assertEquals(listOf<CardAction>(CardAction.Done), heard)
    }

    @Test fun `each action changes only what it should`() {
        val later = applied(reminder, CardAction.Later(15), 0) as ReminderCard
        assertEquals(now.plusMinutes(15), later.at)
        assertTrue(later.snoozed)
        assertFalse((applied(applied(reminder, CardAction.Done, 0), CardAction.Done, 0) as ReminderCard).done)
        // The phone's own alarm can't be skipped from here.
        val phone = AlarmCard(PHONE_ALARM, now)
        assertSame(phone, applied(phone, CardAction.Skip, 0))
        assertTrue((applied(phone.copy(canSkip = true), CardAction.Skip, 0) as AlarmCard).skipped)
        // Pausing keeps the place it had reached.
        val paused = applied(song, CardAction.PlayPause, 11_000L) as PlaybackCard
        assertFalse(paused.playing)
        assertEquals(81, paused.positionAt(99_000L))
        assertEquals(191, (applied(song, CardAction.Seek(500), 0) as PlaybackCard).positionS)
    }

    @Test fun `a playing song counts on, and stops at its end`() {
        assertEquals(71, song.positionAt(1_000L))
        assertEquals(74, song.positionAt(4_500L))
        assertEquals(191, song.positionAt(10_000_000L))
        assertEquals(71, song.positionAt(0L))
    }

    @Test fun `times read as said`() {
        assertEquals("10 am", spokenTime(LocalTime.of(10, 0), h24 = false))
        assertEquals("5:30 pm", spokenTime(LocalTime.of(17, 30), h24 = false))
        assertEquals("12 pm", spokenTime(LocalTime.NOON, h24 = false))
        assertEquals("12:05 am", spokenTime(LocalTime.of(0, 5), h24 = false))
        assertEquals("9am", spokenTime(LocalTime.of(9, 0), h24 = false, tight = true))
        assertEquals("17:30", spokenTime(LocalTime.of(17, 30), h24 = true))
        assertEquals("5:00" to "am", bigTime(LocalTime.of(5, 0), h24 = false))
        assertEquals("05:00" to null, bigTime(LocalTime.of(5, 0), h24 = true))
        assertEquals("3:40", minutesAndSeconds(220))
        assertEquals("0:07", minutesAndSeconds(7))
        val day = LocalDate.of(2026, 12, 27)
        assertEquals("Today", shortDate(day, day, "Today", "Tomorrow", java.util.Locale.ENGLISH))
        assertEquals("Tomorrow", shortDate(day.plusDays(1), day, "Today", "Tomorrow", java.util.Locale.ENGLISH))
        assertEquals("Tue, 29 Dec", shortDate(day.plusDays(2), day, "Today", "Tomorrow", java.util.Locale.ENGLISH))
    }

    @Test fun `downward swipe on standby only opens Customize when allowed`() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Job())
        val deck = DeckState(scope)
        deck.released(Swipe.Down, customize = false)
        assertFalse(deck.customizing)
        deck.released(Swipe.Down, customize = true)
        assertTrue(deck.customizing)
        // Writing state and draft lifecycle.
        deck.write(evening = true)
        deck.draftTitle = "Draft"
        deck.draftBody = "Body"
        deck.writingTimedOut()
        assertFalse(deck.writing)
        assertEquals("Draft", deck.draftTitle)
        deck.stopWriting(clear = true)
        assertEquals("", deck.draftTitle)
        assertEquals("", deck.draftBody)
    }

    @Test fun `a card gives way to shivvy's words, but a page being written stays`() {
        val deck = DeckState(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Job()))
        val card = com.sh1vvy.companion.cards.JournalCard(com.sh1vvy.companion.cards.JOURNAL_CARD, now.toLocalDate(), emptyList())
        deck.show(card)
        deck.giveWay()
        assertNull(deck.showing)
        deck.show(card)
        deck.write(evening = false)
        deck.giveWay()
        assertTrue(deck.writing)
        assertEquals(card.id, deck.showing)
    }

    @Test fun `phone alarm, swipe, shelf, action and text boundaries`() {
        // Exact 24h boundary included; 24h + 1s and exact now excluded.
        assertEquals(1, withPhoneAlarm(emptyList(), now.plusHours(24), now).size)
        assertTrue(withPhoneAlarm(emptyList(), now.plusHours(24).plusSeconds(1), now).isEmpty())
        assertTrue(withPhoneAlarm(emptyList(), now, now).isEmpty())

        // Exact swipe thresholds and diagonal tie.
        assertEquals(Swipe.None, swipeMeans(0f, 40f, 100))
        assertEquals(Swipe.Down, swipeMeans(0f, 40.1f, 100))
        assertEquals(Swipe.None, swipeMeans(50f, 50f, 100))
        assertEquals(Swipe.Back, swipeMeans(15.1f, 0f, 0))
        assertEquals(Swipe.None, swipeMeans(54f, 0f, 500))
        assertEquals(Swipe.Forward, swipeMeans(-54.1f, 0f, 500))

        // Shelf restock order preservation and act on removed card.
        val shelf = Shelf()
        val actions = mutableListOf<CardAction>()
        shelf.onAction = { _, a -> actions += a }
        shelf.put(weather, quietly = true)
        shelf.put(today, quietly = true)
        shelf.put(reminder, quietly = true)
        shelf.restock({ it.id == "w" || it.id == "r" }, listOf(song, weather.copy(nowC = 25)))
        assertEquals(listOf("w", "t", "p"), shelf.cards.value.map { it.id })
        assertEquals(25, (shelf.cards.value[0] as WeatherCard).nowC)
        shelf.act(reminder, CardAction.Done)
        assertEquals(listOf("w", "t", "p"), shelf.cards.value.map { it.id })
        assertEquals(listOf<CardAction>(CardAction.Done), actions)
        shelf.clear()
        assertTrue(shelf.cards.value.isEmpty())

        // Additional applied() transitions.
        val doneReminder = reminder.copy(done = true)
        assertSame(doneReminder, applied(doneReminder, CardAction.Later(10), 0))
        val skippedAlarm = AlarmCard("a", now, canSkip = true, skipped = true)
        assertFalse((applied(skippedAlarm, CardAction.Skip, 0) as AlarmCard).skipped)
        val prev = applied(song, CardAction.Previous, 5_000L) as PlaybackCard
        assertEquals(0, prev.positionS)
        assertEquals(5_000L, prev.sinceMs)
        assertEquals(0, (applied(song, CardAction.Seek(-5), 0) as PlaybackCard).positionS)
        val resumed = applied(song.copy(playing = false), CardAction.PlayPause, 9_000L) as PlaybackCard
        assertTrue(resumed.playing)
        assertEquals(71, resumed.positionS)
        assertEquals(9_000L, resumed.sinceMs)

        // CardText midnight/noon, dayWord and cardDate.
        assertEquals("12 am", spokenTime(LocalTime.MIDNIGHT, h24 = false))
        assertEquals("12am", spokenTime(LocalTime.MIDNIGHT, h24 = false, tight = true))
        assertEquals("00:00", spokenTime(LocalTime.MIDNIGHT, h24 = true))
        assertEquals("12:30 pm", spokenTime(LocalTime.of(12, 30), h24 = false))
        assertEquals("12:00" to "am", bigTime(LocalTime.MIDNIGHT, h24 = false))
        assertEquals("12:00" to "pm", bigTime(LocalTime.NOON, h24 = false))
        assertEquals("11:59" to "pm", bigTime(LocalTime.of(23, 59), h24 = false))
        assertEquals("0:00", minutesAndSeconds(0))
        assertEquals("60:00", minutesAndSeconds(3600))
        val day = LocalDate.of(2026, 12, 27)
        assertEquals("Today", dayWord(day, day, "Today", "Tomorrow", java.util.Locale.ENGLISH))
        assertEquals("Tomorrow", dayWord(day.plusDays(1), day, "Today", "Tomorrow", java.util.Locale.ENGLISH))
        assertEquals("Tuesday", dayWord(day.plusDays(2), day, "Today", "Tomorrow", java.util.Locale.ENGLISH))
        assertEquals("Sunday, 27 Dec", cardDate(day, java.util.Locale.ENGLISH))
    }
}
