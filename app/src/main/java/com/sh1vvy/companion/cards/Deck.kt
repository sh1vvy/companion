package com.sh1vvy.companion.cards

import android.os.SystemClock
import com.sh1vvy.companion.Motion
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Which card is up, and the motion between them. Cards are for moments: each one recedes to standby after a
 * little while untouched, so nothing bright ever sits on the screen for long.
 */
@Stable
class DeckState internal constructor(private val scope: CoroutineScope) {
    /** The card on show, or null for standby. */
    var showing by mutableStateOf<String?>(null)
        private set
    /** Kept through the recede, so the card can fade out instead of vanishing. */
    var last by mutableStateOf<Card?>(null)
        private set
    var customizing by mutableStateOf(false)
        private set
    /** The journal's writing page is open. It closes after a few quiet minutes; the draft waits here meanwhile. */
    var writing by mutableStateOf(false)
        private set
    /** Opened from the evening question, so the page asks it too. */
    var writingEvening by mutableStateOf(false)
        private set
    var draftTitle by mutableStateOf("")
    var draftBody by mutableStateOf("")
    /** Bumped by every touch, so the wait to recede starts over. */
    var touches by mutableIntStateOf(0)
        private set

    /** Which page of a long list is up, and how many there are. */
    var page by mutableIntStateOf(0)
        private set
    var pages by mutableIntStateOf(1)
        internal set
    /** Every page has had its turn, so the first one stays. */
    internal var turnedAll by mutableStateOf(false)
        private set

    val compact = Animatable(0f)
    val slide = Animatable(0f)
    val drop = Animatable(0f)
    internal var places: List<Card> = emptyList()
    private var dragging = false
    internal var width = 1f

    /** Something's showing, or still leaving. */
    val open: Boolean by derivedStateOf { showing != null || compact.value > 0f || compact.isRunning }

    fun touched() { touches++ }

    /** The next page of a long list, round to the first again. False when there's only one. */
    fun turn(byItself: Boolean = false): Boolean {
        if (showing == null || pages < 2 || customizing || writing) return false
        page = (page + 1) % pages
        turnedAll = byItself && page == 0
        touched()
        return true
    }

    private fun toFirstPage() {
        page = 0
        pages = 1
        turnedAll = false
    }

    /**
     * Shows [card], or standby for null. [from] is the side it comes in from: 1 the right, -1 the left, 0 for
     * a card that arrives by itself.
     */
    fun show(card: Card?, from: Int = 0, promptly: Boolean = false) {
        // A release belongs to the view the finger started on, even if a ring or removal closes it.
        dragging = false
        val wasOpen = showing != null
        if (card != null && (card != last || showing != card.id)) toFirstPage()
        showing = card?.id
        if (card != null) last = card
        touched()
        scope.launch {
            drop.snapTo(0f)
            if (card != null && wasOpen) {
                slide.snapTo(from * width * ARRIVE_FROM)
                slide.animateTo(0f, Motion.defaultSpatial())
            } else slide.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
        }
        scope.launch {
            if (card != null) compact.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 260f))
            // Receding is slow on purpose: it should feel like the room settling, not a door shutting.
            else {
                compact.animateTo(0f, spring(dampingRatio = 1f, stiffness = if (promptly) 700f else 150f))
                if (showing == null) last = null
            }
        }
    }

    internal fun enterCall(ringing: Boolean) = engage(ringing)

    fun close() {
        customizing = false
        writing = false
        show(null)
    }

    /** shivvy is talking: the card gives the screen to their words at once. It can still be swiped back to. */
    fun giveWay() {
        if (showing != null && !customizing && !writing) show(null, promptly = true)
    }

    /** Opens Customize, cancelling any in-flight drag. Ignored while writing a journal entry. */
    fun openCustomize() {
        if (writing) return
        dragging = false
        customizing = true
        touched()
        settle()
    }

    fun closeCustomize() {
        if (!customizing) return
        customizing = false
        touched()
    }

    /** Keeps a ring unobstructed, and closes overlays when a call begins while leaving Muse's card up. */
    internal fun engage(ringing: Boolean) {
        if (ringing || showing != MUSE_SLOT) close()
        else {
            dragging = false
            customizing = false
            writing = false
            settle()
        }
    }

    /** Jumps from the rail to [to], or standby for null. Ignores stale, current, or overlay-covered taps. */
    fun go(to: Card?) {
        if (customizing || writing) return
        if (to == null) {
            if (showing != null) close() else touched()
            return
        }
        if (to.id == showing) {
            dragging = false
            touched()
            settle()
            return
        }
        val from = places.indexOfFirst { it.id == showing }
        val target = places.indexOfFirst { it.id == to.id }
        if (target < 0) return
        show(places[target], if (target > from) 1 else -1)
    }

    fun write(evening: Boolean) {
        dragging = false
        customizing = false
        writingEvening = evening
        writing = true
        touched()
        settle()
    }

    // AnimatedVisibility keeps the fields and buttons alive while the writer fades out.
    internal fun editTitle(value: String) { if (writing) draftTitle = value }
    internal fun editBody(value: String) { if (writing) draftBody = value }
    internal fun cancelWriting() { if (writing) stopWriting(clear = true) }

    internal fun saveDraft(full: Boolean, save: (String, String) -> Boolean): Boolean {
        if (!writing || !canSaveJournal(draftTitle, draftBody, full)) return false
        if (!save(draftTitle, draftBody)) return false
        stopWriting(clear = true)
        return true
    }

    /** Leaves the page. A saved entry's draft is gone; a cancelled one is too, on purpose. */
    fun stopWriting(clear: Boolean) {
        writing = false
        if (clear) { draftTitle = ""; draftBody = "" }
        touched()
    }

    /** Closed by time alone: the words wait in memory, never on disk, until it's opened again. */
    internal fun writingTimedOut() { writing = false }

    /** Forgets a card that's gone from the shelf; if it was up, standby comes back. */
    internal fun keepUp(deck: List<Card>) {
        places = deck
        val id = showing ?: return
        val now = deck.firstOrNull { it.id == id }
        if (now == null) show(null) else {
            if (now.pageable != last?.pageable) toFirstPage()
            last = now
        }
    }

    internal fun startDrag() {
        if (customizing || writing) return
        dragging = true
        touched()
    }

    internal fun finishDrag(swipe: Swipe, customize: Boolean = false) {
        if (!dragging) return
        dragging = false
        released(swipe, customize)
    }

    internal fun cancelDrag() {
        if (!dragging) return
        dragging = false
        settle()
    }

    internal fun dragged(dx: Float, dy: Float) {
        if (!dragging || customizing || writing) return
        scope.launch {
            if (kotlin.math.abs(dx) >= kotlin.math.abs(dy)) {
                drop.snapTo(0f)
                // From standby the whole screen leans a little; a card follows the finger.
                slide.snapTo(if (showing != null) dx else dx * 0.25f)
            } else {
                slide.snapTo(0f)
                if (showing != null) drop.snapTo(dy.coerceAtLeast(0f))
            }
        }
    }

    internal fun released(swipe: Swipe, customize: Boolean = false) {
        if (customizing || writing) {
            settle()
            return
        }
        when (swipe) {
            Swipe.Forward, Swipe.Back -> {
                val next = stepFrom(places, showing, swipe == Swipe.Forward)
                if (next == null && showing == null) settle()   // nothing to swipe to
                else show(next, if (swipe == Swipe.Forward) 1 else -1)
            }
            Swipe.Down -> if (showing != null) close() else {
                // Settings must remain reachable even when the shelf is empty, when Customize is allowed.
                if (customize) openCustomize() else settle()
            }
            Swipe.None -> settle()
        }
    }

    private fun settle() {
        scope.launch { slide.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)) }
        scope.launch { drop.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) }
    }
}

/**
 * The deck for this screen. A new card from the shelf comes forward by itself unless a call is on or its kind
 * is hidden. A card recedes after [CardPrefs.recedeAfterS] untouched, Customize after a minute.
 */
@Composable
fun rememberDeck(
    shelf: Shelf, deck: List<Card>, prefs: CardPrefs, engaged: Boolean, push: Presentation?, ringing: Boolean,
    inlineUpdates: Boolean = false,
): DeckState {
    val scope = rememberCoroutineScope()
    val state = remember(shelf) { DeckState(scope) }
    state.places = deck
    LaunchedEffect(deck) { state.keepUp(deck) }
    val latest by rememberUpdatedState(deck)
    val prefsNow by rememberUpdatedState(prefs)
    val engagedNow by rememberUpdatedState(engaged)

    LaunchedEffect(shelf, state) {
        var seen = shelf.arrival.value?.number
        shelf.arrival.collect { arrival ->
            if (arrival == null || arrival.number == seen) return@collect
            seen = arrival.number
            val card = latest.firstOrNull { it.id == arrival.id }
            if (arrivalShows(card, prefsNow, engagedNow)) state.show(card, from = if (state.showing != null) 1 else 0)
        }
    }
    // Keep the invitation unobstructed. A push during ringing can appear on pickup.
    LaunchedEffect(engaged, ringing) {
        if (engaged) state.engage(ringing)
    }
    // A single update carries both the arrival and its content. Voice turns never reset the timer.
    LaunchedEffect(push, ringing) {
        val card = push?.card
        // A full presentation would cover the home line for the entire lifetime of the push.
        val inline = inlineUpdates && !state.open && (card is DeliveryCard || (card is PlaybackCard && card.playing))
        if (!inline && arrivalShows(card, prefs, engaged, ringing)) state.show(card)
    }
    LaunchedEffect(state.showing, state.touches, prefs.recedeAfterS, state.customizing, state.writing) {
        if (state.showing == null || state.customizing || state.writing) return@LaunchedEffect
        delay(prefs.recedeAfterS * 1000L)
        state.close()
    }
    // Long lists turn by themselves, once through. Any touch gives the page its full time again.
    LaunchedEffect(state.showing, state.touches, state.pages, state.turnedAll, state.customizing, state.writing) {
        if (state.showing == null || state.pages < 2 || state.turnedAll) return@LaunchedEffect
        delay(PAGE_MS)
        state.turn(byItself = true)
    }
    LaunchedEffect(state.customizing, state.touches) {
        if (!state.customizing) return@LaunchedEffect
        delay(CUSTOMIZE_MS)
        state.closeCustomize()
    }
    LaunchedEffect(state.writing, state.touches) {
        if (!state.writing) return@LaunchedEffect
        delay(WRITING_MS)
        state.writingTimedOut()
    }
    return state
}

/** What a page number belongs to: the list itself, whatever else about the card is refreshed. */
private val Card.pageable: Any get() = when (this) { is AnswerCard -> rows; is TodayCard -> events; is MovieCard -> timings; else -> id }

/** Swipes sideways between standby and the cards, and down back to standby. Taps pass straight through. */
fun Modifier.cardSwipes(deck: DeckState, customize: () -> Boolean): Modifier = pointerInput(deck) {
    var dx = 0f
    var dy = 0f
    var since = 0L
    var startedCustomize = false
    deck.width = size.width.toFloat().coerceAtLeast(1f)
    try {
        detectDragGestures(
            onDragStart = {
                dx = 0f
                dy = 0f
                since = SystemClock.uptimeMillis()
                startedCustomize = customize()
                deck.width = size.width.toFloat().coerceAtLeast(1f)
                deck.startDrag()
            },
            onDragEnd = {
                val swipe = swipeMeans(dx / density, dy / density, SystemClock.uptimeMillis() - since)
                deck.finishDrag(swipe, startedCustomize && customize())
            },
            onDragCancel = { deck.cancelDrag() },
        ) { change, amount ->
            change.consume()
            dx += amount.x
            dy += amount.y
            deck.dragged(dx, dy)
        }
    } finally {
        deck.cancelDrag()
    }
}

private const val ARRIVE_FROM = 0.3f
private const val CUSTOMIZE_MS = 60_000L
/** Long enough to think between lines; short enough that a forgotten page never sits lit for hours. */
private const val WRITING_MS = 4 * 60_000L
