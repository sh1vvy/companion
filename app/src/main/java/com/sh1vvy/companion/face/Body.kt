package com.sh1vvy.companion.face

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/** What Muse has turned into. The eyes are always the same two. */
enum class Form(
    /** How far it reaches from its centre, in radii: to the sides, up, and down. */
    internal val side: Float, internal val up: Float, internal val down: Float,
) {
    Cloud(1.3f, 1.05f, 1.05f),
    Sun(1.72f, 1.72f, 1.72f),
    Rain(1.3f, 1.05f, 2.2f),
    Record(1.02f, 1.02f, 1.02f),
    /** The sun looking out from behind the cloud. */
    Partly(1.45f, 1.5f, 1.05f),
    Snow(1.3f, 1.05f, 2.2f),
    Storm(1.3f, 1.05f, 2.1f),
    /** Lit along one edge, with a few stars about it. */
    Moon(1.42f, 1.42f, 1.42f),
    Bell(1.06f, 1.12f, 1.08f),
    /** A written page. Its level is how many lines have something on them, 0 to 1. */
    Page(.78f, 1f, 1f),
    Parcel(1.04f, .76f, .82f),
    Reel(1.02f, 1.02f, 1.02f),
    /** A dial that empties. Its level is what's left, 0 to 1. */
    Timer(1.06f, 1.06f, 1.06f),
    /** Two arrows chasing each other round it: one thing has taken another's place. */
    Swap(1.16f, 1.16f, 1.16f),
    Ticket(1.18f, .64f, .64f),
    Ball(1.02f, 1.02f, 1.02f),
    /** Steaming. */
    Bowl(1.12f, 1.36f, .98f),
    /** Where something is. */
    Pin(.88f, 1.02f, 1.22f),
}

/** Where Muse is and how big, in px. */
internal data class Seat(val center: Offset, val radius: Float)

// x, y and radius of each puff, in radii of the whole body.
private val PUFFS = floatArrayOf(
    0f, -.36f, .6f, -.56f, -.1f, .5f, .56f, -.1f, .5f, -.32f, .34f, .5f,
    .32f, .34f, .5f, 0f, .1f, .62f, -1.02f, .3f, .22f, 1.02f, .3f, .22f,
)

/** A puffy body lit from ([lx], [ly]): how much ink a cell at ([u], [v]) radii gets, 0 outside. */
internal fun puff(u: Float, v: Float, lx: Float, ly: Float): Float {
    var z = 0f
    var d = 0f
    for (i in PUFFS.indices step 3) {
        val q = PUFFS[i + 2]
        val p = u - PUFFS[i]
        val w = v - PUFFS[i + 1]
        val m = q * q - p * p - w * w
        if (m > z * z) {
            z = sqrt(m)
            d = (lx * p + ly * w + .56f * z) / q
        }
    }
    return if (z == 0f) 0f else .2f + .8f * d.coerceIn(0f, 1f).pow(1.2f)
}

/** One frame of Muse, everything a cell needs worked out once. */
private class Moment(val p: FacePose, light: Float, val radius: Float, val level: Float) {
    val t = p.seconds
    val drowsy = (p.sleep * (1f - p.wake)).coerceIn(0f, 1f)
    val r = radius * (1f + .025f * p.breath + .05f * p.mouth + .03f * p.lift)
    val squash = lerp(1f, .72f, drowsy)
    val sink = .06f * radius * drowsy
    val lx = cos(light) * .83f
    val ly = sin(light) * .83f
    val swirl = (t * 3.2 % (2 * PI)).toFloat()
    val turn = (t * .06 % (2 * PI)).toFloat()

    /** [x], [y] in dp from the centre. */
    fun ink(form: Form, x: Float, y: Float, row: Int): Float {
        val q = sqrt(x * x + y * y)
        return when (form) {
            Form.Cloud -> cloud(x, y, q)
            Form.Rain -> cloud(x, y, q).takeIf { it > 0f } ?: drop(x, y, row)
            Form.Sun -> sun(x, y, q)
            Form.Record -> record(x, y, q)
            Form.Partly -> cloud(x, y, q).takeIf { it > 0f } ?: behind(x, y)
            Form.Snow -> cloud(x, y, q).takeIf { it > 0f } ?: flake(x, y)
            Form.Storm -> cloud(x, y, q).takeIf { it > 0f } ?: bolt(x, y)
            Form.Moon -> moon(x, y, q)
            Form.Bell -> bell(x, y)
            Form.Page -> page(x, y)
            Form.Parcel -> parcel(x, y)
            Form.Reel -> reel(x, y, q)
            Form.Timer -> timer(x, y, q)
            Form.Swap -> swap(x, y, q)
            Form.Ticket -> ticket(x, y)
            Form.Ball -> ball(x, y, q)
            Form.Bowl -> bowl(x, y)
            Form.Pin -> pin(x, y)
        } * lerp(1f, .42f, drowsy)
    }

    private fun cloud(x: Float, y: Float, q: Float): Float {
        val d = puff(x / r, (y - sink) / (r * squash), lx, ly)
        if (d == 0f || p.ponder <= 0f) return d
        // Thinking: the light goes round inside it.
        val wave = .5f + .5f * sin(atan2(y, x) * 2 - swirl + q * .05f)
        return lerp(d, (d * .55f + .6f * wave * wave * wave).coerceIn(0f, 1f), p.ponder.coerceIn(0f, 1f))
    }

    private fun sun(x: Float, y: Float, q: Float): Float {
        if (q < r) return .2f + .8f * ((lx * x + ly * y) / r * .85f + .72f * sqrt(1 - q * q / (r * r))).coerceIn(0f, 1f)
        if (q < r * 1.17f) return 0f
        val a = atan2(y, x) + turn
        val ray = round(a / (PI / 6)).toFloat()
        val reach = r * (1.55f + .12f * sin((t * 1.6 % (2 * PI)).toFloat() + ray * 2))
        return if (q < reach) abs(cos(a * 6)).pow(9) * .8f else 0f
    }

    private fun record(x: Float, y: Float, q: Float): Float {
        if (q > r) return 0f
        if (q < r * .36f) return .78f
        if (q < r * .42f) return 0f
        val shine = abs(cos(atan2(y, x) - .8f + .1f * sin((t % (2 * PI)).toFloat()))).pow(10)
        return .12f + (if (sin(q * .62f) > 0) .16f else 0f) + .7f * shine
    }

    /** Light falling on a flat thing: brighter towards the lamp. */
    private fun fall(u: Float, v: Float) = (.5f + .5f * (lx * u + ly * v)).coerceIn(0f, 1f)

    private fun behind(x: Float, y: Float): Float {
        val u = x - r * .62f
        val v = y + r * .62f
        val q = sqrt(u * u + v * v)
        val size = r * .56f
        if (q < size) return .95f
        if (q < size * 1.2f || q > size * 1.55f) return 0f
        return abs(cos((atan2(v, u) + turn) * 5)).pow(7) * .8f
    }

    private fun flake(x: Float, y: Float): Float {
        if (y < r * .66f || abs(x) > r * 1.02f) return 0f
        val column = round(x / CELL_W).toInt() + 500
        if (chance(column, 11) <= .55f) return 0f
        val fall = ((y / CELL_H - t * (1.6 + chance(column, 3)) + chance(column, 7) * 90) % 7 + 7) % 7
        return if (fall < 1) .72f else 0f
    }

    private fun bolt(x: Float, y: Float): Float {
        val v = (y / r - .62f) / 1.4f
        if (v !in 0f..1f) return 0f
        val u = x / r
        // Down to the left, a step back to the right, and down to the left again.
        val mid = if (v < .5f) .28f - v * .72f else .4f - v * .8f
        val wide = if (v < .5f) .17f else .17f * (1f - v) * 2f
        val flash = if (sin(t * 1.7) > .93) .4f else 1f
        return if (abs(u - mid) < wide.coerceAtLeast(.05f)) flash else 0f
    }

    private fun moon(x: Float, y: Float, q: Float): Float {
        if (q >= r) {
            if (q < r * 1.12f || q > r * 1.42f) return 0f
            val star = chance((x / CELL_W).toInt() * 613 + (y / CELL_H).toInt() * 7 + 90_000, 5)
            return if (star > .984f) .12f + .3f * (.5f + .5f * sin((t * 1.3 + star * 9000).toFloat())) else 0f
        }
        val u = x - r * .42f
        val v = y + r * .16f
        val lit = ((sqrt(u * u + v * v) / r - .86f) * 3.2f).coerceIn(0f, 1f)
        return .13f + .85f * lit
    }

    private fun bell(x: Float, y: Float): Float {
        // It swings from the top, slowly.
        val a = .07f * sin((t * 1.9 % (2 * PI)).toFloat())
        val u = (x * cos(a) - (y + r) * sin(a)) / r
        val v = (x * sin(a) + (y + r) * cos(a)) / r - 1f
        val knob = sqrt(u * u + (v + .96f) * (v + .96f))
        if (knob < .13f) return .8f
        val clapper = sqrt((u + a * 2) * (u + a * 2) + (v - .86f) * (v - .86f))
        if (v > .72f) return if (clapper < .19f) .85f else 0f
        if (v < -.84f) return 0f
        if (v > .54f) return if (abs(u) < 1.02f) .55f + .4f * fall(u, 0f) else 0f
        if (v > .46f) return 0f
        val half = if (v < -.2f) .62f * sqrt(1 - ((v + .2f) / .65f).pow(2)) else .62f + .26f * ((v + .2f) / .66f).pow(2)
        if (abs(u) > half) return 0f
        val round = u / half
        return .2f + .8f * (lx * round * .8f + .62f * sqrt(1 - round * round)).coerceIn(0f, 1f)
    }

    private fun page(x: Float, y: Float): Float {
        val u = x / r
        val v = y / r
        if (abs(u) > .74f || abs(v) > .97f) return 0f
        val corner = (u - .74f) - (v + .97f) + .34f
        if (corner > 0f) return 0f
        if (corner > -.09f) return .8f
        if (abs(u) > .74f - CELL_W / r || abs(v) > .97f - CELL_H / r) return .42f
        // Ruled lines, clear of the eyes. The written ones are dark with words, each a different length.
        for (i in 0 until 6) {
            val at = if (i < 2) -.66f + i * .25f else .3f + (i - 2) * .19f
            if (abs(v - at) * r > CELL_H * .5f || abs(u) > .54f) continue
            val written = i < level * 6 - .01f
            val length = -.54f + 1.08f * (.55f + .45f * chance(i, 21))
            return if (written && u < length) (if (chance((x / CELL_W).toInt() + i * 71, 4) > .16f) .86f else .1f) else .24f
        }
        return .08f
    }

    private fun parcel(x: Float, y: Float): Float {
        val u = x / r
        val v = y / r
        if (v !in -.74f.. .8f) return 0f
        if (v < -.4f) return if (abs(u) > 1.02f) 0f else if (abs(u) < .16f) 1f else .5f + .35f * fall(u, v)
        if (v < -.33f || abs(u) > .94f) return 0f
        if (abs(u) < .16f && v < -.1f) return .95f
        // A label, low on the right.
        if (u in .34f.. .78f && v in .42f.. .64f) return if (chance((x / CELL_W).toInt() + 300, 9) > .4f) .95f else .1f
        return .16f + .4f * fall(u, v)
    }

    private fun reel(x: Float, y: Float, q: Float): Float {
        if (q > r) return 0f
        if (q > r * .9f) return .85f
        if (q < r * .34f) return .5f
        val a = atan2(y, x) + turn * 4
        val fifth = (2 * PI / 5).toFloat()
        val near = a - round(a / fifth) * fifth
        val hx = q * cos(near) - r * .62f
        val hy = q * sin(near)
        if (sqrt(hx * hx + hy * hy) < r * .215f) return 0f
        return .22f + .42f * fall(x / r, y / r)
    }

    private fun timer(x: Float, y: Float, q: Float): Float {
        if (q > r * 1.05f) return 0f
        if (q > r * .84f) {
            // From the top, clockwise.
            val around = ((atan2(x, -y) / (2 * PI) + 1) % 1).toFloat()
            return if (around < level) .95f else .14f
        }
        if (q > r * .72f) return 0f
        val w = r * .72f
        return .14f + .6f * ((lx * x + ly * y) / w * .7f + .6f * sqrt(1 - q * q / (w * w))).coerceIn(0f, 1f)
    }

    /** A lit ball of radius [w]. */
    private fun round(x: Float, y: Float, q: Float, w: Float) =
        .14f + .7f * ((lx * x + ly * y) / w * .7f + .6f * sqrt((1 - q * q / (w * w)).coerceAtLeast(0f))).coerceIn(0f, 1f)

    private fun swap(x: Float, y: Float, q: Float): Float {
        if (q < r * .68f) return round(x, y, q, r * .68f)
        val a = atan2(y, x) - turn * 5
        val pi = PI.toFloat()
        val along = a - round(a / pi) * pi
        val off = abs(q / r - .93f)
        return when {
            along in -1.2f.. .72f -> if (off < .075f) .4f + .5f * (along + 1.2f) / 1.92f else 0f
            along in .72f..1.22f -> if (off < .23f * (1.22f - along) / .5f) .95f else 0f
            else -> 0f
        }
    }

    private fun ticket(x: Float, y: Float): Float {
        val u = x / r
        val v = y / r
        if (abs(u) > 1.16f || abs(v) > .62f) return 0f
        // A bite out of each end, and a torn edge with the bars of a code on the stub.
        val bite = sqrt((abs(u) - 1.16f) * (abs(u) - 1.16f) + v * v)
        if (bite < .2f) return 0f
        if (abs(u - .6f) < CELL_W * .5f / r) return if ((y / CELL_H).toInt() % 2 == 0) 0f else .9f
        if (abs(v) > .62f - CELL_H / r) return .85f
        if (u in .72f.. .94f && abs(v) < .4f) return if (chance((y / CELL_H).toInt() + 90, 13) > .4f) .95f else .12f
        return .16f + .45f * fall(u, v)
    }

    private fun ball(x: Float, y: Float, q: Float): Float {
        if (q > r) return 0f
        val a = .5f + .3f * sin((t * .7 % (2 * PI)).toFloat())
        val u = (x * cos(a) + y * sin(a)) / r
        val v = (y * cos(a) - x * sin(a)) / r
        val seam = abs(sqrt((abs(u) - 1.3f) * (abs(u) - 1.3f) + v * v) - .72f)
        return if (seam < .055f) 0f else if (seam < .13f) .98f else round(x, y, q, r) * .8f
    }

    private fun bowl(x: Float, y: Float): Float {
        val u = x / r
        val v = y / r
        if (v < -.5f) {
            // Steam, thinning as it climbs.
            val high = (-.5f - v) / .84f
            if (high > 1f) return 0f
            val near = round(u / .42f).coerceIn(-1f, 1f)
            val sway = .1f * sin((t * 1.4 % (2 * PI)).toFloat() + v * 6f + near)
            return if (abs(u - near * .42f - sway) < .075f) .55f * (1f - high) + .1f else 0f
        }
        if (v < -.32f) return if (abs(u) < 1.1f && v > -.44f) .7f + .25f * fall(u, 0f) else 0f
        if (v > .84f) return if (v < .97f && abs(u) < .4f) .6f else 0f
        val half = sqrt((1f - ((v + .32f) / 1.24f).pow(2)).coerceAtLeast(0f))
        if (abs(u) > half) return 0f
        return .18f + .7f * (lx * u * .8f + .6f * sqrt((1 - u * u / (half * half)).coerceAtLeast(0f)) - v * .2f).coerceIn(0f, 1f)
    }

    private fun pin(x: Float, y: Float): Float {
        val u = x / r
        val v = y / r
        val w = v + .15f
        val q = sqrt(u * u + w * w)
        if (q < .85f) return if (q > .85f - CELL_W / r) .8f else round(u, w, q, .85f)
        if (v !in .35f..1.2f) return 0f
        return if (abs(u) < .69f * (1.2f - v) / .85f) .2f + .5f * fall(u, 0f) else 0f
    }

    private fun drop(x: Float, y: Float, row: Int): Float {
        if (y < r * .6f || abs(x) > r * 1.02f) return 0f
        val column = round(x / CELL_W + row * .5f).toInt() + 500
        if (chance(column, 11) <= .52f) return 0f
        val speed = 9 + chance(column, 3) * 8
        val phase = ((y / CELL_H - t * speed + chance(column, 7) * 90) % 11 + 11) % 11
        return if (phase < 2.2) DROP else 0f
    }
}

private const val DROP = .5f
private val EyeWhite = Color.White
private val EyeAsleep = Color(0xFF777773)
internal const val INK_RGB = 0xF4F4F1

/**
 * Muse in characters. The grid belongs to the screen and the body moves across it, so it shimmers as it breathes.
 *
 * @param unit px per dp; the characters keep their size however big the body is
 * @param level how full a form that measures something is, 0 to 1
 * @param was what it's turning from, while [turned] goes from 0 to 1
 */
internal fun DrawScope.drawMuse(
    chars: Characters, p: FacePose, seat: Seat, unit: Float, lightAngle: Float,
    form: Form = Form.Cloud, was: Form = form, turned: Float = 1f, mix: Mix = Mix.Neutral, alpha: Float = 1f, level: Float = 1f,
) {
    val radius = seat.radius / unit
    if (radius <= 1f || alpha <= 0f) return
    val now = Moment(p, lightAngle, radius, level)
    val cx = seat.center.x / unit
    val cy = seat.center.y / unit - 1.5f * p.breath
    val glow = alpha * (.9f + .1f * p.wake - .3f * p.sleep).coerceIn(0f, 1f)
    val floor = lerp(.22f, .1f, now.drowsy)
    val deal = floor(p.seconds * DEALS).toInt()
    val reach = max(form.side, was.side) * radius * 1.12f
    val top = max(form.up, was.up) * radius * 1.12f
    val bottom = max(form.down, was.down) * radius * 1.12f
    for (row in floor((cy - top) / CELL_H).toInt()..ceil((cy + bottom) / CELL_H).toInt()) {
        val y = row * CELL_H + CELL_H * .6f - cy
        for (col in floor((cx - reach) / CELL_W).toInt()..ceil((cx + reach) / CELL_W).toInt()) {
            val x = col * CELL_W + CELL_W * .5f - cx
            val cell = row * 1024 + col
            val order = chance(cell, 1)
            val shape = if (order < turned * 1.15f) form else was
            val d = now.ink(shape, x, y, row)
            if (d <= .02f) continue
            val glyph = when {
                turned < 1f && abs(order - turned) < .16f -> noiseGlyph(cell, deal)
                shape == Form.Rain && d == DROP * lerp(1f, .42f, now.drowsy) && y > radius * .6f -> SLASH
                else -> ((d + (chance(cell, deal) - .5f) * .1f).coerceIn(0f, 1f) * 9).toInt().coerceAtMost(8)
            }
            chars.put(glyph, col * CELL_W * unit, (row * CELL_H + CELL_BASE) * unit, unit, INK_RGB, (floor + .78f * d) * glow)
        }
    }
    chars.flush(this)
    eyes(p, now.drowsy, Offset(cx, cy + now.sink), radius, unit, mix, glow)
}

// Little pictures for the eyes, a row per string.
private val HEART = arrayOf("## ##", "#####", "#####", " ### ", "  #  ")
private val STAR = arrayOf("  #  ", "  #  ", "#####", " ### ", " # # ")
private val CROSS = arrayOf("#   #", " # # ", "  #  ", " # # ", "#   #")

private fun DrawScope.eyes(p: FacePose, drowsy: Float, c: Offset, r: Float, unit: Float, m: Mix, alpha: Float) {
    val glad = max(p.speaking, max(m[Expression.Happy], m[Expression.Celebrating])).coerceIn(0f, 1f)
    val surprise = m[Expression.Surprised]
    val open = p.eyeOpen.coerceIn(0f, 1.15f)
    val closed = drowsy * (1f - open).coerceIn(0f, 1f)
    val base = max(r * .1f, 1.6f)
    val w = base * (1f + .9f * closed + .7f * surprise)
    val tall = r * (lerp(.36f, .16f, glad) + .03f * p.attend - .1f * m[Expression.Concerned])
    val least = max(r * .045f, 1f)
    val x = c.x + r * (.12f * p.gazeX - .12f * p.attend)
    val y = c.y + r * (.1f * p.gazeY + .1f * closed)
    val color = lerp(EyeWhite, EyeAsleep, closed)
    val cut = max(r * .07f, 1.5f)
    val picture = when {
        m[Expression.Love] > .5f -> HEART
        m[Expression.StarStruck] > .5f -> STAR
        m[Expression.Dizzy] > .5f -> CROSS
        else -> null
    }
    for (s in -1..1 step 2) {
        val mid = x + s * r * .22f
        if (picture != null) {
            val dot = r * .062f
            val left = mid - dot * 2.5f
            val up = y - dot * 2.5f
            box(left - cut, up - cut, dot * 5 + cut * 2, dot * 5 + cut * 2, unit, Color.Black, 1f)
            picture.forEachIndexed { j, line ->
                line.forEachIndexed { i, on -> if (on == '#') box(left + i * dot, up + j * dot, dot * 1.04f, dot * 1.04f, unit, color, alpha) }
            }
            continue
        }
        val h = max(tall * open * if (s == 1) 1f - m[Expression.Wink] else 1f, least)
        val drop = if (m[Expression.Concerned] > 0f) s * r * .03f * m[Expression.Concerned] else 0f
        box(mid - w / 2 - cut, y + drop - h / 2 - cut, w + cut * 2, h + cut * 2, unit, Color.Black, 1f)
        box(mid - w / 2, y + drop - h / 2, w, h, unit, color, alpha)
    }
}

private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, unit: Float, color: Color, alpha: Float) =
    drawRect(color, Offset(x * unit, y * unit), Size(w * unit, h * unit), alpha.coerceIn(0f, 1f))
