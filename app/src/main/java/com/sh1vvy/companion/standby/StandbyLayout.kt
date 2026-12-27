package com.sh1vvy.companion.standby

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import com.sh1vvy.companion.cards.pressable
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import com.sh1vvy.companion.InstrumentSans
import com.sh1vvy.companion.R
import com.sh1vvy.companion.cards.CardStage
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.cards.GlyphIcon
import com.sh1vvy.companion.cards.cardUnit
import com.sh1vvy.companion.cards.fold
import com.sh1vvy.companion.cards.shrink
import com.sh1vvy.companion.face.Face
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
    digitOffset: Offset = Offset.Zero,
    displayInk: () -> Float = { 1f },
) {
    val spot = remember { Spot() }
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        val wide = maxWidth > maxHeight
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
            translationY = minOf(at.y, lowest) * (if (wide) DRIFT_Y_WIDE else DRIFT_Y).toPx() * lerp(1f, CARD_DRIFT, card)
        }
        val compact = { cards?.compact?.invoke() ?: 0f }
        val faceSize = if (wide) min(maxHeight * 0.86f, maxWidth * 0.42f) else min(maxWidth * 0.72f, maxHeight * 0.42f)
        val clockSize = if (wide) min(maxWidth * 0.145f, 150.dp) else min(maxWidth * 0.21f, 150.dp)
        val gap = maxWidth * 0.03f
        val lineWidth = if (wide) maxWidth * 0.46f else maxWidth - (DRIFT_X + 8.dp) * 2
        val face = @Composable {
            Face(
                pose, lightAngle,
                Modifier.shrink { lerp(1f, FACE_COMPACT, compact()) }.size(faceSize).graphicsLayer { alpha = displayInk() }
                    .onGloballyPositioned { spot.face = it; onFace(it) }.semantics { contentDescription = faceLabel },
            )
        }
        val words = @Composable {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Words(time, line, clockSize, lineWidth, { ink() * displayInk() }, lineInk, wakeWord, onWakeWord, weather, alarm, compact, keepLine, digitOffset)
                if (call != null) CallRow(call, lineInk)
            }
        }
        val unit = cardUnit(maxWidth, maxHeight)
        val stage = @Composable {
            if (cards != null) Box(Modifier.fold(vertical = !wide, share = compact)) { cards.content(unit) }
        }

        if (wide) {
            Row(drifting, Arrangement.Center, Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    face()
                    // Beside a card the clock sits under the face, as it does upright.
                    if (cards != null) Box(Modifier.fold { compact() }) { words() }
                }
                Spacer(Modifier.fold(vertical = false) { 1f - compact() }.width(gap))
                if (cards != null) Box(Modifier.fold(vertical = false) { 1f - compact() }) { words() } else words()
                Spacer(Modifier.fold(vertical = false, share = compact).width(gap * 2))
                stage()
            }
        } else {
            val lift = min(120.dp, maxHeight * 0.135f)
            Column(drifting, Arrangement.Center, Alignment.CenterHorizontally) {
                face()
                words()
                stage()
                // Lifts the group a little above centre, where the eye expects it.
                Spacer(Modifier.fold { 1f - compact() }.height(lift))
            }
        }
        // Over everything and pinned to the bottom edge in both orientations. Only its dots slide with the drift.
        if (listening != null) {
            Canvas(Modifier.fillMaxSize().onGloballyPositioned { spot.screen = it }) {
                listening.clock.longValue   // a new frame redraws this, and only this
                val at = drift()
                listening.draw(this, spot.ear(pose()) ?: Offset(size.width * 0.66f, size.height * 0.4f), at.x * DRIFT_X.toPx(), at.y)
            }
        }
    }
}

/**
 * In a call: how long it's been, and a plain way to end it, under the line. It drifts with everything else and
 * stays dim, because a call can last hours.
 *
 * @param elapsed null until someone is there
 */
class CallStrip(val elapsed: String?, val onEnd: () -> Unit)

@Composable
private fun CallRow(call: CallStrip, lineInk: () -> Float) {
    Row(
        Modifier.padding(top = 22.dp).graphicsLayer { alpha = lineInk() * CALL_ROW_INK },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (call.elapsed != null) {
            BasicText(
                call.elapsed,
                style = TextStyle(color = HearthLine, fontFamily = InstrumentSans, fontSize = 17.sp, lineHeight = 24.sp, fontFeatureSettings = "tnum"),
                maxLines = 1,
            )
            Spacer(Modifier.width(18.dp))
        }
        val end = stringResource(R.string.hang_up)
        Row(
            Modifier.heightIn(min = 48.dp).border(1.dp, EndInk.copy(alpha = 0.7f), RoundedCornerShape(50))
                .pressable(end, call.onEnd).padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphIcon(Glyph.Phone, 20.dp, EndInk, Modifier.graphicsLayer { rotationZ = 135f })
            Spacer(Modifier.width(8.dp))
            BasicText(stringResource(R.string.call_end), style = TextStyle(color = EndInk, fontFamily = InstrumentSans, fontSize = 16.sp, lineHeight = 22.sp))
        }
    }
}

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

@Composable
private fun Words(
    time: String, line: String, clockSize: Dp, lineWidth: Dp, ink: () -> Float, lineInk: () -> Float,
    wakeWord: Wake?, onWakeWord: (Boolean) -> Unit,
    weather: String?, alarm: String?, compact: () -> Float, keepLine: Boolean, digitOffset: Offset,
) {
    // The clock fits the screen, not the font setting. The line under it does follow the setting.
    val clock = with(LocalDensity.current) { clockSize.toSp() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            time,
            Modifier.shrink { lerp(1f, CLOCK_COMPACT, compact()) }.graphicsLayer {
                alpha = ink()
                translationX = digitOffset.x
                translationY = digitOffset.y
            },
            style = TextStyle(
                color = HearthInk, fontFamily = InstrumentSans, fontSize = clock, lineHeight = clock,
                textAlign = TextAlign.Center, letterSpacing = (-0.045).em, fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
        // Keep the call status and hang-up hint readable alongside a card.
        Column(Modifier.fold { if (keepLine) 1f else 1f - compact() }, horizontalAlignment = Alignment.CenterHorizontally) {
        // The clock’s font metrics already supply part of the gap below the digits.
        Spacer(Modifier.height(4.dp))
        val caption = @Composable { modifier: Modifier ->
            BasicText(
                line,
                modifier.graphicsLayer { alpha = lineInk() },
                style = TextStyle(
                    color = HearthLine, fontFamily = InstrumentSans, fontSize = 17.sp, lineHeight = 24.sp,
                    textAlign = TextAlign.Center,
                ),
                autoSize = TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = 17.sp, stepSize = 0.5.sp),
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
                    style = TextStyle(color = HearthLine, fontFamily = InstrumentSans, fontSize = 17.sp, lineHeight = 24.sp),
                    maxLines = 1,
                )
                caption(Modifier.weight(1f, fill = false))
            }
        } else {
            Row(Modifier.widthIn(max = lineWidth), verticalAlignment = Alignment.CenterVertically) {
                caption(Modifier.weight(1f, fill = false))
                val on = wakeWord == Wake.Listening || wakeWord == Wake.Starting
                Box(
                    Modifier.graphicsLayer { alpha = ink() }
                        .toggleable(on, role = Role.Switch, onValueChange = onWakeWord)
                        .padding(start = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        stringResource(when (wakeWord) {
                            Wake.Off -> R.string.wake_off
                            Wake.Starting -> R.string.wake_starting
                            Wake.Listening -> R.string.wake_listening
                            Wake.Unavailable -> R.string.wake_unavailable
                        }),
                        style = TextStyle(color = if (on) HearthInk else HearthLine, fontFamily = InstrumentSans,
                            fontSize = 14.sp, lineHeight = 24.sp),
                        maxLines = 1,
                    )
                }
            }
        }
        if (alarm != null) {
            Row(
                Modifier.padding(top = 14.dp).graphicsLayer { alpha = lineInk() }.semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlyphIcon(Glyph.Alarm, 18.dp, AlarmInk)
                Spacer(Modifier.width(7.dp))
                BasicText(alarm, style = TextStyle(color = AlarmInk, fontFamily = InstrumentSans, fontSize = 17.sp, lineHeight = 24.sp), maxLines = 1)
            }
        }
        }
    }
}

private val HearthInk = Color(0xFFF4E4CC)
// At daytime brightness the clock and supporting line land at 82% and 62% of the same ink.
private val HearthLine = HearthInk.copy(alpha = 0.62f / 0.82f)
/** The next alarm, warmer than the date so the eye finds it, and no brighter. */
private val AlarmInk = Color(0xFFB89367)

/** The end of a call, the same warm rose as Decline. */
private val EndInk = Color(0xFFE0907E)
private const val CALL_ROW_INK = 0.8f

/** How small the face and clock become beside a card. */
private const val FACE_COMPACT = 0.6f
private const val CLOCK_COMPACT = 0.5f
/** How far a stack with a card drifts up and down, as a share of the usual. */
private const val CARD_DRIFT = 0.4f

// As far as the widest clock can go without leaving the screen: the further it travels, the less any one
// pixel is lit.
private val DRIFT_X = 32.dp
private val DRIFT_Y = 96.dp
private val DRIFT_Y_WIDE = 20.dp
/** How far down the stack may drift while listening, as a share of [DRIFT_Y]. */
private const val LISTENING_LOWEST = 0.2f
