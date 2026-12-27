package com.sh1vvy.companion.standby

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.sh1vvy.companion.Palette
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The voice being heard, as embers on the bottom edge: a hill of lit dots that follows the microphone.
 * Sparks lift off the crest with the voice. The words actually said, given to [hear] by the phone's
 * on-device recognizer, gather out of the crest into little dot-matrix words, which peel away letter by
 * letter and float up into the face's ear. No surface behind it; only lit dots use pixels.
 *
 * Nothing is ever made up: with no recognizer there are only sparks. A word is held only while it's in
 * flight, and its slot is wiped as it lands.
 *
 * One frame is [advance] then drawing, both from [draw]. The screen's frame loop sets [on], [voice], [dim]
 * and [night] and bumps [clock] so the canvas redraws; nothing recomposes.
 */
class Listening(seed: Long = 7) {
    /** The call is in its listening turn. */
    var on = false
    /** Already visible letters can finish their flight, but no new words over the reply. */
    var replying = false
        set(value) {
            field = value
            if (value) forgetTail()
        }
    /** The microphone's loudness, 0 to 1. */
    var voice = 0f
    /** Overall brightness, for the clock's dimming and the night. */
    var dim = 1f
    /** 0 by day, 1 at night: a lower hill, so the bedside isn't lit. */
    var night = 0f
    /** False with Remove animations on: a still hill at the current level, and no flight. */
    var moving = true
        set(value) {
            field = value
            // Skipped words can still receive corrections after motion resumes.
            if (!value) forgetTail()
        }

    private fun forgetTail() {
        waiting.clear()
        latest = -1
    }

    private fun drawableWord(word: String) = word.lowercase().filter { it in GLYPH_CHARS }.take(LETTERS)

    internal val clock = mutableLongStateOf(-1L)
    private var drawnAt = -1L
    private val random = Random(seed)

    // Where things are, in pixels.
    private var width = 0f
    private var height = 0f
    private var density = 0f
    private var pitch = 0f
    private var cols = 0
    private var fullRows = 0
    private var rows = 0
    private var ox = 0f
    private var base = 0f
    private var shift = 0f
    private var wide = false
    private var cardShare = 0f
    private var level = FloatArray(0)
    private var target = FloatArray(0)

    internal var time = 0.0
        private set
    internal var presence = 0f
        private set
    /** Falls once the talking stops, and to nothing in a long silence: the edge mustn't stay lit. */
    internal var alive = 1f
        private set
    private var heard = 0f
    internal var earGlow = 0f
        private set
    private var wasOn = false
    private var openedAt = 0.0
    private var lastVoiced = Double.NEGATIVE_INFINITY
    private var spoke = false
    private var offAt = Double.NEGATIVE_INFINITY
    /** Words said but not yet drawn, oldest first. */
    private val waiting = ArrayDeque<String>()
    private var sparkDebt = 0f
    /** Where the next word goes on its line, from the band's left; words are laid out in reading order. */
    private var cursor = 0f

    // Loose sparks, each on its own way to the ear.
    private val sparkX = FloatArray(SPARKS)
    private val sparkY = FloatArray(SPARKS)
    private val sparkBorn = DoubleArray(SPARKS) { Double.NEGATIVE_INFINITY }
    private val sparkLife = FloatArray(SPARKS)
    private val sparkAlpha = FloatArray(SPARKS)
    private val sparkJitter = FloatArray(SPARKS)

    // Words: dots gather out of the crest into letters, hold, then the letters peel off one by one.
    private val wordX = FloatArray(WORDS)
    private val wordY = FloatArray(WORDS)
    private val wordBorn = DoubleArray(WORDS) { Double.NEGATIVE_INFINITY }
    private val wordLen = IntArray(WORDS)
    private val wordRow = IntArray(WORDS)
    private val wordSeed = IntArray(WORDS)
    private val wordJitter = FloatArray(WORDS * LETTERS)
    private val wordGlyph = IntArray(WORDS * LETTERS)

    /** The letters of word [w], for tests. */
    internal fun wordText(w: Int): String = String(CharArray(wordLen[w]) { GLYPH_CHARS[wordGlyph[w * LETTERS + it]] })
    internal val liveWords: List<String> get() = (0 until WORDS).filter { wordLive(it) }.map { wordText(it) }
    internal var landed = 0
        private set

    /** Still something to draw: the hill sinking away, or characters in flight. */
    val busy: Boolean
        get() = presence > 0.004f || waiting.isNotEmpty() || (0 until SPARKS).any { sparkLive(it) } || (0 until WORDS).any { wordLive(it) }

    internal val wordsInFlight: Int get() = (0 until WORDS).count { wordLive(it) }
    /** Every word still held, drawn or waiting, for tests. */
    internal val held: List<String> get() = (0 until WORDS).filter { wordLen[it] > 0 }.map { wordText(it) } + waiting

    /**
     * A word shivvy said. Drawn if it's their turn, or only just stopped being (the recognizer settles the last
     * words a moment after the voice stops); otherwise dropped. Only letters the font has are kept.
     */
    fun hear(word: String) {
        // Only while frames are still coming: a word left waiting with the field stopped would be stale later.
        if (replying || !moving || !(on || (busy && time - offAt < LATE_S))) return
        val drawable = drawableWord(word)
        if (drawable.isEmpty()) return
        // Far behind, the oldest is the least use: keep up with what's being said now.
        if (waiting.size >= WAITING) waiting.removeFirst()
        waiting.addLast(drawable)
    }

    // A partial may extend its last word. Never restart a flight or replay a landed word.
    private var latest = -1
    internal fun revise(word: String) {
        val text = drawableWord(word)
        if (text.isEmpty()) return
        if (waiting.isNotEmpty()) {
            waiting[waiting.lastIndex] = text
            return
        }
        val w = latest
        if (w < 0 || time - wordBorn[w] >= HOLD_S || text.length > wordLen[w] &&
            wordX[w] + text.length * LETTER_DP * density > width - 12 * density) return
        wordLen[w] = text.length
        for (i in text.indices) wordGlyph[w * LETTERS + i] = GLYPH_CHARS.indexOf(text[i])
        cursor = wordX[w] + (text.length + 1) * LETTER_DP * density
    }

    /** Dots lit above the unlit grid, a stand-in for how much of the edge is burning. */
    internal fun litDots(): Int {
        var n = 0
        for (i in 0 until cols) n += min(rows, ceil(level[i] - 0.05).toInt().coerceAtLeast(0))
        return if (presence * dim < 0.003f) 0 else n
    }

    // ---- simulation ----

    /** One step of [dt] seconds, for a screen [width] by [height] px. [ear] is where characters go. */
    internal fun advance(dt: Float, width: Float, height: Float, density: Float, driftX: Float = 0f, driftY: Float = 0f) {
        fit(width, height, density)
        shift = driftX
        base = height - pitch * (1f - 0.5f * driftY.coerceIn(-1f, 1f))
        rows = (fullRows + (min(fullRows, NIGHT_ROWS) - fullRows) * night).roundToInt()
        if (dt <= 0f) return
        time += dt

        val v = if (on) voice.coerceIn(0f, 1f) else 0f
        heard += (v - heard) * (1f - exp(-dt / 0.18f))
        presence += ((if (on) 1f else 0f) - presence) * (1f - exp(-dt / (if (on) 0.16f else 0.22f)))
        if (!moving) presence = if (on) 1f else 0f
        if (on && !wasOn) {
            openedAt = time
            spoke = false
            lastVoiced = Double.NEGATIVE_INFINITY
            alive = 1f
        }
        if (!on && wasOn) offAt = time
        wasOn = on

        val voiced = v > VOICED
        if (voiced) { lastVoiced = time; spoke = true }
        val quiet = time - if (spoke) lastVoiced else openedAt
        val aliveTo = when {
            spoke && quiet < FINISHED_S -> 1f
            !spoke && quiet < INVITE_S -> 1f
            quiet < EMBERS_S -> EMBER
            else -> 0f
        }
        alive += (aliveTo - alive) * (1f - exp(-dt / (if (aliveTo > alive) 0.08f else 1.2f)))

        stepHill(dt, v)
        earGlow *= exp(-dt / 0.33f)

        if (!moving || rows == 0 || (!on && time - offAt >= LATE_S)) waiting.clear()
        // Give a burst a tighter rhythm, preserving reading order.
        val gap = if (waiting.size > 1 || !on) 0.065 else 0.14
        if (waiting.isNotEmpty() && time - lastSpawn >= gap && spawnWord(waiting.first())) {
            waiting.removeFirst()
            lastSpawn = time
        }
        if (on && moving && rows > 0) {
            sparkDebt += dt * SPARKS_PER_S * v * v
            while (sparkDebt >= 1f) { sparkDebt -= 1f; spawnSpark() }
        }

        // Count what reached the ear this step, for its glow.
        val before = time - dt
        for (s in 0 until SPARKS) {
            val end = sparkBorn[s] + sparkLife[s]
            if (end > before && end <= time) earGlow = min(1f, earGlow + 0.04f)
        }
        for (w in 0 until WORDS) for (i in 0 until wordLen[w]) {
            val end = wordBorn[w] + peel(i) + fly()
            if (end > before && end <= time) { earGlow = min(1f, earGlow + 0.1f); landed++ }
        }
        // Landed: forget it.
        for (w in 0 until WORDS) if (wordLen[w] > 0 && !wordLive(w)) {
            wordLen[w] = 0
            wordGlyph.fill(0, w * LETTERS, (w + 1) * LETTERS)
        }
    }

    private fun fit(width: Float, height: Float, density: Float) {
        if (width == this.width && height == this.height && density == this.density) return
        this.width = width
        this.height = height
        this.density = density
        wide = width > height
        pitch = PITCH_DP * density
        // Wider than the screen by the drift each way, so the dots can slide under it.
        val span = width + 2 * DRIFT_DP * density
        cols = floor(span / pitch).toInt() + 1
        ox = (width - (cols - 1) * pitch) / 2
        fullRows = max(3, floor(height * (if (wide) 0.115f else 0.16f) / pitch).toInt())
        level = FloatArray(cols)
        target = FloatArray(cols)
        sprites = null
    }

    /** One wide hill, voice-shaped ripples in it, blurred across neighbours. */
    private fun stepHill(dt: Float, v: Float) {
        val t = time.toFloat()
        val w = if (wide) 0.3f else 0.36f
        val ripplePace = 0.6f + v
        val wander = 0.05f * sin(t * 0.45f)
        for (i in 0 until cols) {
            val x = (ox + i * pitch + shift) / width
            val hill = exp(-(abs(x - 0.5f - wander) / w).pow(2.2f))
            val ripple = if (!moving) 1f else
                0.74f + 0.15f * sin(x * 15 + t * 2.4f) + 0.11f * sin(x * 33 - t * 4.6f * ripplePace) + 0.07f * sin(x * 61 + t * 7.1f * ripplePace)
            val breathe = if (!moving) 0.3f else 0.3f + 0.05f * sin(t * 1.1f + x * 3)
            val rest = (breathe * rows * hill + 0.6f) * alive
            target[i] = max(rest, (0.3f * min(1f, v * 4f) + 0.68f * v) * rows * hill * ripple) * presence
        }
        val attack = if (moving) 1f - exp(-dt / 0.05f) else 1f
        val release = if (moving) 1f - exp(-dt / (if (night > 0.5f) 0.26f else 0.22f)) else 1f
        for (i in 0 until cols) {
            val to = (target[max(0, i - 1)] + 2 * target[i] + target[min(cols - 1, i + 1)]) / 4
            level[i] += (to - level[i]) * (if (to > level[i]) attack else release)
        }
    }

    private fun column(x: Float): Int = ((x - shift - ox) / pitch).roundToInt().coerceIn(0, cols - 1)

    /** The top of the hill at [x], in px. */
    private fun crestY(x: Float): Float = base - max(0f, level[column(x)] - 1f) * pitch

    private fun spawnSpark() {
        val s = (0 until SPARKS).firstOrNull { !sparkLive(it) } ?: return
        val x = width * (0.5f + (random.nextFloat() - 0.5f) * 0.5f) + shift
        sparkX[s] = x
        sparkY[s] = crestY(x) - 4 * density
        sparkBorn[s] = time
        sparkLife[s] = 1.5f + random.nextFloat() * 0.9f
        sparkAlpha[s] = 0.45f + random.nextFloat() * 0.4f
        sparkJitter[s] = random.nextFloat() * 2 - 1
    }

    private var lastSpawn = Double.NEGATIVE_INFINITY

    /** False if every slot is in flight; the word waits. */
    private fun spawnWord(text: String): Boolean {
        val w = (0 until WORDS).firstOrNull { wordLen[it] == 0 } ?: return false
        val len = text.length
        val advance = LETTER_DP * density
        // Docked, the face is on the left and the words stay under it, clear of the line on the right.
        val margin = 24 * density
        // Keep a full word in the gap between panes when a card moves the clock under the face.
        val band = max(width * 0.185f, LETTERS * advance)
        val left = if (wide) width * 0.28f - band / 2 else margin
        val right = if (wide) left + band else width - margin
        val span = len * advance
        // Read left to right, like the sentence they came from: after the last word, or back at the start
        // of the line once it's full or quiet. The second row is for when the first is still taken there.
        val start = left + (right - left) * 0.1f + (if (wide) 0f else shift * 0.5f)
        if ((0 until WORDS).none { it != w && wordLive(it) }) cursor = start
        // A partial batch can leave gaps on either row. Look beyond the first occupied slot.
        var x = if (cursor + span <= right) cursor else left
        var row = 0
        var scanning = x == left
        while (onLine(x, x + span, row)) {
            if (row == 0) {
                row = 1
            } else {
                row = 0
                x = if (scanning) x + advance else left
                scanning = true
                if (x + span > right) return false
            }
        }
        cursor = x + span + advance
        wordX[w] = x.coerceIn(margin, max(margin, width - margin - span))
        wordRow[w] = row
        // Just clear of the hill's highest reach, so letters never sit on lit dots.
        wordY[w] = base - (rows - 1) * pitch - 18 * density - row * ROW_DP * density
        latest = w
        wordBorn[w] = time
        wordLen[w] = len
        wordSeed[w] = random.nextInt(1 shl 20)
        for (i in 0 until LETTERS) wordJitter[w * LETTERS + i] = random.nextFloat() * 2 - 1
        for (i in 0 until len) wordGlyph[w * LETTERS + i] = GLYPH_CHARS.indexOf(text[i])
        return true
    }

    /** A word on [row] still has letters gathered between [from] and [to]. */
    private fun onLine(from: Float, to: Float, row: Int): Boolean {
        val advance = LETTER_DP * density
        for (w in 0 until WORDS) {
            if (!wordLive(w) || wordRow[w] != row) continue
            val age = time - wordBorn[w]
            // Letters leave left to right; the rest still hold their place.
            val first = (0 until wordLen[w]).firstOrNull { age < peel(it) } ?: continue
            val a = wordX[w] + first * advance
            val b = wordX[w] + wordLen[w] * advance
            if (from < b + advance / 2 && to > a - advance / 2) return true
        }
        return false
    }

    private fun sparkLive(s: Int) = time - sparkBorn[s] < sparkLife[s]
    private fun wordLive(w: Int) = time - wordBorn[w] < peel(wordLen[w] - 1) + fly()
    private fun emerge(i: Int) = i * EMERGE_STAGGER_S
    /** Docked, the flight is short, so letters leave further apart or they'd land on each other. */
    private fun peel(i: Int) = HOLD_S + i * STAGGER_S * (if (wide) 2.2 else 1.0)
    private fun fly() = if (wide) 0.68 else 0.84

    // ---- drawing ----

    fun draw(scope: DrawScope, ear: Offset, driftX: Float, driftY: Float, compact: Float = 0f, displayInk: Float = 1f) {
        cardShare = if (scope.size.width > scope.size.height) compact.coerceIn(0f, 1f) else 0f
        val now = clock.longValue
        val dt = if (drawnAt < 0 || now < 0) 0f else ((now - drawnAt) / 1e9f).coerceIn(0f, 0.05f)
        drawnAt = now
        advance(dt, scope.size.width, scope.size.height, scope.density, driftX, driftY)
        scope.drawIntoCanvas { render(it.nativeCanvas, ear, displayInk) }
    }

    private class Sprites(density: Float, width: Float) {
        val poolRadius = (width - 28 * density) * 0.62f
        val pool = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val ember = Palette.Ember.toArgb() and 0xFFFFFF
            shader = RadialGradient(
                0f, 0f, poolRadius, intArrayOf(ember or 0xFF000000.toInt(), ember or 0x4D000000, ember),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
        }
        val halo: Bitmap = createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = android.graphics.Canvas(bmp)
            val ember = Palette.Ember.toArgb()
            fun a(alpha: Float) = (ember and 0xFFFFFF) or ((alpha * 255).roundToInt() shl 24)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(32f, 32f, 32f, intArrayOf(a(0.55f), a(0.18f), a(0f)), floatArrayOf(0f, 0.25f, 1f), Shader.TileMode.CLAMP)
            }
            c.drawCircle(32f, 32f, 32f, p)
        }
        val image = Paint(Paint.FILTER_BITMAP_FLAG)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        /** Dot-matrix letters, a round point per lit cell. */
        val points = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        val buffer = FloatArray(GLYPH_MOST * 2)
        val rect = RectF()
    }
    private var sprites: Sprites? = null

    private fun render(canvas: android.graphics.Canvas, ear: Offset, displayInk: Float = 1f) {
        val s = sprites ?: Sprites(density, width).also { sprites = it }
        val glow = (dim * displayInk).coerceIn(0f, 1f)
        val shown = presence * glow
        if (shown > 0.003f && rows > 0) {
            drawPool(canvas, s, shown)
            drawHill(canvas, s, shown)
        }
        drawSparks(canvas, s, ear, glow)
        drawWords(canvas, s, ear, glow)
        val earA = ((earGlow * 0.8f + heard * 0.12f) * glow).coerceIn(0f, 1f)
        if (earA > 0.01f) halo(canvas, s, ear.x, ear.y, 40 * density, earA)
    }

    /** Light pooling at the edge, under the hill. */
    private fun drawPool(canvas: android.graphics.Canvas, s: Sprites, shown: Float) {
        val r = s.poolRadius
        val a = (0.06f + 0.3f * heard) * shown * max(alive, heard)
        if (a < 0.004f) return
        s.pool.alpha = (a * 255).roundToInt().coerceIn(0, 255)
        canvas.withTranslation(width / 2 + shift, base + 20 * density) {
            scale(1f, 0.32f)
            drawCircle(0f, 0f, r, s.pool)
        }
    }

    private fun drawHill(canvas: android.graphics.Canvas, s: Sprites, shown: Float) {
        val ember = Palette.Ember.toArgb()
        val core = Palette.EmberCore.toArgb()
        val ash = Palette.Ash.toArgb()
        val bright = shown * (0.5f + 0.5f * max(alive, min(1f, heard * 1.5f)))
        val dp = density
        for (i in 0 until cols) {
            val x = ox + i * pitch + shift
            if (x < -pitch || x > width + pitch) continue
            val side = (1f - (abs(x / width - 0.5f) * 2).pow(3) * 0.75f).coerceIn(0f, 1f)
            val lv = level[i]
            for (r in 0 until rows) {
                val y = base - r * pitch
                val cover = (lv - r).coerceIn(0f, 1f)
                if (cover <= 0f) {
                    // The unlit grid, fading upward, and only while the hill is awake.
                    val a = 0.32f * (1f - r.toFloat() / rows) * side * shown * alive
                    if (a < 0.04f) break
                    s.dot.color = ash
                    s.dot.alpha = (a * 255).roundToInt()
                    canvas.drawCircle(x, y, 1.7f * dp, s.dot)
                    continue
                }
                val frac = r / max(lv, 1f)
                val crest = lv - r < 1.6f
                val b = ((0.98f - 0.5f * frac + (if (crest) 0.3f else 0f)) * cover * side).coerceIn(0f, 1f) * bright
                if (b < 0.01f) continue
                // Halftone: fuller at the edge, the crest running hot.
                s.dot.color = if (crest) core else ember
                s.dot.alpha = (b * 255).roundToInt()
                canvas.drawCircle(x, y, (1.32f - 0.38f * frac) * (if (crest) 1.12f else 1f) * 2f * dp, s.dot)
                if (b > 0.08f) halo(canvas, s, x, y, 11 * dp, b * 0.22f)
            }
        }
    }

    private fun drawSparks(canvas: android.graphics.Canvas, s: Sprites, ear: Offset, glow: Float) {
        s.dot.color = Palette.Ember.toArgb()
        for (k in 0 until SPARKS) {
            if (!sparkLive(k)) continue
            val q = ((time - sparkBorn[k]) / sparkLife[k]).toFloat()
            val fade = if (q < 0.1f) q / 0.1f else if (q > 0.8f) (1 - q) / 0.2f else 1f
            val a = sparkAlpha[k] * fade * glow
            if (a < 0.01f) continue
            flight(sparkX[k], sparkY[k], sparkJitter[k], ear, smooth(q))
            s.dot.alpha = (a * 255).roundToInt()
            canvas.drawCircle(flownX, flownY, (1.5f - 0.7f * q) * density, s.dot)
            if (a > 0.2f) halo(canvas, s, flownX, flownY, 7 * density, a * 0.3f)
        }
    }

    private fun drawWords(canvas: android.graphics.Canvas, s: Sprites, ear: Offset, glow: Float) {
        val dp = density
        val adv = LETTER_DP * dp
        val cell = CELL_DP * dp
        // Apply the current drift even to words already in flight as the card opens.
        val offset = if (wide) shift + width * 0.22f * cardShare else 0f
        val ember = Palette.Ember.toArgb()
        val core = Palette.EmberCore.toArgb()
        for (w in 0 until WORDS) {
            if (!wordLive(w)) continue
            val age = (time - wordBorn[w]).toFloat()
            for (i in 0 until wordLen[w]) {
                val glyph = GLYPHS[wordGlyph[w * LETTERS + i]]
                val n = glyph.size / 2
                val cx = wordX[w] + i * adv + adv / 2 + offset
                val peelAt = peel(i).toFloat()
                val rise = min(age, peelAt) * RISE_DP * dp
                if (age < peelAt) {
                    // Gathering: each lit cell starts as one of the hill's dots near the crest and lifts
                    // into its place, ember turning to the crest's hot core as the letter settles.
                    val e = ((age - emerge(i).toFloat()) / EMERGE_S).coerceIn(0f, 1f)
                    if (e <= 0f) continue
                    val cy = wordY[w] - rise
                    var settled = 0f
                    for (d in 0 until n) {
                        val gx = cx + (glyph[2 * d] - 2f) * cell
                        val gy = cy + (glyph[2 * d + 1] - 6f) * cell
                        val h = hash(wordSeed[w], i, d)
                        // Out of the grid below: the column under the cell, one to three rows into the hill.
                        val col = ox + shift + ((cx + (glyph[2 * d] - 2f) * cell * 1.9f - ox - shift) / pitch).roundToInt() * pitch
                        val sy = crestY(col) + (h % 3) * pitch
                        val delay = (h % 7) / 7f * 0.28f
                        val k = easeOut(((e - delay) / (1f - delay)).coerceIn(0f, 1f))
                        settled += k
                        s.buffer[2 * d] = col + (gx - col) * k
                        s.buffer[2 * d + 1] = sy + (gy - sy) * k
                    }
                    val k = settled / n
                    s.points.color = blend(ember, core, k)
                    s.points.strokeWidth = (2.5f - 0.65f * k) * dp
                    s.points.alpha = ((0.45f + 0.5f * k) * glow * 255).roundToInt().coerceIn(0, 255)
                    if (k > 0.5f) halo(canvas, s, cx, cy - 3 * cell, 14 * dp, (k - 0.5f) * 0.5f * glow)
                    canvas.drawPoints(s.buffer, 0, n * 2, s.points)
                    continue
                }
                val q = (age - peelAt) / fly().toFloat()
                if (q >= 1f) continue
                // Into the ear: round the face's side, shrinking, the letter folding into a spark at the end.
                val y0 = wordY[w] - rise - 3 * cell
                flight(cx, y0, wordJitter[w * LETTERS + i], ear, smooth(q))
                val scale = 1f - 0.55f * smooth(q)
                val fold = ((q - 0.62f) / 0.38f).coerceIn(0f, 1f).let { it * it }
                val spread = cell * scale * (1f - fold)
                for (d in 0 until n) {
                    s.buffer[2 * d] = flownX + (glyph[2 * d] - 2f) * spread
                    s.buffer[2 * d + 1] = flownY + (glyph[2 * d + 1] - 3f) * spread
                }
                val a = (1f - smooth(q)) * 0.9f * glow
                s.points.color = blend(core, ember, smooth(q))
                s.points.strokeWidth = (1.85f * (0.6f + 0.4f * scale) + fold * 0.8f) * dp
                s.points.alpha = (a * 255).roundToInt().coerceIn(0, 255)
                halo(canvas, s, flownX, flownY, (12 - 5 * q) * dp, a * 0.32f)
                canvas.drawPoints(s.buffer, 0, n * 2, s.points)
            }
        }
    }

    private fun halo(canvas: android.graphics.Canvas, s: Sprites, x: Float, y: Float, radius: Float, alpha: Float) {
        s.image.alpha = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        s.rect.set(x - radius, y - radius, x + radius, y + radius)
        canvas.drawBitmap(s.halo, null, s.rect, s.image)
    }

    private var flownX = 0f
    private var flownY = 0f

    /** Lift straight up, swing out past the face's side, come into the ear from below. Sets [flownX], [flownY]. */
    private fun flight(x: Float, y: Float, jitter: Float, ear: Offset, q: Float) {
        val dy = y - ear.y
        // In portrait sweep below the line, then rise along the outside of the clock.
        val rim = width - (18 + jitter * 9) * density
        val liftX = x + (ear.x - x) * 0.15f
        val x1 = if (wide) liftX + (width * 0.5f + shift - liftX) * cardShare else rim
        val y1 = if (wide) y - dy * 0.45f else y - 12 * density
        val x2 = if (wide) ear.x + (44 + jitter * 26) * density else rim
        val y2 = ear.y + dy * 0.32f + jitter * 18 * density
        val u = 1 - q
        val a = u * u * u
        val b = 3 * u * u * q
        val c = 3 * u * q * q
        val d = q * q * q
        flownX = a * x + b * x1 + c * x2 + d * ear.x
        flownY = a * y + b * y1 + c * y2 + d * ear.y
    }

    companion object {
        /** Where the face's ear is: its right rim at eye height, turned with the listening tilt. */
        fun earOf(centre: Offset, faceSize: Float, wake: Float, attend: Float): Offset {
            val r = faceSize * 0.36f * (1f + 0.05f * wake) * 0.96f
            val turn = Math.toRadians(8.0 * attend).toFloat()
            return centre + Offset(r * cos(turn), r * sin(turn) + faceSize * 0.36f * 0.04f)
        }

        private const val PITCH_DP = 7f
        private const val DRIFT_DP = 32f
        private const val NIGHT_ROWS = 10
        private const val SPARKS = 48
        private const val WORDS = 16
        /** The longest word drawn; longer ones are cut, as they'd run off a docked screen. */
        private const val LETTERS = 12
        /** Words waiting to be drawn, at most. */
        private const val WAITING = 32
        /** After the turn ends, the last words may still come. */
        private const val LATE_S = 2.5
        /** One cell of a letter's 5 by 7 dot grid. */
        private const val CELL_DP = 2.15f
        /** A letter and the gap after it: five cells and one. */
        private const val LETTER_DP = CELL_DP * 6
        /** The second row of words, above the first. */
        private const val ROW_DP = 26f
        /** How fast a gathered word drifts up while it holds. */
        private const val RISE_DP = 7f
        private const val VOICED = 0.14f
        private const val SPARKS_PER_S = 6f
        private const val EMERGE_S = 0.13f
        private const val EMERGE_STAGGER_S = 0.009
        private const val HOLD_S = 0.64
        private const val STAGGER_S = 0.032
        /** Talking, then this much quiet, is someone done talking. */
        private const val FINISHED_S = 1.0
        /** Before anything is said, the hill stays up this long to invite it. */
        private const val INVITE_S = 8.0
        /** Then it rests as low embers, and after this goes out. */
        private const val EMBERS_S = 40.0
        private const val EMBER = 0.32f

        /**
         * Lowercase dot-matrix letters, digits and the apostrophe, 5 cells wide and 7 tall, baseline on the
         * bottom row. No descenders: g, j, p, q and y sit their tails on the baseline.
         */
        private val FONT = mapOf(
            'a' to "..... ..... .###. ....# .#### #...# .####",
            'b' to "#.... #.... ####. #...# #...# #...# ####.",
            'c' to "..... ..... .###. #.... #.... #...# .###.",
            'd' to "....# ....# .#### #...# #...# #...# .####",
            'e' to "..... ..... .###. #...# ##### #.... .###.",
            'f' to "..##. .#..# .#... ###.. .#... .#... .#...",
            'g' to "..... .#### #...# #...# .#### ....# .###.",
            'h' to "#.... #.... ####. #...# #...# #...# #...#",
            'i' to "..#.. ..... .##.. ..#.. ..#.. ..#.. .###.",
            'j' to "...#. ..... ..##. ...#. ...#. #..#. .##..",
            'k' to "#.... #.... #..#. #.#.. ##... #.#.. #..#.",
            'l' to ".##.. ..#.. ..#.. ..#.. ..#.. ..#.. .###.",
            'm' to "..... ..... ##.#. #.#.# #.#.# #.#.# #.#.#",
            'n' to "..... ..... ####. #...# #...# #...# #...#",
            'o' to "..... ..... .###. #...# #...# #...# .###.",
            'p' to "..... ####. #...# #...# ####. #.... #....",
            'q' to "..... .#### #...# #...# .#### ....# ....#",
            'r' to "..... ..... #.##. ##..# #.... #.... #....",
            's' to "..... ..... .#### #.... .###. ....# ####.",
            't' to ".#... .#... ####. .#... .#... .#..# ..##.",
            'u' to "..... ..... #...# #...# #...# #..## .##.#",
            'v' to "..... ..... #...# #...# #...# .#.#. ..#..",
            'w' to "..... ..... #...# #...# #.#.# #.#.# .#.#.",
            'x' to "..... ..... #...# .#.#. ..#.. .#.#. #...#",
            'y' to "..... #...# #...# #...# .#### ....# .###.",
            'z' to "..... ..... ##### ...#. ..#.. .#... #####",
            '0' to ".###. #...# #..## #.#.# ##..# #...# .###.",
            '1' to "..#.. .##.. ..#.. ..#.. ..#.. ..#.. .###.",
            '2' to ".###. #...# ....# ...#. ..#.. .#... #####",
            '3' to "##### ...#. ..#.. ...#. ....# #...# .###.",
            '4' to "...#. ..##. .#.#. #..#. ##### ...#. ...#.",
            '5' to "##### #.... ####. ....# ....# #...# .###.",
            '6' to "..##. .#... #.... ####. #...# #...# .###.",
            '7' to "##### ....# ...#. ..#.. .#... .#... .#...",
            '8' to ".###. #...# #...# .###. #...# #...# .###.",
            '9' to ".###. #...# #...# .#### ....# ...#. .##..",
            '\'' to "..#.. ..#.. .#... ..... ..... ..... .....",
        )
        internal val GLYPH_CHARS = String(FONT.keys.toCharArray())
        /** Each letter's lit cells as (column, row) pairs. */
        private val GLYPHS: Array<IntArray> = Array(GLYPH_CHARS.length) { g ->
            val rows = FONT.getValue(GLYPH_CHARS[g]).split(' ')
            buildList { for (r in rows.indices) for (c in 0 until 5) if (rows[r][c] == '#') { add(c); add(r) } }.toIntArray()
        }
        private val GLYPH_MOST = GLYPHS.maxOf { it.size / 2 }

        private fun blend(from: Int, to: Int, k: Float): Int {
            fun ch(shift: Int) = (((from shr shift) and 0xFF) + (((to shr shift) and 0xFF) - ((from shr shift) and 0xFF)) * k).roundToInt()
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        private fun hash(a: Int, b: Int, c: Int): Int {
            var h = a * 374761393 + b * 668265263 + c * 1274126177
            h = (h xor (h ushr 13)) * 1274126177
            return (h xor (h ushr 16)) and 0x7FFFFFFF
        }
        private fun smooth(q: Float) = q * q * (3 - 2 * q)
        private fun easeOut(q: Float) = 1 - (1 - q).pow(3)
    }
}
