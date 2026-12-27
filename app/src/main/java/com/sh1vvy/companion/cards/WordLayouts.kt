package com.sh1vvy.companion.cards

import com.sh1vvy.companion.R
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Word compositions: what a card says, as a few big words scattered over the whole landscape screen. Pure: no
 * Compose, so the placement rules are unit tested. `WordScreen` fits each piece into its zone and draws it.
 *
 * Every zone is a fraction of the screen. Zones never overlap one another or the two seats (the corner clock at
 * the top right and Muse at the bottom right), so long words shrink inside their own room instead of colliding.
 * The placement is deliberately off-grid: pieces start on different verticals and hang from different edges, the
 * way words were scattered in the mockup, while the outer margins stay true.
 */

/** A rectangle as fractions of the screen, left/top/right/bottom. */
internal data class Zone(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun overlaps(o: Zone) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
}

/** Where the ink sits in its zone: cap line on the top edge, or last baseline on the bottom edge. */
internal enum class Anchor(val top: Boolean, val end: Boolean) {
    TopStart(true, false), TopEnd(true, true), BottomStart(false, false), BottomEnd(false, true)
}

/** Loud: Inter Tight in full ink. Quiet: Inter Tight light, dimmed. Label: small Space Grotesk capitals. */
internal enum class Voice { Loud, Quiet, Label }

/** One consistent set, drawn solid at cap height on the baseline. */
internal enum class WordIcon { Sun, Partly, Sunrise, Moon, Cloud, Rain, Snow, Storm, Fog, Thermometer, Calendar, Music, Bell, Note }

/** A run of words. An icon bit draws its icon and has no text. */
internal data class Bit(val text: String = "", val accent: Boolean = false, val quiet: Boolean = false, val icon: WordIcon? = null)

/**
 * @param size the font size wanted, as a fraction of the screen height; it only ever shrinks to fit [zone]
 * @param lines most lines it may wrap to
 */
internal data class Piece(
    val bits: List<Bit>,
    val voice: Voice,
    val zone: Zone,
    val anchor: Anchor,
    val size: Float,
    val lines: Int = 1,
) {
    val text get() = bits.joinToString("") { it.text }
}

/** A touch the words offer: a short word to show, and a fuller one to speak. */
internal data class WordAction(val label: String, val action: CardAction, val spoken: String = label)

/** A whole screen: the pieces, any touches the card offers in [actionZone], and a few words for screen readers. */
internal data class Composition(
    val pieces: List<Piece>,
    val actions: List<WordAction> = emptyList(),
    val actionZone: Zone? = null,
    /** Shown in place of actions, quietly ("Reminder set"). */
    val status: String? = null,
)

/** The corner the mini clock sits in; the clock seat fills it. */
internal val ClockSeat = Zone(0.785f, 0.07f, 0.94f, 0.2f)

/**
 * Muse's seat, bottom right: a square up to [AVATAR_SIDE] of the screen height, inset by the margins, and never
 * wider than the words leave free on a less wide screen.
 */
internal const val AVATAR_SIDE = 0.3f
internal const val SEAT_RIGHT = 0.06f
internal const val SEAT_BOTTOM = 0.06f
internal fun avatarSide(aspect: Float) = minOf(AVATAR_SIDE, 0.155f * aspect)
internal fun avatarSeat(aspect: Float): Zone {
    val side = avatarSide(aspect)
    return Zone(1f - SEAT_RIGHT - side / aspect, 1f - SEAT_BOTTOM - side, 1f - SEAT_RIGHT, 1f - SEAT_BOTTOM)
}

/** The card kinds that speak in words sideways. The rest keep their card. */
internal fun speaksInWords(card: Card): Boolean =
    card !is Brief && card.kind in setOf(CardKind.Weather, CardKind.Today, CardKind.Playback, CardKind.Reminder, CardKind.Generic) &&
        (card is WeatherCard || card is TodayCard || card is PlaybackCard || card is ReminderCard || card is Push)

/** String resources, so compositions stay testable without Android. */
internal fun interface Say {
    operator fun invoke(id: Int, vararg args: Any): String
}

internal fun composeWords(card: Card, now: ZonedDateTime, nowMs: Long, h24: Boolean, locale: Locale, say: Say): Composition = when (card) {
    is WeatherCard -> weatherWords(card, say)
    is PlaybackCard -> musicWords(card, nowMs, locale, say)
    is ReminderCard -> reminderWords(card, now, h24, locale, say)
    is TodayCard -> todayWords(card, h24, locale, say)
    is Push -> messageWords(card, locale, say)
    else -> messageWords(Push("", say(card.kind.label)), locale, say)
}

/** The town big at the top, the temperature huge and red low in the middle, the sky floating between. */
private fun weatherWords(card: WeatherCard, say: Say): Composition {
    val label = listOfNotNull(card.highC?.let { say(R.string.weather_high, it) }, card.lowC?.let { say(R.string.weather_low, it) })
    return Composition(
        listOfNotNull(
            Piece(listOf(Bit(card.place)), Voice.Loud, Zone(0.06f, 0.08f, 0.7f, 0.37f), Anchor.TopStart, 0.3f),
            Piece(listOf(Bit("${card.nowC}°", accent = true)), Voice.Loud, Zone(0.39f, 0.4f, 0.775f, 0.9f), Anchor.BottomEnd, 0.64f),
            Piece(listOf(Bit(icon = skyIcon(card.summary)), Bit(" " + card.summary)), Voice.Loud, Zone(0.105f, 0.47f, 0.37f, 0.72f), Anchor.TopStart, 0.14f, lines = 2),
            label.takeIf { it.isNotEmpty() }?.let {
                Piece(listOf(Bit(icon = WordIcon.Thermometer), Bit(" " + it.joinToString("  ·  "))), Voice.Label, Zone(0.06f, 0.8f, 0.37f, 0.885f), Anchor.BottomStart, 0.05f)
            },
        ),
    )
}

/** The song huge across the middle, the artist in red stepping in from the right, the state hung up top. */
private fun musicWords(card: PlaybackCard, nowMs: Long, locale: Locale, say: Say): Composition {
    val state = say(if (card.playing) R.string.music_playing else R.string.music_paused).uppercase(locale)
    val time = "${minutesAndSeconds(card.positionAt(nowMs))} / ${minutesAndSeconds(card.lengthS)}"
    val controls = card.id != MUSE_SLOT
    val actions = if (!controls) emptyList() else listOfNotNull(
        WordAction(say(R.string.words_back), CardAction.Previous, say(R.string.music_previous)).takeIf { card.controls.previous },
        WordAction(say(if (card.playing) R.string.music_pause else R.string.music_play), CardAction.PlayPause).takeIf { card.controls.toggle },
        WordAction(say(R.string.words_skip), CardAction.Next, say(R.string.music_next)).takeIf { card.controls.next },
    )
    return Composition(
        listOf(
            Piece(listOf(Bit(icon = WordIcon.Music), Bit(" $state")), Voice.Label, Zone(0.47f, 0.08f, 0.76f, 0.145f), Anchor.TopStart, 0.05f),
            Piece(listOf(Bit(time)), Voice.Label, Zone(0.47f, 0.165f, 0.76f, 0.215f), Anchor.TopStart, 0.04f),
            Piece(listOf(Bit(card.title)), Voice.Loud, Zone(0.06f, 0.25f, 0.94f, 0.63f), Anchor.BottomStart, 0.34f, lines = 2),
            Piece(listOf(Bit(card.artist, accent = true)), Voice.Loud, Zone(0.33f, 0.71f, 0.775f, 0.9f), Anchor.BottomEnd, 0.15f),
        ),
        actions, Zone(0.06f, 0.76f, 0.32f, 0.94f).takeIf { actions.isNotEmpty() },
    )
}

/** What to do, huge; when, in red at the bottom right; a small label at the top for how long is left. */
private fun reminderWords(card: ReminderCard, now: ZonedDateTime, h24: Boolean, locale: Locale, say: Say): Composition {
    val at = card.at.withZoneSameInstant(now.zone)
    val left = Duration.between(now, at)
    val state = when {
        card.done -> say(R.string.reminder_done)
        card.snoozed -> say(R.string.reminder_snoozed)
        left.isNegative || left.isZero -> say(R.string.reminder_due)
        left.toMinutes() < 60 -> say(R.string.reminder_later, left.toMinutes().coerceAtLeast(1).toInt())
        left.toHours() < 24 -> say(R.string.words_in_hours, left.toHours().toInt(), (left.toMinutes() % 60).toInt())
        else -> say(R.string.reminder_due)
    }.uppercase(locale)
    val day = dayWord(at.toLocalDate(), now.toLocalDate(), say(R.string.today), say(R.string.tomorrow), locale)
    val muse = card.id == MUSE_SLOT
    val actions = when {
        muse && !card.kept && card.at.isAfter(now) -> listOf(WordAction(say(R.string.reminder_keep), CardAction.Keep))
        muse -> emptyList()
        else -> listOfNotNull(
            WordAction(say(if (card.done) R.string.undo else R.string.done), CardAction.Done),
            WordAction(say(R.string.reminder_later, SNOOZE_WORDS_MIN), CardAction.Later(SNOOZE_WORDS_MIN)).takeIf { !card.done && !card.snoozed },
        )
    }
    val status = if (muse && card.kept) say(R.string.reminder_kept) else null
    return Composition(
        listOf(
            Piece(listOf(Bit(icon = WordIcon.Bell), Bit(" $state")), Voice.Label, Zone(0.09f, 0.08f, 0.5f, 0.145f), Anchor.TopStart, 0.05f),
            Piece(listOf(Bit(card.title)), Voice.Loud, Zone(0.06f, 0.21f, 0.94f, 0.62f), Anchor.TopStart, 0.4f, lines = 3),
            Piece(listOf(Bit("${day.lowercase(locale)} ", quiet = true), Bit(spokenTime(at.toLocalTime(), h24), accent = !card.done)),
                Voice.Loud, Zone(0.34f, 0.67f, 0.775f, 0.9f), Anchor.BottomEnd, 0.19f),
        ),
        actions, Zone(0.06f, 0.76f, 0.32f, 0.94f).takeIf { actions.isNotEmpty() || status != null }, status,
    )
}

/** The weekday huge, the date stepping in under it, then the day's first thing with its time in red. */
private fun todayWords(card: TodayCard, h24: Boolean, locale: Locale, say: Say): Composition {
    val weekday = card.day.format(DateTimeFormatter.ofPattern("EEEE", locale))
    val date = card.day.format(DateTimeFormatter.ofPattern("d MMMM", locale))
    val events = card.events.take(3)
    val lead = events.firstOrNull { it.at != null } ?: events.firstOrNull()
    val rest = events.filter { it !== lead }
    val first = when {
        lead == null -> Piece(listOf(Bit(say(R.string.today_clear), quiet = true)), Voice.Quiet, Zone(0.13f, 0.67f, 0.7f, 0.8f), Anchor.BottomStart, 0.1f)
        else -> Piece(
            listOf(Bit(lead.at?.let { spokenTime(it, h24) } ?: say(R.string.today_all_day), accent = true), Bit("  " + lead.title)),
            Voice.Loud, Zone(0.13f, 0.66f, 0.7f, 0.8f), Anchor.BottomStart, 0.105f,
        )
    }
    return Composition(
        listOfNotNull(
            Piece(listOf(Bit(weekday), Bit(" "), Bit(icon = if (lead?.at?.hour ?: 12 < 12) WordIcon.Sunrise else WordIcon.Sun)), Voice.Loud, Zone(0.06f, 0.07f, 0.66f, 0.4f), Anchor.TopStart, 0.31f),
            Piece(listOf(Bit(icon = WordIcon.Calendar), Bit(" $date")), Voice.Loud, Zone(0.23f, 0.44f, 0.94f, 0.6f), Anchor.TopStart, 0.15f),
            first,
            rest.takeIf { it.isNotEmpty() }?.let { more ->
                Piece(
                    listOf(Bit(more.joinToString("   ·   ") { e -> "${e.at?.let { spokenTime(it, h24) } ?: say(R.string.today_all_day)}  ${e.title}" }.uppercase(locale))),
                    Voice.Label, Zone(0.2f, 0.84f, 0.775f, 0.91f), Anchor.BottomEnd, 0.045f,
                )
            },
        ),
    )
}

/**
 * Muse's own words. A long message splits at its first pause: the first clause big, the rest quieter and stepped
 * in. The first time or number goes red; with none, the label carries the accent instead.
 */
private fun messageWords(card: Push, locale: Locale, say: Say): Composition {
    // A number stays with the word before it ("Gate 4"), so a wrap never strands it.
    val (lead, rest) = splitMessage(card.text).let { (a, b) -> glue(a) to b?.let(::glue) }
    val token = accentToken(card.text)
    val label = card.title.ifEmpty { say(R.string.card_generic) }.uppercase(locale)
    // Signed at the bottom left rather than headed, so the words open the screen.
    val labelPiece = Piece(listOf(Bit(icon = WordIcon.Note), Bit(" $label", accent = token == null)), Voice.Label, Zone(0.06f, 0.845f, 0.28f, 0.905f), Anchor.BottomStart, 0.05f)
    return if (rest == null) {
        // Alone, the words take the left edge and the label steps over to hang from their right.
        val signed = labelPiece.copy(zone = Zone(0.3f, 0.8f, 0.775f, 0.86f), anchor = Anchor.BottomEnd)
        Composition(listOf(signed, Piece(accented(lead, token), Voice.Loud, Zone(0.06f, 0.1f, 0.775f, 0.72f), Anchor.TopStart, 0.42f, lines = 4)))
    } else {
        Composition(
            listOf(
                labelPiece,
                Piece(accented(lead, token), Voice.Loud, Zone(0.06f, 0.1f, 0.775f, 0.6f), Anchor.TopStart, 0.4f, lines = 3),
                Piece(accented(rest, token, quiet = true), Voice.Quiet, Zone(0.3f, 0.65f, 0.775f, 0.91f), Anchor.BottomStart, 0.105f, lines = 3),
            ),
        )
    }
}

private fun glue(text: String) = text.replace(Regex("(?<=\\S) (?=\\d)"), "\u00A0")

/** First pause in a message long enough to split: after a sentence, a comma, a dot separator or a dash. */
internal fun splitMessage(text: String): Pair<String, String?> {
    if (text.length < 28) return text to null
    val pause = Regex("(?<=[.,;:!?])\\s+|\\s+[·—–]\\s+").findAll(text).firstOrNull { it.range.first in 4..(text.length * 0.62).toInt() }
        ?: return text to null
    val lead = text.substring(0, pause.range.first).trim()
    val rest = text.substring(pause.range.last + 1).trim()
    return if (rest.isEmpty()) text to null else lead to rest
}

/** The first time ("6:15 pm", "7 am", "18:30"), else the first number, that should glow. */
internal fun accentToken(text: String): String? =
    Regex("\\b\\d{1,2}[:.]\\d{2}(\\s?[ap]\\.?m\\.?)?|\\b\\d{1,2}\\s?[ap]m\\b", RegexOption.IGNORE_CASE).find(text)?.value
        ?: Regex("\\d[\\d,.]*\\s?(%|°[CF]?)?").find(text)?.value?.trimEnd('.', ',')

private fun accented(text: String, token: String?, quiet: Boolean = false): List<Bit> {
    val at = token?.let { text.indexOf(it) } ?: -1
    if (at < 0) return listOf(Bit(text, quiet = quiet))
    return listOfNotNull(
        Bit(text.substring(0, at), quiet = quiet).takeIf { at > 0 },
        Bit(token!!, accent = true),
        Bit(text.substring(at + token.length), quiet = quiet).takeIf { at + token.length < text.length },
    )
}

internal fun skyIcon(summary: String): WordIcon = when (skyFor(summary)) {
    Sky.Clear -> WordIcon.Sun
    Sky.Partly -> WordIcon.Partly
    Sky.Overcast, Sky.Unknown -> WordIcon.Cloud
    Sky.Fog -> WordIcon.Fog
    Sky.Drizzle, Sky.Rain -> WordIcon.Rain
    Sky.Snow -> WordIcon.Snow
    Sky.Storm -> WordIcon.Storm
}

private const val SNOOZE_WORDS_MIN = 15
