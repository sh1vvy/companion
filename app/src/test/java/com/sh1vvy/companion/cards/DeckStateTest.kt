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
        deck.dragged(0f, 240f)
        deck.released(Swipe.Down, customize = true)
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
            deck.dragged(0f, 160f)
            deck.released(Swipe.None)
            deck.released(Swipe.Back)
            deck.dragged(-240f, 0f)
            deck.released(Swipe.None)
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
                            deck.dragged(240f, -10f)
                            deck.dragged(-5f, 120f)
                            deck.released(Swipe.None)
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
