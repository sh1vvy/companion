package com.sh1vvy.companion.cards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.InterTight
import com.sh1vvy.companion.R
import com.sh1vvy.companion.Scheme
import com.sh1vvy.companion.SpaceGrotesk
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

/** The one accent: a single word per screen goes this red, OnePlus-style. Everything else is cream on black. */
internal val WordAccent = Color(0xFFEB0028)

/**
 * A card as words over the whole landscape screen: no panel, no box, just big type scattered with intent, one red
 * word, icons set inside the lines. Stateless. Muse sits in the bottom-right seat (placed by the standby layout)
 * and the corner clock in the top right.
 *
 * @param reveal 0 to 1 as it flows in; pieces rise one after another. Read while drawing.
 * @param ink how strongly it's lit, 0 to 1; read while drawing
 * @param clock what sits in the corner clock seat, given the seat's bounds
 */
@Composable
fun WordScreen(
    card: Card,
    now: ZonedDateTime,
    nowMs: Long,
    h24: Boolean,
    time: String,
    reveal: () -> Float,
    ink: () -> Float,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    slide: () -> Float = { 0f },
    drop: () -> Float = { 0f },
    onAction: (CardAction) -> Unit = {},
    onClose: () -> Unit = {},
    clock: @Composable (Modifier) -> Unit = { CornerClock(time, it) },
) {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val locale = configuration.locales[0]
    val say = remember(resources, configuration) { Say { id, args -> resources.getString(id, *args) } }
    val words = composeWords(card, now, nowMs, h24, locale, say)
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val density = LocalDensity.current
    val closeLabel = stringResource(R.string.card_close)
    val pane = stringResource((card as? Brief)?.labelRes ?: card.kind.label)
    BoxWithConstraints(
        modifier.fillMaxSize().then(
            if (!active) Modifier.clearAndSetSemantics {} else Modifier.semantics {
                paneTitle = pane
                isTraversalGroup = true
                traversalIndex = 1f
                customActions = listOf(CustomAccessibilityAction(closeLabel) { onClose(); true })
            },
        ),
    ) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val fitted = remember(words, w, h, density) { words.pieces.map { fit(it, measurer, w, h, density) } }
        // The words follow a swipe and fade with it; the clock seat stays put.
        val moving = Modifier.graphicsLayer {
            val x = slide()
            val y = drop()
            translationX = x
            translationY = y
            val fade = (1f - abs(x) / (size.width * 0.6f)).coerceIn(0f, 1f) * (1f - y / (size.height * 0.8f)).coerceIn(0f, 1f)
            alpha = fade * ink()
        }
        Box(moving.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = words.pieces.joinToString(". ") { it.text.trim() } }) {
                fitted.forEachIndexed { index, f -> drawPiece(f, rise(reveal(), index)) }
            }
            val zone = words.actionZone
            if (zone != null) with(density) {
                Row(
                    Modifier.offset(x = (zone.left * w).toDp(), y = (zone.top * h).toDp()).width((zone.width * w).toDp())
                        .graphicsLayer { alpha = rise(reveal(), fitted.size) },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    val label = TextStyle(
                        fontFamily = SpaceGrotesk, fontWeight = FontWeight.Medium, color = Scheme.onSurface,
                        fontSize = (h * 0.047f).toSp(), letterSpacing = 0.12.em,
                    )
                    words.status?.let { BasicText(it.uppercase(locale), Modifier.padding(vertical = 14.dp), style = label.copy(color = Scheme.onSurfaceVariant), maxLines = 1) }
                    words.actions.forEach { a ->
                        Box(
                            Modifier.heightIn(min = 48.dp).pressable(a.spoken) { onAction(a.action) }.padding(end = 14.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicText(a.label.uppercase(locale), Modifier.clearAndSetSemantics {}, style = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        with(density) {
            clock(
                Modifier.offset(x = (ClockSeat.left * w).toDp(), y = (ClockSeat.top * h).toDp())
                    .width((ClockSeat.width * w).toDp()),
            )
        }
    }
}

/**
 * The corner clock seat: a placeholder the clock design drops into. It keeps the time on screen in the words'
 * own face, set flush right on the seat's top edge.
 */
@Composable
fun CornerClock(time: String, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.TopEnd) {
        val size = with(density) { minOf(maxWidth.toPx() * 0.3f, 34.dp.toPx()).toSp() }
        BasicText(
            time,
            style = TextStyle(
                fontFamily = InterTight, fontWeight = FontWeight.Normal, fontSize = size, color = Scheme.onSurfaceVariant,
                letterSpacing = (-0.02).em, textAlign = TextAlign.End, fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
    }
}

/** A piece fitted into its zone: its text, where its box goes, and the icons' squares within it. */
internal class Fitted(val piece: Piece, val layout: TextLayoutResult, val topLeft: Offset, val icons: List<Pair<WordIcon, Rect>>, val iconColor: Color)

private fun rise(reveal: Float, order: Int): Float {
    val p = ((reveal - order * 0.07f) / (1f - 5 * 0.07f)).coerceIn(0f, 1f)
    return 1f - (1f - p) * (1f - p) * (1f - p)
}

private fun DrawScope.drawPiece(f: Fitted, shown: Float) {
    if (shown <= 0f) return
    translate(f.topLeft.x, f.topLeft.y + lerp(14.dp.toPx(), 0f, shown)) {
        drawText(f.layout, alpha = shown)
        f.icons.forEach { (icon, rect) -> drawWordIcon(icon, rect, f.iconColor.copy(alpha = f.iconColor.alpha * shown)) }
    }
}

private const val INTER_CAP = 0.727f
private const val GROTESK_CAP = 0.7f
private const val ICON = "￼"

private fun styleOf(voice: Voice, px: Float, density: Density, end: Boolean): TextStyle = with(density) {
    // Balanced breaks, so a wrapped line never leaves one word hanging.
    val base = TextStyle(fontSize = px.toSp(), textAlign = if (end) TextAlign.End else TextAlign.Start, fontFeatureSettings = "tnum", lineBreak = LineBreak.Heading)
    when (voice) {
        Voice.Loud -> base.copy(fontFamily = InterTight, fontWeight = FontWeight.Medium, color = Scheme.onSurface, letterSpacing = (-0.035).em, lineHeight = 0.98.em)
        Voice.Quiet -> base.copy(fontFamily = InterTight, fontWeight = FontWeight.Light, color = Scheme.onSurfaceVariant, letterSpacing = (-0.015).em, lineHeight = 1.08.em)
        Voice.Label -> base.copy(fontFamily = SpaceGrotesk, fontWeight = FontWeight.Medium, color = Scheme.onSurfaceVariant, letterSpacing = 0.12.em)
    }
}

private fun annotated(piece: Piece): Pair<AnnotatedString, List<AnnotatedString.Range<Placeholder>>> {
    val holders = mutableListOf<AnnotatedString.Range<Placeholder>>()
    val cap = if (piece.voice == Voice.Label) GROTESK_CAP else INTER_CAP
    val text = buildAnnotatedString {
        piece.bits.forEach { bit ->
            if (bit.icon != null) {
                holders += AnnotatedString.Range(Placeholder((cap * 1.08f).em, cap.em, PlaceholderVerticalAlign.AboveBaseline), length, length + 1)
                append(ICON)
            } else {
                val color = when {
                    bit.accent -> WordAccent
                    bit.quiet -> Scheme.onSurfaceVariant
                    else -> Color.Unspecified
                }
                withStyle(SpanStyle(color = color)) { append(bit.text) }
            }
        }
    }
    return text to holders
}

/**
 * The largest size, up to the piece's own, at which it fits its zone: within its lines, never breaking inside a
 * word, and with its ink (cap line to last baseline) inside the zone's height.
 */
internal fun fit(piece: Piece, measurer: TextMeasurer, w: Float, h: Float, density: Density): Fitted {
    val (text, holders) = annotated(piece)
    val zoneW = (piece.zone.width * w).roundToInt().coerceAtLeast(1)
    val zoneH = piece.zone.height * h
    val cap = if (piece.voice == Voice.Label) GROTESK_CAP else INTER_CAP
    fun measure(px: Float) = measurer.measure(
        text, styleOf(piece.voice, px, density, piece.anchor.end), TextOverflow.Clip, softWrap = piece.lines > 1,
        maxLines = piece.lines, placeholders = holders, constraints = Constraints(maxWidth = zoneW), density = density,
    )
    fun fits(r: TextLayoutResult, px: Float): Boolean {
        if (r.hasVisualOverflow || r.lineCount > piece.lines) return false
        for (i in 0 until r.lineCount) {
            if (r.getLineRight(i) - r.getLineLeft(i) > zoneW + 0.5f) return false
            val end = r.getLineEnd(i)
            if (end < text.length && !text[end - 1].isWhitespace() && !text[end].isWhitespace()) return false
        }
        val inkTop = r.getLineBaseline(0) - cap * px
        return r.getLineBaseline(r.lineCount - 1) - inkTop <= zoneH
    }
    var hi = piece.size * h
    var px = hi
    var best = measure(hi)
    if (!fits(best, hi)) {
        var lo = 6f * density.density
        px = lo
        best = measure(lo)
        repeat(10) {
            val mid = (lo + hi) / 2
            val r = measure(mid)
            if (fits(r, mid)) { lo = mid; px = mid; best = r } else hi = mid
        }
    }
    val inkTop = best.getLineBaseline(0) - cap * px
    val x = if (piece.anchor.end) piece.zone.right * w - best.size.width else piece.zone.left * w - opticalLeft(text, px)
    val y = if (piece.anchor.top) piece.zone.top * h - inkTop else piece.zone.bottom * h - best.getLineBaseline(best.lineCount - 1)
    val icons = holders.mapIndexedNotNull { i, range ->
        val rect = best.placeholderRects.getOrNull(i) ?: return@mapIndexedNotNull null
        val icon = piece.bits.filter { it.icon != null }[i].icon!!
        // A square at cap height on the baseline, centred in its slot.
        val side = rect.height
        icon to Rect(Offset(rect.left + (rect.width - side) / 2, rect.top), Size(side, side))
    }
    val iconColor = if (piece.bits.any { it.icon == null && it.accent } && piece.voice == Voice.Label) WordAccent else Scheme.onSurfaceVariant
    return Fitted(piece, best, Offset(x, y), icons, iconColor)
}

/** Big round or diagonal letters sit a little inside their box; pull them back so the ink meets the margin. */
private fun opticalLeft(text: AnnotatedString, px: Float): Float = when (text.text.firstOrNull()) {
    null -> 0f
    'O', 'C', 'G', 'Q', 'o', 'c', 'e', 'a', 'd', 'g', 'q', 'S', 's' -> px * 0.04f
    'T', 'V', 'W', 'Y', 'A' -> px * 0.01f
    '￼' -> 0f
    else -> px * 0.065f
}

// ───────── icons: one solid set on a 24-unit square, sharp-cornered where it can be ─────────

private val cloudPath = path("M6.4 24C2.9 24 0 21.3 0 17.9c0-3 2.3-5.6 5.3-6C6.3 7.1 9.9 3.6 14.2 3.6c4.6 0 8.4 3.6 8.6 8.1A6.2 6.2 0 0 1 24 15.4V18a6 6 0 0 1-6 6Z")
private val highCloud = path("M6.4 16C2.9 16 0 13.3 0 9.9c0-3 2.3-5.6 5.3-6C6.3 1.5 9.9-1 14.2-1c4.6 0 8.4 3.2 8.6 7.7A5 5 0 0 1 24 10v.4a5.6 5.6 0 0 1-5.6 5.6Z")
private val drops = path("M5 18.5h2.4L5.8 24H3.4zm7 0h2.4L12.8 24h-2.4zm7 0h2.4L19.8 24h-2.4z")
private val bolt = path("M13 15.5h5l-6 8.5 1.2-5.6H9l4.6-6.4Z")
private val thermometer = path("M12 0a3.6 3.6 0 0 1 3.6 3.6v10.3a6 6 0 1 1-7.2 0V3.6A3.6 3.6 0 0 1 12 0Zm-1.2 6v10.1a2.9 2.9 0 1 0 2.4 0V6Z").apply { fillType = PathFillType.EvenOdd }
private val calendar = path(
    "M5.2 0h2.6v2.5H5.2zM16.2 0h2.6v2.5h-2.6zM0 2.5h24V24H0ZM2.6 9.2v12.2h18.8V9.2ZM6 12.4h3v3H6zm4.5 0h3v3h-3zm4.5 0h3v3h-3zM6 17h3v3H6zm4.5 0h3v3h-3z",
).apply { fillType = PathFillType.EvenOdd }
private val bell = path("M12 0c-4.2 0-7.2 3.2-7.2 7.6v6.2L2 17.6V19.5h20v-1.9l-2.8-3.8V7.6C19.2 3.2 16.2 0 12 0Zm-3.2 21h6.4a3.2 3.2 0 0 1-6.4 0Z")
private val note = path("M0 1h24v17H11l-6 5.5V18H0Z")
private val moon = Path().apply {
    op(Path().apply { addOval(Rect(0f, 0f, 24f, 24f)) }, Path().apply { addOval(Rect(7.5f, -4f, 29.5f, 18f)) }, PathOperation.Difference)
}

private fun path(d: String) = PathParser().parsePathString(d).toPath()

internal fun DrawScope.drawWordIcon(icon: WordIcon, rect: Rect, color: Color) {
    withTransform({
        translate(rect.left, rect.top)
        scale(rect.width / 24f, rect.height / 24f, Offset.Zero)
    }) {
        when (icon) {
            WordIcon.Sun -> sun(Offset(12f, 12f), 5.2f, 3.2f, color)
            WordIcon.Partly -> {
                sun(Offset(16.5f, 7.5f), 3.6f, 2.2f, color)
                withTransform({ translate(0f, 4f); scale(0.82f, 0.82f, Offset(0f, 24f)) }) {
                    drawPath(cloudPath, Color.Black, style = Stroke(4f))
                    drawPath(cloudPath, color)
                }
            }
            WordIcon.Sunrise -> {
                drawRect(color, Offset(0f, 21f), Size(24f, 3f))
                drawArc(color, 180f, 180f, true, Offset(5.5f, 11.5f), Size(13f, 13f))
                for (a in listOf(-60f, 0f, 60f)) rotate(a, Offset(12f, 18f)) { drawRect(color, Offset(10.9f, 2f), Size(2.2f, 5f)) }
                drawRect(color, Offset(0f, 15.8f), Size(3.6f, 2.2f))
                drawRect(color, Offset(20.4f, 15.8f), Size(3.6f, 2.2f))
            }
            WordIcon.Moon -> drawPath(moon, color)
            WordIcon.Cloud -> drawPath(cloudPath, color)
            WordIcon.Rain -> { drawPath(highCloud, color); drawPath(drops, color) }
            WordIcon.Snow -> {
                drawPath(highCloud, color)
                for (x in listOf(3.5f, 10.8f, 18.1f)) drawRect(color, Offset(x, 19.4f), Size(2.6f, 2.6f))
            }
            WordIcon.Storm -> {
                drawPath(highCloud, color)
                drawPath(bolt, Color.Black, style = Stroke(3f))
                drawPath(bolt, color)
            }
            WordIcon.Fog -> {
                drawRect(color, Offset(0f, 4f), Size(24f, 3.2f))
                drawRect(color, Offset(4f, 11.4f), Size(20f, 3.2f))
                drawRect(color, Offset(0f, 18.8f), Size(17f, 3.2f))
            }
            WordIcon.Thermometer -> drawPath(thermometer, color)
            WordIcon.Calendar -> drawPath(calendar, color)
            WordIcon.Music -> {
                drawRect(color, Offset(0f, 9f), Size(4f, 15f))
                drawRect(color, Offset(6.7f, 2f), Size(4f, 22f))
                drawRect(color, Offset(13.3f, 12f), Size(4f, 12f))
                drawRect(color, Offset(20f, 6f), Size(4f, 18f))
            }
            WordIcon.Bell -> drawPath(bell, color)
            WordIcon.Note -> drawPath(note, color)
        }
    }
}

private fun DrawScope.sun(c: Offset, r: Float, ray: Float, color: Color) {
    drawCircle(color, r, c)
    for (i in 0 until 8) rotate(i * 45f, c) {
        drawRect(color, Offset(c.x - 1.1f, c.y - r - 1.6f - ray), Size(2.2f, ray))
    }
}
