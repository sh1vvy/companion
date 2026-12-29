package com.sh1vvy.companion.cards

import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DeckStateTest {
    private val cards = listOf(DeliveryCard("a", "A"), DeliveryCard("b", "B"), DeliveryCard("c", "C"))

    @Test fun replacingAnExistingMuseSlotStillLetsTheLastSwipeReachStandby() {
        val old = Push("", "old")
        val current = Push("", "new")
        val deck = withPush(withPush(cards, old), current)
        assertEquals(null, stepFrom(deck, current.id, forward = true))
        assertEquals(cards + current, deck)
        assertEquals(cards, withPush(deck, null))
    }

    @Test fun thousandsOfRepeatedPushesKeepOneSlotAndOnlyTheLatestTimerCanClearIt() {
        try {
            val prefs = CardPrefs()
            val payload = Push("title", "body")
            var previous: Presentation? = null
            repeat(10_000) { i ->
                val card = if (i % 3 == 0) DeliveryCard(MUSE_SLOT, "order") else payload
                Cards.show(card)
                val current = checkNotNull(Cards.pushed.value)
                previous?.let { Cards.expire(it) }
                assertTrue(Cards.pushed.value === current)
                val deck = deckOf(withPush(cards, current.card), prefs)
                assertEquals(cards.size + 1, deck.size)
                assertEquals(card, deck.single { it.id == MUSE_SLOT })
                previous = current
            }
            Cards.expire(checkNotNull(previous))
            assertEquals(null, Cards.pushed.value)
        } finally {
            Cards.clear()
        }
    }

    @Test fun aLongListTurnsRoundOnceByItselfAndStartsAgainOnlyWhenItChanges() = withDeck {
        fun films(count: Int) = AnswerCard(MUSE_SLOT, "Films", rows = List(count) { AnswerCard.Row("Film $it") })
        deck.keepUp(listOf(films(9)))
        assertFalse(deck.turn())
        deck.show(films(9))
        deck.pages = 3
        assertTrue(deck.turn(byItself = true))
        assertEquals(1, deck.page)
        deck.keepUp(listOf(films(9)))
        assertEquals(1, deck.page)
        assertTrue(deck.turn(byItself = true))
        assertFalse(deck.turnedAll)
        assertTrue(deck.turn(byItself = true))
        assertTrue(deck.page == 0 && deck.turnedAll)
        // A tap starts it going again.
        assertTrue(deck.turn())
        assertTrue(deck.page == 1 && !deck.turnedAll)
        deck.keepUp(listOf(films(4)))
        assertTrue(deck.page == 0 && deck.pages == 1)
        deck.openCustomize()
        deck.pages = 2
        assertFalse(deck.turn())
        frames(200)
    }

    @Test fun aListFromMuseStaysUntilEveryPageHasBeenSeen() {
        val many = AnswerCard(MUSE_SLOT, "Films", rows = List(24) { AnswerCard.Row("Film $it") })
        assertTrue(readingMs(many) >= 8 * PAGE_MS)
        assertTrue(readingMs(Push("", "Hi")) <= 30_000)
        assertTrue(CardPrefs.RecedeChoices.all { it * 1000L > PAGE_MS })
    }

    @Test fun repeatedRestocksAndDismissalsBetweenFramesLeaveOnlyTheLatestSelection() = withDeck {
        val shelf = Shelf()
        repeat(300) { i ->
            val local = cards.first().copy(title = "revision $i")
            shelf.restock({ true }, cards + local)
            val push = Push("", "update $i")
            deck.keepUp(withPush(shelf.cards.value, push))
            deck.show(push)
            deck.startDrag()
            deck.keepUp(shelf.cards.value)
            deck.finishDrag(Swipe.Forward)
            assertEquals(null, deck.showing)
            deck.go(cards.first())
            assertEquals(local, deck.last)
            deck.close()
            if (i % 7 == 0) frames(1)
        }
        deck.go(cards.first())
        settled(cards.first().copy(title = "revision 299"))
    }

    @Test fun selectionFollowsIdUntilRemovedAndAnInterruptedRecedeKeepsTheNewCard() = withDeck {
        deck.keepUp(cards)
        deck.show(cards[1])
        settled(cards[1])
        val updated = cards[1].copy(title = "Updated")
        deck.keepUp(listOf(updated, cards[0]))
        settled(updated)

        deck.keepUp(listOf(cards[0]))
        frames(12)
        assertEquals(null, deck.showing)
        assertEquals(updated, deck.last)
        assertTrue(deck.open)
        deck.released(Swipe.Back)
        settled(cards[0])
        deck.close()
        settled(null)
    }

    @Test fun downOnACardClosesItBeforeAnotherDownCanOpenCustomize() = withDeck {
        deck.keepUp(cards)
        deck.released(Swipe.Forward)
        settled(cards.first())
        deck.startDrag()
        deck.dragged(0f, 240f)
        deck.finishDrag(Swipe.Down, customize = true)
        assertFalse(deck.customizing)
        assertEquals(null, deck.showing)
        deck.released(Swipe.Down, customize = true)
        assertTrue(deck.customizing)
        settled(null)
        assertTrue(deck.customizing)
        deck.close()
        assertFalse(deck.customizing)
        settled(null)
    }

    @Test fun oppositeSwipesAndCancelledDragsBetweenFramesReturnToStandby() = withDeck {
        deck.keepUp(cards)
        repeat(40) {
            deck.released(Swipe.Forward)
            deck.startDrag()
            deck.dragged(0f, 160f)
            deck.finishDrag(Swipe.None)
            deck.released(Swipe.Back)
            deck.startDrag()
            deck.dragged(-240f, 0f)
            deck.finishDrag(Swipe.None)
        }
        settled(null)
    }

    @Test fun rapidInputsAgreeWithAStandbyAndCardCursor() {
        repeat(12) { seed ->
            withDeck {
                val random = Random(seed)
                var shelf = cards
                deck.keepUp(shelf)
                // Position zero is standby, positions 1..size are the current shelf.
                var position = 0
                repeat(120) { step ->
                    val context = "seed=$seed step=$step"
                    when (random.nextInt(8)) {
                        0, 1 -> {
                            val forward = random.nextBoolean()
                            deck.released(if (forward) Swipe.Forward else Swipe.Back)
                            position = if (forward) {
                                if (position == shelf.size) 0 else position + 1
                            } else if (position == 0) shelf.size else position - 1
                        }
                        2 -> {
                            deck.released(Swipe.Down)
                            position = 0
                        }
                        3 -> {
                            deck.close()
                            position = 0
                        }
                        4 -> {
                            val selected = shelf.getOrNull(position - 1)
                            shelf = cards.shuffled(random).take(random.nextInt(cards.size + 1))
                            deck.keepUp(shelf)
                            position = shelf.indexOfFirst { it.id == selected?.id } + 1
                        }
                        5 -> if (shelf.isNotEmpty()) {
                            position = random.nextInt(1, shelf.size + 1)
                            deck.show(shelf[position - 1])
                        }
                        6 -> {
                            deck.startDrag()
                            deck.dragged(240f, -10f)
                            deck.dragged(-5f, 120f)
                            deck.finishDrag(Swipe.None)
                        }
                        else -> deck.touched()
                    }
                    frames(random.nextInt(3))
                    val expected = shelf.getOrNull(position - 1)
                    assertEquals(context, expected?.id, deck.showing)
                    if (expected != null) {
                        assertTrue(context, deck.open)
                        assertEquals(context, expected, deck.last)
                    }
                    if (step % 20 == 19) settled(expected, context)
                }
            }
        }
    }

    @Test fun dismissingARemovedCardDoesNotOpenCustomizeOnRefill() = withDeck {
        deck.keepUp(cards)
        deck.show(cards.first())
        settled(cards.first())
        deck.startDrag()
        deck.dragged(0f, 180f)
        deck.keepUp(emptyList())
        deck.keepUp(cards)
        deck.finishDrag(Swipe.Down, customize = true)
        settled(null)
        assertFalse(deck.customizing)
    }

    @Test fun enteringACallKeepsTheMuseCardButClosesCustomize() = withDeck {
        val push = DeliveryCard(MUSE_SLOT, "A")
        deck.show(push)
        deck.openCustomize()
        deck.enterCall(ringing = false)
        assertFalse(deck.customizing)
        settled(push)
    }

    @Test fun ringAndPickupLeaveTheWriterClosedAndItsDraftIntact() = withDeck {
        deck.write(evening = false)
        deck.editTitle("Draft")
        deck.enterCall(ringing = true)
        deck.enterCall(ringing = false)
        assertFalse(deck.writing)
        deck.cancelWriting()
        deck.write(evening = false)
        assertEquals("Draft", deck.draftTitle)
        settled(null)
    }

    @Test fun ringClosingAnInCallCardCancelsItsPendingSwipe() = withDeck {
        deck.keepUp(cards)
        deck.released(Swipe.Forward, customize = false)
        settled(cards.first())
        deck.startDrag()
        deck.dragged(-220f, 0f)
        deck.close()
        deck.finishDrag(Swipe.Forward, customize = false)
        settled(null)
    }

    @Test fun doneAndUndoBeforeRedrawSurviveDismissAndReopen() = withDeck {
        val reminder = ReminderCard("r", "R", java.time.ZonedDateTime.parse("2026-12-27T12:00Z"))
        val shelf = Shelf()
        shelf.put(reminder)
        val prior = mutableListOf<Boolean>()
        shelf.onAction = { card, _ -> prior += (card as ReminderCard).done }
        deck.keepUp(shelf.cards.value)
        deck.released(Swipe.Forward)
        settled(reminder)
        repeat(2) { shelf.act(reminder, CardAction.Done) }
        deck.released(Swipe.Down)
        deck.keepUp(shelf.cards.value)
        deck.released(Swipe.Back)
        settled(reminder)
        assertEquals(listOf(false, true), prior)
    }

    @Test fun keptPushExpiryRestoresThePhoneReminderBesideTheAlarm() = withDeck {
        val now = java.time.ZonedDateTime.parse("2026-12-27T12:00Z")
        val reminder = ReminderCard("phone-reminder", "Walk", now.plusHours(1))
        val alarm = AlarmCard(PHONE_ALARM, reminder.at)
        val push = reminder.copy(id = MUSE_SLOT, kept = true)
        val phone = withPhoneAlarm(listOf(reminder), alarm.at, now)
        deck.keepUp(deckOf(withPush(phone, push), CardPrefs()))
        assertEquals(listOf(alarm, push), deck.places)
        deck.show(push)
        settled(push)
        deck.keepUp(deckOf(withPush(phone, null), CardPrefs()))
        assertEquals(null, deck.showing)
        deck.released(Swipe.Back)
        settled(reminder)
        deck.released(Swipe.Back)
        settled(alarm)
    }

    @Test fun duplicatePushDuringRecedeSurvivesOldTimersAndLeavesLocalCardsIntact() = withDeck {
        fun refresh() {
            deck.keepUp(deckOf(withPush(cards, Cards.pushed.value?.card), CardPrefs()))
        }
        fun show(card: Card): Presentation {
            Cards.show(card)
            refresh()
            assertEquals(cards, deck.places.filterNot { it.id == MUSE_SLOT })
            assertEquals(card, deck.places.single { it.id == MUSE_SLOT })
            deck.show(card)
            return checkNotNull(Cards.pushed.value)
        }

        try {
            val first = show(DeliveryCard(MUSE_SLOT, "Parcel"))
            settled(first.card)
            deck.startDrag()
            val payload = """{"text":"${"a".repeat(999)}"}"""
            val second = show(museCard(payload, defaultPlayback = "Music"))
            deck.finishDrag(Swipe.Down)
            settled(Push("", "a".repeat(159) + "…"))

            repeat(2) { Cards.clear() }
            refresh()
            frames(5)
            val duplicate = show(museCard(payload, defaultPlayback = "Music"))
            Cards.expire(second)
            Cards.expire(first)
            refresh()
            assertTrue(Cards.pushed.value === duplicate)
            settled(duplicate.card)

            deck.show(cards[1])
            Cards.expire(duplicate)
            refresh()
            assertEquals(cards, deck.places)
            settled(cards[1])
        } finally {
            Cards.clear()
        }
    }

    // Start each launch immediately and advance only on explicit frames. Child failures fail the test.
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
            assertEquals(context, if (expected == null) 0f else 1f, deck.compact.value, 0f)
            assertEquals(context, 0f, deck.slide.value, 0f)
            assertEquals(context, 0f, deck.drop.value, 0f)
        }
    }
}
