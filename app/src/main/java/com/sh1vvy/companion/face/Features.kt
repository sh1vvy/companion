package com.sh1vvy.companion.face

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
import com.sh1vvy.companion.face.Expression.*
import kotlin.math.cos
import kotlin.math.sin

private val ink = Color(0xfffffaff)
private val pen = Stroke(3.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)

internal fun DrawScope.features(
    path: Path, pearl: Brush, pink: Brush, p: FacePose, m: Mix, yawn: Float, intensity: Float,
) {
    val t = p.seconds
    val joy = m[Happy] + m[Celebrating]
    val stars = m[StarStruck]
    val love = m[Love]
    val dizzy = m[Dizzy]
    val wink = m[Wink]
    val worried = m[Concerned]
    val wide = m[Surprised]
    val pulse = sin(t * 5).toFloat()
    val special = joy + stars + love + dizzy
    val lift = -5f * (love + wide) + 5f * joy
    if (love > 0f) {
        val r = 19f + 2f * pulse
        glow(pink, 0f, 15f, 48f, 42f, love * .85f)
        heart(path, 0f, 15f, r, love * .27f, Color(0xffff72c3))
    }
    if (stars > 0f) {
        glow(pink, 72f, -28f, 28f, 30f, stars * .8f)
        heart(path, 72f, -28f, 13f + pulse, stars, Color(0xffffb9e5))
    }
    if (love + stars + m[Celebrating] > 0f) {
        for (i in 0..6) {
            val a = i * 2.4f
            val x = 45f * cos(a)
            val y = 32f * sin(a)
            val power = (.55f + .44f * sin(t * 4 + i * 1.7).toFloat()) * (love + stars + m[Celebrating])
            glow(pearl, x, y, 6f, 6f, power)
            drawCircle(ink, 1.3f, Offset(x, y), power.coerceIn(0f, 1f))
        }
    }
    for (side in -1..1 step 2) {
        val shut = if (side == 1) wink else 0f
        val regular = (1f - special - shut).coerceIn(0f, 1f)
        val at = Offset(side * (17f + wide * 2f + joy * 3f), lift)
        withTransform({
            translate(at.x, at.y)
            rotate(side * (18f * worried + 7f * p.sleep), Offset.Zero)
        }) {
            glow(pearl, 0f, 0f, 17f, 20f, intensity * (.3f + .32f * (stars + love)))
            glow(pearl, 0f, 0f, 8f, 13f, intensity * .42f)
            if (regular > 0f) {
                val open = p.eyeOpen.coerceIn(0f, 1f)
                val height = 3f + open * (13f + 7f * p.attend + 6f * wink - 6f * wide - 3f * worried)
                val width = 8f + 2f * wide + (1f - open) * (5f + 8f * p.sleep)
                val alpha = regular * intensity
                drawRoundRect(ink, Offset(-width / 2, -height / 2), Size(width, height),
                    CornerRadius(6f), alpha = alpha)
                if (p.sleep > 0f) {
                    path.rewind()
                    path.moveTo(-8f, 4f)
                    path.quadraticTo(0f, 11f, 8f, 4f)
                    drawPath(path, ink, alpha * p.sleep * (1f - open) * .42f, pen)
                }
            }
            if (joy > 0f) {
                path.rewind()
                path.moveTo(-8f, 3f)
                path.cubicTo(-7f, -7f, 6f, -7f, 8f, 3f)
                drawPath(path, ink, joy, pen)
            }
            if (shut > 0f) {
                path.rewind()
                path.moveTo(7f, -6f)
                path.quadraticTo(-1f, -4f, -7f, 1f)
                path.lineTo(7f, 5f)
                drawPath(path, ink, shut, pen)
            }
            if (love > 0f) heart(path, 0f, 0f, 8f + pulse * .6f, love, ink)
            if (stars > 0f) {
                val r = 11f + side + 1.1f * pulse
                path.rewind()
                path.moveTo(0f, -r)
                path.quadraticTo(2f, -3f, r, 0f)
                path.quadraticTo(3f, 2f, 0f, r)
                path.quadraticTo(-2f, 3f, -r, 0f)
                path.quadraticTo(-3f, -2f, 0f, -r)
                drawPath(path, ink, stars)
            }
            if (dizzy > 0f) {
                path.rewind()
                path.moveTo(0f, 0f)
                for (i in 1..64) {
                    val a = i * .19f + (t * 4).toFloat()
                    path.lineTo(side * .17f * i * cos(a), .17f * i * sin(a))
                }
                drawPath(path, ink, dizzy, Stroke(2.1f, cap = StrokeCap.Round))
            }
        }
    }
    val smile = (joy + wink + stars + worried + p.speaking).coerceIn(0f, 1f)
    if (smile > 0f) {
        val w = 6f + 2f * m[Celebrating] + p.mouth
        val y = 15f + lift * .6f
        val open = 10f * p.mouth + 9f * m[Celebrating] + 6f * stars
        glow(pearl, 0f, y, 15f, 13f, .34f * smile)
        path.rewind()
        path.moveTo(-w, y)
        path.quadraticTo(0f, y + 7f - 14f * worried - .65f * open, w, y)
        if (open > .01f) {
            path.cubicTo(w, y + 5f + open, -w, y + 5f + open, -w, y)
            drawPath(path, ink, smile)
        }
        drawPath(path, ink, smile, pen)
    }
    val dot = (wide + p.ponder + p.sleep * (1f - p.wake)).coerceIn(0f, 1f) * intensity
    if (dot > 0f) {
        val r = 1.9f + 1.6f * wide + 2.2f * yawn
        glow(pearl, 0f, 16f, 11f, 11f, dot * .4f)
        drawOval(ink, Offset(-r, 16f - r * 1.35f), Size(2f * r, 2.7f * r), dot)
    }
}

private fun DrawScope.heart(path: Path, x: Float, y: Float, r: Float, alpha: Float, color: Color) {
    withTransform({
        translate(x, y)
        scale(r, r, Offset.Zero)
    }) {
        path.rewind()
        path.moveTo(0f, .91f)
        path.cubicTo(-2f, -.43f, -.54f, -1.32f, 0f, -.61f)
        path.cubicTo(.54f, -1.32f, 2f, -.43f, 0f, .91f)
        drawPath(path, color, alpha)
    }
}
