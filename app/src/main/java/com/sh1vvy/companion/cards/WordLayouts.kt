package com.sh1vvy.companion.cards

import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.Form
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/*
 * What a card says, over the whole screen: big words, one line drawn in characters where there's something real to
 * measure, and Muse in the shape of what it's about. Pure: no Compose, so the placement rules are unit tested.
 * `WordScreen` fits and draws it.
 *
 * Every card reads the same way: one big thing at the top of the words, and the facts about it along the bottom, each
 * with its small label, as a row of figures or a short list. A small label sits top left, level with the clock.
 * Sideways Muse is on the right and the line runs along the bottom; upright Muse is on top and the line is the ground
 * under it. Zones are fractions of the screen and never overlap, so long words shrink in their own room.
 */

/** A rectangle as fractions of the screen, left/top/right/bottom. */
internal data class Zone(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun overlaps(o: Zone) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
}

/**
 * Loud: big, in full ink. Quiet: the line under it, grey, following wherever the big words end. Value: a figure in a
 * row of them. Entry: a line in a list, sitting on its zone's bottom, level with the label beside it. Label: small
 * mono, sitting on its zone's bottom.
 */
internal enum class Voice { Loud, Quiet, Value, Entry, Label }

/** A run of words. The accent is the red one, a strong one is in full ink, a soft one grey; [scale] sets it smaller ("am"). */
internal data class Bit(
    val text: String, val accent: Boolean = false, val strong: Boolean = false, val scale: Float = 1f, val soft: Boolean = false,
)

/**
 * @param size the font size wanted, as a fraction of the screen height; it only ever shrinks to fit [zone]
 * @param lines most lines it may wrap to
 * @param spoken what a screen reader says instead, when the words on screen are cut short
 */
internal data class Piece(
    val bits: List<Bit>, val voice: Voice, val zone: Zone, val size: Float, val lines: Int = 1, val spoken: String? = null,
) {
    val text get() = bits.joinToString("") { it.text }
}

/**
 * A line of characters that measures something: `6 am ====o===#-----o---- 12 am`. What's behind is solid, what's
 * ahead is thin, `o` is a stop on the way and `#` is now.
 *
 * @param at where now is, 0 to 1, or null when now isn't on it
 * @param red the one red thing on a screen whose words have none
 * @param song its position and length in seconds, when it's a song's
 */
internal data class Track(
    val zone: Zone, val at: Float?, val start: String = "", val end: String = "", val stops: List<Float> = emptyList(),
    val red: Boolean = false, val song: Pair<Int, Int>? = null, val seek: Boolean = false,
) {
    /** The line itself, [n] characters long. */
    fun cells(n: Int): String {
        if (n <= 0) return ""
        fun cell(share: Float) = (share.coerceIn(0f, 1f) * (n - 1)).roundToInt()
        val now = at?.let(::cell) ?: -1
        val marks = stops.map(::cell).toSet()
        return CharArray(n) { i -> if (i == now) '#' else if (i in marks) 'o' else if (i < now) '=' else '-' }.concatToString()
    }
}

/** A touch the words offer: a short word to show, and a fuller one to speak. */
internal data class WordAction(val label: String, val action: CardAction, val spoken: String = label)

/** A whole screen: the pieces, any line, and any touches the card offers. */
internal data class Composition(
    val pieces: List<Piece>,
    val actions: List<WordAction> = emptyList(),
    /** Shown in place of actions, quietly ("Reminder set"). */
    val status: String? = null,
    val track: Track? = null,
    /** How many pages a long list takes. They turn by themselves, or with a tap. */
    val pages: Int = 1,
)

/** One page of a list, and where it is in the whole of it ("1–4 of 11") when there's more than one. */
internal class ListPage<T>(val items: List<T>, val pages: Int, val place: String?, val most: Int)

private fun <T> List<T>.page(number: Int, most: Int, say: Say): ListPage<T> {
    if (size <= most) return ListPage(this, 1, null, size)
    val pages = (size + most - 1) / most
    val from = number.mod(pages) * most
    val items = subList(from, minOf(from + most, size))
    return ListPage(items, pages, if (items.size == 1) say(R.string.words_one_of, from + 1, size) else say(R.string.words_of, from + 1, from + items.size, size), most)
}

/** The rooms every card shares, for each way the phone can stand. */
internal class Frame(val tall: Boolean) {
    /** 52 dp sideways and 41 dp upright: always clear of the drift. */
    val left = if (tall) .1f else .056f
    val right = if (tall) .9f else .944f
    /** Where the words stop, for Muse. */
    val stop = if (tall) .9f else .635f
    val label = if (tall) Zone(left, .055f, .62f, .086f) else Zone(left, .075f, .74f, .135f)
    val clock = if (tall) Zone(.66f, .045f, right, .095f) else Zone(.785f, .06f, right, .16f)
    /** Where the big words start. */
    val top = if (tall) .55f else .2f
    /** The last line of the facts: level with the line of characters, or above it or the touches. */
    val floor = if (tall) .93f else .91f
    val overTrack = if (tall) floor else .785f
    val overTouches = if (tall) .85f else .785f
    /** The least room between the big words and the facts, clear of a "g" or a "y". */
    val gap = if (tall) .042f else .085f
    /** The big words, down to [bottom]. */
    fun words(bottom: Float) = Zone(left, top, stop, bottom)
    /** The big words with nothing under them. */
    val main = words(if (tall) .82f else .76f)
    /** The same, clear of the touches under them. */
    val mainOverTouches = if (tall) main else words(.69f)
    /** The big words with a quieter line to follow. */
    val lead = words(if (tall) .715f else .53f)
    val under = if (tall) Zone(left, .745f, stop, .85f) else Zone(left, .6f, stop, .76f)
    val track = if (tall) Zone(left, .475f, right, .505f) else Zone(left, .855f, right, .91f)
    /** The middle of the row of touches. */
    val actionY = if (tall) .905f else .8825f

    val huge = if (tall) .115f else .306f
    val second = if (tall) .034f else .085f
    val figure = if (tall) .029f else .085f
    val entry = if (tall) .0265f else .066f
    val small = if (tall) .0168f else .036f
    val line = if (tall) .0185f else .042f
    /** How many small characters fit across the words' room. */
    val columns = if (tall) 35 else 56

    fun label(text: List<String?>) = Piece(listOf(Bit(text.filterNotNull().joinToString("  "))), Voice.Label, label, small)

    /** A row of figures, each with a small word above it. */
    fun figures(cells: List<Pair<String?, Bit>>, bottom: Float, right: Float = stop, size: Float = figure, spoken: List<String>? = null): List<Piece> {
        val each = (right - left) / cells.size
        val tallest = if (tall) .022f else .064f
        val label = if (tall) .018f else .036f
        return cells.flatMapIndexed { i, (name, value) ->
            val l = left + i * each
            val r = l + each * .94f
            val top = bottom - tallest
            listOfNotNull(
                name?.let { Piece(listOf(Bit(it)), Voice.Label, Zone(l, top - (if (tall) .01f else .024f) - label, r, top - if (tall) .01f else .024f), small, spoken = spoken?.get(i)) },
                Piece(listOf(value), Voice.Value, Zone(l, top, r, bottom), size, spoken = if (spoken != null) "" else null),
            )
        }
    }

    /** Where a row of [figures] starts. */
    fun aboveFigures(bottom: Float) = bottom - (if (tall) .05f else .124f) - gap

    /**
     * A short list: a small label in its own column, usually a time, what it's about beside it, and anything more in a
     * column at the end. A long end goes under its line instead, upright always and sideways when a short list has names
     * too long to share the line. A list without labels starts at the edge.
     */
    fun list(rows: List<Entry>, bottom: Float, under: Boolean = notesUnder(rows), most: Int = rows.size): List<Piece> {
        if (rows.isEmpty()) return emptyList()
        val labelled = rows.any { it.label.isNotEmpty() }
        val column = if (!labelled) 0f else if (tall) .235f else .14f
        val high = if (tall) .024f else .056f
        // A last page that isn't full starts where the others do.
        val last = bottom - (most - rows.size) * step(under)
        val each = (stop - left) / columns
        // The longest end sets the column, but the words before it always keep most of the line.
        val end = if (under) 0f else end(rows, column)
        val words = stop - left - column - if (end > 0f) end + each * 2 else 0f
        val most = letters(words)
        val below = if (under) under() else 0f
        val lower = if (tall) .017f else .036f
        return rows.flatMapIndexed { i, row ->
            val b = last - (rows.lastIndex - i) * step(under) - below
            val from = left + column
            if (under && row.times != null) {
                // The times are what was asked for, so they're the big line and the place is the small one over them.
                val top = b - high
                return@flatMapIndexed listOfNotNull(
                    if (row.label.isEmpty()) null else Piece(listOf(Bit(short(row.label, if (tall) 10 else 12))), Voice.Label, Zone(left, top, left + column * .97f, top + lower), small, spoken = row.label),
                    Piece(listOf(Bit(short(row.text, ((stop - from) / each).toInt()), accent = row.red)), Voice.Label, Zone(from, top, stop, top + lower), small, spoken = row.text),
                    Piece(row.times, Voice.Entry, Zone(from, b + below - high, stop, b + below), entry),
                )
            }
            fun ink(text: String, red: Boolean) = Bit(text, accent = red, strong = row.strong && !red, soft = row.soft && !red)
            listOfNotNull(
                if (row.label.isEmpty()) null
                else Piece(listOf(ink(short(row.label, if (tall) 10 else 12), row.red)), Voice.Label, Zone(left, b - high, left + column * .97f, b), small, spoken = row.label),
                Piece(listOf(ink(short(row.text, most), row.red && row.label.isEmpty())), Voice.Entry, Zone(from, b - high, from + words, b), entry, spoken = row.text),
                if (row.note.isEmpty()) null
                else if (under) Piece(listOf(Bit(short(row.note, ((stop - from) / each).toInt()))), Voice.Label, Zone(from, b + below - lower, stop, b + below), small, spoken = row.note)
                else Piece(listOf(Bit(short(row.note, (end / each).toInt()), strong = row.times != null)), Voice.Label, Zone(stop - end, b - high, stop, b), small, spoken = row.note),
            )
        }
    }

    private fun end(rows: List<Entry>, column: Float) =
        minOf(rows.maxOf { it.note.length } * (stop - left) / columns * 1.03f, (stop - left - column) * .58f)

    private fun letters(wide: Float) = (wide / if (tall) .0235f else .0122f).toInt()

    /** Upright there's only room beside a line for a short end. Sideways, for as much as the longest name leaves. */
    fun notesUnder(rows: List<Entry>): Boolean {
        if (tall) return rows.any { it.note.length > 9 }
        if (rows.none { it.note.isNotEmpty() }) return false
        val column = if (rows.any { it.label.isNotEmpty() }) .14f else 0f
        val beside = letters(stop - left - column - end(rows, column) - (stop - left) / columns * 2)
        return rows.any { it.text.length > beside || it.note.length * (stop - left) / columns * 1.03f > (stop - left - column) * .58f }
    }

    /** Where a [list] of [n] starts, with the gap over it. */
    fun aboveList(n: Int, bottom: Float, under: Boolean = false) =
        bottom - (n - 1) * step(under) - (if (tall) .024f else .056f) - (if (under) under() else 0f) - gap

    private fun step(under: Boolean) = (if (!under) 0f else if (tall) .031f else .064f) + if (tall) .037f else .088f

    /** How far below its line a long end sits. */
    private fun under() = if (tall) .0235f else .048f
}

/** One line of a [Frame.list]. */
internal class Entry(
    val label: String, val text: String, val strong: Boolean = false, val note: String = "", val red: Boolean = false, val soft: Boolean = false,
    /** The times in [note], each in its own ink, for when they get a line to themselves. */
    val times: List<Bit>? = null,
)

/**
 * Muse on a card: its shape, its centre as shares of the screen, and its radius as a share of the height.
 *
 * @param level how full a dial is, or a page
 */
class MuseSpot(val form: Form, val x: Float, val y: Float, private val r: Float, val level: Float = 1f) {
    /** Never wider than the words leave free on a less wide screen, rays and all. */
    fun radius(aspect: Float) =
        if (aspect < 1f) r else minOf(r, minOf(x - WORDS_STOP, 1f - x).coerceAtLeast(.08f) * aspect / form.side)
}

fun museFor(card: Card, now: ZonedDateTime, tall: Boolean): MuseSpot {
    val dark = now.hour < 6 || now.hour >= 18
    val form = when (card) {
        is WeatherCard -> when (skyFor(card.summary)) {
            Sky.Clear -> if (dark) Form.Moon else Form.Sun
            Sky.Partly -> if (dark) Form.Cloud else Form.Partly
            Sky.Drizzle, Sky.Rain -> Form.Rain
            Sky.Snow -> Form.Snow
            Sky.Storm -> Form.Storm
            else -> Form.Cloud
        }
        is AnswerCard -> card.look ?: if (card.rows.any { it.was != null }) Form.Swap else if (card.rows.isNotEmpty()) Form.Page else Form.Cloud
        is TodayCard -> if (card.moved.isNotEmpty()) Form.Swap else if (dark && card.day == now.toLocalDate()) Form.Moon else Form.Sun
        is Brief -> if (card.evening) Form.Moon else Form.Sun
        is PlaybackCard -> Form.Record
        is ReminderCard -> Form.Timer
        is AlarmCard -> Form.Bell
        is DeliveryCard -> Form.Parcel
        is MovieCard -> Form.Reel
        is JournalCard -> Form.Page
        is Push -> Form.Cloud
    }
    val level = when (card) {
        // The last hour before it's due, running out.
        is ReminderCard -> if (card.done) 1f else (Duration.between(now, card.at).seconds / 3600f).coerceIn(0f, 1f)
        is JournalCard -> (card.entries.size / 6f).coerceIn(0f, 1f)
        is AnswerCard -> if (card.look == Form.Timer) 1f else (card.rows.size / 6f).coerceIn(.2f, 1f)
        else -> 1f
    }
    if (!tall) return when (form) {
        Form.Sun -> MuseSpot(form, .817f, .49f, .178f)
        Form.Moon -> MuseSpot(form, .815f, .5f, .21f)
        Form.Rain, Form.Snow, Form.Storm -> MuseSpot(form, .81f, .39f, .175f)
        Form.Record, Form.Reel, Form.Timer -> MuseSpot(form, .81f, .5f, .27f, level)
        Form.Bell -> MuseSpot(form, .815f, .5f, .245f)
        Form.Page -> MuseSpot(form, .82f, .52f, .3f, level)
        // Stands on the line it's travelling.
        Form.Parcel -> MuseSpot(form, .815f, .47f, .24f)
        Form.Partly -> MuseSpot(form, .805f, .53f, .22f)
        Form.Cloud -> MuseSpot(form, .81f, .49f, .22f)
        Form.Swap, Form.Ball, Form.Ticket -> MuseSpot(form, .815f, .5f, .25f)
        Form.Bowl -> MuseSpot(form, .815f, .54f, .24f)
        Form.Pin -> MuseSpot(form, .815f, .48f, .25f)
    }
    // Along the line beneath it, as far as its own width allows.
    fun along(at: Float, edge: Float) = Frame(true).let { it.left + at * (it.right - it.left) }.coerceIn(edge, 1f - edge)
    return when (form) {
        // Over the day drawn beneath it, where the sun would be.
        Form.Sun, Form.Moon -> if (card is TodayCard && card.day == now.toLocalDate()) MuseSpot(form, along(dayShare(now.toLocalTime()), .34f), .295f, .088f)
        else MuseSpot(form, .5f, .285f, .112f)
        Form.Rain, Form.Snow, Form.Storm -> MuseSpot(form, .5f, .22f, .1f)
        Form.Parcel -> MuseSpot(form, if (card is DeliveryCard) along(deliveredShare(card), .3f) else .5f, .36f, .125f)
        Form.Page -> MuseSpot(form, .5f, .29f, .165f, level)
        Form.Partly -> MuseSpot(form, .48f, .325f, .13f)
        Form.Bowl -> MuseSpot(form, .5f, .32f, .15f)
        else -> MuseSpot(form, .5f, .285f, .15f, level)
    }
}

/** String resources, so compositions stay testable without Android. */
internal fun interface Say {
    operator fun invoke(id: Int, vararg args: Any): String
}

internal fun composeWords(
    card: Card, now: ZonedDateTime, nowMs: Long, h24: Boolean, locale: Locale, say: Say, tall: Boolean = false, page: Int = 0,
): Composition = with(Frame(tall)) {
    when (card) {
        is WeatherCard -> weather(card, now, h24, say)
        is PlaybackCard -> music(card, nowMs, say)
        is ReminderCard -> reminder(card, now, h24, locale, say)
        is TodayCard -> today(card, now, h24, locale, say, page)
        is Push -> message(card, say)
        is AnswerCard -> answer(card, now, h24, say, page)
        is AlarmCard -> alarm(card, now, h24, locale, say)
        is DeliveryCard -> delivery(card, say)
        is MovieCard -> movie(card, now, h24, locale, say, page)
        is Brief -> brief(card, locale, say)
        is JournalCard -> journal(card, h24, locale, say)
    }
}

/**
 * How warm it is, as big as it goes, then the sky in words, then the hours or days ahead. The line runs from the day's
 * low to its high.
 */
private fun Frame.weather(card: WeatherCard, now: ZonedDateTime, h24: Boolean, say: Say): Composition {
    val today = now.toLocalDate()
    val high = card.highC ?: card.dailyHighs[today]
    val low = card.lowC
    val track = if (high != null && low != null && high > low) {
        Track(track, (card.nowC - low).toFloat() / (high - low), "$low°", "$high°")
    } else null
    val facts = card.hours.take(5).map { spokenTime(it.at, h24, tight = true) to Bit("${it.c}°") }.ifEmpty {
        listOfNotNull(
            high?.takeIf { track == null }?.let { say(R.string.weather_high) to Bit("$it°") },
            low?.takeIf { track == null }?.let { say(R.string.weather_low) to Bit("$it°") },
            card.dailyHighs[today.plusDays(1)]?.let { say(R.string.tomorrow) to Bit("$it°") },
        )
    }
    val floor = if (track != null) overTrack else floor
    val bottom = if (facts.isEmpty()) floor else aboveFigures(floor)
    val sky = card.summary.isNotBlank()
    val skyHigh = if (tall) .034f else .09f
    return Composition(
        listOfNotNull(
            label(listOf(card.place)),
            Piece(listOf(Bit("${card.nowC}°", accent = true)), Voice.Loud, words(if (sky) bottom - skyHigh - (if (tall) .034f else .065f) else bottom), if (tall) .23f else .62f),
            Piece(listOf(Bit(card.summary, strong = true)), Voice.Quiet, Zone(left, bottom - skyHigh, stop, bottom), if (tall) .042f else .115f).takeIf { sky },
        ) + if (facts.isEmpty()) emptyList() else figures(facts, floor, if (facts.size < 4) left + (stop - left) * facts.size / 3f else stop),
        track = track,
    )
}

/** The song and who it's by, with how far along it is under them. */
private fun Frame.music(card: PlaybackCard, nowMs: Long, say: Say): Composition {
    val actions = if (card.id == MUSE_SLOT) emptyList() else listOfNotNull(
        WordAction(say(if (card.playing) R.string.music_pause else R.string.music_play), CardAction.PlayPause).takeIf { card.controls.toggle },
        WordAction(say(R.string.words_back), CardAction.Previous, say(R.string.music_previous)).takeIf { card.controls.previous },
        WordAction(say(R.string.words_skip), CardAction.Next, say(R.string.music_next)).takeIf { card.controls.next },
    )
    val at = card.positionAt(nowMs)
    val room = if (tall) track else if (actions.isEmpty()) track.copy(right = stop) else Zone(left, .73f, stop, .785f)
    return Composition(
        listOfNotNull(
            label(listOf(card.service, say(R.string.music_paused).takeIf { !card.playing })),
            Piece(listOf(Bit(card.title)), Voice.Loud, if (tall) lead else lead.copy(bottom = .5f), huge, lines = 3),
            Piece(listOf(Bit(card.artist)), Voice.Quiet, if (tall) under else Zone(left, .57f, stop, .66f), second).takeIf { card.artist.isNotBlank() },
        ),
        actions,
        track = if (card.lengthS <= 0) null else Track(
            room, at.toFloat() / card.lengthS, minutesAndSeconds(at), minutesAndSeconds(card.lengthS),
            red = true, song = at to card.lengthS, seek = card.id != MUSE_SLOT && card.controls.seek,
        ),
    )
}

/** What to do, then when, in red. Muse is the time left. */
private fun Frame.reminder(card: ReminderCard, now: ZonedDateTime, h24: Boolean, locale: Locale, say: Say): Composition {
    val at = card.at.withZoneSameInstant(now.zone)
    val left = Duration.between(now, at)
    val state = when {
        card.done -> say(R.string.reminder_done)
        card.snoozed -> say(R.string.reminder_snoozed)
        left.isNegative || left.isZero -> say(R.string.reminder_due)
        left.toHours() < 24 -> until(left, say)
        else -> dayWord(at.toLocalDate(), now.toLocalDate(), say(R.string.today), say(R.string.tomorrow), locale)
    }
    val muse = card.id == MUSE_SLOT
    val actions = when {
        muse && !card.kept && card.at.isAfter(now) -> listOf(WordAction(say(R.string.reminder_keep), CardAction.Keep))
        muse -> emptyList()
        else -> listOfNotNull(
            WordAction(say(if (card.done) R.string.undo else R.string.done), CardAction.Done),
            WordAction(say(R.string.reminder_later, SNOOZE_WORDS_MIN), CardAction.Later(SNOOZE_WORDS_MIN)).takeIf { !card.done && !card.snoozed },
        )
    }
    return Composition(
        listOf(
            label(listOf(say(R.string.card_reminder), state)),
            Piece(listOf(Bit(card.title + "\n"), Bit(spokenTime(at.toLocalTime(), h24), accent = !card.done)), Voice.Loud, if (actions.isEmpty() && !card.kept) main else mainOverTouches, huge, lines = 4),
        ),
        actions, if (muse && card.kept) say(R.string.reminder_kept) else null,
    )
}

/** "In 48 min", "In 3 h 10 min" */
private fun until(left: Duration, say: Say) =
    if (left.toMinutes() < 60) say(R.string.reminder_later, left.toMinutes().coerceAtLeast(1).toInt())
    else say(R.string.words_in_hours, left.toHours().toInt(), (left.toMinutes() % 60).toInt())

/**
 * An answer, laid out by the parts it has:
 *
 * - a list: the answer on one or two lines, and the list under it
 * - one thing that changed: what it is and its new time or place, big, and what it was
 * - figures: the answer, big, and the figures in a row
 * - several times for one thing: the answer, the thing, and its times as figures
 * - only words: the answer, big, and the note under it
 */
private fun Frame.answer(card: AnswerCard, now: ZonedDateTime, h24: Boolean, say: Say, page: Int): Composition {
    fun words(w: AnswerCard.When) = when (w) {
        is AnswerCard.When.At -> spokenTime(w.time, h24)
        is AnswerCard.When.Words -> w.text
    }
    val one = card.rows.singleOrNull()?.takeIf { it.was != null && it.label != null }
    if (one != null) return Composition(
        listOf(
            corner(card.topic ?: card.title)!!,
            Piece(listOf(Bit(one.text + "\n"), Bit(words(one.label!!), accent = true)), Voice.Loud, lead, huge, lines = 4),
            Piece(listOf(Bit(listOfNotNull(say(R.string.words_was, words(one.was!!)), one.note).joinToString("  "))), Voice.Quiet, under, second, lines = 2),
        ),
    )
    card.rows.singleOrNull()?.takeIf { it.times.size > 1 && it.was == null && card.facts.isEmpty() }?.let { row ->
        val next = if (isToday(card)) row.times.firstOrNull { it >= now.toLocalTime() } else null
        val shown = row.times.fromNow(next).page(page, 4, say)
        val times = shown.items
        val foot = listOfNotNull(row.label?.let(::words), row.note, card.note).joinToString("  ").ifEmpty { null }
        val showing = if (foot == null) floor else if (tall) .88f else .815f
        val over = aboveFigures(showing)
        val high = if (tall) .05f else .085f
        return Composition(
            listOfNotNull(
                corner(card.topic, shown.place),
                Piece(listOf(Bit(card.title)), Voice.Loud, this.words(over - high - gap * .7f), huge, lines = 3),
                Piece(listOf(Bit(row.text)), Voice.Quiet, Zone(left, over - high, stop, over), if (tall) .028f else .066f, lines = if (tall) 2 else 1),
            ) + figures(
                times.map { null to Bit(spokenTime(it, h24, tight = true), accent = it == next) },
                showing, if (times.size < 3) left + (stop - left) * times.size / 3f else stop,
            ) + listOfNotNull(foot?.let(::foot)),
            pages = shown.pages,
        )
    }
    if (card.rows.isEmpty()) {
        val title = accented(card.title, accentToken(card.title))
        if (card.facts.isEmpty()) return Composition(
            listOfNotNull(
                corner(card.topic),
                Piece(title, Voice.Loud, if (card.note == null) main else lead, huge, lines = 3),
                card.note?.let { Piece(listOf(Bit(glue(it))), Voice.Quiet, under, second, lines = 2) },
            ),
        )
        val facts = card.facts.take(4)
        val over = aboveFigures(floor)
        val high = if (tall) .05f else .085f
        return Composition(
            listOfNotNull(
                corner(card.topic),
                Piece(title, Voice.Loud, this.words(if (card.note == null) over else over - high - gap * .7f), huge, lines = 3),
                card.note?.let { Piece(listOf(Bit(glue(it))), Voice.Quiet, Zone(left, over - high, stop, over), if (tall) .028f else .066f, lines = if (tall) 2 else 1) },
            ) + figures(
                facts.map { short(it.label, columns / facts.size - 2) to Bit(short(it.value, 60 / facts.size)) },
                floor, if (facts.size < 3) left + (stop - left) * facts.size / 3f else stop, spoken = facts.map { "${it.label}, ${it.value}" },
            ),
        )
    }
    val foot = (listOfNotNull(card.note) + card.facts.map { "${it.label} ${it.value}" }).joinToString("  ").ifEmpty { null }
    // The very next showing of all, when it's about today and nothing else is red. Ones that have started step back.
    val clock = now.toLocalTime()
    val today = isToday(card)
    val picked = card.rows.any { it.pick }
    val next = if (today && !picked) card.rows.flatMap { it.times }.filter { it >= clock }.minOrNull() else null
    var lit = false
    // More times than fit on a line go on to another one under the same name.
    val across = if (tall) 4 else 5
    val lines = card.rows.flatMap { r ->
        if (r.times.size <= across) listOf(r) else r.times.fromNow(if (today) r.times.firstOrNull { it >= clock } else null).chunked(across).map { r.copy(times = it) }
    }
    val all = lines.map { r ->
        val inks = timesLine(r.times, h24).split("  ").takeIf { r.times.size in 1..5 && r.was == null && r.note == null }?.mapIndexed { n, t ->
            val red = !lit && next != null && r.times[n] == next
            if (red) lit = true
            val gone = today && r.times[n] < clock
            Bit(if (n == 0) t else "   $t", accent = red, strong = !red && !gone, soft = gone)
        }
        Entry(
            r.label?.let(::words).orEmpty(), r.text, red = r.pick && !lit.also { if (r.pick) lit = true }, times = inks,
            note = listOfNotNull(timesLine(r.times, h24).ifEmpty { null }, r.was?.let { say(R.string.words_was, words(it)) }, r.note).joinToString("  "),
        )
    }
    val bottom = if (foot == null) floor else if (tall) .885f else .815f
    val under = notesUnder(all)
    // Upright, a list that turns anyway leaves the title its size.
    val shown = all.page(page, if (tall) if (foot == null && !(under && all.size > 5)) 5 else 4 else if (foot == null && !under) 4 else 3, say)
    return Composition(
        listOfNotNull(
            corner(card.topic, shown.place),
            Piece(listOf(Bit(card.title)), Voice.Loud, words(aboveList(shown.most, bottom, under)), huge, lines = 2),
        ) + list(shown.items, bottom, under, shown.most) + listOfNotNull(foot?.let(::foot)),
        pages = shown.pages,
    )
}

/** What an answer is about, cut before it would shrink, and which page this is. Nothing at all rather than a made-up name. */
private fun Frame.corner(topic: String?, more: String? = null): Piece? {
    val room = (if (tall) 22 else 60) - if (more != null) more.length + 2 else 0
    val words = listOfNotNull(topic?.let { short(it, room) }, more)
    return if (words.isEmpty()) null else label(words).copy(spoken = listOfNotNull(topic, more).joinToString(", "))
}

private fun isToday(card: AnswerCard) =
    Regex("\\b(today|tonight)\\b", RegexOption.IGNORE_CASE).containsMatchIn("${card.title} ${card.topic.orEmpty()}")

/** One small line at the very bottom. */
private fun Frame.foot(text: String) =
    Piece(listOf(Bit(short(text, columns))), Voice.Label, Zone(left, floor - if (tall) .02f else .04f, stop, floor), small, spoken = text)

/** When there are more than a line of them, those from [next] on: the ones that have started only take up room. */
private fun List<LocalTime>.fromNow(next: LocalTime?) = if (next != null && size > 4) drop(indexOf(next)) else this

/** "2:15  5:30  8 pm": the half of the day is said once, by the last time in it. */
internal fun timesLine(times: List<LocalTime>, h24: Boolean): String = times.mapIndexed { i, t ->
    val next = times.getOrNull(i + 1)
    val whole = spokenTime(t, h24)
    if (h24 || next == null || (next.hour < 12) != (t.hour < 12)) whole else whole.dropLast(3)
}.joinToString("  ")

/** What has just been given another time. */
internal val TodayCard.moved get() = events.filter { it.at != null && it.was != null && it.was != it.at }

/** The day after something in it moved: the new times, what they were, and the rest of it around them. */
private fun Frame.changed(card: TodayCard, date: String, day: Track, h24: Boolean, say: Say, page: Int): Composition {
    fun was(e: TodayCard.Event) = say(R.string.words_was, spokenTime(e.was!!, h24))
    val moved = card.moved
    moved.singleOrNull()?.let { e ->
        val high = if (tall) .034f else .085f
        return Composition(
            listOf(
                label(listOf(date)),
                Piece(listOf(Bit(e.title + "\n"), Bit(spokenTime(e.at!!, h24), accent = true)), Voice.Loud, words(overTrack - high - gap), huge, lines = 4),
                Piece(listOf(Bit(was(e))), Voice.Quiet, Zone(left, overTrack - high, stop, overTrack), second),
            ),
            track = day,
        )
    }
    val (a, b) = moved
    val swapped = moved.size == 2 && a.at == b.was && b.at == a.was
    // What moved comes first, then the rest of the day.
    val shown = (moved + card.events.filter { it !in moved }).page(page, if (tall) 5 else 3, say)
    val rows = shown.items.sortedBy { it.at ?: LocalTime.MIN }.map {
        if (it in moved) Entry(spokenTime(it.at!!, h24), it.title, strong = true, note = was(it))
        else Entry(it.at?.let { t -> spokenTime(t, h24) } ?: say(R.string.today_all_day), it.title, soft = true)
    }
    return Composition(
        listOf(
            label(listOf(date, shown.place)),
            Piece(listOf(Bit(say(if (swapped) R.string.words_swapped else R.string.words_moved))), Voice.Loud, words(aboveList(shown.most, overTrack, tall)), huge),
        ) + list(rows, overTrack, tall, shown.most),
        track = day.copy(red = true), pages = shown.pages,
    )
}

/** The next thing with its time in red, what follows, and the whole day as a line with each of them on it. */
private fun Frame.today(card: TodayCard, now: ZonedDateTime, h24: Boolean, locale: Locale, say: Say, page: Int): Composition {
    val date = card.day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale))
    val current = card.day == now.toLocalDate()
    fun at(e: TodayCard.Event) = e.at?.let { spokenTime(it, h24) } ?: say(R.string.today_all_day)
    val ahead = card.events.filter { it.at == null || !current || it.at >= now.toLocalTime().withSecond(0).withNano(0) }
    val lead = ahead.firstOrNull { it.at != null } ?: ahead.firstOrNull()
    val day = Track(
        track, if (current && now.toLocalTime() >= DAY_FROM) dayShare(now.toLocalTime()) else null, spokenTime(DAY_FROM, h24, tight = true), spokenTime(LocalTime.MIDNIGHT, h24, tight = true),
        card.events.mapNotNull { it.at?.let(::dayShare) },
    )
    if (card.moved.isNotEmpty()) return changed(card, date, day, h24, say, page)
    if (lead == null) return Composition(listOf(label(listOf(date)), Piece(listOf(Bit(say(R.string.today_clear))), Voice.Loud, main, huge, lines = 3)), track = day)
    val shown = ahead.filter { it !== lead }.page(page, if (tall) 3 else 2, say)
    val rest = shown.items
    return Composition(
        listOfNotNull(
            label(listOf(date, shown.place)),
            Piece(listOf(Bit(lead.title + "\n"), Bit(at(lead), accent = lead.at != null, soft = lead.at == null)), Voice.Loud, if (rest.isEmpty()) main else words(aboveList(shown.most, overTrack)), huge, lines = 4),
        ) + list(rest.map { Entry(at(it), it.title) }, overTrack, most = shown.most),
        track = day, pages = shown.pages,
    )
}

/** Where a time falls on the day's line, which starts at six. */
internal fun dayShare(t: LocalTime) =
    ((t.toSecondOfDay() - DAY_FROM.toSecondOfDay()).toFloat() / (24 * 3600 - DAY_FROM.toSecondOfDay())).coerceIn(0f, 1f)

/** The hour, as big as it goes, with the day and how long is left under it. */
private fun Frame.alarm(card: AlarmCard, now: ZonedDateTime, h24: Boolean, locale: Locale, say: Say): Composition {
    val at = card.at.withZoneSameInstant(now.zone)
    val (digits, half) = bigTime(at.toLocalTime(), h24)
    val day = dayWord(at.toLocalDate(), now.toLocalDate(), say(R.string.today), say(R.string.tomorrow), locale)
    val left = Duration.between(now, at)
    val under = when {
        card.skipped -> say(R.string.alarm_status_skipped)
        left.isNegative || left.isZero || left.toHours() >= 24 -> null
        else -> until(left, say)
    }
    val time = listOfNotNull(Bit(digits, accent = !card.skipped), half?.let { Bit(" $it", accent = !card.skipped, scale = .3f) })
    return Composition(
        listOf(
            label(listOf(say(R.string.card_alarm), card.repeats)),
            if (tall) Piece(time, Voice.Loud, Zone(this.left, .56f, stop, .7f), .185f) else Piece(time, Voice.Loud, Zone(this.left, .22f, stop, .6f), .54f),
            Piece(
                listOfNotNull(Bit(day, strong = true), under?.let { Bit("  $it") }), Voice.Quiet,
                if (tall) this.under else Zone(this.left, .66f, stop, .76f), second,
            ),
        ),
        if (card.canSkip) listOf(WordAction(say(if (card.skipped) R.string.alarm_restore else R.string.alarm_skip), CardAction.Skip)) else emptyList(),
    )
}

/** Where it is, and the way it has come: a line with every stop on it, Muse the parcel. */
private fun Frame.delivery(card: DeliveryCard, say: Say): Composition {
    val steps = card.steps.take(3)
    val here = steps.indexOfLast { it.done }
    fun spoken(s: DeliveryCard.Step) = listOf(s.`when`, s.what, say(if (s.done) R.string.done else R.string.delivery_pending)).joinToString(", ")
    val floor = if (steps.isEmpty()) floor else if (tall) aboveList(steps.size, floor) else .62f
    val detailHigh = if (tall) .05f else .11f
    val title = Piece(listOf(Bit(card.title)), Voice.Loud, words(if (card.detail != null) floor - detailHigh - gap else floor), huge, lines = 3)
    val detail = card.detail?.let {
        Piece(listOf(Bit(glue(it))), Voice.Quiet, Zone(left, floor - detailHigh, stop, floor), if (tall) .028f else .075f, lines = 2)
    }
    val way = if (steps.isEmpty()) emptyList()
    else if (tall) list(steps.mapIndexed { i, s -> Entry(s.`when`, s.what, strong = i == here) }, this.floor)
    // Each stop's words stand under its mark on the line.
    else figures(
        steps.mapIndexed { i, s -> short(s.`when`, 60 / steps.size) to Bit(short(s.what, 66 / steps.size), soft = i != here) },
        this.floor, right, .062f, steps.map(::spoken),
    )
    return Composition(
        listOfNotNull(label(listOf(say(R.string.card_delivery))), title, detail) + way,
        track = if (steps.isEmpty()) null else Track(
            if (tall) track else Zone(left, .7f, right, .755f), deliveredShare(card).takeIf { here >= 0 },
            stops = steps.indices.map { it.toFloat() / steps.size }, red = true,
        ),
    )
}

/** The last stop it has been to, along the line. */
private fun deliveredShare(card: DeliveryCard): Float {
    val steps = card.steps.take(3)
    return if (steps.isEmpty()) .5f else steps.indexOfLast { it.done }.coerceAtLeast(0).toFloat() / steps.size
}

/** The film, then the ticket as a row of figures: the showing in red, the screen and the seats. */
private fun Frame.movie(card: MovieCard, now: ZonedDateTime, h24: Boolean, locale: Locale, say: Say, page: Int): Composition {
    // Tonight's that have started are no use any more.
    val tonight = card.date == now.toLocalDate()
    val open = card.timings.filter { !tonight || it >= now.toLocalTime() }.ifEmpty { card.timings }
    val shown = open.page(page, 4, say)
    val times = shown.items
    val day = card.date?.let { shortDate(it, now.toLocalDate(), say(R.string.today), say(R.string.tomorrow), locale) }
    val browsing = card.timings.size > 1
    val cells = if (browsing) times.mapIndexed { i, t -> (if (i == 0) say(R.string.movie_showtimes) else null) to Bit(spokenTime(t, h24, tight = true), accent = t == open.first() && tonight && t >= now.toLocalTime()) }
    else listOfNotNull(
        times.firstOrNull()?.let { say(R.string.movie_show) to Bit(spokenTime(it, h24), accent = true) },
        card.screen?.let { say(R.string.movie_screen) to Bit(it) },
        card.seats?.let { say(R.string.movie_seats) to Bit(it) },
    )
    val seat = if (browsing) listOfNotNull(card.screen, card.seats).joinToString("  ").ifEmpty { null } else null
    val showing = if (tall) .88f else .815f
    return Composition(
        listOf(
            label(listOf(card.cinema ?: say(R.string.card_movie), shown.place)),
            Piece(listOf(Bit(card.title)), Voice.Loud, if (cells.isEmpty()) main else words(aboveFigures(showing)), huge, lines = 3),
        ) + (if (cells.isEmpty()) emptyList() else figures(cells, showing)) +
            listOfNotNull(
                listOfNotNull(day, card.format, seat).joinToString("  ").ifEmpty { null }?.let {
                    Piece(listOf(Bit(short(it, columns))), Voice.Label, Zone(left, floor - if (tall) .02f else .04f, stop, floor), small, spoken = it)
                },
            ),
        pages = shown.pages,
    )
}

/** Good morning or rest well, and the few things worth knowing as a list. No red: nothing in it is urgent. */
private fun Frame.brief(card: Brief, locale: Locale, say: Say): Composition {
    val rows = card.rows.take(3).map { (_, text) -> Entry(text.substringBefore(" · ", ""), text.substringAfter(" · ")) }
    return Composition(
        listOf(
            label(listOf(card.day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale)))),
            Piece(listOf(Bit(say(card.titleRes))), Voice.Loud, if (rows.isEmpty()) main else words(aboveList(rows.size, floor)), huge, lines = if (tall) 2 else 1),
        ) + list(rows, floor),
    )
}

/** Muse's own words. A long message splits at its first pause: the first clause big, the rest under it. */
private fun Frame.message(card: Push, say: Say): Composition {
    // A number stays with the word before it ("Gate 4"), so a wrap never strands it.
    val (first, rest) = splitMessage(card.text).let { (a, b) -> glue(a) to b?.let(::glue) }
    val token = accentToken(card.text)
    val words = words(floor)
    return Composition(
        listOfNotNull(
            label(listOf(card.title.ifEmpty { say(R.string.card_generic) })),
            Piece(accented(first, token), Voice.Loud, if (rest == null) words else words.copy(bottom = if (tall) .77f else .64f), huge, lines = 5),
            rest?.let { Piece(accented(it, token.takeIf { t -> t == null || t !in first }), Voice.Quiet, words.copy(top = if (tall) .795f else .7f), if (tall) .038f else .1f, lines = 4) },
        ),
    )
}

/** The last thing written, big, and the ones before it as lines on a page. In the evening it asks instead. */
private fun Frame.journal(card: JournalCard, h24: Boolean, locale: Locale, say: Say): Composition {
    val muse = card.id == MUSE_SLOT
    val label = label(listOf(say(R.string.card_journal), cardDate(card.day, locale)))
    val action = if (muse) emptyList() else listOf(WordAction(say(if (card.evening) R.string.journal_write_it else R.string.journal_write), CardAction.Write))
    val status = if (muse) say(R.string.journal_added) else null
    fun entries(from: List<JournalCard.Line>) = list(from.map { Entry(spokenTime(it.at, h24), it.title) }, overTouches)
    val most = if (tall) 3 else 2
    if (card.evening) {
        val written = card.entries.takeLast(most)
        return Composition(
            listOfNotNull(
                label,
                Piece(listOf(Bit(say(R.string.journal_evening))), Voice.Loud, if (written.isEmpty()) lead else words(aboveList(written.size, overTouches)), huge, lines = 3),
                Piece(listOf(Bit(say(R.string.journal_evening_about))), Voice.Quiet, under, if (tall) .03f else .075f, lines = 2).takeIf { written.isEmpty() },
            ) + entries(written),
            action, status,
        )
    }
    val last = card.entries.lastOrNull()
        ?: return Composition(listOf(label, Piece(listOf(Bit(say(R.string.journal_empty))), Voice.Loud, mainOverTouches, huge, lines = 3)), action, status)
    val before = card.entries.dropLast(1).takeLast(most)
    val body = last.body?.let { short(it, if (tall) 64 else 90) }
    val bottom = if (before.isEmpty()) overTouches - (if (tall) 0f else .06f) else aboveList(before.size, overTouches)
    val bodyHigh = if (tall) .045f else .11f
    return Composition(
        listOfNotNull(
            label,
            Piece(listOf(Bit(last.title)), Voice.Loud, words(if (body == null) bottom else bottom - bodyHigh - gap), huge, lines = 3),
            body?.let { Piece(listOf(Bit(it)), Voice.Quiet, Zone(left, bottom - bodyHigh, stop, bottom), if (tall) .0265f else .062f, lines = 2, spoken = last.body) },
        ) + entries(before),
        action, status,
    )
}

/** Cut to [most] characters, never in the middle of one, with a mark that there's more. */
internal fun short(text: String, most: Int): String {
    if (text.codePointCount(0, text.length) <= most) return text
    return text.substring(0, text.offsetByCodePoints(0, most - 1)).trimEnd() + "…"
}

private fun glue(text: String) = text.replace(Regex("(?<=\\S) (?=\\d)"), "\u00A0")

/** First pause in a message long enough to split: after a sentence, a comma, a dot separator or a dash. */
internal fun splitMessage(text: String): Pair<String, String?> {
    if (text.length < 28) return text to null
    val pauses = Regex("(?<=[.,;:!?])\\s+|\\s+[·—–]\\s+").findAll(text).filter { it.range.first in 4..(text.length * 0.62).toInt() }
    // The end of a sentence before a comma, and never the comma between two figures.
    val pause = pauses.firstOrNull { text[it.range.first - 1] in ".!?" }
        ?: pauses.firstOrNull { !(text[it.range.first - 1] == ',' && text.getOrNull(it.range.last + 1)?.isDigit() == true) }
        ?: return text to null
    val lead = text.substring(0, pause.range.first).trim()
    val rest = text.substring(pause.range.last + 1).trim()
    return if (rest.isEmpty()) text to null else lead to rest
}

/** The first time ("6:15 pm", "7 am", "18:30"), else the first number, that should glow. */
internal fun accentToken(text: String): String? =
    Regex("\\b\\d{1,2}[:.]\\d{2}(\\s?[ap]\\.?m\\.?)?|\\b\\d{1,2}\\s?[ap]m\\b", RegexOption.IGNORE_CASE).find(text)?.value
        ?: Regex("\\d[\\d,.]*\\s?(%|°[CF]?)?").find(text)?.value?.trimEnd('.', ',')

private fun accented(text: String, token: String?): List<Bit> {
    val at = token?.let { text.indexOf(it) } ?: -1
    if (at < 0) return listOf(Bit(text))
    return listOfNotNull(
        Bit(text.substring(0, at)).takeIf { at > 0 },
        Bit(token!!, accent = true),
        Bit(text.substring(at + token.length)).takeIf { at + token.length < text.length },
    )
}

private const val SNOOZE_WORDS_MIN = 15
private const val WORDS_STOP = .635f
private val DAY_FROM: LocalTime = LocalTime.of(6, 0)
