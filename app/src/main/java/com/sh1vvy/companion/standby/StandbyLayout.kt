package com.sh1vvy.companion.standby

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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.clocks.GeistMono
import com.sh1vvy.companion.clocks.InterTight
import com.sh1vvy.companion.Scheme
import com.sh1vvy.companion.R
import com.sh1vvy.companion.cards.CardStage
import com.sh1vvy.companion.face.Avatar
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.Form
import com.sh1vvy.companion.face.SEAT_SHARE
import com.sh1vvy.companion.face.Seat
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.lerp
import kotlin.math.max
import com.sh1vvy.companion.muse.Wake
import com.sh1vvy.companion.clocks.LocalClockFont

/**
 * The home screen: a face, the time and one line, on black. Stateless, so tests can draw it.
 *
 * @param drift -1 to 1 on each axis; read while drawing
 * @param onFace gets the face's place on screen, to tell a tap on it from one beside it
 * @param ink how strongly the clock is lit, 0 to 1; read while drawing
 * @param lineInk the same for the line under it
 * @param listening the conversation in characters and words, during a call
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
    room: () -> Int = { 0 },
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
    zoom: () -> Float = { 1f },
) {
    val spot = remember { Spot() }
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        val wide = maxWidth > maxHeight
        val scene = Scene(
            time, line, faceLabel, lightAngle, pose, ink, lineInk, onFace, listening, wakeWord, room, onWakeWord, cards,
            keepLine, weather, alarm, call, home, digitOffset, displayInk, faceActions, spot,
        )
        if (wide) WideStandby(scene, drift, zoom, maxWidth, maxHeight) else TallStandby(scene, drift, maxWidth, maxHeight)
        // Over everything, in both orientations: the mound sits on the bottom edge and only slides sideways.
        if (listening != null) {
            val kit = rememberVoiceKit()
            Canvas(Modifier.fillMaxSize().graphicsLayer().onGloballyPositioned { spot.screen = it }) {
                listening.clock.longValue   // a new frame redraws this, and only this
                listening.draw(
                    this, kit, spot.box(spot.words) ?: Rect.Zero, spot.mouth(center), drift().x * DRIFT_X.toPx(),
                    displayInk(), 1f - scene.compact().coerceIn(0f, 1f), spot.box(spot.controls),
                )
            }
        }
    }
}

/** Everything a layout draws from, so the two orientations share one list. */
internal class Scene(
    val time: String, val line: String, val faceLabel: String, val lightAngle: Float, val pose: () -> FacePose,
    val ink: () -> Float, val lineInk: () -> Float, val onFace: (LayoutCoordinates) -> Unit, val listening: Listening?,
    val wakeWord: Wake?, val room: () -> Int, val onWakeWord: (Boolean) -> Unit, val cards: CardStage?, val keepLine: Boolean,
    val weather: String?, val alarm: String?, val call: CallStrip?, val home: HomeDial?, val digitOffset: Offset,
    val displayInk: () -> Float, val faceActions: Modifier, val spot: Spot,
) {
    val compact = { cards?.compact?.invoke() ?: 0f }
    val clockInk = { ink() * displayInk() }
    val textInk = { lineInk() * displayInk() }
    /** 1 while what's said is on screen, and the status steps down to a small line. */
    val said = { listening?.let { it.clock.longValue; it.said } ?: 0f }
    val talking get() = call != null || listening != null
}

/**
 * Upright: Muse over the time. With a card, everything at home steps out, and Muse travels to the card's seat and
 * turns into what it's about.
 */
@Composable
private fun TallStandby(scene: Scene, drift: () -> Offset, maxWidth: Dp, maxHeight: Dp) = with(scene) {
    val portraitLift = if (home != null) 36.dp else min(120.dp, maxHeight * 0.135f)
    val resting = { (1f - compact() * 2f).coerceIn(0f, 1f) }
    val carded by remember(cards) { derivedStateOf { compact() > 0.02f } }
    val drifting = Modifier.graphicsLayer {
        val at = drift()
        // While the voice stands on the bottom edge, the stack keeps out of its way, gliding with it.
        val lowest = listening?.let { field ->
            field.clock.longValue   // follow the field's frames
            1f - (1f - LISTENING_LOWEST) * field.presence
        } ?: 1f
        translationX = at.x * DRIFT_X.toPx() + (cards?.nudge?.invoke() ?: 0f) * (1f - compact())
        // Keep large-text stacks inside the screen on shorter phones, with the full drift when there's room.
        val halfSlack = (maxHeight.toPx() - size.height) / 2f
        translationY = (minOf(at.y, lowest) * DRIFT_Y.toPx()).coerceIn(-halfSlack.coerceAtLeast(0f), (halfSlack + portraitLift.toPx()).coerceAtLeast(0f))
    }
    val lineWidth = maxWidth - (EDGE + 4.dp) * 2
    val faceSize = min(maxWidth * 0.8f, maxHeight * 0.42f) * if (talking) 0.72f else 1f
    val clockSize = min(maxWidth * 0.25f, 170.dp)
    // A card's words end above the call's row.
    val share = if (talking) TALKING_TALL else 1f
    val seat = cards?.muse
    val x by glide(seat?.x ?: .5f)
    val y by glide((seat?.y ?: .28f) * share)
    val r by glide((seat?.radius(maxWidth / maxHeight) ?: .15f) * share)
    val faceHere = { it: LayoutCoordinates -> spot.face = it; onFace(it) }
    val faceTarget = Modifier.then(faceActions).semantics {
        contentDescription = faceLabel
        traversalIndex = -1f
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { spot.screen = it }, Alignment.Center) {
        Column(drifting, Arrangement.Center, Alignment.CenterHorizontally) {
            if (talking) SmallClock(time, { clockInk() * resting() }, digitOffset, Modifier.padding(bottom = 6.dp))
            Box(
                Modifier.size(faceSize).onGloballyPositioned { spot.home = it; if (!carded) faceHere(it) }
                    .then(if (carded) Modifier else faceTarget),
            )
            if (talking) {
                val room = lineWidth / 6.7f * 3.2f
                Box(Modifier.size(lineWidth, room).onGloballyPositioned { spot.words = it }) {
                    BigStatus(line, keepLine, 26, 58) { textInk() * (1f - said()) * resting() }
                }
                if (!carded) CallRow(scene, Modifier.padding(top = 18.dp).widthIn(max = lineWidth))
            } else Box(Modifier.graphicsLayer { alpha = resting() }.then(if (carded) Modifier.clearAndSetSemantics {} else Modifier)) {
                if (home != null) {
                    DayClock(time, line, home, alarm, lineWidth, min(lineWidth * .395f, maxHeight * .39f), clockInk, digitOffset) {
                        if (wakeWord != null) WakeSwitch(wakeWord, room, onWakeWord, { 1f }, lineWidth * .5f)   // the column dims it
                    }
                } else {
                    Words(time, line, clockSize, lineWidth, clockInk, textInk, wakeWord, room, onWakeWord, weather, alarm, keepLine, digitOffset)
                }
            }
            // Lifts the group a little above centre, where the eye expects it.
            Spacer(Modifier.height(portraitLift))
        }
        Avatar(
            pose, lightAngle, Modifier.fillMaxSize().graphicsLayer(), form = if (carded) seat?.form ?: Form.Cloud else Form.Cloud,
            level = { seat?.level ?: 1f }, ink = displayInk,
            seat = {
                val at = drift()   // the stack moves with it, and so does this
                val card = compact().coerceIn(0f, 1f)
                val home = spot.box(spot.home)?.center ?: center
                val there = Offset(size.width * x + at.x * DRIFT_X.toPx(), size.height * y + at.y * DRIFT_Y_CARD.toPx())
                Seat(lerp(home, there, card), lerp(faceSize.toPx() * SEAT_SHARE, size.height * r, card))
            },
        )
        if (cards != null && carded) Box(
            Modifier.fillMaxSize().graphicsLayer {
                val at = drift()
                translationX = at.x * DRIFT_X.toPx()
                translationY = at.y * DRIFT_Y_CARD.toPx()
            },
        ) {
            Box(Modifier.size(maxWidth, maxHeight * share).graphicsLayer { alpha = ((compact() - 0.35f) / 0.65f).coerceIn(0f, 1f) * displayInk() }) { cards.content() }
            val target = max(cards.muse.radius(maxWidth / maxHeight) * maxHeight.value * share * 2f, 96f).dp
            Box(
                Modifier.offset(maxWidth * cards.muse.x - target / 2, maxHeight * cards.muse.y * share - target / 2).size(target)
                    .onGloballyPositioned(faceHere).then(faceTarget),
            )
            if (talking) CallRow(scene, Modifier.align(Alignment.BottomStart).padding(start = 41.dp, bottom = 44.dp).widthIn(max = lineWidth))
        }
    }
}

/**
 * In a call: how long it's been, and a plain way to end it, under the line. It drifts with everything else and
 * stays dim, because a call can last hours.
 *
 * @param elapsed null until someone is there
 */
class CallStrip(val elapsed: String?, val camera: CameraSwitch? = null, val onEnd: () -> Unit)

/** Where things are on screen, read while drawing because they drift. */
internal class Spot {
    var screen: LayoutCoordinates? = null
    var face: LayoutCoordinates? = null
    /** Where Muse sits upright with no card. State, so Muse follows it even when nothing else is moving. */
    var home by mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy())
    var words: LayoutCoordinates? = null
    var controls: LayoutCoordinates? = null

    fun box(of: LayoutCoordinates?): Rect? {
        val s = screen?.takeIf { it.isAttached } ?: return null
        return of?.takeIf { it.isAttached }?.let { s.localBoundingBoxOf(it, clipBounds = false) }
    }

    fun mouth(otherwise: Offset): Offset = box(face)?.center ?: otherwise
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
    wakeWord: Wake?, room: () -> Int, onWakeWord: (Boolean) -> Unit,
    weather: String?, alarm: String?, keepLine: Boolean, digitOffset: Offset,
) {
    // The clock fits the screen, not the font setting. The line under it does follow the setting.
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            time,
            Modifier.widthIn(max = lineWidth).graphicsLayer {
                alpha = ink()
                translationX = digitOffset.x
                translationY = digitOffset.y
            },
            style = LocalClockFont.current.style(dialStyle),
            autoSize = fitClock(clockSize * LocalClockFont.current.scale),
            maxLines = 1,
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // The clock’s font metrics already supply part of the gap below the digits.
        Spacer(Modifier.height(4.dp))
        val caption = @Composable { modifier: Modifier ->
            BasicText(
                line,
                modifier.graphicsLayer { alpha = lineInk() }.semantics {
                    if (keepLine) liveRegion = LiveRegionMode.Polite
                },
                style = labelStyle.copy(textAlign = TextAlign.Center),
                autoSize = fitLine(12, 15),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (wakeWord == null && weather == null) {
            caption(Modifier.widthIn(max = lineWidth))
        } else if (wakeWord == null) {
            Row(Modifier.widthIn(max = lineWidth), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "$weather  ·  ",
                    Modifier.graphicsLayer { alpha = lineInk() },
                    style = labelStyle,
                    maxLines = 1,
                )
                caption(Modifier.weight(1f, fill = false))
            }
        } else {
            caption(Modifier.widthIn(max = lineWidth))
            WakeSwitch(wakeWord, room, onWakeWord, ink, lineWidth)
        }
        if (alarm != null) AlarmLine(alarm, lineInk, Modifier.padding(top = 10.dp))
        }
    }
}

/**
 * Says plainly whether it's listening for its name. Tap to change it. While it listens, a few characters beside the
 * name stir with the sound in the room and lie flat when it's quiet.
 */
@Composable
internal fun WakeSwitch(wakeWord: Wake, room: () -> Int, onWakeWord: (Boolean) -> Unit, ink: () -> Float, width: Dp, height: Dp = 48.dp) {
    val label = stringResource(when (wakeWord) {
        Wake.Unavailable -> R.string.wake_unavailable
        Wake.Starting -> R.string.wake_starting
        Wake.Waiting -> R.string.wake_waiting
        else -> R.string.wake_label
    })
    val on = wakeWord == Wake.Listening || wakeWord == Wake.Starting || wakeWord == Wake.Waiting
    Box(
        Modifier.graphicsLayer { alpha = ink() }
            // A full finger's height, though the words are small; no grey flash on the black.
            .widthIn(min = 64.dp, max = width).heightIn(min = height)
            .semantics { contentDescription = label }
            .toggleable(on, remember { MutableInteractionSource() }, null, role = Role.Switch, onValueChange = onWakeWord)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (wakeWord == Wake.Listening) WakeWords("$label  ", room)
        else BasicText(
            if (wakeWord == Wake.Off) stringResource(R.string.wake_off) else label,
            Modifier.clearAndSetSemantics {},
            style = labelStyle.copy(color = if (on) HearthInk else HearthLine),
            autoSize = fitLine(11, 15), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** On its own, so a sound in the room redraws this and nothing else. */
@Composable
private fun WakeWords(name: String, room: () -> Int) = BasicText(
    buildAnnotatedString {
        append(name)
        withStyle(SpanStyle(color = HearthLine)) { append(ROOM[room().coerceIn(ROOM.indices)]) }
    },
    Modifier.clearAndSetSemantics {},
    style = labelStyle.copy(color = HearthInk),
    autoSize = fitLine(11, 15), maxLines = 1, overflow = TextOverflow.Ellipsis,
)

/** From a quiet room to a loud one. All one length, so nothing beside them moves. */
private val ROOM = listOf(".......", "...-...", "..-=-..", ".-=+=-.", "-=+#+=-")

/** The time when it isn't the subject. */
@Composable
internal fun SmallClock(time: String, ink: () -> Float, digitOffset: Offset, modifier: Modifier = Modifier, size: Dp = 38.dp) {
    BasicText(
        time,
        modifier.graphicsLayer { alpha = ink(); translationX = digitOffset.x; translationY = digitOffset.y },
        style = LocalClockFont.current.style(dialStyle).copy(fontSize = with(LocalDensity.current) { (size * LocalClockFont.current.scale).toSp() }),
        maxLines = 1,
    )
}

/** What's happening, said big while nobody has said anything yet. */
@Composable
internal fun BigStatus(line: String, live: Boolean, low: Int, high: Int, ink: () -> Float) {
    val sizes = with(LocalDensity.current) { remember(low, high, this) { TextAutoSize.StepBased(low.dp.toSp(), high.dp.toSp(), 1.sp) } }
    BasicText(
        line,
        Modifier.fillMaxSize().graphicsLayer { alpha = ink() }.semantics { if (live) liveRegion = LiveRegionMode.Polite },
        style = dialStyle.copy(textAlign = TextAlign.Start, lineHeight = 1.04.em, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.FirstLineTop)),
        autoSize = sizes, maxLines = 3, overflow = TextOverflow.Ellipsis,
    )
}

/** Shared with the gallery clocks. */
internal val HearthInk = Scheme.onSurface
// At daytime brightness the clock and supporting line land at 82% and 62% of the same ink.
internal val HearthLine = HearthInk.copy(alpha = 0.62f / 0.82f)
/** Small labels: dates, states, times beside the point. */
internal val labelStyle = TextStyle(color = HearthLine, fontFamily = GeistMono, fontSize = 15.sp, lineHeight = 24.sp)

/** Upright in a call, a card's share of the height: the call's row and the voice have the rest. */
private const val TALKING_TALL = .84f

// As far as the widest clock can go without leaving the screen: the further it travels, the less any one
// pixel is lit.
/** Small, because the type is big and set to clear edges: any more and the screen looks off centre. */
internal val DRIFT_X = 8.dp
/** The least room kept at each side, drift included. */
internal val EDGE = 36.dp
private val DRIFT_Y = 96.dp
internal val DRIFT_Y_WIDE = 20.dp
/** Up and down with a card, whose words reach nearly to the edges. It's never up for long. */
private val DRIFT_Y_CARD = 32.dp
/** How far down the stack may drift while listening, as a share of [DRIFT_Y]. */
private const val LISTENING_LOWEST = 0.2f

internal val dialStyle = TextStyle(
    fontFamily = InterTight, fontWeight = FontWeight.Medium, color = HearthInk, lineHeight = 1.em,
    textAlign = TextAlign.Center, letterSpacing = (-0.045).em, fontFeatureSettings = "tnum",
)
