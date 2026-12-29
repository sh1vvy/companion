package com.sh1vvy.companion.cards

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import android.content.res.Configuration
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import com.sh1vvy.companion.clocks.MONO_CAP
import com.sh1vvy.companion.clocks.INTER_CAP
import com.sh1vvy.companion.standby.SmallClock
import com.sh1vvy.companion.standby.HearthLine
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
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
import com.sh1vvy.companion.clocks.GeistMono
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A card over the whole screen: big words, a line of characters, one red thing. No panel, no box, no icons.
 * Stateless. Muse is placed by the standby layout, and the time sits in the top corner.
 *
 * @param reveal 0 to 1 as it flows in; pieces rise one after another. Read while drawing.
 * @param ink how strongly it's lit, 0 to 1; read while drawing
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
    page: Int = 0,
    onPages: (Int) -> Unit = {},
) {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val locale = configuration.locales[0]
    val tall = configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
    val say = remember(resources, configuration) { Say { id, args -> resources.getString(id, *args) } }
    val words = composeWords(card, now, nowMs, h24, locale, say, tall, page)
    SideEffect { onPages(words.pages) }
    // Turning a page brings in only what's new; the title and whatever else stays doesn't blink.
    val turning = remember(card.id) { Animatable(1f) }
    val before = remember(card.id) { arrayOf(emptySet<Piece>(), words.pieces.toSet()) }
    val pages = remember(card.id) { intArrayOf(page) }
    if (pages[0] != page) {
        pages[0] = page
        before[0] = before[1]
    }
    before[1] = words.pieces.toSet()
    LaunchedEffect(page) {
        if (before[0].isEmpty()) return@LaunchedEffect
        turning.snapTo(0f)
        turning.animateTo(1f, tween(TURN_MS))
    }
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val density = LocalDensity.current
    val closeLabel = stringResource(R.string.card_close)
    val pane = stringResource((card as? Brief)?.labelRes ?: card.kind.label)
    val frame = remember(tall) { Frame(tall) }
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
        val fitted = remember(words.pieces, w, h, density) { words.pieces.map { fit(it, measurer, w, h, density) }.level(measurer, w, h, density).stacked(h) }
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
            val spoken = words.pieces.map { it.spoken ?: it.text.trim().replace("\n", ", ") }.filter { it.isNotEmpty() }.joinToString(". ")
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = spoken }) {
                fitted.forEachIndexed { index, f -> drawPiece(f, rise(reveal(), index) * if (turning.value == 1f || words.pieces[index] in before[0]) 1f else rise(turning.value, index % 6)) }
            }
            words.track?.let { TrackLine(it, measurer, w, h, { rise(reveal(), 2) }) { at -> onAction(CardAction.Seek(at)) } }
            if (words.actions.isNotEmpty() || words.status != null) with(density) {
                val size = (if (tall) 27.dp else 25.dp).toSp()
                val style = TextStyle(fontFamily = InterTight, fontWeight = FontWeight.Medium, fontSize = size, letterSpacing = (-0.03).em, color = Scheme.onSurface)
                Row(
                    Modifier.offset(x = (frame.left * w).toDp(), y = (frame.actionY * h).toDp() - 24.dp).width(((frame.right - frame.left) * w).toDp()).height(48.dp)
                        .graphicsLayer { alpha = rise(reveal(), 4) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    words.status?.let { BasicText(it, style = style.copy(color = Scheme.onSurfaceVariant), maxLines = 1) }
                    words.actions.forEachIndexed { i, a ->
                        Box(
                            Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).pressable(a.spoken) { onAction(a.action) }.padding(end = 30.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicText(a.label, Modifier.clearAndSetSemantics {}, style = if (i == 0) style else style.copy(color = Scheme.onSurfaceVariant), maxLines = 1)
                        }
                    }
                }
            }
        }
        SmallClock(
            time, ink, Offset.Zero,
            Modifier.align(Alignment.TopEnd).padding(end = with(density) { ((1f - frame.right) * w).toDp() }, top = with(density) { (h * if (tall) .045f else .065f).toDp() }),
            size = if (tall) 34.dp else 38.dp,
        )
    }
}

/** The line, drawn from its start as the card arrives. A song's can be dragged or tapped anywhere along it. */
@Composable
private fun TrackLine(track: Track, measurer: TextMeasurer, w: Float, h: Float, shown: () -> Float, onSeek: (Int) -> Unit) {
    val density = LocalDensity.current
    val zone = track.zone
    val px = (if (h > w) .0185f * h else .042f * h)
    val style = remember(px, density) { with(density) { TextStyle(fontFamily = GeistMono, fontSize = px.toSp(), color = Scheme.outline) } }
    val cell = remember(style) { measurer.measure("=".repeat(20), style, density = density, softWrap = false).size.width / 20f }
    val room = (zone.width * w / cell).toInt()
    val before = if (track.start.isEmpty()) 0 else track.start.length + 1
    val n = (room - before - if (track.end.isEmpty()) 0 else track.end.length + 1).coerceAtLeast(2)
    var dragging by remember { mutableFloatStateOf(-1f) }
    val at = if (dragging >= 0f) dragging else track.at
    val text = remember(track, n, at) {
        val line = track.copy(at = at).cells(n)
        buildAnnotatedString {
            val label = SpanStyle(color = HearthLine)
            if (before > 0) withStyle(label) { append(track.start + " ") }
            line.forEach { c ->
                withStyle(SpanStyle(color = when (c) {
                    '#' -> if (track.red) Scheme.error else Scheme.onSurface
                    'o' -> Scheme.onSurface
                    '=' -> Scheme.onSurfaceVariant
                    else -> Scheme.outline
                })) { append(c) }
            }
            if (track.end.isNotEmpty()) withStyle(label) { append(" " + track.end) }
        }
    }
    val laid = remember(text, style) { measurer.measure(text, style, density = density, softWrap = false, maxLines = 1) }
    val seek by rememberUpdatedState(onSeek)
    val label = stringResource(R.string.music_seek)
    val song = track.song
    fun share(x: Float) = ((x - before * cell) / (n * cell)).coerceIn(0f, 1f)
    val touch = if (song == null) Modifier else Modifier.semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(song.first.toFloat(), 0f..song.second.coerceAtLeast(1).toFloat())
        if (track.seek) setProgress { seek(it.roundToInt().coerceIn(0, song.second)); true }
    }.then(if (!track.seek) Modifier else Modifier.pointerInput(song.second, n) {
        detectTapGestures { seek((share(it.x) * song.second).roundToInt()) }
    }.pointerInput(song.second, n) {
        // Drags here never turn into swipes.
        detectHorizontalDragGestures(
            onDragStart = { dragging = share(it.x) },
            onDragEnd = { seek((dragging * song.second).roundToInt()); dragging = -1f },
            onDragCancel = { dragging = -1f },
        ) { change, _ ->
            change.consume()
            dragging = share(change.position.x)
        }
    })
    with(density) {
        val middle = (zone.top + zone.bottom) / 2 * h
        Canvas(Modifier.offset((zone.left * w).toDp(), middle.toDp() - 24.dp).size((zone.width * w).toDp(), 48.dp).then(touch)) {
            val p = shown()
            if (p <= 0f) return@Canvas
            clipRect(right = size.width * p) { drawText(laid, topLeft = Offset(0f, (size.height - laid.size.height) / 2)) }
        }
    }
}

/** A piece fitted into its zone, and where its box goes. */
internal class Fitted(val piece: Piece, val layout: TextLayoutResult, val topLeft: Offset)

private const val TURN_MS = 650

private fun rise(reveal: Float, order: Int): Float {
    val p = ((reveal - order.coerceAtMost(5) * 0.07f) / (1f - 5 * 0.07f)).coerceIn(0f, 1f)
    return 1f - (1f - p) * (1f - p) * (1f - p)
}

private fun DrawScope.drawPiece(f: Fitted, shown: Float) {
    if (shown <= 0f) return
    translate(f.topLeft.x, f.topLeft.y + lerp(14.dp.toPx(), 0f, shown)) {
        drawText(f.layout, alpha = shown)
    }
}

private fun styleOf(voice: Voice, px: Float, density: Density): TextStyle = with(density) {
    // Balanced breaks, so a wrapped line never leaves one word hanging.
    val base = TextStyle(fontSize = px.toSp(), lineBreak = LineBreak.Heading)
    when (voice) {
        Voice.Loud -> base.copy(fontFamily = InterTight, fontWeight = FontWeight.Medium, color = Scheme.onSurface, letterSpacing = (-0.045).em, lineHeight = 1.04.em)
        Voice.Quiet -> base.copy(fontFamily = InterTight, fontWeight = FontWeight.Medium, color = Scheme.onSurfaceVariant, letterSpacing = (-0.03).em, lineHeight = 1.14.em)
        Voice.Value -> base.copy(fontFamily = InterTight, fontWeight = FontWeight.Medium, color = Scheme.onSurface, letterSpacing = (-0.03).em)
        Voice.Label -> base.copy(fontFamily = GeistMono, color = HearthLine)
        Voice.Entry -> base.copy(fontFamily = InterTight, fontWeight = FontWeight.Medium, color = Scheme.onSurface, letterSpacing = (-0.03).em)
    }
}

/**
 * The largest size, up to the piece's own, at which it fits its zone: within its lines, never breaking inside a
 * word, and with its ink (cap line to last baseline) inside the zone's height.
 */
internal fun fit(piece: Piece, measurer: TextMeasurer, w: Float, h: Float, density: Density): Fitted {
    val text = buildAnnotatedString {
        piece.bits.forEach { bit -> 
            withStyle(SpanStyle(
                color = if (bit.accent) Scheme.error else if (bit.strong) Scheme.onSurface else if (bit.soft) Scheme.onSurfaceVariant else Color.Unspecified,
                fontSize = if (bit.scale == 1f) TextUnit.Unspecified else bit.scale.em,
            )) { append(bit.text) }
        }
    }
    val zoneW = (piece.zone.width * w).roundToInt().coerceAtLeast(1)
    val zoneH = piece.zone.height * h
    val cap = if (piece.voice == Voice.Label) MONO_CAP else INTER_CAP
    fun measure(px: Float) = measurer.measure(
        text, styleOf(piece.voice, px, density), TextOverflow.Clip, softWrap = piece.lines > 1,
        maxLines = piece.lines, constraints = Constraints(maxWidth = zoneW), density = density,
    )
    fun fits(r: TextLayoutResult, px: Float): Boolean {
        if (r.hasVisualOverflow || r.lineCount > piece.lines) return false
        for (i in 0 until r.lineCount) {
            if (r.getLineRight(i) - r.getLineLeft(i) > zoneW + 0.5f) return false
            val end = r.getLineEnd(i)
            if (end < text.length && !text[end - 1].isWhitespace() && !text[end].isWhitespace()) return false
        }
        return r.getLineBaseline(r.lineCount - 1) - r.getLineBaseline(0) + cap * px <= zoneH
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
    val x = piece.zone.left * w - if (piece.voice == Voice.Label) 0f else opticalLeft(text, px)
    val y = if (piece.voice == Voice.Label || piece.voice == Voice.Entry) piece.zone.bottom * h - best.lastBaseline
    else piece.zone.top * h - (best.firstBaseline - cap * px)
    return Fitted(piece, best, Offset(x, y))
}

/** Figures in a row, and the lines of a list, are all the size the longest of them fits at. */
private fun List<Fitted>.level(measurer: TextMeasurer, w: Float, h: Float, density: Density): List<Fitted> {
    fun size(f: Fitted) = with(density) { f.layout.layoutInput.style.fontSize.toPx() }
    val least = groupBy { it.piece.voice }.mapValues { (_, all) -> all.minOf(::size) }
    return map {
        val to = least.getValue(it.piece.voice)
        if (it.piece.voice != Voice.Value && it.piece.voice != Voice.Entry || size(it) <= to) it
        else fit(it.piece.copy(size = to / h), measurer, w, h, density)
    }
}

/** The quieter line follows close under the big ones, wherever they ended. */
private fun List<Fitted>.stacked(h: Float): List<Fitted> {
    val lead = firstOrNull { it.piece.voice == Voice.Loud } ?: return this
    // Clear of a "g" or a "y" on the last big line.
    val size = lead.layout.layoutInput.let { with(it.density) { it.style.fontSize.toPx() } }
    val end = lead.topLeft.y + lead.layout.lastBaseline + size * .2f + h * .03f
    return map {
        if (it.piece.voice != Voice.Quiet) it
        else Fitted(it.piece, it.layout, it.topLeft.copy(y = it.topLeft.y - (it.piece.zone.top * h - end).coerceAtLeast(0f)))
    }
}

/** Big round or diagonal letters sit a little inside their box; pull them back so the ink meets the margin. */
private fun opticalLeft(text: AnnotatedString, px: Float): Float = when (text.text.firstOrNull()) {
    null -> 0f
    'O', 'C', 'G', 'Q', 'o', 'c', 'e', 'a', 'd', 'g', 'q', 'S', 's' -> px * 0.04f
    'T', 'V', 'W', 'Y', 'A' -> px * 0.01f
    else -> px * 0.065f
}
