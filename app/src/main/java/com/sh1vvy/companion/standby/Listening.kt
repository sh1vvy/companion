package com.sh1vvy.companion.standby

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.Scheme
import com.sh1vvy.companion.clocks.INTER_CAP
import com.sh1vvy.companion.clocks.InterTight
import com.sh1vvy.companion.face.CELL_BASE
import com.sh1vvy.companion.face.CELL_H
import com.sh1vvy.companion.face.CELL_W
import com.sh1vvy.companion.face.Characters
import com.sh1vvy.companion.face.DEALS
import com.sh1vvy.companion.face.INK_RGB
import com.sh1vvy.companion.face.chance
import com.sh1vvy.companion.face.noiseGlyph
import com.sh1vvy.companion.face.rememberCharacters
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** What the conversation is drawn with. */
internal class VoiceKit(val chars: Characters, val measurer: TextMeasurer, val density: Density)

@Composable
internal fun rememberVoiceKit(): VoiceKit {
    val chars = rememberCharacters()
    val measurer = rememberTextMeasurer(cacheSize = 0)   // what's said isn't kept in a cache
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(chars, measurer, density) { VoiceKit(chars, measurer, density) }
}

/**
 * The conversation on screen. A voice is a mound of characters along the bottom edge; each word heard flies up out
 * of it and settles as big solid type. Muse's own words come out of its body the same way, at the pace it speaks.
 *
 * Nothing is made up: with no recognizer there's only the mound. Words live here, in memory, until the next turn,
 * and are never logged, kept or sent.
 *
 * Main thread only. Plain fields, read by the draw that [clock] triggers.
 */
class Listening {
    /** Listening to shivvy. */
    var on = false
        set(value) {
            if (field && !value) stopped = time
            if (!field && value) resumed = time
            field = value
        }
    /** Muse is being heard. */
    var replying = false
        set(value) {
            // Everything that came has been played by the time its voice stops.
            if (field && !value) { quietAt = time; left = 0f }
            if (value) early = false
            field = value
        }
    var voice = 0f
    var dim = 1f
    var night = 0f
    /** False with Remove animations on: words appear in place and the mound doesn't move. */
    var moving = true
    val clock = mutableLongStateOf(0L)

    internal var time = 0.0
        private set
    /** 0 with the mound sunk away, 1 with it up. */
    var presence = 0f
        private set
    /** 0 with nothing said on screen, 1 with words. */
    var said = 0f
        private set
    private var level = 0f
    private var stopped = -LATE_S
    private var resumed = 0.0
    private var quiet = 0f
    /** 1 in conversation. Left alone, the bank dims and then goes dark, so a forgotten call lights nothing. */
    internal val alive get() = lerp(1f, .35f, ((quiet - 6f) / 6f).coerceIn(0f, 1f)) * (1f - ((quiet - 30f) / 12f).coerceIn(0f, 1f))

    private class Word(var text: String, val mine: Boolean, val born: Double) {
        var red = false
        /** Opened its page, so it has a capital. */
        var first = false
        /** Its page has turned. */
        var gone = false
        var type: TextLayoutResult? = null
        var at = Offset.Zero
        /** Where its characters settle, in px from its corner: x, y, x, y… */
        var dots = FloatArray(0)
    }

    private val page = ArrayList<Word>()
    private var leaving: List<Word> = emptyList()
    private var turned = 0.0
    private var lastWord = 0.0
    private var arranged = Rect.Zero
    /** What shivvy is saying now, still open to correction, wherever its words are. */
    private val live = ArrayList<Word>()

    // Muse's words arrive ahead of its voice, so they wait here to be spoken, however many there are.
    private val waiting = ArrayDeque<String>()
    private val tail = StringBuilder()
    /** All of the reply's words are here. */
    private var ended = false
    /** Words of a reply that hasn't been heard yet. */
    private var early = false
    private var nextAt = 0.0
    private var turnPage = false
    private var quietAt = 0.0

    // Muse's pace. A word takes its length and a breath; [usual] is how long each part of that lasts, learnt as it talks.
    private var usual = USUAL_S
    /** Seconds of its voice that have come and not been heard yet. */
    private var left = 0f
    private var ahead = 0
    private var told = 0
    private var spoken = 0f

    internal val words: List<String> get() = page.map { it.text }
    internal val redWords: List<String> get() = page.filter { it.red }.map { it.text }

    /** Still something to draw once the turn is over. */
    val busy get() = replying || presence > 0.01f || page.isNotEmpty() || said > 0.01f
    /** Nothing is moving but what has settled, so it can be drawn slowly. */
    val settled get() = !on && !replying && presence <= 0.01f && time - lastWord > SETTLE_S && (said == 0f || said == 1f)

    /** shivvy has begun to say something, so nothing should be standing in front of their words. */
    var onBegin: () -> Unit = {}

    /**
     * Everything the phone's own recognizer makes of what shivvy is saying now. It keeps changing its mind, about
     * early words too, as it hears more, so all of them are put right where they stand. [done] is its last word on it.
     */
    fun hear(words: List<String>, done: Boolean) {
        val heard = if (replying || (!on && time - stopped > LATE_S)) emptyList() else words.map { it.trim().take(LONGEST) }.filter { it.isNotEmpty() }
        // Having heard more it can briefly offer less. Wait for the rest, unless this is all there'll be.
        if (heard.isNotEmpty() && (done || heard.size >= live.size)) {
            // shivvy has moved on, so whatever Muse hadn't got to is old.
            if (on) { forget(); if (live.isEmpty()) onBegin() }
            heard.forEachIndexed { i, text -> live.getOrNull(i)?.let { put(it, text) } ?: live.add(next(text)) }
            while (live.size > heard.size) if (page.remove(live.removeAt(live.lastIndex))) arranged = Rect.Zero
        }
        if (done) live.clear()
    }

    private fun next(text: String): Word {
        if (page.lastOrNull()?.mine == false || (page.isNotEmpty() && time - lastWord > PAUSE_S)) clearPage()
        return add(text, mine = true)
    }

    private fun put(word: Word, text: String) {
        val shown = if (word.first) opening(text) else spelled(text)
        if (word.gone || word.text == shown) return
        word.text = shown
        word.type = null
        arranged = Rect.Zero
    }

    /** More of what Muse is saying, in pieces of any size. A line break ends the reply. */
    fun say(text: String) {
        for (c in text) {
            if (!c.isWhitespace()) { if (tail.length < LONGEST) tail.append(c); continue }
            if (tail.isNotEmpty()) {
                val word = tail.toString()
                waiting.addLast(word)
                ahead += weight(word)
                told += weight(word)
                ended = false
                if (!replying) early = true
            }
            tail.clear()
            if (c == '\n') {
                ended = true
                if (waiting.isNotEmpty() && waiting.last() != TURN) waiting.addLast(TURN)
            }
        }
    }

    /** More of Muse's voice has come, this many seconds of it. Its words are paced to it. */
    fun sounding(seconds: Float) { left += seconds }

    /** Muse was interrupted: what it hadn't said yet is never shown. */
    fun hush() {
        forget()
        left = 0f
        told = 0
        spoken = 0f
    }

    private fun forget() {
        waiting.clear()
        tail.clear()
        ahead = 0
    }

    private fun add(text: String, mine: Boolean): Word {
        val first = page.isEmpty()
        val word = Word(if (first) opening(text) else spelled(text), mine, if (moving) time else time - SETTLE_S)
        word.first = first
        page.add(word)
        lastWord = time
        arranged = Rect.Zero
        return word
    }

    private fun clearPage() {
        leaving = page.filter { it.type != null }
        turned = time
        page.forEach { it.gone = true }
        page.clear()
        arranged = Rect.Zero
    }

    fun advance(seconds: Float) {
        val dt = seconds.coerceIn(0f, 0.1f)
        time += dt
        fun ease(from: Float, to: Float, settle: Float): Float {
            if (!moving) return to
            val now = from + (to - from) * (1f - exp(-dt / settle))
            return if (kotlin.math.abs(now - to) < 0.002f) to else now
        }
        level = ease(level, if (on) voice.coerceIn(0f, 1f) else 0f, if (voice > level) 0.05f else 0.16f)
        presence = ease(presence, if (on) 1f else 0f, 0.18f)
        quiet = if (!on || voice > .06f) 0f else quiet + dt
        if (replying) {
            spoken += dt
            left = max(0f, left - dt)
        }
        // Back to listening, and not just for a breath: whatever Muse hadn't got to is old, and its pace is known.
        if (on && !replying && time - resumed > STALE_S && told > 0) {
            if (ended && told > ENOUGH) usual = (spoken / told).coerceIn(USUAL_S * .7f, USUAL_S * 1.6f)
            hush()
        }
        speak()
        if (page.lastOrNull()?.mine == false && !replying && time - max(lastWord, quietAt) > LINGER_S) clearPage()
        if (page.lastOrNull()?.mine == true && on && time - lastWord > SILENCE_S) clearPage()
        said = ease(said, if (page.isEmpty()) 0f else 1f, 0.12f)
    }

    /** Muse's next word, once its voice would have reached it. */
    private fun speak() {
        // It finished a moment before its last words did.
        val closing = !replying && ended && !early && time - quietAt < STALE_S
        if (!replying && !closing) return
        while (waiting.isNotEmpty() && time >= nextAt) {
            val word = waiting.removeFirst()
            if (word == TURN) { turnPage = true; continue }
            // With all the words here, what's left of the voice says how slowly to take them.
            val pace = if (closing) usual / 4 else if (ended) max(usual, min(left / ahead, usual * 2)) else usual
            ahead -= weight(word)
            if (page.lastOrNull()?.mine == true || turnPage) clearPage()
            turnPage = false
            add(word, mine = false)
            nextAt = time + pace * weight(word)
        }
    }

    /**
     * @param area where words go, and [mouth] where Muse's come from, in px
     * @param clear kept free of the mound, for the controls
     */
    internal fun draw(scope: DrawScope, kit: VoiceKit, area: Rect, mouth: Offset, drift: Float, ink: Float, words: Float, clear: Rect?) {
        if (presence > 0f && alive > 0f) mound(scope, kit.chars, drift, ink * dim * alive, clear)
        if (area.width <= 0f || area.height <= 0f || words <= 0f) return
        if (arranged != area) arrange(kit, area)
        val shade = ink * words * lerp(1f, NIGHT_WORDS, night)
        val gone = ((time - turned) / LEAVE_S).toFloat()
        if (gone < 1f) leaving.forEach { w ->
            w.type?.let { scope.drawText(it, colorOf(w), w.at, alpha = (1f - gone) * shade) }
        } else leaving = emptyList()
        val unit = kit.density.density
        page.forEachIndexed { i, w ->
            val type = w.type ?: return@forEachIndexed
            val age = (time - w.born).toFloat()
            val solid = ((age - 0.5f) / 0.26f).coerceIn(0f, 1f)
            if (solid < 1f) fly(scope, kit.chars, w, i, age, solid, mouth, unit, shade)
            if (solid > 0f) scope.drawText(type, colorOf(w), w.at, alpha = solid * shade)
        }
        kit.chars.flush(scope)
    }

    private fun colorOf(w: Word) = if (w.red) Scheme.error else Scheme.onSurface

    private fun fly(scope: DrawScope, chars: Characters, w: Word, i: Int, age: Float, solid: Float, mouth: Offset, unit: Float, shade: Float) {
        val rgb = colorOf(w).toArgb()
        val size = scope.size
        val spread = 230f * unit * min(1f, size.width / unit / 936f + 0.2f)
        for (k in w.dots.indices step 2) {
            val h = chance(k / 2, i + 5)
            val u = ((age - h * 0.26f) / 0.36f).coerceIn(0f, 1f)
            if (u == 0f) continue
            val f = 1f - (1f - u).pow(3)
            val fromX = if (w.mine) size.width * PEAK + (h - .5f) * spread else mouth.x + (h - .5f) * 70f * unit
            val fromY = if (w.mine) size.height - 110f * unit else mouth.y + (chance(k / 2, 9) - .5f) * 80f * unit
            val glyph = noiseGlyph(k / 2, if (u < 1f) floor(time * 14).toInt() else 2)
            chars.put(
                glyph,
                lerp(fromX, w.at.x + w.dots[k], f) + sin(h * 40 + u * 5) * 26f * unit * (1f - f),
                lerp(fromY, w.at.y + w.dots[k + 1], f) + 3f * unit,
                unit * 0.86f, rgb, (.35f + .65f * f) * (1f - solid) * shade,
            )
        }
    }

    /** Sets the page in lines from the top left. A word past the last line starts a new page. */
    private fun arrange(kit: VoiceKit, area: Rect) {
        arranged = area
        val size = min(area.height / LINES / LEADING, area.width / 6.7f)
        var x = area.left
        var line = 0
        var i = 0
        while (i < page.size) {
            val w = page[i]
            val type = w.type?.takeIf { it.layoutInput.density == kit.density } ?: kit.set(w.text, size).let {
                // A single very long word is set smaller instead of running off the side.
                if (it.size.width > area.width) kit.set(w.text, size * area.width / it.size.width) else it
            }.also {
                w.type = it
                w.dots = dotsOf(it, 5f * kit.density.density)
            }
            if (x > area.left && x + type.size.width > area.right) { x = area.left; line++ }
            if (line == LINES) {
                val before = page.subList(0, i)
                leaving = before.toList()
                turned = time
                before.forEach { it.gone = true }
                before.clear()
                i = 0
                line = 0
                x = area.left
                continue
            }
            w.at = Offset(x, area.top + line * size * LEADING + INTER_CAP * size - type.firstBaseline)
            x += type.size.width + size * 0.2f
            i++
        }
        var red: Word? = null
        page.forEachIndexed { k, w ->
            w.red = false
            if (matters(w.text, page.getOrNull(k - 1)?.text)) red = w
        }
        red?.red = true
    }

    private fun VoiceKit.set(text: String, px: Float) = measurer.measure(
        text, TextStyle(
            fontFamily = InterTight, fontWeight = FontWeight.Medium, letterSpacing = (-0.045).em,
            fontSize = with(density) { px.toSp() },
        ), softWrap = false, maxLines = 1, density = density,
    )

    /** How tall the mound stands [x] across a [w] by [h] screen, all in dp. */
    internal fun hill(x: Float, w: Float, h: Float): Float {
        val s = max(w / 936f, 0.5f)
        val m = (x - w * PEAK) / s
        val beat = if (moving) time % 1000.0 else 0.0
        val side = { at: Float, wide: Float, rate: Double -> exp(-(m - at) * (m - at) / wide) * (1f + .4f * sin(beat * rate).toFloat()) }
        val shape = .72f * exp(-m * m / 17000f) + .3f * side(-190f, 15000f, 6.0) + .28f * side(210f, 19000f, 7.3)
        // At rest it's a low bank, enough to say it's listening.
        return (13f + min(h * .42f, 215f) * level * shape * lerp(1f, .6f, night)) * presence
    }

    private fun mound(scope: DrawScope, chars: Characters, drift: Float, ink: Float, clear: Rect?) {
        val unit = scope.density
        val w = scope.size.width / unit
        val h = scope.size.height / unit
        val slide = drift / unit
        val deal = if (moving) floor(time * DEALS).toInt() else 0
        val last = (h / CELL_H).toInt()
        for (col in floor(-slide / CELL_W).toInt() - 1..((w - slide) / CELL_W).toInt() + 1) {
            val x = col * CELL_W + CELL_W / 2
            val hill = hill(x, w, h)
            for (row in last downTo 0) {
                val cell = row * 1024 + col + 64
                val up = h - row * CELL_H - CELL_H * .6f + 10f * chance(cell, deal)
                if (up - 10f > hill) break
                if (up >= hill) continue
                val px = (col * CELL_W + slide) * unit
                val py = (row * CELL_H + CELL_BASE) * unit
                if (clear != null && px + CELL_W * unit > clear.left && px < clear.right && py > clear.top && py - CELL_H * unit < clear.bottom) continue
                val d = .5f + .5f * (1f - (up / hill).coerceAtLeast(0f)).pow(.5f)
                chars.put(noiseGlyph(cell, deal), px, py, unit, INK_RGB, (.12f + .78f * d) * ink)
            }
        }
        chars.flush(scope)
    }

    private companion object {
        const val LINES = 3
        const val LEADING = 1.04f
        /** Where the mound is highest, across the screen. */
        const val PEAK = .43f
        const val LONGEST = 24
        const val TURN = "\n"
        /** From its first character leaving to solid type. */
        const val SETTLE_S = .8
        /** Longer than any breath Muse takes in the middle of a reply. */
        const val STALE_S = 2.5
        /** A usual voice, about 165 words a minute. */
        const val USUAL_S = .058f
        /** Heard enough to know its pace, in parts, about six to a word. */
        const val ENOUGH = 120
        const val LEAVE_S = .3
        /** The recognizer's last words come a moment after the turn is over. */
        const val LATE_S = 3.0
        /** A new thought starts a new page. */
        const val PAUSE_S = 6.0
        const val LINGER_S = 5.0
        const val SILENCE_S = 20.0
        const val NIGHT_WORDS = .7f
    }
}

/** How long a word takes to say, next to the others: its letters, and the breath after it. */
private fun weight(word: String) = word.length + 1 + if (word.last() in ".!?…।") 5 else if (word.last() in ",;:") 2 else 0

private val small = Regex("i(['’].*)?")

/** "i" and "i'm" get their capital back; the rest is as it was said. */
private fun spelled(word: String) = if (small.matches(word)) word.replaceFirstChar { 'I' } else word
private fun opening(word: String) = word.replaceFirstChar { it.titlecase() }

private val days = setOf(
    "today", "tonight", "tomorrow", "noon", "midnight",
    "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
)
private val numbers = setOf(
    "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
)
private val before = setOf("at", "to", "by", "till", "until", "before", "after", "around", "about", "for", "from")

/** The word worth finding: a number, a day, or an hour after "at" or "by". The last one on the page goes red. */
internal fun matters(word: String, previous: String?): Boolean {
    val w = word.lowercase().trim { !it.isLetterOrDigit() }
    return w.any { it.isDigit() } || w in days || (w in numbers && previous?.lowercase() in before)
}

/** Points inside the letters, [step] px apart: the places a word's characters fly to. */
private fun dotsOf(type: TextLayoutResult, step: Float): FloatArray {
    val w = (type.size.width / step).toInt() + 1
    val h = (type.size.height / step).toInt() + 1
    val image = ImageBitmap(w, h)
    Canvas(image).apply { scale(1f / step, 1f / step); type.multiParagraph.paint(this, Color.White) }
    val pixels = image.toPixelMap()
    val out = FloatArray(w * h * 2)
    var n = 0
    for (y in 0 until h) for (x in 0 until w) if (pixels[x, y].alpha > .45f) {
        out[n++] = x * step
        out[n++] = y * step
    }
    return out.copyOf(n)
}
