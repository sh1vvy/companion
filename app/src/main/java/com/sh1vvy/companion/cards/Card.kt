package com.sh1vvy.companion.cards

import com.sh1vvy.companion.clocks.ClockFace
import com.sh1vvy.companion.face.Form

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import com.sh1vvy.companion.clocks.ClockFont

/** The kinds of card, in the order they sit when swiped through. */
enum class CardKind { Weather, Today, Alarm, Playback, Reminder, Delivery, Movie, Journal, Generic }

/**
 * A moment Muse (or the phone) brings to the screen. Words come as they're given: nothing here is made up, and
 * a missing piece stays missing. Same [id] replaces a card in place; a new id flows in.
 */
sealed interface Card {
    val id: String
    val kind: CardKind
}

data class WeatherCard(
    override val id: String,
    val place: String,
    val nowC: Int,
    val summary: String,
    val highC: Int? = null,
    val lowC: Int? = null,
    /** The next few hours, up to five. */
    val hours: List<Hour> = emptyList(),
    val dailyHighs: Map<LocalDate, Int> = emptyMap(),
) : Card {
    override val kind get() = CardKind.Weather
    data class Hour(val at: LocalTime, val c: Int)
}

data class TodayCard(
    override val id: String,
    val day: LocalDate,
    /** The next few are shown, with how many more there are. */
    val events: List<Event>,
) : Card {
    override val kind get() = CardKind.Today
    /** @param was when it used to be, if it has just been moved */
    data class Event(val at: LocalTime?, val title: String, val was: LocalTime? = null)
}

data class AlarmCard(
    override val id: String,
    val at: ZonedDateTime,
    /** How it repeats, as said to a person ("Weekdays"), if known. */
    val repeats: String? = null,
    val skipped: Boolean = false,
    /** Only alarms we own can be skipped. The phone's own clock app keeps its alarms to itself. */
    val canSkip: Boolean = false,
) : Card {
    override val kind get() = CardKind.Alarm
}

data class PlaybackCard(
    override val id: String,
    val title: String,
    val artist: String,
    val lengthS: Int,
    /** Where playback was at [sinceMs], elapsed realtime for local sessions, wall clock for Muse. */
    val positionS: Int,
    val sinceMs: Long,
    val playing: Boolean,
    val service: String = "TIDAL",
    val controls: Controls = Controls(true, true, true, true),
    val speed: Float = 1f,
    // Keep two players with identical metadata distinct without holding a session token in the UI.
    val sessionGeneration: Long = 0,
) : Card {
    override val kind get() = CardKind.Playback

    /** Where it is now, counting on from the last report while it plays. */
    fun positionAt(nowMs: Long): Int =
        (positionS + if (playing) (nowMs - sinceMs).coerceAtLeast(0) * speed.toDouble() / 1000 else 0.0)
            .toInt().coerceIn(0, lengthS)
}

data class ReminderCard(
    override val id: String,
    val title: String,
    val at: ZonedDateTime,
    val done: Boolean = false,
    val snoozed: Boolean = false,
    /** A card Muse sent, once it's kept on the phone as a reminder of its own. */
    val kept: Boolean = false,
) : Card {
    override val kind get() = CardKind.Reminder
}

data class DeliveryCard(
    override val id: String,
    val title: String,
    /** "USB-C cable · Arriving by noon" */
    val detail: String? = null,
    val steps: List<Step> = emptyList(),
) : Card {
    override val kind get() = CardKind.Delivery
    /** [when] is shown as given ("8:42 am", "Next stop"). A step still to come is drawn quieter. */
    data class Step(val `when`: String, val what: String, val done: Boolean = true)
}

data class MovieCard(
    override val id: String,
    val title: String,
    val cinema: String? = null,
    val date: LocalDate? = null,
    /** Showtimes: one for a booked ticket stub, or several when browsing. */
    val timings: List<LocalTime> = emptyList(),
    val format: String? = null,
    val seats: String? = null,
    val screen: String? = null,
) : Card {
    override val kind get() = CardKind.Movie
}

/**
 * Anything Muse is asked that has no card of its own, given as its parts and never as a layout: a [title] that is the
 * answer, and whichever of a list, figures and a note go with it. `answer` in WordLayouts chooses how it's laid out
 * from the parts there are.
 */
data class AnswerCard(
    override val id: String,
    val title: String,
    /** What it's about, small, in the corner. */
    val topic: String? = null,
    val note: String? = null,
    val rows: List<Row> = emptyList(),
    val facts: List<Fact> = emptyList(),
    /** What Muse turns into, if it chose. */
    val look: Form? = null,
) : Card {
    override val kind get() = CardKind.Generic
    /**
     * @param label a time or a word in front of it: "7:30 pm", "2 cups"
     * @param times several times for the one thing, as with showtimes
     * @param was what [label] used to be, when it has changed
     * @param pick the one to notice
     */
    data class Row(
        val text: String, val label: When? = null, val times: List<LocalTime> = emptyList(), val note: String? = null,
        val was: When? = null, val pick: Boolean = false,
    )
    data class Fact(val label: String, val value: String)
    /** A time, said the way the phone says times, or words as given. */
    sealed interface When {
        data class At(val time: LocalTime) : When
        data class Words(val text: String) : When
    }
}

/** What a touch on a card asks for. The shelf applies it at once, then tells whoever owns the data. */
sealed interface CardAction {
    data object Done : CardAction
    /** Keeps a reminder Muse showed as one of the phone's own. */
    data object Keep : CardAction
    data class Later(val minutes: Int) : CardAction
    data object Skip : CardAction
    data object PlayPause : CardAction
    data object Next : CardAction
    data object Previous : CardAction
    data class Seek(val toS: Int) : CardAction
    /** Opens the page to write a journal entry. */
    data object Write : CardAction
}

/** How the cards behave, as chosen in Customize. */
data class CardPrefs(
    val shown: Set<CardKind> = CardKind.entries.toSet(),
    /** null follows the phone's setting. */
    val clock24: Boolean? = null,
    val windDown: Boolean = true,
    val bedtime: LocalTime = LocalTime.of(22, 30),
    val privateBriefs: Boolean = false,
    val showAlarm: Boolean = true,
    val recedeAfterS: Int = 30,
    /** How Muse calling is announced, besides the screen. */
    val ringAlert: RingAlert = RingAlert.Sound,
    val weatherCity: City = City.Contai,
    val liveMusic: Boolean = false,
    /**
     * Muse may ring with the app closed or behind something, as a full-screen notification. Off until chosen:
     * it lights the screen and shows over the lock screen, though only to say Muse is calling.
     */
    val ringAway: Boolean = false,
    /** At 10 pm the journal comes forward once, asking what got in the way today. Off until chosen. */
    val eveningPrompt: Boolean = false,
    /**
     * Muse may add entries to the journal (`journal.add`), when asked. Add only: it can never read, list or delete
     * them. Off until chosen, since it widens what Muse can do on the phone.
     */
    val museJournal: Boolean = false,
    val roomLight: Boolean = true,
    val proximity: Boolean = false,
    val motion: Boolean = false,
    val shiftClock: Boolean = true,
    val microDim: Boolean = true,
    val idleDim: Boolean = true,
    /** A face from the clock gallery for a quiet sideways standby, or null for the Hearth clock (the default). */
    val clockFace: ClockFace? = null,
    /** What the Hearth clock, bedtime and the small clock are set in. */
    val clockFont: ClockFont = ClockFont.Plain,
) {
    companion object {
        val Bedtimes = (40..47).map { LocalTime.of(it / 2, it % 2 * 30) }
        val RecedeChoices = listOf(10, 30, 60)
    }
}

/** Sound means the chime and the buzz; the phone's own silent and vibrate switch still wins. */
enum class RingAlert { Sound, Vibrate, Silent }

/** The cards that can be swiped to, in their fixed order. */
fun deckOf(cards: List<Card>, prefs: CardPrefs): List<Card> =
    cards.filter { it.kind in prefs.shown }.sortedBy { it.kind.ordinal }

/**
 * The phone's next alarm becomes a card when nobody has sent a better one. It can't be skipped from here.
 * Further off than [ALARM_CARD_WITHIN] it isn't a moment yet.
 */
fun withPhoneAlarm(cards: List<Card>, nextAlarm: ZonedDateTime?, now: ZonedDateTime): List<Card> {
    if (nextAlarm == null || !nextAlarm.isAfter(now) || Duration.between(now, nextAlarm) > ALARM_CARD_WITHIN) return cards
    if (cards.any { it is AlarmCard }) return cards
    return cards + AlarmCard(PHONE_ALARM, nextAlarm.withZoneSameInstant(now.zone))
}

/**
 * Where a swipe goes. Standby sits between the last card and the first, so swiping always comes home.
 *
 * @param at the card shown, or null for standby
 * @return the card to show next, or null for standby
 */
fun stepFrom(deck: List<Card>, at: String?, forward: Boolean): Card? {
    if (deck.isEmpty()) return null
    val places = listOf<Card?>(null) + deck
    val here = places.indexOfFirst { it?.id == at }.coerceAtLeast(0)
    return places[Math.floorMod(here + if (forward) 1 else -1, places.size)]
}

enum class Swipe { None, Forward, Back, Down }

/**
 * What a finished drag meant, in dp and ms. Downward wins when it's mostly down. Sideways needs less travel the
 * quicker it is, so a flick and a slow drag both work but a wobbly tap doesn't.
 */
fun swipeMeans(dx: Float, dy: Float, ms: Long): Swipe {
    val ax = kotlin.math.abs(dx)
    val ay = kotlin.math.abs(dy)
    if (dy > maxOf(DOWN_DP, ax)) return Swipe.Down
    if (ax > maxOf(ay, minOf(SIDEWAYS_DP, 15f + ms.coerceAtLeast(0L) * 0.16f))) return if (dx < 0) Swipe.Forward else Swipe.Back
    return Swipe.None
}

/**
 * The deck's cards with Muse's card added. While Muse's card shows a reminder just kept on the phone, the phone's
 * own card for it waits, so the same reminder isn't there twice.
 */
fun withPush(cards: List<Card>, push: Card?): List<Card> {
    // A previously assembled deck may already contain the slot. Swipes locate cards by id.
    if (push == null) return if (cards.none { it.id == MUSE_SLOT }) cards else cards.filterNot { it.id == MUSE_SLOT }
    val same = (push as? ReminderCard)?.takeIf { it.kept }
    return cards.filterNot {
        it.id == MUSE_SLOT ||
            (same != null && it is ReminderCard && it.title == same.title && it.at.toInstant() == same.at.toInstant())
    } + push
}

/** Only Muse can bring a card forward during a conversation. Ringing takes priority. */
fun arrivalShows(card: Card?, prefs: CardPrefs, engaged: Boolean, ringing: Boolean = false): Boolean =
    card != null && !ringing && (!engaged || card.id == MUSE_SLOT) && card.kind in prefs.shown

/** "1:14" */
fun minutesAndSeconds(s: Int): String = String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60)

const val PHONE_ALARM = "phone-alarm"
val ALARM_CARD_WITHIN: Duration = Duration.ofHours(24)
private const val DOWN_DP = 40f
private const val SIDEWAYS_DP = 54f

internal fun CardPrefs.toggleCard(kind: CardKind): CardPrefs = if (kind in shown) {
    copy(shown = shown - kind, liveMusic = liveMusic && kind != CardKind.Playback)
} else {
    copy(shown = shown + kind)
}

internal fun CardPrefs.toggleLiveMusic(): CardPrefs =
    copy(liveMusic = !liveMusic, shown = if (liveMusic) shown else shown + CardKind.Playback)
