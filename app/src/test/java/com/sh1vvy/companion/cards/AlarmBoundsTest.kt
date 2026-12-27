package com.sh1vvy.companion.cards

import androidx.compose.runtime.BroadcastFrameClock
import com.sh1vvy.companion.standby.Glance
import com.sh1vvy.companion.standby.Moment
import com.sh1vvy.companion.standby.glanceFor
import com.sh1vvy.companion.standby.momentStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.random.Random

/**
 * Alarm state bounds hardening: very many alarms, extreme past/far-future times,
 * and rapid set/cancel/reschedule/skip/snooze sequences across alarm and reminder state logic.
 */
class AlarmBoundsTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private val newYork = ZoneId.of("America/New_York")
    private val now = ZonedDateTime.of(2026, 12, 27, 22, 30, 0, 0, kolkata)
    private val morning = ZonedDateTime.of(2026, 12, 28, 5, 0, 0, 0, kolkata)
    private val words = BriefWords(
        alarmAt = { "Alarm at $it" },
        allDay = "All day",
        highOf = { place, temp -> "$place · High of $temp°" },
        overdue = "Overdue",
    )

    @Test fun veryManyAlarmsKeepOrderVisibilitySinglePhoneFallbackAndFullSwipeLoop() {
        val count = 1_000
        val alarms = List(count) { i ->
            AlarmCard("alarm-$i", now.plusMinutes((i + 1).toLong()), repeats = "Daily", canSkip = i % 2 == 0)
        }
        val weather = WeatherCard(WEATHER_CARD, "Contai", 22, "Clear")
        val reminder = ReminderCard("r-1", "Stretch", now.plusHours(2))

        // withPhoneAlarm never adds PHONE_ALARM when any AlarmCard is already present.
        val mixed = listOf(reminder) + alarms + listOf(weather)
        assertEquals(mixed, withPhoneAlarm(mixed, now.plusHours(6), now))

        // deckOf groups all 1,000 AlarmCards in stable order between Weather and Reminder.
        val prefs = CardPrefs()
        val deck = deckOf(mixed, prefs)
        assertEquals(count + 2, deck.size)
        assertEquals(WEATHER_CARD, deck.first().id)
        assertEquals("r-1", deck.last().id)
        assertEquals(alarms.map { it.id }, deck.subList(1, count + 1).map { it.id })

        // Hiding CardKind.Alarm removes all 1,000 alarms cleanly.
        val hidden = deckOf(mixed, prefs.copy(shown = prefs.shown - CardKind.Alarm))
        assertEquals(listOf(WEATHER_CARD, "r-1"), hidden.map { it.id })

        // Forward and backward stepFrom traverse every alarm and return to standby without skipping.
        var cursor: String? = null
        val visitedForward = mutableListOf<String>()
        repeat(deck.size) {
            val next = stepFrom(deck, cursor, forward = true)
            assertNotNull(next)
            visitedForward += next!!.id
            cursor = next.id
        }
        assertNull(stepFrom(deck, cursor, forward = true))
        assertEquals(deck.map { it.id }, visitedForward)

        cursor = null
        val visitedBack = mutableListOf<String>()
        repeat(deck.size) {
            val prev = stepFrom(deck, cursor, forward = false)
            assertNotNull(prev)
            visitedBack += prev!!.id
            cursor = prev.id
        }
        assertNull(stepFrom(deck, cursor, forward = false))
        assertEquals(deck.asReversed().map { it.id }, visitedBack)

        // Evening brief produces only one alarm row from phone nextAlarm, even with 1,000 AlarmCards in the deck.
        val brief = briefFor(now, prefs, deck, morning.plusHours(1), h24 = true, words = words)!!
        assertEquals(listOf(Glyph.Alarm to "Alarm at 06:00"), brief.rows)
    }

    @Test fun veryManyPushedAlarmsOccupyOneSlotAndIgnoreStaleExpiries() {
        val phoneAlarm = now.plusHours(7)
        val base = withPhoneAlarm(emptyList(), phoneAlarm, now)
        val prefs = CardPrefs()
        try {
            var previous: Presentation? = null
            repeat(1_000) { i ->
                val hour = (i / 60) % 24
                val minute = i % 60
                val card = museCard(
                    """{"component":"alarm","at":"%02d:%02d"}""".format(hour, minute),
                    now,
                    "Playback",
                ) as AlarmCard
                Cards.show(card)
                val current = checkNotNull(Cards.pushed.value)
                previous?.let { Cards.expire(it) }
                assertSame(current, Cards.pushed.value)

                val deck = deckOf(withPush(base, current.card), prefs)
                assertEquals(2, deck.size)
                assertEquals(listOf(PHONE_ALARM, MUSE_SLOT), deck.map { it.id })
                assertEquals(card, deck.last())
                previous = current
            }
            Cards.clear()
            assertNull(Cards.pushed.value)
            val afterClear = deckOf(withPush(base, Cards.pushed.value?.card), prefs)
            assertEquals(listOf(PHONE_ALARM), afterClear.map { it.id })
            Cards.expire(checkNotNull(previous))
            assertNull(Cards.pushed.value)
        } finally {
            Cards.clear()
        }
    }

    @Test fun veryManyRemindersRespectStoreCapAndSortCleanlyInFeedAndBrief() {
        val store = PrefsStoreTest.MemoryPrefs()
        val day = morning.toLocalDate()
        repeat(200) { i ->
            val saved = store.addReminder(Reminder("Item $i", morning.plusMinutes((200 - i).toLong()).toInstant()))
            assertEquals(i < MAX_REMINDERS, saved)
        }
        val stored = store.todayReminders(morning)
        assertEquals(MAX_REMINDERS, stored.size)
        assertEquals(stored.sortedBy { it.due }, stored)

        // Feed and morning brief handle hundreds of reminders directly in sorted order.
        val many = List(300) { i ->
            Reminder("Task $i", morning.plusMinutes((300 - i).toLong()).toInstant())
        }
        val feed = CardFeed({}, {}, { "" })
        val cards = feed.cards(CardData(day, null, null, null, many), kolkata)
        assertEquals(300, cards.size)
        assertEquals("Task 299", (cards.first() as ReminderCard).title)
        assertEquals("Task 0", (cards.last() as ReminderCard).title)

        val brief = briefFor(morning, CardPrefs(privateBriefs = true), cards, null, h24 = true, words = words)!!
        assertEquals("05:01 · Task 299", brief.line)
    }

    @Test fun pastAndFarFutureAlarmsNeverCrashOrLeakIntoGlanceCardOrBrief() {
        val prefs = CardPrefs(privateBriefs = true)
        val nyEvening = ZonedDateTime.of(2026, 12, 27, 22, 30, 0, 0, newYork)
        val extremes = listOf(
            // Extreme past (including LocalDate.MIN in UTC, which underflows year in negative offsets if projected blindly)
            ZonedDateTime.of(LocalDate.MIN, LocalTime.MIN, ZoneOffset.UTC),
            Instant.ofEpochMilli(Long.MIN_VALUE).atZone(ZoneOffset.UTC),
            Instant.ofEpochMilli(Long.MIN_VALUE).atZone(kolkata),
            Instant.ofEpochMilli(-1L).atZone(kolkata),
            Instant.EPOCH.atZone(ZoneOffset.UTC),
            now.minusYears(100),
            now.minusDays(1),
            now.minusNanos(1),
            // Exact now (same zone and UTC equivalent)
            now,
            now.withZoneSameInstant(ZoneOffset.UTC),
            // Beyond windows and extreme far future (including LocalDate.MAX in UTC, which overflows year in +05:30)
            now.plusDays(3),
            now.plusYears(100),
            ZonedDateTime.of(9999, 12, 31, 23, 59, 0, 0, kolkata),
            Instant.ofEpochMilli(Long.MAX_VALUE).atZone(ZoneOffset.UTC),
            Instant.ofEpochMilli(Long.MAX_VALUE).atZone(kolkata),
            ZonedDateTime.of(LocalDate.MAX, LocalTime.MAX, ZoneOffset.UTC),
        )

        for (alarm in extremes) {
            assertEquals("glanceFor($alarm)", Glance.Date, glanceFor(Moment(now, nextAlarm = alarm)))
            assertTrue("withPhoneAlarm($alarm)", withPhoneAlarm(emptyList(), alarm, now).isEmpty())
            val kolkataBrief = briefFor(now, prefs, emptyList(), alarm, h24 = true, words = words)!!
            assertTrue("kolkata briefFor($alarm)", kolkataBrief.rows.isEmpty())
            val nyBrief = briefFor(nyEvening, prefs, emptyList(), alarm, h24 = true, words = words)!!
            assertTrue("ny briefFor($alarm)", nyBrief.rows.isEmpty())
        }

        // Exact dayEnd boundary for evening brief in both zones (tomorrow 23:59:59 included, day+2 00:00 excluded).
        assertEquals(
            "Alarm at 23:59",
            briefFor(now, prefs, emptyList(), now.toLocalDate().plusDays(2).atStartOfDay(kolkata).minusSeconds(1), h24 = true, words = words)!!.line,
        )
        assertTrue(
            briefFor(now, prefs, emptyList(), now.toLocalDate().plusDays(2).atStartOfDay(kolkata), h24 = true, words = words)!!.rows.isEmpty(),
        )
        assertTrue(
            briefFor(nyEvening, prefs, emptyList(), nyEvening.toLocalDate().plusDays(2).atStartOfDay(newYork), h24 = true, words = words)!!.rows.isEmpty(),
        )

        // Exact inclusive bounds: 1ns after now, 12h (glance + card), 24h (card only).
        assertEquals(Glance.Alarm(now.plusNanos(1)), glanceFor(Moment(now, nextAlarm = now.plusNanos(1))))
        assertEquals(1, withPhoneAlarm(emptyList(), now.plusNanos(1), now).size)
        assertEquals(Glance.Alarm(now.plusHours(12)), glanceFor(Moment(now, nextAlarm = now.plusHours(12))))
        assertEquals(Glance.Date, glanceFor(Moment(now, nextAlarm = now.plusHours(12).plusNanos(1))))
        assertEquals(1, withPhoneAlarm(emptyList(), now.plusHours(24), now).size)
        assertTrue(withPhoneAlarm(emptyList(), now.plusHours(24).plusNanos(1), now).isEmpty())

        // Morning brief handles extreme past and far-future ReminderCards without year overflow/underflow.
        val nyMorning = ZonedDateTime.of(2026, 12, 28, 5, 0, 0, 0, newYork)
        val farFutureRem = ReminderCard("r-max", "Far future", ZonedDateTime.of(LocalDate.MAX, LocalTime.MAX, ZoneOffset.UTC))
        val ancientRem = ReminderCard("r-min", "Ancient", ZonedDateTime.of(LocalDate.MIN, LocalTime.MIN, ZoneOffset.UTC))
        val onTimeRem = ReminderCard("r-ok", "On time", morning.plusHours(1))
        assertEquals(
            "06:00 · On time",
            briefFor(morning, prefs, listOf(farFutureRem, onTimeRem), null, h24 = true, words = words)!!.line,
        )
        assertEquals(
            "Overdue · Ancient",
            briefFor(nyMorning, prefs, listOf(ancientRem, farFutureRem), null, h24 = true, words = words)!!.line,
        )
    }

    @Test fun museCardAlarmDecodesExtremeDatesWithoutCrashingAndKeepsPastDateBehaviour() {
        val farFuture = museCard("""{"component":"alarm","at":"06:30","date":"9999-12-31","repeats":"Yearly"}""", now, "Playback") as AlarmCard
        assertEquals(LocalDate.of(9999, 12, 31), farFuture.at.toLocalDate())
        assertEquals(LocalTime.of(6, 30), farFuture.at.toLocalTime())
        assertEquals("Yearly", farFuture.repeats)

        // Past-dated alarm card behaviour is unchanged (waiting on shivvy).
        val farPast = museCard("""{"component":"alarm","at":"06:30","date":"0001-01-01"}""", now, "Playback") as AlarmCard
        assertEquals(LocalDate.of(1, 1, 1), farPast.at.toLocalDate())
        assertEquals(LocalTime.of(6, 30), farPast.at.toLocalTime())

        // Unparseable extreme date strings fall back cleanly to next occurrence without throwing.
        val badDate = museCard("""{"component":"alarm","at":"06:30","date":"+10000-01-01"}""", now, "Playback") as AlarmCard
        assertEquals(ZonedDateTime.of(2026, 12, 28, 6, 30, 0, 0, kolkata), badDate.at)
    }

    @Test fun overflowingSnoozeOnFarFutureReminderIsIgnoredWithoutCrashOrCorruption() {
        val maxEpoch = Instant.ofEpochMilli(Long.MAX_VALUE)
        val nearMax = Instant.ofEpochMilli(Long.MAX_VALUE - 60_000L)
        val maxZoned = ZonedDateTime.of(LocalDate.MAX, LocalTime.MAX, ZoneOffset.UTC)

        for (extreme in listOf(maxEpoch.atZone(ZoneOffset.UTC), nearMax.atZone(ZoneOffset.UTC), maxZoned)) {
            val card = ReminderCard("r-far", "Far", extreme)
            assertSame(card, applied(card, CardAction.Later(15), 0L))
            assertSame(card, applied(card, CardAction.Later(Int.MAX_VALUE), 0L))
        }

        // CardFeed.acted must neither crash nor corrupt storage/shown when snoozing past Long.MAX_VALUE ms.
        val store = PrefsStoreTest.MemoryPrefs()
        val farItem = Reminder("Far", nearMax)
        assertTrue(store.addReminder(farItem))
        val feed = CardFeed(
            save = { store.saveReminder(it) },
            remove = { store.removeReminder(it) },
            words = { "" },
            move = { old, later -> store.saveReminder(later, replacing = old) },
        )
        val data = CardData(now.toLocalDate(), null, null, null, listOf(farItem))
        val card = feed.cards(data, ZoneOffset.UTC).single() as ReminderCard
        feed.acted(card, CardAction.Later(15))
        assertEquals(setOf("${nearMax.toEpochMilli()}|Far"), store.all.keys)
        // Done still removes the uncorrupted original item cleanly.
        feed.acted(card, CardAction.Done)
        assertTrue(store.all.isEmpty())
    }

    @Test fun rapidSkipTogglesBeforeRedrawMatchCurrentShelfStateAndNeverTouchRescheduledAlarms() {
        val shelf = Shelf()
        val seenBefore = mutableListOf<Boolean>()
        shelf.onAction = { card, _ -> seenBefore += (card as AlarmCard).skipped }

        val alarm = AlarmCard("a-1", now.plusHours(6), repeats = "Weekdays", skipped = false, canSkip = true)
        shelf.put(alarm, quietly = true)

        // Rapid Skip/Keep taps using the same stale snapshot before Compose redraws toggle cleanly.
        repeat(5) { shelf.act(alarm, CardAction.Skip) }
        assertEquals(listOf(false, true, false, true, false), seenBefore)
        assertTrue((shelf.cards.value.single() as AlarmCard).skipped)

        shelf.act(alarm, CardAction.Skip)
        assertFalse((shelf.cards.value.single() as AlarmCard).skipped)

        // Delayed tap after the alarm was rescheduled to a new time must not skip the new alarm.
        val rescheduled = alarm.copy(at = now.plusHours(8), skipped = false)
        shelf.put(rescheduled, quietly = true)
        shelf.act(alarm, CardAction.Skip)
        assertEquals(rescheduled, shelf.cards.value.single())

        // Delayed tap after canSkip became false or after removal must not mutate or restore the card.
        val locked = alarm.copy(canSkip = false, skipped = false)
        shelf.put(locked, quietly = true)
        shelf.act(alarm, CardAction.Skip)
        assertEquals(locked, shelf.cards.value.single())

        shelf.remove(alarm.id)
        shelf.act(alarm, CardAction.Skip)
        assertTrue(shelf.cards.value.isEmpty())

        // Non-skippable phone/Muse alarms never become skipped.
        val phoneAlarm = AlarmCard(PHONE_ALARM, now.plusHours(6), canSkip = false)
        shelf.put(phoneAlarm, quietly = true)
        repeat(3) { shelf.act(phoneAlarm, CardAction.Skip) }
        assertEquals(phoneAlarm, shelf.cards.value.single())
    }

    @Test fun rapidPhoneAlarmSetRescheduleCancelAndPushSequencesStayConsistentInDeck() = withDeck {
        val prefs = CardPrefs()
        val other = DeliveryCard("d-1", "Parcel")
        fun places(clock: ZonedDateTime, nextAlarm: ZonedDateTime?, push: Card? = null): List<Card> =
            deckOf(withPush(withPhoneAlarm(listOf(other), nextAlarm, clock), push), prefs)

        // 1. Set alarm -> view PHONE_ALARM -> reschedule rapidly -> stays showing updated time.
        val initial = now.plusHours(8)
        deck.keepUp(places(now, initial))
        val phoneCard = deck.places.first { it.id == PHONE_ALARM } as AlarmCard
        deck.show(phoneCard)
        settled(phoneCard)

        var currentTime = initial
        repeat(50) { step ->
            currentTime = now.plusMinutes(30L + (step * 17L) % 600L)
            deck.keepUp(places(now, currentTime))
            assertEquals(PHONE_ALARM, deck.showing)
            assertEquals(currentTime, (deck.last as AlarmCard).at)
        }

        // 2. Cancel phone alarm -> closes cleanly back to standby.
        deck.keepUp(places(now, null))
        settled(null)
        assertEquals(listOf(other), deck.places)

        // 3. Set alarm -> push Muse alarm -> clear Muse alarm -> phone alarm remains intact.
        val morningAlarm = now.plusHours(7)
        val museAlarm = AlarmCard(MUSE_SLOT, now.plusHours(5), repeats = "Weekdays")
        deck.keepUp(places(now, morningAlarm, museAlarm))
        assertEquals(listOf(PHONE_ALARM, MUSE_SLOT, other.id), deck.places.map { it.id })
        deck.show(museAlarm)
        settled(museAlarm)
        deck.keepUp(places(now, morningAlarm, null))
        settled(null)
        assertEquals(listOf(PHONE_ALARM, other.id), deck.places.map { it.id })

        // 4. Clock passes the alarm -> alarm card drops and deck closes to standby.
        val active = deck.places.first { it.id == PHONE_ALARM }
        deck.show(active)
        settled(active)
        deck.keepUp(places(morningAlarm, morningAlarm))
        settled(null)
        assertEquals(listOf(other), deck.places)
    }

    @Test fun rapidAlarmBroadcastBurstConflatesToFinalAlarmState() = runBlocking {
        var current = Moment(now, nextAlarm = null)
        var fire: (() -> Unit)? = null
        val flow = momentStream(
            read = { current },
            subscribe = { cb -> fire = cb; { fire = null } },
        )
        val seen = mutableListOf<ZonedDateTime?>()
        val job = launch(Dispatchers.Unconfined) { flow.collect { seen += it.nextAlarm } }
        yield()

        repeat(200) { i ->
            current = Moment(now, nextAlarm = if (i % 3 == 0) null else now.plusMinutes((i + 1).toLong()))
            fire!!.invoke()
        }
        val finalAlarm = now.plusHours(6)
        current = Moment(now, nextAlarm = finalAlarm)
        fire!!.invoke()
        yield()

        job.cancel()
        job.join()
        assertEquals(finalAlarm, seen.last())
    }

    @Test fun snoozedDoneReminderDoesNotHideNewlyAddedActiveReminderAtOriginalTime() {
        val base = ZonedDateTime.of(2026, 12, 27, 9, 0, 0, 0, kolkata)
        val day = base.toLocalDate()
        val store = PrefsStoreTest.MemoryPrefs()
        val original = Reminder("Walk", base.toInstant())
        assertTrue(store.addReminder(original))

        val feed = CardFeed(
            save = { store.saveReminder(it) },
            remove = { store.removeReminder(it) },
            words = { "" },
            move = { old, later -> store.saveReminder(later, replacing = old) },
        )
        fun data() = CardData(day, null, null, null, store.todayReminders(base))

        val card = feed.cards(data(), kolkata).single() as ReminderCard
        // Snooze 09:00 -> 09:15, then mark Done.
        feed.acted(card, CardAction.Later(15))
        val snoozed = feed.cards(data(), kolkata).single() as ReminderCard
        feed.acted(snoozed, CardAction.Done)
        assertTrue(store.todayReminders(base).isEmpty())
        val doneSnoozed = feed.cards(data(), kolkata).single() as ReminderCard
        assertTrue(doneSnoozed.done && doneSnoozed.snoozed)

        // Now add a fresh active reminder at the original 09:00 time (same base ID).
        assertTrue(store.addReminder(original))
        val afterReAdd = feed.cards(data(), kolkata).single() as ReminderCard
        assertFalse("Fresh active reminder must not be hidden by old done snooze", afterReAdd.done)
        assertFalse(afterReAdd.snoozed)
        assertEquals(base, afterReAdd.at)
        assertEquals(afterReAdd.id, feed.comingDue(data(), base.toInstant()))
    }

    @Test fun rapidRepeatedSnoozeDoneUndoFuzzAgreesAcrossShelfFeedAndStorage() {
        val base = ZonedDateTime.of(2026, 12, 27, 8, 0, 0, 0, kolkata)
        val day = base.toLocalDate()
        val store = PrefsStoreTest.MemoryPrefs()
        val original = Reminder("Meds", base.toInstant())
        assertTrue(store.addReminder(original))

        val feed = CardFeed(
            save = { store.saveReminder(it) },
            remove = { store.removeReminder(it) },
            words = { "" },
            move = { old, later -> store.saveReminder(later, replacing = old) },
        )
        val shelf = Shelf().apply { onAction = feed::acted }
        fun data() = CardData(day, null, null, null, store.todayReminders(base))
        fun refill() = shelf.stock(feed.cards(data(), kolkata))

        refill()
        val initialCard = shelf.cards.value.single() as ReminderCard

        // 1. 100 rapid snoozes of 5 minutes each (500 min -> 16:20, still same day) before redraw.
        repeat(100) { shelf.act(initialCard, CardAction.Later(5)) }
        val expectedDue = base.plusMinutes(500)
        assertEquals(listOf(Reminder("Meds", expectedDue.toInstant())), store.todayReminders(base))
        assertEquals(expectedDue, (shelf.cards.value.single() as ReminderCard).at)
        refill()
        assertEquals(expectedDue, (shelf.cards.value.single() as ReminderCard).at)
        assertTrue((shelf.cards.value.single() as ReminderCard).snoozed)

        // 2. Deterministic seeded rapid Done/Undo/Later sequence keeping Shelf, Feed, and storage in lockstep.
        val rng = Random(20261227)
        var expectedAt = expectedDue
        var expectedDone = false
        repeat(120) { step ->
            val currentOnShelf = shelf.cards.value.single() as ReminderCard
            // Randomly pass either the stale initial snapshot or the current snapshot to test pre-redraw taps.
            val tapTarget = if (rng.nextBoolean()) initialCard else currentOnShelf
            when (rng.nextInt(4)) {
                0 -> {
                    shelf.act(tapTarget, CardAction.Done)
                    expectedDone = !expectedDone
                }
                1 -> {
                    // Only snooze while staying on the same day so the card remains in todayReminders.
                    if (!expectedDone && expectedAt.plusMinutes(2).toLocalDate() == day) {
                        shelf.act(tapTarget, CardAction.Later(2))
                        expectedAt = expectedAt.plusMinutes(2)
                    } else {
                        shelf.act(tapTarget, CardAction.Later(0))
                    }
                }
                2 -> {
                    shelf.act(tapTarget, CardAction.Later(-15))
                }
                else -> refill()
            }
            val onShelf = shelf.cards.value.single() as ReminderCard
            assertEquals("step $step done", expectedDone, onShelf.done)
            assertEquals("step $step at", expectedAt, onShelf.at)
            val persisted = store.todayReminders(base)
            if (expectedDone) assertTrue("step $step store empty", persisted.isEmpty())
            else assertEquals("step $step store match", listOf(Reminder("Meds", expectedAt.toInstant())), persisted)
        }
    }

    private fun withDeck(test: Fixture.() -> Unit) = runBlocking {
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(coroutineContext + Dispatchers.Unconfined + clock)
        Fixture(scope, clock).test()
        assertFalse(scope.coroutineContext.job.children.any())
    }

    private class Fixture(scope: CoroutineScope, private val clock: BroadcastFrameClock) {
        val deck = DeckState(scope).apply { width = 1080f }
        private var time = 0L

        fun frames(count: Int) = repeat(count) {
            time += 16_000_000L
            clock.sendFrame(time)
        }

        fun settled(expected: Card?, context: String = "") {
            repeat(150) { if (clock.hasAwaiters) frames(1) }
            assertFalse(context, clock.hasAwaiters)
            assertEquals(context, expected?.id, deck.showing)
            assertEquals(context, expected, deck.last)
            assertEquals(context, expected != null, deck.open)
        }
    }
}
