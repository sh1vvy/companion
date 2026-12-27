package com.sh1vvy.companion.clocks

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform

/**
 * How the cloud looks. It stays small and still on the clocks; only the eyes change.
 * [Look] glances aside, [Up] looks up to say something, [Asleep] is a pair of closed lids.
 */
enum class CloudMood { Idle, Look, Up, Asleep }

/** Width to height of the cloud's box. */
internal const val CLOUD_ASPECT = 0.9f

/**
 * Our own avatar for the clocks: a soft violet cloud with two capsule eyes, in the spirit of shivvy's pin board but
 * drawn from scratch. It lights only its own body on the black.
 */
@Composable
fun Cloud(mood: CloudMood, modifier: Modifier = Modifier) {
    Canvas(modifier) { drawCloud(mood, Offset.Zero, size.width) }
}

// Lobes in a 200 x 180 box: one big middle, shoulders, a crown and a soft belly, two little ears at the sides.
private val LOBES = listOf(
    Triple(100f, 98f, 52f), Triple(58f, 96f, 36f), Triple(142f, 96f, 36f), Triple(76f, 62f, 34f),
    Triple(124f, 62f, 34f), Triple(100f, 50f, 30f), Triple(72f, 128f, 30f), Triple(128f, 128f, 30f),
    Triple(100f, 134f, 32f), Triple(26f, 108f, 17f), Triple(174f, 108f, 17f),
)

private fun lobes(list: List<Triple<Float, Float, Float>>) = Path().apply {
    list.forEach { (x, y, r) -> addOval(Rect(Offset(x, y), r)) }
}

private val BODY = lobes(LOBES)
private val CLOUD_FILL = Brush.radialGradient(
    0f to Color(0xFFA99BFF), 0.45f to Color(0xFF7464E0), 1f to Color(0xFF33268C),
    center = Offset(78f, 50f), radius = 150f,
)
private val HALO = Color(0xFF7B6AF0)

/** Draws the cloud [width] wide with its top-left corner at [at]. */
internal fun DrawScope.drawCloud(mood: CloudMood, at: Offset, width: Float, alpha: Float = 1f) {
    val asleep = mood == CloudMood.Asleep
    withTransform({
        translate(at.x, at.y)
        scale(width / 200f, width / 200f, Offset.Zero)
        if (asleep) {
            translate(0f, 18f)
            scale(1f, 0.88f, Offset.Zero)
        }
    }) {
        // A soft halo the shape of the body: wide faint strokes under the fill.
        val halo = if (asleep) 0.18f else 0.42f
        haloOf(BODY, HALO, alpha * halo, 22f)
        drawPath(BODY, CLOUD_FILL, alpha * if (asleep) 0.7f else 1f)
        clipPath(BODY) {
            val glow = alpha * if (asleep) 0.35f else 0.95f
            soft(Offset(126f, 86f), 46f, Color(0xFFE79BD0), glow * 0.8f)
            soft(Offset(140f, 124f), 30f, Color(0xFF8FC8F0), glow * 0.7f)
            soft(Offset(100f, 200f), 110f, Color(0xFF140E48), alpha * 0.65f)
            soft(Offset(66f, 36f), 44f, Color.White, alpha * 0.2f)
        }
        when (mood) {
            CloudMood.Asleep -> {
                val lids = Path().apply {
                    moveTo(72f, 92f); quadraticTo(81f, 99f, 90f, 92f)
                    moveTo(110f, 92f); quadraticTo(119f, 99f, 128f, 92f)
                }
                drawPath(lids, Color.White, alpha * 0.8f, style = Stroke(5.5f, cap = StrokeCap.Round))
            }
            CloudMood.Look -> { eye(112f, 66f, 26f, 12f, alpha); eye(136f, 66f, 26f, 12f, alpha) }
            CloudMood.Up -> { eye(84f, 58f, 24f, 6f, alpha); eye(110f, 58f, 24f, 6f, alpha) }
            CloudMood.Idle -> { eye(80f, 70f, 27f, 10f, alpha); eye(108f, 70f, 27f, 10f, alpha) }
        }
    }
}

/**
 * A glow the shape of [path], [reach] wide: many faint strokes, narrowing, so they stack into a smooth fade like a
 * blur would, with no render effect (the same on every phone and in Paparazzi). The fill is drawn over it.
 */
private fun DrawScope.haloOf(path: Path, color: Color, strength: Float, reach: Float) {
    val steps = 12
    for (i in 0 until steps) {
        drawPath(path, color, strength * 0.12f, style = Stroke(reach * 2f * (steps - i) / steps))
    }
}

/** A blurred spot, as a radial fade: the same look as a Gaussian blur, without a render effect. */
private fun DrawScope.soft(c: Offset, r: Float, color: Color, alpha: Float) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)), c, r), r, c)
}

/** A white capsule eye with a faint glow, tilted [tilt] degrees about its middle. */
private fun DrawScope.eye(x: Float, y: Float, h: Float, tilt: Float, alpha: Float, w: Float = 11f) {
    rotate(tilt, Offset(x + w / 2, y + h / 2)) {
        drawRoundRect(Color.White, Offset(x - 2.5f, y - 2.5f), Size(w + 5f, h + 5f), CornerRadius((w + 5f) / 2), alpha = alpha * 0.22f)
        drawRoundRect(Color.White, Offset(x, y), Size(w, h), CornerRadius(w / 2), alpha = alpha)
    }
}

// The analog dial: the same cloud, rounder and deeper, in a 220-unit box from -10 to 210.
private val DIAL_LOBES = listOf(
    Triple(100f, 100f, 62f), Triple(54f, 96f, 42f), Triple(146f, 96f, 42f), Triple(72f, 58f, 40f),
    Triple(128f, 58f, 40f), Triple(100f, 46f, 36f), Triple(66f, 138f, 38f), Triple(134f, 138f, 38f),
    Triple(100f, 146f, 40f),
)
private val DIAL = lobes(DIAL_LOBES)
private val DIAL_FILL = Brush.radialGradient(
    0f to Color(0xFF5C4CC8), 0.5f to Color(0xFF2E2390), 1f to Color(0xFF130D4A),
    center = Offset(72f, 44f), radius = 170f,
)

/**
 * The blob face's dial, [size] across with its top-left at [at]: a darker cloud with twelve ticks, chunky square
 * hands and one red pivot. The eyes sit low on its belly and drop out when it's drawn small.
 */
internal fun DrawScope.drawDial(hour: Int, minute: Int, at: Offset, size: Float, eyes: Boolean, ink: Color = ClockInk.ink) {
    withTransform({
        translate(at.x, at.y)
        scale(size / 220f, size / 220f, Offset.Zero)
        translate(10f, 10f)
    }) {
        haloOf(DIAL, Color(0xFF6B5AE8), 0.2f, 20f)
        drawPath(DIAL, DIAL_FILL)
        clipPath(DIAL) {
            soft(Offset(136f, 80f), 48f, Color(0xFFD58BD0), 0.35f)
            soft(Offset(64f, 30f), 48f, Color.White, 0.14f)
        }
        val c = Offset(100f, 100f)
        for (k in 0 until 12) {
            val major = k % 3 == 0
            rotate(k * 30f, c) {
                drawLine(ink.copy(alpha = if (major) 0.85f else 0.35f), Offset(100f, 100f - 72f), Offset(100f, 100f - if (major) 62f else 66f), if (major) 3f else 1.6f)
            }
        }
        if (eyes) {
            eye(86f, 118f, 17f, 10f, 1f, w = 7f)
            eye(104f, 118f, 17f, 10f, 1f, w = 7f)
        }
        rotate((hour % 12) * 30f + minute * 0.5f, c) { drawRect(ink, Offset(94f, 56f), Size(12f, 52f)) }
        rotate(minute * 6f, c) { drawRect(ink, Offset(96.5f, 34f), Size(7f, 74f)) }
        drawRect(ClockInk.red, Offset(95f, 95f), Size(10f, 10f))
    }
}
