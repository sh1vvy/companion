package com.sh1vvy.companion.cards

import com.sh1vvy.companion.Scheme
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Line icons on a 24 grid, drawn in whatever colour they're given. */
enum class Glyph(internal val d: String, internal val filled: Boolean = false, internal val wide: Boolean = false) {
    Moon("M21 14A9 9 0 0 1 10 3a9.5 9.5 0 1 0 11 11Z"),
    Sun("M7 12a5 5 0 1 0 10 0 5 5 0 1 0-10 0M12 1v2m0 18v2M1 12h2m18 0h2M4 4l2 2m12 12 2 2M4 20l2-2M18 6l2-2"),
    Calendar("M3 5h18v16H3zM3 10h18M8 3v4m8-4v4"),
    Alarm("M4 13a8 8 0 1 0 16 0 8 8 0 1 0-16 0M12 9v4l3 2M3 6l3-3m12 0 3 3M7 20l-1 2m11-2 1 2"),
    Music("M0 4l4-4 4 4-4 4zm8 0 4-4 4 4-4 4zm8 0 4-4 4 4-4 4zM8 12l4-4 4 4-4 4z", filled = true, wide = true),
    Bell("M4 18h16l-2-4V9a6 6 0 0 0-12 0v5zM10 21h4"),
    Parcel("M2 7l10-5 10 5v10l-10 5-10-5zM2 7l10 5 10-5M12 12v10M7 5l10 5"),
    Ticket("M2 7a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v2.5a2.5 2.5 0 0 0 0 5V17a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-2.5a2.5 2.5 0 0 0 0-5zM15 5.5v2m0 3.5v2m0 3.5v2"),
    Message("M3 4h18v13H9l-5 4v-4H3zM8 9h8M8 13h5"),
    /** An open notebook, a ribbon down its middle. */
    Notebook("M2 5c3-1 7-1 10 1v15c-3-2-7-2-10-1zM22 5c-3-1-7-1-10 1v15c3-2 7-2 10-1zM5 9h4m-4 3h4m6-3h4m-4 3h4"),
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
        CardKind.Movie -> Glyph.Ticket
        CardKind.Journal -> Glyph.Notebook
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
private val SunGlow = Scheme.onSurface
private val SunHalo = Scheme.onSurfaceVariant
private val SunDisc = Scheme.onSurface
private val HillLine = Scheme.onSurfaceVariant

/**
 * The upper poster section of a retro cinema ticket stub on true black: fine lamplight linework, subtle
 * projector-beam glow and art-deco arcs, with semicircular side cutouts ready to meet [ticketStubFrame].
 */
internal fun Modifier.ticketPosterFrame(unit: Dp, hasStub: Boolean): Modifier = drawBehind {
    val w = size.width
    val h = size.height
    val r = (unit * 3.2f).toPx().coerceAtMost(minOf(w, h) * 0.25f)
    val notch = (unit * 2.6f).toPx().coerceAtMost(h * 0.34f)
    val stroke = 1.15.dp.toPx()

    val outline = Path().apply {
        if (hasStub) {
            // Left upper notch -> left edge -> top corners -> right edge -> right upper notch.
            arcTo(Rect(-notch, h - notch, notch, h + notch), 0f, -90f, true)
            lineTo(0f, r)
            arcTo(Rect(0f, 0f, r * 2f, r * 2f), 180f, 90f, false)
            lineTo(w - r, 0f)
            arcTo(Rect(w - r * 2f, 0f, w, r * 2f), 270f, 90f, false)
            lineTo(w, h - notch)
            arcTo(Rect(w - notch, h - notch, w + notch, h + notch), 270f, -90f, false)
        } else {
            val mid = h / 2f
            moveTo(0f, r)
            arcTo(Rect(0f, 0f, r * 2f, r * 2f), 180f, 90f, false)
            lineTo(w - r, 0f)
            arcTo(Rect(w - r * 2f, 0f, w, r * 2f), 270f, 90f, false)
            lineTo(w, mid - notch)
            arcTo(Rect(w - notch, mid - notch, w + notch, mid + notch), 270f, -180f, false)
            lineTo(w, h - r)
            arcTo(Rect(w - r * 2f, h - r * 2f, w, h), 0f, 90f, false)
            lineTo(r, h)
            arcTo(Rect(0f, h - r * 2f, r * 2f, h), 90f, 90f, false)
            lineTo(0f, mid + notch)
            arcTo(Rect(-notch, mid - notch, notch, mid + notch), 90f, -180f, false)
            close()
        }
    }
    val clip = Path().apply {
        addPath(outline)
        if (hasStub) close()
    }
    clipPath(clip) {
        val beam = Offset(w * 0.84f, h * 0.14f)
        val halo = w * 0.54f
        drawCircle(
            Brush.radialGradient(listOf(SunGlow.copy(alpha = 0.16f), SunHalo.copy(alpha = 0f)), beam, halo),
            halo, beam,
        )
        // Fine art-deco marquee arcs on black: keeps lit pixels minimal while giving poster depth.
        for (i in 0..2) {
            drawCircle(
                HillLine.copy(alpha = 0.22f - i * 0.055f),
                radius = w * (0.17f + i * 0.11f),
                center = beam,
                style = Stroke(0.75.dp.toPx()),
            )
        }
        // Inset hairline border along the poster panel, keeping clear of the side notches.
        val inset = (unit * 1.9f).toPx()
        val ir = (r - inset * 0.6f).coerceAtLeast(2f)
        val inner = Path().apply {
            if (hasStub) {
                val bottom = (h - notch - inset * 0.5f).coerceAtLeast(inset + ir)
                moveTo(inset, bottom)
                lineTo(inset, inset + ir)
                arcTo(Rect(inset, inset, inset + ir * 2f, inset + ir * 2f), 180f, 90f, false)
                lineTo(w - inset - ir, inset)
                arcTo(Rect(w - inset - ir * 2f, inset, w - inset, inset + ir * 2f), 270f, 90f, false)
                lineTo(w - inset, bottom)
            } else {
                val mid = h / 2f
                val upper = (mid - notch - inset * 0.5f).coerceAtLeast(inset + ir)
                val lower = (mid + notch + inset * 0.5f).coerceAtMost(h - inset - ir)
                // Upper inner frame
                moveTo(inset, upper)
                lineTo(inset, inset + ir)
                arcTo(Rect(inset, inset, inset + ir * 2f, inset + ir * 2f), 180f, 90f, false)
                lineTo(w - inset - ir, inset)
                arcTo(Rect(w - inset - ir * 2f, inset, w - inset, inset + ir * 2f), 270f, 90f, false)
                lineTo(w - inset, upper)
                // Lower inner frame
                moveTo(w - inset, lower)
                lineTo(w - inset, h - inset - ir)
                arcTo(Rect(w - inset - ir * 2f, h - inset - ir * 2f, w - inset, h - inset), 0f, 90f, false)
                lineTo(inset + ir, h - inset)
                arcTo(Rect(inset, h - inset - ir * 2f, inset + ir * 2f, h - inset), 90f, 90f, false)
                lineTo(inset, lower)
            }
        }
        drawPath(inner, HillLine.copy(alpha = 0.22f), style = Stroke(0.75.dp.toPx(), cap = StrokeCap.Round))
    }
    drawPath(outline, TicketEdge, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** The lower tear-off stub matching [ticketPosterFrame], with a dashed perforation along its top edge. */
internal fun Modifier.ticketStubFrame(unit: Dp): Modifier = drawBehind {
    val w = size.width
    val h = size.height
    val r = (unit * 3.2f).toPx().coerceAtMost(minOf(w, h) * 0.35f)
    val notch = (unit * 2.6f).toPx().coerceAtMost(h * 0.42f)
    val stroke = 1.15.dp.toPx()

    val gap = (unit * 1.8f).toPx()
    val dash = 4.dp.toPx()
    drawLine(
        color = TicketPerf,
        start = Offset(notch + gap, 0f),
        end = Offset(w - notch - gap, 0f),
        strokeWidth = 0.9.dp.toPx(),
        cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
    )
    val outline = Path().apply {
        arcTo(Rect(w - notch, -notch, w + notch, notch), 180f, -90f, true)
        lineTo(w, h - r)
        arcTo(Rect(w - r * 2f, h - r * 2f, w, h), 0f, 90f, false)
        lineTo(r, h)
        arcTo(Rect(0f, h - r * 2f, r * 2f, h), 90f, 90f, false)
        lineTo(0f, notch)
        arcTo(Rect(-notch, -notch, notch, notch), 90f, -90f, false)
    }
    drawPath(outline, TicketEdge, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Subtle linework motifs etched onto true black inside [retroCardFrame]; lit pixels stay minimal. */
internal enum class RetroMotif { Plain, Vinyl, Planner, Dispatch, Note }

/**
 * Shared retro desk-card frame on true black: warm lamplight hairline border, soft top-right lamp glow,
 * delicate inset hairline, and an optional domain-specific geometric motif.
 */
internal fun Modifier.retroCardFrame(unit: Dp, motif: RetroMotif = RetroMotif.Plain): Modifier = drawBehind {
    val w = size.width
    val h = size.height
    val r = (unit * 3.2f).toPx().coerceAtMost(minOf(w, h) * 0.22f)
    val stroke = 1.15.dp.toPx()
    val outline = Path().apply {
        addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(r, r)))
    }
    clipPath(outline) {
        val beam = Offset(w * 0.86f, h * 0.12f)
        val halo = w * 0.52f
        drawCircle(
            Brush.radialGradient(listOf(SunGlow.copy(alpha = 0.13f), SunHalo.copy(alpha = 0f)), beam, halo),
            halo, beam,
        )
        val inset = (unit * 1.8f).toPx()
        val ir = (r - inset * 0.6f).coerceAtLeast(2f)
        val inner = Path().apply {
            addRoundRect(RoundRect(inset, inset, w - inset, h - inset, CornerRadius(ir, ir)))
        }
        drawPath(inner, HillLine.copy(alpha = 0.18f), style = Stroke(0.75.dp.toPx()))

        when (motif) {
            RetroMotif.Plain -> Unit
            RetroMotif.Vinyl -> {
                val center = Offset(w * 0.88f, h * 0.18f)
                for (i in 0..2) {
                    drawCircle(
                        HillLine.copy(alpha = 0.21f - i * 0.05f),
                        radius = w * (0.14f + i * 0.09f),
                        center = center,
                        style = Stroke(0.75.dp.toPx()),
                    )
                }
            }
            RetroMotif.Planner -> {
                val tickH = (unit * 1.6f).toPx()
                for (f in floatArrayOf(0.22f, 0.40f, 0.60f, 0.78f)) {
                    val x = w * f
                    drawLine(
                        HillLine.copy(alpha = 0.36f),
                        Offset(x, inset - tickH * 0.35f),
                        Offset(x, inset + tickH * 0.65f),
                        strokeWidth = 0.9.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
            RetroMotif.Dispatch -> {
                val right = w - inset - (unit * 2.2f).toPx()
                val top = inset + (unit * 2.4f).toPx()
                val len = (unit * 5.4f).toPx()
                val gap = (unit * 1.6f).toPx()
                drawLine(HillLine.copy(alpha = 0.32f), Offset(right - len, top), Offset(right, top), 0.85.dp.toPx(), StrokeCap.Round)
                drawLine(HillLine.copy(alpha = 0.20f), Offset(right - len * 0.65f, top + gap), Offset(right, top + gap), 0.85.dp.toPx(), StrokeCap.Round)
            }
            RetroMotif.Note -> {
                val corner = (unit * 3.2f).toPx()
                val x = w - inset - (unit * 2.0f).toPx()
                val y = inset + (unit * 2.0f).toPx()
                drawLine(HillLine.copy(alpha = 0.28f), Offset(x - corner, y), Offset(x, y), 0.85.dp.toPx(), StrokeCap.Round)
                drawLine(HillLine.copy(alpha = 0.28f), Offset(x, y), Offset(x, y + corner), 0.85.dp.toPx(), StrokeCap.Round)
            }
        }
    }
    drawPath(outline, CardEdge, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Fine horizontal divider inside a retro card, solid or ticket-perforation dashed. */
@Composable
internal fun RetroDivider(modifier: Modifier = Modifier, dashed: Boolean = false) {
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        val dash = 4.dp.toPx()
        drawLine(
            color = if (dashed) CardPerf else HillLine.copy(alpha = 0.26f),
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = 0.9.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(dash, dash)) else null,
        )
    }
}

private val CardEdge = Scheme.outline.copy(alpha = 0.72f)
private val CardPerf = Scheme.outline.copy(alpha = 0.46f)
private val TicketEdge = CardEdge
private val TicketPerf = CardPerf
