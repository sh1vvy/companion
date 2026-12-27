package com.sh1vvy.companion.standby

import com.sh1vvy.companion.SwitchIndicator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import com.sh1vvy.companion.GoogleSansFlex
import com.sh1vvy.companion.GoogleSansFlexClock
import com.sh1vvy.companion.Scheme
import com.sh1vvy.companion.R
import com.sh1vvy.companion.cards.CardStage
import com.sh1vvy.companion.cards.SEAT_BOTTOM
import com.sh1vvy.companion.cards.SEAT_RIGHT
import com.sh1vvy.companion.cards.avatarSide
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.cards.GlyphIcon
import com.sh1vvy.companion.cards.cardUnit
import com.sh1vvy.companion.cards.fold
import com.sh1vvy.companion.cards.shrink
import com.sh1vvy.companion.face.Avatar
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.muse.Wake

/**
 * The home screen: a face, the time and one line, on black. Stateless, so tests can draw it.
 *
 * @param drift -1 to 1 on each axis; read while drawing
 * @param onFace gets the face's place on screen, to tell a tap on it from one beside it
 * @param ink how strongly the clock is lit, 0 to 1; read while drawing
 * @param lineInk the same for the line under it
 * @param listening the voice glowing on the bottom edge, while the call is listening
 */
@Composable
fun StandbyLayout(
    time: String,
    line: String,
    faceLabel: String,
    lightAngle: Float,
    pose: () -> FacePose,
    drift: () -> Offset,
    ink: () -> Float,
    modifier: Modifier = Modifier,
    lineInk: () -> Float = ink,
    onFace: (LayoutCoordinates) -> Unit = {},
    listening: Listening? = null,
    wakeWord: Wake? = null,
    onWakeWord: (Boolean) -> Unit = {},
    cards: CardStage? = null,
    keepLine: Boolean = false,
    weather: String? = null,
    alarm: String? = null,
    call: CallStrip? = null,
    home: HomeDial? = null,
    digitOffset: Offset = Offset.Zero,
    displayInk: () -> Float = { 1f },
    faceActions: Modifier = Modifier,
) {
    val spot = remember { Spot() }
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        val wide = maxWidth > maxHeight
        val portraitLift = if (home != null) 36.dp else min(120.dp, maxHeight * 0.135f)
        val drifting = Modifier.graphicsLayer {
            val at = drift()
            // While the voice glows on the bottom edge, the stack keeps out of its way, gliding with the field.
            val lowest = listening?.let { field ->
                field.clock.longValue   // follow the field's frames
                1f - (1f - LISTENING_LOWEST) * field.presence
            } ?: 1f
            // A card makes the stack taller, so it travels less up and down. It's never up for long.
            val card = cards?.compact?.invoke() ?: 0f
            translationX = at.x * DRIFT_X.toPx() + (cards?.nudge?.invoke() ?: 0f) * (1f - card)
            val desiredY = minOf(at.y, lowest) * (if (wide) DRIFT_Y_WIDE else DRIFT_Y).toPx() * lerp(1f, CARD_DRIFT, card)
            translationY = if (wide) {
                desiredY
            } else {
                // Keep large-text portrait stacks inside the viewport on shorter screens while preserving full drift when room allows.
                val halfSlack = (maxHeight.toPx() - size.height) / 2f
                val topRoom = halfSlack.coerceAtLeast(0f)
                val bottomRoom = (halfSlack + portraitLift.toPx() * (1f - card)).coerceAtLeast(0f)
                desiredY.coerceIn(-topRoom, bottomRoom)
            }
        }
        val compact = { cards?.compact?.invoke() ?: 0f }
        // Reserve the bottom throughout a call so changing turns never moves the controls.
        val talking = wide && (call != null || listening != null)
        val gutter = 24.dp
        val lane = ((maxWidth - (DRIFT_X + 16.dp) * 2 - gutter) / 2).coerceAtLeast(120.dp)
        val room = if (talking) maxHeight * 0.82f else maxHeight
        val faceSize = if (wide) min(room - (DRIFT_Y_WIDE + 8.dp) * 2, lane) else min(maxWidth * 0.72f, maxHeight * 0.42f)
        val clockSize = if (wide) {
            when {
                call?.camera != null -> min(min(lane * 0.32f, room * 0.25f), 104.dp)
                call != null -> min(min(lane * 0.36f, room * 0.30f), 128.dp)
                else -> min(min(lane * 0.39f, room * 0.34f), 150.dp)
            }
        } else min(maxWidth * 0.21f, 150.dp)
        val lineWidth = if (wide) lane else maxWidth - (DRIFT_X + 8.dp) * 2
        val face = @Composable {
            Avatar(
                pose, lightAngle,
                Modifier.shrink { if (wide) 1f else lerp(1f, FACE_COMPACT, compact()) }.size(faceSize).graphicsLayer { alpha = displayInk() }
                    .onGloballyPositioned { spot.face = it; onFace(it) }.then(faceActions).semantics {
                        contentDescription = faceLabel
                        traversalIndex = -1f
                    },
            )
        }
        val effectiveInk = { ink() * displayInk() }
        val effectiveLineInk = { lineInk() * displayInk() }
        val words = @Composable {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (home != null) {
                    val dayClockSize = if (wide) min(lineWidth * .38f, this@BoxWithConstraints.maxHeight * .36f)
                    else min(lineWidth * .395f, this@BoxWithConstraints.maxHeight * .39f)
                    DayClock(time, line, home, alarm, lineWidth, dayClockSize, effectiveInk, compact, digitOffset, wide) {
                        if (wakeWord != null) WakeSwitch(wakeWord, onWakeWord, effectiveInk, lineWidth, wide)
                    }
                } else if (call != null) {
                    CallWords(time, line, call, clockSize, lineWidth, effectiveInk, effectiveLineInk, compact, keepLine, digitOffset, wide)
                } else {
                    Words(time, line, clockSize, lineWidth, effectiveInk, effectiveLineInk, wakeWord, onWakeWord, weather, alarm, compact, keepLine, digitOffset, wide)
                }
            }
        }
        // Sideways, the card has its own lane beside the face, so it isn't squeezed by the call row. It keeps
        // clear of the drift and of the listening embers on the bottom edge, and its scale comes from the room it
        // really has: the title row and rail are fixed-size touch targets, the rest grows with the unit.
        val cardInset = DRIFT_Y_WIDE * CARD_DRIFT + 8.dp
        val cardRoom = (if (talking) maxHeight * TALKING_CARD_ROOM else maxHeight) - cardInset * 2
        val unit = if (wide) min(maxWidth * 0.4f, (cardRoom - CARD_CHROME) * (100f / CARD_UNITS)) / 100f
        else cardUnit(maxWidth, room)
        if (wide) {
            // Measure each pane independently. The same clock and End target travel below
            // the face while the card takes their place, without squeezing the incoming card.
            Layout(
                content = {
                    Box { face() }
                    Box { words() }
                    Box { cards?.content?.invoke(unit) }
                },
                modifier = drifting.fillMaxSize(),
            ) { children, bounds ->
                val w = bounds.maxWidth
                val h = room.roundToPx()
                val limits = bounds.copy(minWidth = 0, minHeight = 0, maxWidth = lane.roundToPx(), maxHeight = h)
                val head = children[0].measure(limits)
                val clock = children[1].measure(limits)
                val full = cards?.fullScreen == true
                // Keep the rail and close target inside the screen at both drift extremes.
                val card = children[2].measure(
                    if (full) Constraints.fixed(w, bounds.maxHeight)
                    else limits.copy(maxHeight = cardRoom.roundToPx().coerceAtLeast(1)),
                )
                val open = compact().coerceIn(0f, 1f)
                if (full) return@Layout layout(w, bounds.maxHeight) {
                    val edge = (DRIFT_X + 16.dp).roundToPx() + lane.roundToPx() / 2
                    wordsLayout(head, clock, card, w, bounds.maxHeight, edge, h, open, displayInk())
                }
                val edge = (DRIFT_X + 16.dp).roundToPx()
                val left = edge + lane.roundToPx() / 2
                val right = w - left
                val topPad = (DRIFT_Y_WIDE + 8.dp).roundToPx()
                val stackGap = 12.dp.roundToPx()
                val available = (h - topPad * 2 - clock.height - stackGap).coerceAtLeast(1)
                // Lift the face before the digits cross into its lane.
                val lift = (open * 2f).coerceAtMost(1f)
                val cross = ((open - 0.2f) / 0.68f).coerceIn(0f, 1f)
                val scale = lerp(1f, minOf(0.68f, available.toFloat() / head.height), lift)
                val scaledHeight = (head.height * scale).toInt()
                layout(w, bounds.maxHeight) {
                    val center = h / 2
                    val totalStack = scaledHeight + stackGap + clock.height
                    val stackTop = (center - totalStack / 2).coerceAtLeast(topPad)
                    val headLiftY = stackTop + scaledHeight / 2 - head.height / 2
                    val clockLiftY = stackTop + scaledHeight + stackGap
                    head.placeWithLayer(
                        left - head.width / 2,
                        lerp(center - head.height / 2, headLiftY, lift),
                    ) {
                        scaleX = scale
                        scaleY = scale
                    }
                    clock.place(
                        right - clock.width / 2 - ((right - left) * cross).toInt(),
                        lerp(center - clock.height / 2, clockLiftY, lift),
                    )
                    val cardCenter = (cardInset + cardRoom / 2).roundToPx()
                    if (open > 0f) card.placeWithLayer(right - card.width / 2, cardCenter - card.height / 2) {
                        alpha = ((open - 0.6f) / 0.4f).coerceIn(0f, 1f) * displayInk()
                    }
                }
            }
        } else {
            Column(drifting, Arrangement.Center, Alignment.CenterHorizontally) {
                face()
                words()
                if (cards != null) Box(Modifier.fold(share = compact).graphicsLayer { alpha = displayInk() }) { cards.content(unit) }
                // Lifts the group a little above centre, where the eye expects it.
                Spacer(Modifier.fold { 1f - compact() }.height(portraitLift))
            }
        }
        // Over everything and pinned to the bottom edge in both orientations. Only its dots slide with the drift.
        if (listening != null) {
            Canvas(Modifier.fillMaxSize().onGloballyPositioned { spot.screen = it }) {
                listening.clock.longValue   // a new frame redraws this, and only this
                val at = drift()
                listening.draw(this, spot.ear(pose()) ?: Offset(size.width * 0.66f, size.height * 0.4f), at.x * DRIFT_X.toPx(), at.y, compact(), displayInk())
            }
        }
    }
}

/**
 * Words take the whole screen: the face eases from its standby place into the bottom-right seat the words leave
 * for it, the clock fades out (the words keep a corner clock of their own), and the words come up over all.
 */
private fun Placeable.PlacementScope.wordsLayout(
    head: Placeable, clock: Placeable, card: Placeable, w: Int, screenH: Int, left: Int, h: Int, open: Float, displayInk: Float,
) {
    val ease = 1f - (1f - open) * (1f - open)
    val aspect = w.toFloat() / screenH
    val side = avatarSide(aspect) * screenH
    val scale = lerp(1f, side / head.height.coerceAtLeast(1), ease)
    val seatX = w * (1f - SEAT_RIGHT) - side / 2
    val seatY = screenH * (1f - SEAT_BOTTOM) - side / 2
    head.placeWithLayer(
        (lerp(left.toFloat(), seatX, ease) - head.width / 2f).roundToInt(),
        (lerp(h / 2f, seatY, ease) - head.height / 2f).roundToInt(),
    ) {
        scaleX = scale
        scaleY = scale
    }
    // Gone before the words arrive, and not left behind as an invisible touch target.
    if (open < 0.6f) clock.placeWithLayer(w - left - clock.width / 2, h / 2 - clock.height / 2) {
        alpha = (1f - open / 0.6f).coerceIn(0f, 1f)
    }
    if (open > 0f) card.placeWithLayer(0, 0) {
        alpha = ((open - 0.35f) / 0.65f).coerceIn(0f, 1f) * displayInk
    }
}

/**
 * In a call: how long it's been, and a plain way to end it, under the line. It drifts with everything else and
 * stays dim, because a call can last hours.
 *
 * @param elapsed null until someone is there
 */
class CallStrip(val elapsed: String?, val camera: CameraSwitch? = null, val onEnd: () -> Unit)

/** Where the face is on screen, read while drawing because it drifts. */
private class Spot {
    var screen: LayoutCoordinates? = null
    var face: LayoutCoordinates? = null

    fun ear(pose: FacePose): Offset? {
        val s = screen?.takeIf { it.isAttached } ?: return null
        val f = face?.takeIf { it.isAttached } ?: return null
        val box = s.localBoundingBoxOf(f, clipBounds = false)
        return Listening.earOf(box.center, box.minDimension, pose.wake, pose.attend)
    }
}

// Let a single line grow with system text, but allow it to fit back down to its
// original minimum when the adjacent switch or weather leaves little room.
@Composable
internal fun fitLine(low: Int, high: Int): TextAutoSize {
    val density = LocalDensity.current
    return remember(low, high, density) {
        with(density) {
            TextAutoSize.StepBased(if (fontScale > 1f) low.dp.toSp() else low.sp, high.sp, 0.5.sp)
        }
    }
}

// Convert the physical cap through the current font scale, then fit the actual glyphs to the drift-safe lane.
@Composable
internal fun fitClock(size: Dp): TextAutoSize {
    val density = LocalDensity.current
    return remember(size, density) {
        with(density) { TextAutoSize.StepBased((size * .5f).toSp(), size.toSp(), 1.sp) }
    }
}

@Composable
private fun Words(
    time: String, line: String, clockSize: Dp, lineWidth: Dp, ink: () -> Float, lineInk: () -> Float,
    wakeWord: Wake?, onWakeWord: (Boolean) -> Unit,
    weather: String?, alarm: String?, compact: () -> Float, keepLine: Boolean, digitOffset: Offset, wide: Boolean,
) {
    // The clock fits the screen, not the font setting. The line under it does follow the setting.
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            time,
            Modifier.widthIn(max = lineWidth).shrink { lerp(1f, CLOCK_COMPACT, compact()) }.graphicsLayer {
                alpha = ink()
                translationX = digitOffset.x
                translationY = digitOffset.y
            },
            style = dialStyle,
            autoSize = fitClock(clockSize),
            maxLines = 1,
        )
        // Keep the call status and hang-up hint readable alongside a card.
        Column(Modifier.fold { if (keepLine) 1f else 1f - compact() }, horizontalAlignment = Alignment.CenterHorizontally) {
        // The clock’s font metrics already supply part of the gap below the digits.
        Spacer(Modifier.height(4.dp))
        val caption = @Composable { modifier: Modifier ->
            BasicText(
                line,
                modifier.graphicsLayer { alpha = lineInk() }.semantics {
                    if (keepLine) liveRegion = LiveRegionMode.Polite
                },
                style = TextStyle(
                    color = HearthLine, fontFamily = GoogleSansFlex, fontSize = 17.sp, lineHeight = 24.sp,
                    textAlign = TextAlign.Center,
                ),
                autoSize = fitLine(13, 17),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (wakeWord == null && weather == null) {
            caption(Modifier.widthIn(max = lineWidth))
        } else if (wakeWord == null) {
            Row(Modifier.widthIn(max = lineWidth), verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.Sun, 17.dp, HearthLine, Modifier.graphicsLayer { alpha = lineInk() })
                Spacer(Modifier.width(6.dp))
                BasicText(
                    "$weather  ·  ",
                    Modifier.graphicsLayer { alpha = lineInk() },
                    style = TextStyle(color = HearthLine, fontFamily = GoogleSansFlex, fontSize = 17.sp, lineHeight = 24.sp),
                    maxLines = 1,
                )
                caption(Modifier.weight(1f, fill = false))
            }
        } else {
            Row(Modifier.widthIn(max = lineWidth), verticalAlignment = Alignment.CenterVertically) {
                caption(Modifier.weight(1f, fill = false))
                WakeSwitch(wakeWord, onWakeWord, ink, lineWidth, wide)
            }
        }
        if (alarm != null) {
            Row(
                Modifier.padding(top = 14.dp).graphicsLayer { alpha = lineInk() }.alarmLabel(alarm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlyphIcon(Glyph.Alarm, 18.dp, AlarmInk)
                Spacer(Modifier.width(7.dp))
                BasicText(alarm, style = TextStyle(color = AlarmInk, fontFamily = GoogleSansFlex, fontSize = 17.sp, lineHeight = 24.sp), autoSize = fitLine(13, 17), maxLines = 1)
            }
        }
        }
    }
}

@Composable
private fun WakeSwitch(wakeWord: Wake, onWakeWord: (Boolean) -> Unit, ink: () -> Float, width: Dp, wide: Boolean) {
    val label = stringResource(when (wakeWord) {
        Wake.Unavailable -> R.string.wake_unavailable
        Wake.Starting -> R.string.wake_starting
        else -> R.string.wake_label
    })
    val on = wakeWord == Wake.Listening || wakeWord == Wake.Starting
    Row(
        Modifier.graphicsLayer { alpha = ink() }
            // A full finger's height, though the words are small; no grey flash on the black.
            .widthIn(max = width * 0.48f).heightIn(min = 48.dp)
            .semantics { contentDescription = label }
            .toggleable(on, remember { MutableInteractionSource() }, null, role = Role.Switch, onValueChange = onWakeWord)
            .padding(start = if (wide) 16.dp else 12.dp, end = if (wide) 4.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SwitchIndicator(on, if (on) HearthInk else HearthLine)
        Spacer(Modifier.width(if (wide) 8.dp else 6.dp))
        BasicText(
            when (wakeWord) {
                Wake.Off -> stringResource(R.string.wake_off)
                Wake.Listening -> stringResource(R.string.wake_listening)
                else -> label
            },
            Modifier.clearAndSetSemantics {},
            style = TextStyle(color = if (on) HearthInk else HearthLine, fontFamily = GoogleSansFlex,
                fontSize = 14.sp, lineHeight = 24.sp),
            autoSize = fitLine(12, 14), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Cream: the clock's ink. */
internal val HearthInk = Scheme.onSurface
// At daytime brightness the clock and supporting line land at 82% and 62% of the same ink.
internal val HearthLine = HearthInk.copy(alpha = 0.62f / 0.82f)
/** Ember, for the colon and the next alarm: warmer than the date so the eye finds it, and no brighter. */
internal val HearthEmber = Scheme.primary
private val AlarmInk = HearthEmber.copy(alpha = 0.85f)

/** How small the face and clock become beside a card. */
private const val FACE_COMPACT = 0.6f
private const val CLOCK_COMPACT = 0.5f
/** How far a stack with a card drifts up and down, as a share of the usual. */
private const val CARD_DRIFT = 0.4f
/** Sideways during a call, the card keeps above the listening embers on the bottom edge. */
private const val TALKING_CARD_ROOM = 0.9f
/** A card's fixed-size parts sideways: the title row's close target and the rail's dots, 48dp each. */
private val CARD_CHROME = 96.dp
/** A card's height in units, besides [CARD_CHROME]: its body and the gap above the rail. */
private const val CARD_UNITS = 92f

// As far as the widest clock can go without leaving the screen: the further it travels, the less any one
// pixel is lit.
private val DRIFT_X = 32.dp
private val DRIFT_Y = 96.dp
private val DRIFT_Y_WIDE = 20.dp
/** How far down the stack may drift while listening, as a share of [DRIFT_Y]. */
private const val LISTENING_LOWEST = 0.2f

internal val dialStyle = TextStyle(
    fontFamily = GoogleSansFlexClock, color = HearthInk, lineHeight = 1.em,
    textAlign = TextAlign.Center, letterSpacing = (-0.045).em, fontFeatureSettings = "tnum",
)
