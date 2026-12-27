package com.sh1vvy.companion.cards

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Where cards wait to be seen. Whatever fetches weather, calendars, alarms or playback (or Muse itself) puts
 * cards here; the screen only reads. Holds no transcripts, audio or secrets, only what a card shows.
 */
class Shelf {
    private val _cards = MutableStateFlow<List<Card>>(emptyList())
    val cards: StateFlow<List<Card>> = _cards.asStateFlow()

    private val _arrival = MutableStateFlow<Arrival?>(null)
    /** The latest card that's new, not just updated: the screen brings it forward. */
    val arrival: StateFlow<Arrival?> = _arrival.asStateFlow()

    /** Told about each action after it's applied here, to make it real (skip the alarm, pause TIDAL). */
    @Volatile var onAction: ((Card, CardAction) -> Unit)? = null

    private var count = 0L

    /** Adds a card, or replaces the one with its id. A new card also flows in, unless [quietly]. */
    fun put(card: Card, quietly: Boolean = false) {
        var fresh = false
        _cards.update { list ->
            val at = list.indexOfFirst { it.id == card.id }
            fresh = at < 0
            if (fresh) list + card else list.toMutableList().also { it[at] = card }
        }
        if (fresh && !quietly) synchronized(this) { _arrival.value = Arrival(card.id, ++count) }
    }

    /**
     * Swaps the cards [owned] picks for [cards] in one go, quietly, keeping the order of those already there.
     * For a source that knows its whole set at once, like the phone's own weather, calendar and reminders.
     */
    fun restock(owned: (Card) -> Boolean, cards: List<Card>) = _cards.update { list ->
        val fresh = cards.associateBy { it.id }
        val kept = list.mapNotNull { if (owned(it)) fresh[it.id] else it }
        val ids = kept.mapTo(HashSet()) { it.id }
        kept + fresh.values.filter { it.id !in ids }
    }

    /** Brings a card already here forward, as if it had just arrived: a reminder coming due, say. */
    fun bringForward(id: String) {
        if (_cards.value.any { it.id == id }) synchronized(this) { _arrival.value = Arrival(id, ++count) }
    }

    fun remove(id: String) = _cards.update { list -> list.filterNot { it.id == id } }

    fun clear() = _cards.update { emptyList() }

    /** Applies [action] to the card at once, so a tap answers immediately, then passes it on. */
    fun act(card: Card, action: CardAction, nowMs: Long = System.currentTimeMillis()) {
        // Rapid taps must use the same due time and Done state as the feed, even before redraw.
        if (card is ReminderCard && (action == CardAction.Done || action is CardAction.Later)) {
            var before = card
            _cards.update { list ->
                val at = list.indexOfFirst { it.id == card.id && it is ReminderCard }
                if (at < 0) {
                    before = card
                    return@update list
                }
                before = list[at] as ReminderCard
                list.toMutableList().also { it[at] = applied(before, action, nowMs) }
            }
            onAction?.invoke(before, action)
            return
        }
        // Rapid Skip/Keep taps on the same alarm occurrence must toggle against current shelf state.
        if (card is AlarmCard && action == CardAction.Skip && card.canSkip) {
            var before = card
            _cards.update { list ->
                val at = list.indexOfFirst { it.id == card.id && it is AlarmCard && it.at == card.at && it.canSkip }
                if (at < 0) {
                    before = card
                    return@update list
                }
                before = list[at] as AlarmCard
                list.toMutableList().also { it[at] = applied(before, action, nowMs) }
            }
            onAction?.invoke(before, action)
            return
        }
        val next = applied(card, action, nowMs)
        // A delayed tap must not overwrite a replacement or put a removed card back.
        if (next != card) _cards.update { list ->
            val at = list.indexOf(card)
            if (at < 0) list else list.toMutableList().also { it[at] = next }
        }
        onAction?.invoke(card, action)
    }

    data class Arrival(val id: String, val number: Long)

    companion object {
        /** The app's one shelf. */
        val Main = Shelf()
    }
}

/** What a card looks like straight after [action], before anyone confirms it. */
fun applied(card: Card, action: CardAction, nowMs: Long): Card = when {
    card is ReminderCard && action == CardAction.Done -> card.copy(done = !card.done)
    card is ReminderCard && action == CardAction.Keep -> card.copy(kept = true)
    card is ReminderCard && action is CardAction.Later && !card.done && action.minutes > 0 ->
        runCatching {
            card.at.plusMinutes(action.minutes.toLong()).also { it.toInstant().toEpochMilli() }
        }.getOrNull()?.let { card.copy(at = it, snoozed = true) } ?: card
    card is AlarmCard && action == CardAction.Skip && card.canSkip -> card.copy(skipped = !card.skipped)
    card is PlaybackCard && action == CardAction.PlayPause ->
        card.copy(playing = !card.playing, positionS = card.positionAt(nowMs), sinceMs = nowMs)
    card is PlaybackCard && action is CardAction.Seek ->
        card.copy(positionS = action.toS.coerceIn(0, card.lengthS), sinceMs = nowMs)
    // The next song's name comes from whoever plays it; until then, start where we are.
    card is PlaybackCard && action == CardAction.Previous -> card.copy(positionS = 0, sinceMs = nowMs)
    else -> card
}
