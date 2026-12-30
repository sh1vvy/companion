package com.sh1vvy.companion.standby

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.Scheme
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.cards.MuseSpot
import com.sh1vvy.companion.clocks.LocalClockFont
import com.sh1vvy.companion.face.Avatar
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.Form
import com.sh1vvy.companion.face.Seat
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Docked sideways, the way it lives. One stage: Muse travels between seats and changes shape, and solid type takes
 * the rest. At home Muse is the colon of the time. In a call it steps right and what's said fills the left. With a
 * card it becomes what the card is about.
 */
@Composable
internal fun WideStandby(scene: Scene, drift: () -> Offset, zoom: () -> Float, w: Dp, h: Dp) = with(scene) {
    val s = h / 432.dp
    val carded by remember(cards) { derivedStateOf { compact() > 0.02f } }
    // In a call a card keeps above the call's row and the voice.
    val share = if (talking && carded) TALKING_CARD_ROOM else 1f
    val digits = homeDigits(time, w, h)
    val spotNow = when {
        carded -> requireNotNull(cards).muse
        talking -> MuseSpot(Form.Cloud, .86f, .42f, .134f)
        else -> MuseSpot(Form.Cloud, digits.middle, .445f, .153f)
    }
    val x by glide(spotNow.x)
    val y by glide(spotNow.y * share)
    val r by glide(spotNow.radius(w / h) * share)
    // It grows a little while it thinks or answers, but only where there's room for that.
    val room by glide(if (talking && !carded) 1f else 0f)
    // Only the big clock needs it. In a call its digits are gone, and what's said is placed by where things are laid out.
    val atHome by glide(if (talking) 0f else 1f)
    val drifting = Modifier.fillMaxSize().graphicsLayer {
        val at = drift()
        val card = compact()
        translationX = at.x * DRIFT_X.toPx() + (cards?.nudge?.invoke() ?: 0f) * (1f - card)
        translationY = at.y * DRIFT_Y_WIDE.toPx() * lerp(1f, CARD_DRIFT, card.coerceIn(0f, 1f))
        scaleX = lerp(1f, zoom(), atHome * (1f - card.coerceIn(0f, 1f)))
        scaleY = scaleX
    }
    Box(drifting) {
        val resting = { (1f - compact() * 2f).coerceIn(0f, 1f) }
        if (!talking) {
            // In steps, so the digits are redrawn when their light changes and not with every breath.
            val lit = remember(pose) { derivedStateOf { (nightDigits(pose()) * 100).roundToInt() / 100f } }
            HomeTime(time, digits, w, h, digitOffset) { clockInk() * resting() * lit.value }
            if (!carded) BottomRow(scene, w, Modifier.align(Alignment.BottomCenter)) { resting() }
        }
        Avatar(
            pose, lightAngle, Modifier.fillMaxSize().graphicsLayer(), form = spotNow.form, level = { spotNow.level }, ink = displayInk,
            seat = { p ->
                val grown = 1f + room * (.36f * p.ponder + .22f * p.speaking)
                Seat(Offset(size.width * x, size.height * y), size.height * r * grown)
            },
        )
        // Where a finger or TalkBack finds it. The picture above is the whole screen.
        val target = max(spotNow.radius(w / h) * h.value * 2.5f, 96f).dp
        Box(
            Modifier.offset(w * spotNow.x - target / 2, h * spotNow.y * share - target / 2).size(target)
                .onGloballyPositioned { spot.face = it; onFace(it) }.then(faceActions).semantics {
                    contentDescription = faceLabel
                    traversalIndex = -1f
                },
        )
        if (talking) {
            Box(
                Modifier.offset(MARGIN, h * .1f).size(w * .70f - MARGIN, 300.dp * s)
                    .onGloballyPositioned { spot.words = it },
            ) {
                BigStatus(line, keepLine, 24, (92 * s).toInt().coerceAtLeast(25)) { textInk() * (1f - said()) * resting() }
            }
            if (!carded) SmallClock(
                time, clockInk, digitOffset, Modifier.align(Alignment.TopEnd).padding(horizontal = MARGIN, vertical = 28.dp * s),
            )
            CallRow(
                scene,
                Modifier.align(Alignment.BottomEnd).padding(start = MARGIN, end = MARGIN - END_PAD, bottom = 24.dp).widthIn(max = w * .6f),
            )
        }
        if (cards != null && carded) Box(
            Modifier.size(w, h * share).graphicsLayer { alpha = ((compact() - 0.35f) / 0.65f).coerceIn(0f, 1f) * displayInk() },
        ) { cards.content() }
    }
}

@Composable
internal fun glide(to: Float) = animateFloatAsState(to, tween(TRAVEL_MS, easing = FastOutSlowInEasing), label = "muse")

/** Asleep, the hours are only just there: big enough to read across a dark room without lighting it. */
private fun nightDigits(p: FacePose) = lerp(1f, lerp(NIGHT_DIGITS, WOKEN_DIGITS, p.wake.coerceIn(0f, 1f)), p.sleep.coerceIn(0f, 1f))

/**
 * The hour and the minutes, and where they go. A 1 is half as wide as a 0, so they're placed by what can be seen of
 * them: the space at both ends of the screen is always the same, and Muse is in the [middle] of what's between them.
 */
private class HomeDigits(val hour: TextLayoutResult, val minute: TextLayoutResult, val height: Float, val hourAt: Float, val minuteAt: Float, val middle: Float)

@Composable
private fun homeDigits(time: String, w: Dp, h: Dp): HomeDigits {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 16)
    val font = LocalClockFont.current
    return remember(time, w, h, density, measurer, font) {
        val hour = time.substringBefore(':')
        val minute = time.substringAfter(':', "")
        fun set(text: String, px: Float) = measurer.measure(
            text, font.style(dialStyle).copy(fontSize = with(density) { px.toSp() }, lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified, fontFeatureSettings = null),
            softWrap = false, maxLines = 1, density = density,
        )
        with(density) {
            val most = h.toPx() * .74f * font.scale
            val side = (w / 2 - h * .153f * 1.24f - h * .02f - EDGE).toPx()
            // The size every hour fits at, so the clock never changes size through the day.
            val widest = maxOf(('0'..'9').maxOf { set("$it$it", most).size.width }, set(hour, most).size.width, set(minute, most).size.width)
            val px = most * minOf(1f, side / widest)
            val left = set(hour, px)
            val right = set(minute, px)
            val (leftFrom, leftTo) = inkOf(left)
            val (rightFrom, rightTo) = inkOf(right)
            val hourAt = MARGIN.toPx() - leftFrom
            val minuteAt = (w - MARGIN).toPx() - rightTo
            HomeDigits(left, right, px * font.tall, hourAt, minuteAt, (hourAt + leftTo + minuteAt + rightFrom) / 2 / w.toPx())
        }
    }
}

/** The first and last places across a line where there's anything to see, in px, to within a dp or so. */
private fun inkOf(type: TextLayoutResult): Pair<Float, Float> {
    val w = (type.size.width / INK_STEP).toInt() + 1
    val h = (type.size.height / INK_STEP).toInt() + 1
    val image = ImageBitmap(w, h)
    androidx.compose.ui.graphics.Canvas(image).apply {
        scale(1f / INK_STEP, 1f / INK_STEP)
        type.multiParagraph.paint(this, Color.White)
    }
    val pixels = image.toPixelMap()
    val seen = (0 until w).filter { x -> (0 until h).any { y -> pixels[x, y].alpha > .4f } }
    return if (seen.isEmpty()) 0f to type.size.width.toFloat() else seen.first() * INK_STEP to (seen.last() + 1) * INK_STEP
}

/** The hour and the minutes either side of Muse, who stands for the colon. One time to a screen reader. */
@Composable
private fun HomeTime(time: String, digits: HomeDigits, w: Dp, h: Dp, digitOffset: Offset, ink: () -> Float) {
    val tall = h * .6f
    Canvas(
        Modifier.offset(EDGE, h * .445f - tall / 2).size(w - EDGE * 2, tall)
            .graphicsLayer().clearAndSetSemantics { text = AnnotatedString(time) },
    ) {
        val lit = ink().coerceIn(0f, 1f)
        if (lit <= 0f) return@Canvas
        val baseline = center.y + digits.height / 2
        val from = EDGE.toPx()
        drawText(digits.hour, topLeft = Offset(digits.hourAt - from, baseline - digits.hour.firstBaseline) + digitOffset, alpha = lit)
        drawText(digits.minute, topLeft = Offset(digits.minuteAt - from, baseline - digits.minute.firstBaseline) + digitOffset, alpha = lit)
    }
}

/** One quiet line under the time: the day, whether it's listening for its name, and what's next. */
@Composable
private fun BottomRow(scene: Scene, w: Dp, modifier: Modifier, shown: () -> Float) = with(scene) {
    val caption = { textInk() * shown() }
    val quiet = { clockInk() * shown() }
    Row(modifier.padding(horizontal = MARGIN).padding(bottom = 26.dp).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        val sky = home?.weather ?: weather
        // With nothing next, the weather or the switch takes the other end, so the line stays balanced.
        val rightSide = alarm != null || home?.line != null
        val switch = @Composable {
            // At night no brighter than the labels beside it.
            if (wakeWord != null) WakeSwitch(wakeWord, room, onWakeWord, { quiet() * lerp(1f, .76f, pose().sleep.coerceIn(0f, 1f)) }, w * .24f, SWITCH)
        }
        Row(Modifier.weight(1f).padding(bottom = LABEL_DROP), verticalAlignment = Alignment.Bottom) {
            BasicText(
                line,
                Modifier.weight(1f, fill = false).graphicsLayer { alpha = caption() }
                    .semantics { if (keepLine) liveRegion = LiveRegionMode.Polite },
                style = labelStyle, autoSize = fitLine(11, 15), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (sky != null && rightSide) {
                Spacer(Modifier.width(18.dp))
                BasicText(
                    sky, Modifier.widthIn(max = w * .2f).graphicsLayer { alpha = caption() },
                    style = labelStyle, autoSize = fitLine(11, 15), maxLines = 1, overflow = TextOverflow.StartEllipsis,
                )
            }
        }
        if (rightSide || sky != null) {
            switch()
            Column(Modifier.weight(1f).padding(bottom = LABEL_DROP), horizontalAlignment = Alignment.End) {
                if (alarm != null) AlarmLine(alarm, quiet, Modifier)
                home?.line?.let { HomeWords(it, quiet, TextAlign.End, 15) }
                if (!rightSide && sky != null) BasicText(
                    sky, Modifier.graphicsLayer { alpha = caption() }, style = labelStyle, autoSize = fitLine(11, 15), maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
        } else switch()
    }
}

/** What's next, its time in red when it's the calendar's. */
@Composable
internal fun HomeWords(line: HomeLine, ink: () -> Float, align: TextAlign, most: Int) {
    BasicText(
        buildAnnotatedString {
            append(line.text)
            val time = line.detail?.takeIf { line.icon == Glyph.Calendar } ?: return@buildAnnotatedString
            val at = line.text.indexOf(time)
            if (at >= 0) addStyle(SpanStyle(color = Scheme.error), at, at + time.length)
        },
        Modifier.graphicsLayer { alpha = ink() },
        style = labelStyle.copy(color = HearthInk, textAlign = align),
        autoSize = fitLine(11, most), maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** From the screen's edge to the type. Wider than the drift, so nothing ever touches the glass. */
internal val MARGIN = 52.dp
/** The labels' last line sits this far above the bottom of their row, level with the switch between them. */
private val LABEL_DROP = 16.dp
/** Still 48 dp to a finger when the home is at its smallest. */
private val SWITCH = 56.dp
private const val TRAVEL_MS = 700
/** Digits are looked at this coarsely, in px, to find their edges. */
private const val INK_STEP = 3f
private const val NIGHT_DIGITS = .3f
/** Woken at night they come up, but not to daylight: they fill most of the screen. */
private const val WOKEN_DIGITS = .55f
/** Sideways during a call, a card's share of the height: the call's row and the voice have the rest. */
private const val TALKING_CARD_ROOM = .82f
/** How far a card drifts up and down sideways, as a share of the usual. */
private const val CARD_DRIFT = .4f
