package com.sh1vvy.companion.face

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.Palette
import kotlin.math.cos
import kotlin.math.sin

/**
 * A small round companion in the dark, lit from one side. Only the lit rim, the eyes and the mouth
 * use any pixels; the rest of the body is true black.
 *
 * @param pose read while drawing, so a new frame never recomposes the screen
 * @param lightAngle where the light comes from, in radians (0 is right, -PI/2 is above)
 */
@Composable
fun Face(pose: () -> FacePose, lightAngle: Float, modifier: Modifier = Modifier) {
    // Each canvas owns its paths. Rewind keeps their native storage through blinks and speech.
    val left = remember { Path() }
    val right = remember { Path() }
    val mouth = remember { Path() }
    Canvas(modifier) { drawFace(pose(), lightAngle, left, right, mouth) }
}

private fun DrawScope.drawFace(pose: FacePose, lightAngle: Float, left: Path, right: Path, mouth: Path) {
    // The body fills most of the canvas and leaves room for the glow around it.
    val r = size.minDimension * 0.36f * (1f + 0.05f * pose.wake)
    val swell = pose.breath * lerp(0.010f, 0.018f, pose.sleep)
    val rx = r * 1.04f * (1f + swell * 0.6f)
    val ry = r * 0.97f * (1f + swell)
    val c = Offset(center.x, center.y - r * swell * 0.8f + r * 0.03f * pose.sleep)
    val light = Offset(cos(lightAngle), sin(lightAngle))
    val glow = lerp(lerp(0.62f, 0.42f, pose.sleep), 1f, pose.wake * (1f - 0.5f * pose.sleep))
        .coerceIn(0f, 1f) // waking springs a little past 1

    drawHalo(c, r, light, glow, pose.lift)
    drawBody(c, rx, ry, r, light, glow)

    val look = Offset(pose.gazeX * r * 0.13f, pose.gazeY * r * 0.10f)
    val features = c + look + Offset(0f, r * 0.04f)
    // The body is round, so tilting the features tilts the head.
    withTransform({
        rotate(TILT * pose.attend, c)
        scale(1f + 0.06f * pose.attend, 1f + 0.06f * pose.attend, c)
    }) {
        drawCheeks(features, r, pose, glow)
        drawEye(features + Offset(-r * EYE_GAP, 0f), r, pose, glow, left)
        drawEye(features + Offset(r * EYE_GAP, 0f), r, pose, glow, right)
        drawMouth(features + Offset(0f, r * 0.27f), r, pose, glow, mouth)
    }
}

/** Light spilling past the lit side. */
private fun DrawScope.drawHalo(c: Offset, r: Float, light: Offset, rest: Float, lift: Float) {
    val glow = rest * (1f + 1.1f * lift)
    val at = c + light * (r * 0.42f)
    val reach = r * (1.12f + 0.14f * lift)
    drawCircle(
        Brush.radialGradient(
            0f to Palette.Glow.copy(alpha = 0.15f * glow),
            0.55f to Palette.Glow.copy(alpha = 0.075f * glow),
            0.8f to Palette.Glow.copy(alpha = 0.02f * glow),
            1f to Color.Transparent,
            center = at, radius = reach,
        ),
        radius = reach, center = at,
    )
}

/** A gradient centred away from the light, so brightness gathers in a crescent on the near rim. */
private fun DrawScope.drawBody(c: Offset, rx: Float, ry: Float, r: Float, light: Offset, glow: Float) {
    val topLeft = Offset(c.x - rx, c.y - ry)
    val oval = Size(rx * 2, ry * 2)
    drawOval(Color.Black, topLeft, oval)
    drawOval(
        Brush.radialGradient(
            0f to Color.Transparent,
            0.60f to Color.Transparent,
            0.76f to Palette.Shade.copy(alpha = 0.30f * glow),
            0.90f to Palette.Glow.copy(alpha = 0.50f * glow),
            1f to Palette.Light.copy(alpha = 0.95f * glow),
            center = c - light * (r * 0.62f), radius = r * 1.64f,
        ),
        topLeft, oval,
    )
}

private fun DrawScope.drawEye(at: Offset, r: Float, pose: FacePose, glow: Float, line: Path) {
    val alpha = lerp(0.35f, 1f, glow)
    val width = r * lerp(0.135f, 0.15f, pose.wake)
    val height = r * lerp(0.25f, 0.29f, pose.wake) * pose.eyeOpen * (1f + 0.16f * pose.attend)

    val slit = width * 0.45f
    if (height > slit) {
        val halo = r * 0.30f
        drawCircle(
            Brush.radialGradient(
                listOf(Palette.Glow.copy(alpha = 0.22f * alpha * pose.eyeOpen), Color.Transparent),
                center = at, radius = halo,
            ),
            radius = halo, center = at,
        )
        drawRoundRect(
            Palette.Light.copy(alpha = alpha),
            topLeft = Offset(at.x - width / 2, at.y - height / 2),
            size = Size(width, height),
            cornerRadius = CornerRadius(minOf(width, height) / 2),
        )
    } else {
        // Closing: the last slit thins, widens and curves into a lash line, so the eye never jumps
        // between two shapes. The line hangs lower the deeper it sleeps.
        val shut = 1f - height / slit
        val stroke = lerp(slit, r * 0.042f, shut)
        val half = lerp((width - slit) / 2, r * 0.105f, shut)
        val sag = r * lerp(0.02f, 0.085f, pose.sleep) * shut
        line.apply {
            rewind()
            moveTo(at.x - half, at.y)
            quadraticTo(at.x, at.y + sag * 2, at.x + half, at.y)
        }
        drawPath(line, Palette.Light.copy(alpha = alpha), style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawMouth(at: Offset, r: Float, pose: FacePose, glow: Float, smile: Path) {
    val open = pose.mouth
    val half = r * lerp(lerp(0.075f, 0.045f, pose.sleep), 0.12f, pose.wake) * (1f - 0.5f * pose.ponder) * (1f - 0.15f * open)
    val curve = r * lerp(lerp(0.045f, 0.02f, pose.sleep), 0.095f, pose.wake) * (1f - 0.75f * pose.ponder)
    // The top lip is flat before the mouth is far open, or the two lips read as a row of teeth.
    val flat = (open / 0.25f).coerceIn(0f, 1f)
    val upper = curve * (1f - 0.95f * flat * flat * (3f - 2f * flat))
    smile.apply {
        rewind()
        moveTo(at.x - half, at.y)
        quadraticTo(at.x, at.y + upper * 2, at.x + half, at.y)
    }
    val color = Palette.Light.copy(alpha = lerp(0.28f, 0.85f, glow))
    val line = Stroke(r * 0.036f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    if (open < 0.01f) {
        drawPath(smile, color, style = line)
        return
    }
    // The lower lip drops away from the smile. Outline only, like the rest of it: the inside stays black.
    val lower = at.y + curve * 4 / 3 + r * 0.17f * open
    smile.cubicTo(at.x + half, lower, at.x - half, lower, at.x - half, at.y)
    smile.close()
    drawPath(smile, color, style = line)
}

/** Only when awake. */
private fun DrawScope.drawCheeks(at: Offset, r: Float, pose: FacePose, glow: Float) {
    if (pose.wake < 0.01f) return
    val size = r * 0.20f
    for (side in -1..1 step 2) {
        val cheek = at + Offset(side * r * 0.50f, r * 0.21f)
        drawCircle(
            Brush.radialGradient(
                listOf(Palette.Blush.copy(alpha = 0.38f * pose.wake * glow), Color.Transparent),
                center = cheek, radius = size,
            ),
            radius = size, center = cheek,
        )
    }
}

private const val EYE_GAP = 0.27f

/** Degrees. */
private const val TILT = 8f
