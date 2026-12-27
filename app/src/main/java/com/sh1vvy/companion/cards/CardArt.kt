package com.sh1vvy.companion.cards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp

/** Line icons on a 24 grid, drawn in whatever colour they're given. */
enum class Glyph(internal val d: String, internal val filled: Boolean = false, internal val wide: Boolean = false) {
    Moon("M21 14A9 9 0 0 1 10 3a9.5 9.5 0 1 0 11 11Z"),
    Sun("M7 12a5 5 0 1 0 10 0 5 5 0 1 0-10 0M12 1v2m0 18v2M1 12h2m18 0h2M4 4l2 2m12 12 2 2M4 20l2-2M18 6l2-2"),
    Calendar("M3 5h18v16H3zM3 10h18M8 3v4m8-4v4"),
    Alarm("M4 13a8 8 0 1 0 16 0 8 8 0 1 0-16 0M12 9v4l3 2M3 6l3-3m12 0 3 3M7 20l-1 2m11-2 1 2"),
    Music("M0 4l4-4 4 4-4 4zm8 0 4-4 4 4-4 4zm8 0 4-4 4 4-4 4zM8 12l4-4 4 4-4 4z", filled = true, wide = true),
    Bell("M4 18h16l-2-4V9a6 6 0 0 0-12 0v5zM10 21h4"),
    Parcel("M2 7l10-5 10 5v10l-10 5-10-5zM2 7l10 5 10-5M12 12v10M7 5l10 5"),
    Message("M3 4h18v13H9l-5 4v-4H3zM8 9h8M8 13h5"),
    Close("M6 6l12 12M18 6 6 18"),
    /** A handset, earpiece up and to the left. Turned 135° it hangs up. */
    Phone("M5.5 3.5h3.2l1.8 4.6-2.3 1.5a11.5 11.5 0 0 0 6.2 6.2l1.5-2.3 4.6 1.8v3.2a2 2 0 0 1-2.2 2A17 17 0 0 1 3.5 5.7a2 2 0 0 1 2-2.2z"),
}

val CardKind.glyph: Glyph
    get() = when (this) {
        CardKind.Weather -> Glyph.Sun
        CardKind.Today -> Glyph.Calendar
        CardKind.Alarm -> Glyph.Alarm
        CardKind.Playback -> Glyph.Music
        CardKind.Reminder -> Glyph.Bell
        CardKind.Delivery -> Glyph.Parcel
        CardKind.Generic -> Glyph.Message
    }

@Composable
fun GlyphIcon(glyph: Glyph, size: Dp, color: Color, modifier: Modifier = Modifier) {
    val path = remember(glyph) { PathParser().parsePathString(glyph.d).toPath() }
    Canvas(modifier.size(size)) {
        // The music mark sits on a 24 by 16 grid, centred in the same square.
        val k = this.size.width / 24f
        val top = if (glyph.wide) (this.size.height - 16f * k) / 2f else 0f
        translate(0f, top) {
            scale(k, k, Offset.Zero) {
                drawPath(
                    path, color,
                    style = if (glyph.filled) Fill else Stroke(1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

/**
 * A low sun over layered hills, drawn as fine lines on black: lit pixels are few and thin. [height] runs 0 to 1,
 * so the sun can sit lower in the evening.
 */
@Composable
fun SunOverHills(modifier: Modifier = Modifier, height: Float = 0.5f) {
    val hills = remember {
        List(HILLS) { j ->
            Path().apply {
                val y0 = 67f + j * 3; val cy = 41f + j * 4; val y1 = 75f + j * 2; val y2 = 44f + j * 4
                moveTo(0f, y0)
                quadraticTo(60f, cy, 141f, y1)
                // SVG's T: the control point mirrored through the last point.
                quadraticTo(282f - 60f, 2 * y1 - cy, 300f, y2)
                lineTo(300f, 120f); lineTo(0f, 120f); close()
            }
        }
    }
    Canvas(modifier.fillMaxWidth().aspectRatio(300f / 115f)) {
        val k = size.width / 300f
        scale(k, k, Offset.Zero) {
            val sun = Offset(192f, 92f - 56f * height.coerceIn(0f, 1f))
            drawCircle(
                Brush.radialGradient(listOf(SunGlow.copy(alpha = 0.5f), SunHalo.copy(alpha = 0f)), sun, 65f),
                65f, sun,
            )
            drawCircle(SunDisc, 27f, sun)
            hills.forEachIndexed { j, path ->
                drawPath(path, Color.Black)
                drawPath(path, HillLine.copy(alpha = 0.78f - j * 0.042f), style = Stroke(0.95f))
            }
        }
    }
}

private const val HILLS = 18
private val SunGlow = Color(0xFFFFB45A)
private val SunHalo = Color(0xFFFF8622)
private val SunDisc = Color(0xFFFFCE85)
private val HillLine = Color(0xFFE19B55)
