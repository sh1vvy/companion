package com.sh1vvy.companion.standby

import androidx.compose.runtime.BroadcastFrameClock
import com.sh1vvy.companion.cards.Card
import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.DeliveryCard
import com.sh1vvy.companion.cards.DeckState
import com.sh1vvy.companion.cards.MUSE_SLOT
import com.sh1vvy.companion.cards.Push
import com.sh1vvy.companion.cards.Swipe
import com.sh1vvy.companion.cards.swipeMeans
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import kotlin.random.Random

/**
 * Standby gesture hardening: tap/hold/cooldown rules across day, night, ringing, active call and
 * overlay states, plus deck swipe/rail/Customize/JournalWrite sequences and rapid repeats.
 */
class StandbyGestureTest {
    private val cards = listOf(
        DeliveryCard("a", "Parcel A"),
        DeliveryCard("b", "Parcel B"),
        DeliveryCard("c", "Parcel C"),
    )
    private val museCard = Push("Muse", "Rain soon")

    @Test fun tapMeansMatrixCoversDayNightRingingCallAndUnpaired() {
        val bools = listOf(false, true)
        for (inCall in bools) for (paired in bools) for (onFace in bools) for (night in bools) {
            for (wasAwake in bools) for (again in bools) for (ringing in bools) {
                val expected = when {
                    again -> Tap.Wake
                    ringing -> if (onFace) Tap.Talk else Tap.Wake
                    inCall -> if (onFace) Tap.HangUp else Tap.Wake
                    paired && onFace && (!night || wasAwake) -> Tap.Talk
                    else -> Tap.Wake
                }
                assertEquals(
                    "inCall=$inCall paired=$paired onFace=$onFace night=$night wasAwake=$wasAwake again=$again ringing=$ringing",
                    expected,
                    tapMeans(inCall, paired, onFace, night, wasAwake, again, ringing),
                )
            }
        }
        // With wind down off, night mode is disabled so a single daytime-style tap starts a call.
        val nightAt2am = isNight(LocalTime.of(2, 0), CardPrefs(windDown = true))
        val windDownOff = isNight(LocalTime.of(2, 0), CardPrefs(windDown = false))
        assertTrue(nightAt2am)
        assertFalse(windDownOff)
        assertEquals(Tap.Wake, tapMeans(inCall = false, paired = true, onFace = true, night = nightAt2am, wasAwake = false, again = false))
        assertEquals(Tap.Talk, tapMeans(inCall = false, paired = true, onFace = true, night = windDownOff, wasAwake = false, again = false))
    }

    @Test fun holdMeansCoversStandbyCardsEmptyDeckCallRingingAndOverlays() {
        // Overlays (Customize or JournalWrite) suppress every long press underneath.
        for (inCall in listOf(false, true)) for (onFace in listOf(false, true)) {
            for (cardShowing in listOf(false, true)) for (deckEmpty in listOf(false, true)) {
                for (ringing in listOf(false, true)) for (again in listOf(false, true)) {
                    assertEquals(
                        Hold.None,
                        holdMeans(inCall, onFace, cardShowing, deckEmpty, ringing, overlayOpen = true, again = again),
                    )
                }
            }
        }

        // Ringing: only off-face outside cooldown declines; on-face never declines.
        assertEquals(Hold.Decline, holdMeans(inCall = false, onFace = false, cardShowing = false, deckEmpty = false, ringing = true, again = false))
        assertEquals(Hold.None, holdMeans(inCall = false, onFace = false, cardShowing = false, deckEmpty = false, ringing = true, again = true))
        assertEquals(Hold.None, holdMeans(inCall = false, onFace = true, cardShowing = false, deckEmpty = false, ringing = true, again = false))

        // Active call: holding the face hangs up unless cooling down; off-face shows the hint (Miss).
        assertEquals(Hold.HangUp, holdMeans(inCall = true, onFace = true, cardShowing = false, deckEmpty = false, again = false))
        assertEquals(Hold.HangUp, holdMeans(inCall = true, onFace = true, cardShowing = true, deckEmpty = false, again = false))
        assertEquals(Hold.None, holdMeans(inCall = true, onFace = true, cardShowing = false, deckEmpty = false, again = true))
        assertEquals(Hold.Miss, holdMeans(inCall = true, onFace = false, cardShowing = false, deckEmpty = false, again = false))
        assertEquals(Hold.Miss, holdMeans(inCall = true, onFace = false, cardShowing = true, deckEmpty = true, again = true))

        // Standby with a card open: holding anywhere opens Customize.
        assertEquals(Hold.Customize, holdMeans(inCall = false, onFace = true, cardShowing = true, deckEmpty = false))
        assertEquals(Hold.Customize, holdMeans(inCall = false, onFace = false, cardShowing = true, deckEmpty = false))

        // Standby with no card open: non-empty deck opens Connect; empty deck opens Customize off-face and Connect on-face.
        assertEquals(Hold.Connect, holdMeans(inCall = false, onFace = true, cardShowing = false, deckEmpty = false))
        assertEquals(Hold.Connect, holdMeans(inCall = false, onFace = false, cardShowing = false, deckEmpty = false))
        assertEquals(Hold.Customize, holdMeans(inCall = false, onFace = false, cardShowing = false, deckEmpty = true))
        assertEquals(Hold.Connect, holdMeans(inCall = false, onFace = true, cardShowing = false, deckEmpty = true))
    }

    @Test fun gestureCooldownProtectsRapidTapsNightWakeAndExternalCallTransitions() {
        val cooldown = GestureCooldown()
        assertFalse(cooldown.cooling(0L))

        // Night first tap wakes without marking cooldown, so the second tap talks right away.
        assertEquals(Tap.Wake, tapMeans(false, true, onFace = true, night = true, wasAwake = false, again = cooldown.cooling(1_000L)))
        assertFalse(cooldown.cooling(1_050L))
        assertEquals(Tap.Talk, tapMeans(false, true, onFace = true, night = true, wasAwake = true, again = cooldown.cooling(1_050L)))
        cooldown.mark(1_050L)

        // Rapid follow-up within 600ms is ignored (neither tap nor hold hangs up); at 600ms it works.
        assertTrue(cooldown.cooling(1_050L))
        assertTrue(cooldown.cooling(1_050L + DOUBLE_TAP_MS - 1))
        assertEquals(Tap.Wake, tapMeans(true, true, onFace = true, night = true, wasAwake = true, again = cooldown.cooling(1_649L)))
        assertEquals(Hold.None, holdMeans(true, onFace = true, cardShowing = false, deckEmpty = false, again = cooldown.cooling(1_649L)))
        assertFalse(cooldown.cooling(1_050L + DOUBLE_TAP_MS))
        assertEquals(Tap.HangUp, tapMeans(true, true, onFace = true, night = true, wasAwake = false, again = cooldown.cooling(1_650L)))

        // External call end (Muse hangs up) marks cooldown so a late tap aimed at hanging up doesn't start a new call.
        cooldown.mark(5_000L)
        assertEquals(Tap.Wake, tapMeans(false, true, onFace = true, night = false, wasAwake = true, again = cooldown.cooling(5_300L)))
        assertEquals(Tap.Talk, tapMeans(false, true, onFace = true, night = false, wasAwake = true, again = cooldown.cooling(5_600L)))

        // A backward clock anomaly never wedges the cooldown closed.
        assertFalse(cooldown.cooling(4_999L))
    }

    @Test fun swipeMeansClampsNegativeDurationAndIgnoresDegenerateInputs() {
        assertEquals(Swipe.None, swipeMeans(5f, 0f, -1_000L))
        assertEquals(Swipe.None, swipeMeans(-14.9f, 0f, Long.MIN_VALUE))
        assertEquals(Swipe.Forward, swipeMeans(-15.1f, 0f, -500L))
        assertEquals(Swipe.Back, swipeMeans(54.1f, 0f, Long.MAX_VALUE))
        assertEquals(Swipe.None, swipeMeans(54f, 0f, Long.MAX_VALUE))
        assertEquals(Swipe.None, swipeMeans(Float.NaN, 0f, 100L))
        assertEquals(Swipe.None, swipeMeans(0f, Float.NaN, 100L))
        assertEquals(Swipe.None, swipeMeans(0f, -120f, 50L))
    }

    @Test fun swipeAndCustomizeSequencesPreserveOverlayIsolationAndCardState() = withDeck {
        deck.keepUp(cards)

        // Swiping down on standby opens Customize when allowed; opening and closing repeatedly stays clean.
        repeat(5) {
            deck.startDrag()
            deck.dragged(25f, 5f)
            deck.dragged(25f, 180f)
            // Curving from horizontal to vertical on standby resets sideways lean immediately.
            assertEquals(0f, deck.slide.value, 0f)
            deck.finishDrag(Swipe.Down, customize = true)
            assertTrue(deck.customizing)
            assertNull(deck.showing)
            // Swipes and rail taps while Customize is open never change cards or close Customize.
            deck.startDrag()
            deck.dragged(-240f, 0f)
            deck.finishDrag(Swipe.Forward, customize = true)
            deck.released(Swipe.Forward, customize = true)
            deck.released(Swipe.Down, customize = true)
            deck.go(cards.first())
            assertTrue(deck.customizing)
            assertNull(deck.showing)
            assertEquals(0f, deck.slide.value, 0f)
            assertEquals(0f, deck.drop.value, 0f)
            deck.closeCustomize()
            deck.closeCustomize() // rapid repeat Done/Back is idempotent
            assertFalse(deck.customizing)
            settled(null)
        }

        // Open a card, open Customize over it, ensure swipes/down while Customize is open don't dismiss either.
        deck.released(Swipe.Forward, customize = true)
        settled(cards.first())
        deck.startDrag()
        deck.dragged(0f, 180f)
        deck.openCustomize()
        assertTrue(deck.customizing)
        assertEquals(cards.first().id, deck.showing)
        // Late release from the drag started before Customize opened must not close Customize or the card.
        deck.finishDrag(Swipe.Down, customize = true)
        assertTrue(deck.customizing)
        assertEquals(cards.first().id, deck.showing)
        deck.released(Swipe.Down, customize = true)
        assertTrue(deck.customizing)
        assertEquals(cards.first().id, deck.showing)
        deck.closeCustomize()
        assertFalse(deck.customizing)
        settled(cards.first())

        // Down swipe on the card closes it back to standby without opening Customize.
        deck.startDrag()
        deck.dragged(0f, 220f)
        deck.finishDrag(Swipe.Down, customize = true)
        assertFalse(deck.customizing)
        settled(null)
    }

    @Test fun writingAndCustomizeAreMutuallyExclusiveAndBlockUnderlyingSwipes() = withDeck {
        deck.keepUp(cards)
        deck.show(cards.first())
        settled(cards.first())

        deck.startDrag()
        deck.dragged(-180f, 0f)
        deck.write(evening = false)
        assertTrue(deck.writing)
        assertFalse(deck.customizing)
        // Late release from pre-write drag and attempts to open Customize while writing are ignored.
        deck.finishDrag(Swipe.Down, customize = true)
        deck.openCustomize()
        deck.released(Swipe.Down, customize = true)
        deck.released(Swipe.Forward, customize = true)
        deck.go(cards[1])
        assertTrue(deck.writing)
        assertFalse(deck.customizing)
        assertEquals(cards.first().id, deck.showing)

        deck.stopWriting(clear = false)
        assertFalse(deck.writing)
        settled(cards.first())

        // Opening write while Customize is open clears Customize cleanly.
        deck.openCustomize()
        assertTrue(deck.customizing)
        deck.write(evening = true)
        assertTrue(deck.writing)
        assertFalse(deck.customizing)
        deck.stopWriting(clear = true)
        settled(cards.first())
    }

    @Test fun engagingCallOrRingClosesOverlaysAndCancelsDragsWhilePreservingMuseCardOnPickup() = withDeck {
        assertEquals(MUSE_SLOT, museCard.id)
        val withMuse = cards + museCard
        deck.keepUp(withMuse)

        // Call starts while Customize is open over Muse's card: closes Customize, cancels drag, keeps Muse's card.
        deck.show(museCard)
        settled(museCard)
        deck.openCustomize()
        assertTrue(deck.customizing)
        deck.engage(ringing = false)
        assertFalse(deck.customizing)
        assertFalse(deck.writing)
        settled(museCard)

        // Call starts while dragging Muse's card: cancels pending drag and settles cleanly on Muse's card.
        deck.startDrag()
        deck.dragged(-220f, 0f)
        deck.engage(ringing = false)
        deck.finishDrag(Swipe.Forward, customize = false)
        settled(museCard)

        // Call starts while JournalWrite is open with Muse's card underneath: closes writer, keeps Muse's card.
        deck.write(evening = false)
        assertTrue(deck.writing)
        deck.engage(ringing = false)
        assertFalse(deck.writing)
        settled(museCard)

        // Ringing while Muse's card is up clears everything so the incoming ring is unobstructed.
        deck.engage(ringing = true)
        assertFalse(deck.customizing)
        assertFalse(deck.writing)
        settled(null)

        // Swiping down during a call (customize = false) never opens Customize, and closing a card during a call works.
        deck.released(Swipe.Down, customize = false)
        assertFalse(deck.customizing)
        deck.released(Swipe.Forward, customize = false)
        settled(cards.first())
        deck.released(Swipe.Down, customize = false)
        assertFalse(deck.customizing)
        settled(null)

        // Call starting over a regular phone card closes both the card and Customize.
        deck.show(cards.first())
        settled(cards.first())
        deck.openCustomize()
        deck.engage(ringing = false)
        assertFalse(deck.customizing)
        settled(null)
    }

    @Test fun cancelledMidDragSettlesOffsetsAndRailGoIgnoresCurrentAndRemovedCards() = withDeck {
        deck.keepUp(cards)
        deck.show(cards[1])
        settled(cards[1])

        // Coroutine cancellation mid-drag (e.g. leaving StandbyScreen) calls cancelDrag and settles cleanly.
        deck.startDrag()
        deck.dragged(-260f, 0f)
        assertEquals(-260f, deck.slide.value, 0f)
        deck.cancelDrag()
        deck.finishDrag(Swipe.Forward, customize = true) // must be ignored after cancelDrag
        settled(cards[1])

        // Tapping the current card's rail dot does not jump slide sideways; only bumps touches.
        val touchesBefore = deck.touches
        deck.go(cards[1])
        assertEquals(0f, deck.slide.value, 0f)
        assertEquals(cards[1].id, deck.showing)
        assertTrue(deck.touches > touchesBefore)
        settled(cards[1])

        // Tapping a removed card's rail dot never resurrects it.
        deck.keepUp(listOf(cards[1]))
        deck.go(cards[0])
        settled(cards[1])

        // Rapid rail jumps back and forth and repeated standby taps settle cleanly.
        deck.keepUp(cards)
        repeat(20) { i ->
            deck.go(cards[i % cards.size])
            frames(1)
        }
        deck.go(null)
        deck.go(null)
        settled(null)
    }

    @Test fun rapidMixedStandbyAndOverlayGesturesMaintainAllInvariants() {
        val pool = cards + museCard
        repeat(10) { seed ->
            withDeck {
                val random = Random(seed)
                var shelf: List<Card> = pool
                deck.keepUp(shelf)
                repeat(150) { step ->
                    val ctx = "seed=$seed step=$step"
                    val customize = random.nextBoolean()
                    when (random.nextInt(14)) {
                        0 -> deck.startDrag()
                        1 -> deck.dragged(random.nextFloat() * 600f - 300f, random.nextFloat() * 400f - 100f)
                        2 -> deck.finishDrag(Swipe.entries[random.nextInt(Swipe.entries.size)], customize)
                        3 -> deck.cancelDrag()
                        4 -> deck.released(Swipe.entries[random.nextInt(Swipe.entries.size)], customize)
                        5 -> deck.openCustomize()
                        6 -> deck.closeCustomize()
                        7 -> deck.write(random.nextBoolean())
                        8 -> deck.stopWriting(random.nextBoolean())
                        9 -> deck.go(if (random.nextInt(4) == 0) null else pool[random.nextInt(pool.size)])
                        10 -> {
                            val ringing = random.nextBoolean()
                            deck.engage(ringing)
                            assertFalse(ctx, deck.customizing)
                            assertFalse(ctx, deck.writing)
                            if (ringing) assertNull(ctx, deck.showing)
                        }
                        11 -> {
                            shelf = pool.shuffled(random).take(random.nextInt(pool.size + 1))
                            deck.keepUp(shelf)
                            if (deck.showing != null) {
                                assertTrue(ctx, shelf.any { it.id == deck.showing })
                            }
                        }
                        12 -> deck.close()
                        else -> deck.touched()
                    }
                    // Overlays are always mutually exclusive.
                    assertFalse(ctx, deck.customizing && deck.writing)
                    frames(random.nextInt(3))
                    if (step % 25 == 24) {
                        deck.cancelDrag()
                        val expected = shelf.firstOrNull { it.id == deck.showing }
                        settled(expected, ctx)
                    }
                }
                deck.close()
                settled(null, "seed=$seed end")
                assertFalse(deck.customizing)
                assertFalse(deck.writing)
            }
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
            assertEquals(context, if (expected == null) 0f else 1f, deck.compact.value, 0f)
            assertEquals(context, 0f, deck.slide.value, 0f)
            assertEquals(context, 0f, deck.drop.value, 0f)
        }
    }
}
