package com.sh1vvy.companion.standby

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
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
 * The voice being heard, as embers on the bottom edge: a hill of lit dots that follows the microphone,
 * with little characters rising off it into the face's ear. No surface behind it; only lit dots use pixels.
 *
 * Nothing here knows what was said. The "words" are clusters of characters whose length follows how
 * long the voice ran, so nothing private is ever drawn.
 *
 * One frame is [advance] then drawing, both from [draw]. The screen's frame loop sets [on], [voice], [dim]
 * and [night] and bumps [clock] so the canvas redraws; nothing recomposes.
 */
class Listening(seed: Long = 7) {
    /** The call is in its listening turn. */
    var on = false
    /** The microphone's loudness, 0 to 1. */
    var voice = 0f
    /** Overall brightness, for the clock's dimming and the night. */
    var dim = 1f
    /** 0 by day, 1 at night: a lower hill, so the bedside isn't lit. */
    var night = 0f
    /** False with Remove animations on: a still hill at the current level, and no flight. */
    var moving = true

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
    private var pendingLetters = 0f
    private var wordGoal = 4
    private var quietFor = 0f
    private var sparkDebt = 0f
    private var nextSide = 1

    // Loose sparks, each on its own way to the ear.
    private val sparkX = FloatArray(SPARKS)
    private val sparkY = FloatArray(SPARKS)
    private val sparkBorn = DoubleArray(SPARKS) { Double.NEGATIVE_INFINITY }
    private val sparkLife = FloatArray(SPARKS)
    private val sparkGlyph = IntArray(SPARKS)
    private val sparkAlpha = FloatArray(SPARKS)
    private val sparkJitter = FloatArray(SPARKS)

    // Words: a row of characters that decodes out of the crest, holds, then peels off letter by letter.
    private val wordX = FloatArray(WORDS)
    private val wordY = FloatArray(WORDS)
    private val wordBorn = DoubleArray(WORDS) { Double.NEGATIVE_INFINITY }
    private val wordLen = IntArray(WORDS)
    private val wordSeed = IntArray(WORDS)
    private val wordJitter = FloatArray(WORDS * LETTERS)
    internal var landed = 0
        private set

    /** Still something to draw: the hill sinking away, or characters in flight. */
    val busy: Boolean
        get() = presence > 0.004f || (0 until SPARKS).any { sparkLive(it) } || (0 until WORDS).any { wordLive(it) }

    internal val wordsInFlight: Int get() = (0 until WORDS).count { wordLive(it) }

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

        if (on && moving && rows > 0) {
            if (voiced) {
                pendingLetters += dt * LETTERS_PER_S * (0.5f + 0.5f * min(1f, v * 1.5f))
                quietFor = 0f
            } else quietFor += dt
            if (pendingLetters >= wordGoal || (quietFor > 0.09f && pendingLetters >= 2f)) {
                spawnWord(pendingLetters.toInt().coerceIn(2, LETTERS))
                pendingLetters = 0f
                wordGoal = 3 + random.nextInt(6)
            } else if (quietFor > 0.3f) pendingLetters = 0f   // a click isn't a word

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
        fullRows = max(3, floor(height * (if (wide) 0.175f else 0.16f) / pitch).toInt())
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
        sparkGlyph[s] = random.nextInt(DRIFT.size)
        sparkAlpha[s] = 0.45f + random.nextFloat() * 0.4f
        sparkJitter[s] = random.nextFloat() * 2 - 1
    }

    private fun spawnWord(len: Int) {
        val w = (0 until WORDS).firstOrNull { !wordLive(it) } ?: return
        val advance = WORD_SP * density * ADVANCE
        // Alternate sides of the crest, so words that follow each other don't stack.
        nextSide = -nextSide
        val centre = width * (0.5f + nextSide * (0.04f + 0.12f * random.nextFloat())) + shift
        val margin = 24 * density
        wordX[w] = (centre - len * advance / 2).coerceIn(margin, max(margin, width - margin - len * advance))
        wordY[w] = crestY(centre) - 12 * density
        wordBorn[w] = time
        wordLen[w] = len
        wordSeed[w] = random.nextInt(1 shl 20)
        for (i in 0 until LETTERS) wordJitter[w * LETTERS + i] = random.nextFloat() * 2 - 1
    }

    private fun sparkLive(s: Int) = time - sparkBorn[s] < sparkLife[s]
    private fun wordLive(w: Int) = time - wordBorn[w] < peel(wordLen[w] - 1) + fly()
    private fun peel(i: Int) = HOLD_S + i * STAGGER_S
    private fun fly() = if (wide) 0.85 else 1.05

    // ---- drawing ----

    fun draw(scope: DrawScope, font: Typeface, ear: Offset, driftX: Float, driftY: Float) {
        val now = clock.longValue
        val dt = if (drawnAt < 0 || now < 0) 0f else ((now - drawnAt) / 1e9f).coerceIn(0f, 0.05f)
        drawnAt = now
        advance(dt, scope.size.width, scope.size.height, scope.density, driftX, driftY)
        scope.drawIntoCanvas { render(it.nativeCanvas, font, ear) }
    }

    private class Sprites(density: Float, width: Float, font: Typeface) {
        val poolRadius = (width - 28 * density) * 0.62f
        val pool = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val ember = Palette.Ember.toArgb() and 0xFFFFFF
            shader = RadialGradient(
                0f, 0f, poolRadius, intArrayOf(ember or 0xFF000000.toInt(), ember or 0x4D000000, ember),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
        }
        val halo: Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { bmp ->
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
        val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font
            textAlign = Paint.Align.CENTER
            textSize = WORD_SP * density
        }
        val spark = Paint(glyph).apply { textSize = SPARK_SP * density }
        val rect = RectF()
        val one = CharArray(1)
    }
    private var sprites: Sprites? = null

    private fun render(canvas: android.graphics.Canvas, font: Typeface, ear: Offset) {
        val s = sprites ?: Sprites(density, width, font).also { sprites = it }
        val glow = dim.coerceIn(0f, 1f)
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
        canvas.save()
        canvas.translate(width / 2 + shift, base + 20 * density)
        canvas.scale(1f, 0.32f)
        canvas.drawCircle(0f, 0f, r, s.pool)
        canvas.restore()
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
        s.spark.color = Palette.Ember.toArgb()
        s.spark.setShadowLayer(4 * density, 0f, 0f, Palette.Ember.toArgb())
        for (k in 0 until SPARKS) {
            if (!sparkLive(k)) continue
            val q = ((time - sparkBorn[k]) / sparkLife[k]).toFloat()
            val fade = if (q < 0.1f) q / 0.1f else if (q > 0.8f) (1 - q) / 0.2f else 1f
            val a = sparkAlpha[k] * fade * glow
            if (a < 0.01f) continue
            flight(sparkX[k], sparkY[k], sparkJitter[k], ear, smooth(q))
            s.spark.alpha = (a * 255).roundToInt()
            s.one[0] = DRIFT[sparkGlyph[k]]
            val scale = 1f - 0.5f * q
            canvas.save()
            canvas.translate(flownX, flownY)
            canvas.scale(scale, scale)
            canvas.drawText(s.one, 0, 1, 0f, s.spark.textSize * 0.35f, s.spark)
            canvas.restore()
        }
    }

    private fun drawWords(canvas: android.graphics.Canvas, s: Sprites, ear: Offset, glow: Float) {
        val dp = density
        val adv = WORD_SP * dp * ADVANCE
        val ember = Palette.Ember.toArgb()
        val core = Palette.EmberCore.toArgb()
        s.glyph.setShadowLayer(6 * dp, 0f, 0f, ember)
        val flicker = floor(time * 16).toInt()
        for (w in 0 until WORDS) {
            if (!wordLive(w)) continue
            val age = (time - wordBorn[w]).toFloat()
            for (i in 0 until wordLen[w]) {
                val peelAt = peel(i).toFloat()
                val cx = wordX[w] + i * adv + adv / 2
                if (age < peelAt) {
                    // Decodes out of the crest left to right: dense noise first, then a calm character.
                    val em = (age / 0.35f).coerceIn(0f, 1f)
                    val y = wordY[w] + (1 - easeOut(em)) * 16 * dp - min(age, HOLD_S.toFloat()) * 6 * dp
                    val resolved = age > 0.06f + i * STAGGER_S
                    s.one[0] = if (resolved) CALM[hash(wordSeed[w], i, 0) % CALM.size] else NOISE[hash(wordSeed[w], i, flicker) % NOISE.size]
                    s.glyph.color = if (resolved) core else ember
                    s.glyph.alpha = (em * (if (resolved) 0.96f else 0.55f) * glow * 255).roundToInt()
                    canvas.drawText(s.one, 0, 1, cx, y, s.glyph)
                    continue
                }
                val q = ((age - peelAt) / fly().toFloat())
                if (q >= 1f) continue
                // Into the ear: round the face's side, shrinking, turning to a spark.
                val y0 = wordY[w] - HOLD_S.toFloat() * 6 * dp - 7 * dp
                flight(cx, y0, wordJitter[w * LETTERS + i], ear, smooth(q))
                s.one[0] = if (q < 0.14f) CALM[hash(wordSeed[w], i, 0) % CALM.size] else DRIFT[hash(wordSeed[w], i, 7) % DRIFT.size]
                s.glyph.color = if (q < 0.14f) core else ember
                s.glyph.alpha = ((if (q < 0.8f) 1f else 1f - (q - 0.8f) / 0.2f) * 0.92f * glow * 255).roundToInt().coerceIn(0, 255)
                val scale = 1f - 0.6f * smooth(q)
                canvas.save()
                canvas.translate(flownX, flownY)
                canvas.scale(scale, scale)
                canvas.drawText(s.one, 0, 1, 0f, 7 * dp, s.glyph)
                canvas.restore()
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
        val x1 = x + (ear.x - x) * 0.15f
        val y1 = y - dy * 0.45f
        val x2 = ear.x + (44 + jitter * 26) * density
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
        private const val WORDS = 6
        private const val LETTERS = 9
        private const val WORD_SP = 16f
        private const val SPARK_SP = 13f
        /** A monospace character's advance, as a share of its size. */
        private const val ADVANCE = 0.62f
        private const val VOICED = 0.14f
        private const val LETTERS_PER_S = 13f
        private const val SPARKS_PER_S = 6f
        private const val HOLD_S = 1.0
        private const val STAGGER_S = 0.035
        /** Talking, then this much quiet, is someone done talking. */
        private const val FINISHED_S = 1.0
        /** Before anything is said, the hill stays up this long to invite it. */
        private const val INVITE_S = 8.0
        /** Then it rests as low embers, and after this goes out. */
        private const val EMBERS_S = 40.0
        private const val EMBER = 0.32f

        private val NOISE = "#%*+=-:@&$/\\<>".toCharArray()
        private val CALM = ".:-=+*~'".toCharArray()
        private val DRIFT = ".:'·+*".toCharArray()

        private fun hash(a: Int, b: Int, c: Int): Int {
            var h = a * 374761393 + b * 668265263 + c * 1274126177
            h = (h xor (h ushr 13)) * 1274126177
            return (h xor (h ushr 16)) and 0x7FFFFFFF
        }
        private fun smooth(q: Float) = q * q * (3 - 2 * q)
        private fun easeOut(q: Float) = 1 - (1 - q).pow(3)
    }
}
