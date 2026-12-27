package com.sh1vvy.companion.standby

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.Palette
import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.Avatar
import com.sh1vvy.companion.face.FacePose
import kotlin.math.exp
import kotlin.math.pow

/**
 * Muse calling: the whole screen is about it for up to 30 seconds. The face comes forward, large, and light
 * rings out of it in time with the chime. Answer and Decline are large, unmissable M3 Expressive stadium
 * buttons set far apart; tapping the face answers too. A brush anywhere else does nothing, so a call is
 * never declined by accident. Stateless, so tests can draw it.
 *
 * Lit pixels stay restrained on true black and gently dimmed at night.
 *
 * @param since seconds since it started ringing; read while drawing, so the chime and rings stay in step
 * @param night quieter light, for 2am
 */
@Composable
fun RingingLayout(
    name: String,
    faceLabel: String,
    lightAngle: Float,
    pose: () -> FacePose,
    since: () -> Double,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
    night: Boolean = false,
    onTouch: () -> Unit = {},
) {
    val at = remember { Places() }
    val glow = if (night) NIGHT_GLOW else 1f
    val answer by rememberUpdatedState(onAnswer)
    val touched by rememberUpdatedState(onTouch)
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .displayCutoutPadding()
            .onGloballyPositioned { at.screen = it }
            // Swallows every touch meant for standby underneath. Only the face answers.
            .pointerInput(Unit) {
                detectTapGestures(onPress = { touched() }, onTap = { tap ->
                    val s = at.screen?.takeIf { it.isAttached } ?: return@detectTapGestures
                    val f = at.face?.takeIf { it.isAttached } ?: return@detectTapGestures
                    if (s.localBoundingBoxOf(f).contains(tap)) answer()
                })
            },
        Alignment.Center,
    ) {
        val wide = maxWidth > maxHeight
        val w = maxWidth
        val h = maxHeight
        val faceSize = if (wide) min(h * 0.72f, w * 0.39f) else min(w * 0.84f, h * 0.44f)
        val panelWidth = if (wide) min(w * 0.48f, 440.dp) else w - 40.dp
        val answerLabel = stringResource(R.string.answer)
        val face = @Composable {
            Box(Modifier.size(faceSize).drawBehind { drawRipples(since(), glow) }) {
                Avatar(
                    pose, lightAngle,
                    Modifier.size(faceSize).onGloballyPositioned { at.face = it }.semantics {
                        contentDescription = faceLabel
                        onClick(answerLabel) { onTouch(); onAnswer(); true }
                    },
                )
            }
        }
        val title = @Composable { Title(name, wide, panelWidth, glow) }
        val buttons = @Composable { gap: Dp -> ExpressiveCallActions(since, glow, wide, gap, onAnswer, onDecline) }

        if (wide) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                face()
                Spacer(Modifier.width(w * 0.06f))
                Column(Modifier.widthIn(max = panelWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                    title()
                    Spacer(Modifier.height(min(48.dp, h * 0.11f)))
                    buttons(min(44.dp, w * 0.05f))
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.weight(0.85f))
                title()
                Spacer(Modifier.weight(0.45f))
                face()
                Spacer(Modifier.weight(0.85f))
                buttons(min(44.dp, w * 0.12f))
                // Thumb height on a phone stood up on a desk, clear of the bottom edge.
                Spacer(Modifier.height(min(84.dp, h * 0.09f)))
            }
        }
    }
}

private class Places {
    var screen: LayoutCoordinates? = null
    var face: LayoutCoordinates? = null
}

@Composable
private fun Title(name: String, wide: Boolean, maxWidth: Dp, glow: Float) {
    val inkAlpha = lerp(0.76f, 1f, glow)
    Column(Modifier.widthIn(max = maxWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            name,
            style = RingCallType.displayCaller(if (wide) 52.sp else 58.sp)
                .copy(color = RingCallColors.OnSurface.copy(alpha = inkAlpha)),
            autoSize = fitLine(34, if (wide) 52 else 58),
            maxLines = 1,
        )
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier
                .clip(RingCallShapes.Pill)
                .background(RingCallColors.PrimaryContainer.copy(alpha = lerp(0.65f, 1f, glow)))
                .border(1.dp, RingCallColors.Primary.copy(alpha = 0.30f * glow), RingCallShapes.Pill)
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(8.dp)) {
                drawCircle(RingCallColors.Primary.copy(alpha = inkAlpha))
            }
            Spacer(Modifier.width(9.dp))
            BasicText(
                stringResource(R.string.ring_calling),
                style = RingCallType.LabelLarge.copy(
                    color = RingCallColors.OnPrimaryContainer.copy(alpha = inkAlpha),
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                ),
                autoSize = fitLine(13, 16),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ExpressiveCallActions(
    since: () -> Double,
    glow: Float,
    wide: Boolean,
    gap: Dp,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
) {
    val buttonWidth = if (wide) 124.dp else 132.dp
    val buttonHeight = if (wide) 80.dp else 84.dp
    Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Top) {
        StadiumActionButton(
            label = stringResource(R.string.decline),
            symbol = CallSymbol.CallEnd,
            container = RingCallColors.Error.copy(alpha = lerp(0.68f, 1f, glow)),
            content = RingCallColors.OnError.copy(alpha = lerp(0.82f, 1f, glow)),
            rim = RingCallColors.OnError.copy(alpha = 0.14f * glow),
            width = buttonWidth,
            height = buttonHeight,
            glow = glow,
            pulse = null,
            onClick = onDecline,
        )
        StadiumActionButton(
            label = stringResource(R.string.answer),
            symbol = CallSymbol.Call,
            container = RingCallColors.Primary.copy(alpha = lerp(0.70f, 1f, glow)),
            content = RingCallColors.OnPrimary,
            rim = Palette.Light.copy(alpha = 0.25f * glow),
            width = buttonWidth,
            height = buttonHeight,
            glow = glow,
            pulse = since,
            onClick = onAnswer,
        )
    }
}

@Composable
private fun StadiumActionButton(
    label: String,
    symbol: CallSymbol,
    container: Color,
    content: Color,
    rim: Color,
    width: Dp,
    height: Dp,
    glow: Float,
    pulse: (() -> Double)?,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) 0.93f else 1f, RingCallMotion.fastSpatial(), label = "ringPress")
    val restingRadius = height / 2
    val radius by animateDpAsState(morphedRadius(pressed, restingRadius, 24.dp), RingCallMotion.fastSpatial(), label = "ringCorner")
    val shape = RoundedCornerShape(radius)
    val labelAlpha = lerp(0.68f, 0.88f, glow)

    Column(
        Modifier
            .widthIn(min = width, max = width + 24.dp)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(width, height)
                .then(
                    if (pulse != null) {
                        Modifier
                            // Swells with each chime while warm light blooms softly around the pill.
                            .drawBehind {
                                val swell = answerSwell(pulse())
                                val r = size.maxDimension * 0.88f
                                drawCircle(
                                    Brush.radialGradient(
                                        0f to RingCallColors.Primary.copy(alpha = 0.30f * glow * (0.5f + swell)),
                                        1f to Color.Transparent,
                                        center = center,
                                        radius = r,
                                    ),
                                    radius = r,
                                )
                            }
                            .graphicsLayer {
                                val s = pressScale * (1f + 0.055f * answerSwell(pulse()))
                                scaleX = s
                                scaleY = s
                            }
                    } else {
                        Modifier.graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                    },
                )
                .clip(shape)
                .background(container)
                .border(1.dp, rim, shape),
            contentAlignment = Alignment.Center,
        ) {
            CallSymbolIcon(symbol, 34.dp, content)
        }
        Spacer(Modifier.height(14.dp))
        BasicText(
            label,
            style = RingCallType.LabelLarge.copy(color = RingCallColors.OnSurface.copy(alpha = labelAlpha)),
            autoSize = fitLine(14, 17),
            maxLines = 1,
        )
    }
}

/** Two thin rings for each chime, one per note, widening out of the face and fading as they go. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRipples(since: Double, glow: Float) {
    val body = size.minDimension * BODY
    for (note in CHIME_NOTES_S.indices) {
        val p = rippleAt(since, note) ?: continue
        val radius = body * (1f + RIPPLE_REACH * easeOut(p))
        val fade = (1f - p).pow(1.6f)
        // A wide soft band under a crisp line, so it reads as light and not as a drawn circle.
        drawCircle(
            Palette.Glow.copy(alpha = 0.11f * fade * glow),
            radius = radius, center = center, style = Stroke(lerp(18.dp.toPx(), 34.dp.toPx(), p)),
        )
        drawCircle(
            Palette.Light.copy(alpha = 0.56f * fade * glow),
            radius = radius, center = center, style = Stroke(lerp(2.5.dp.toPx(), 1.dp.toPx(), p)),
        )
    }
}

/**
 * How far a ring has spread, 0 to 1, or null if it isn't out. Each chime ([RING_PERIOD_S]) sends one ring per
 * note, and each has faded before the next chime, leaving a moment of stillness.
 */
internal fun rippleAt(since: Double, note: Int): Float? {
    if (since < 0) return null
    val age = since % RING_PERIOD_S - CHIME_NOTES_S[note]
    if (age < 0 || age >= RIPPLE_S) return null
    return (age / RIPPLE_S).toFloat()
}

/** 1 just as a chime starts, easing back to 0 before the next. */
internal fun answerSwell(since: Double): Float {
    if (since < 0) return 0f
    val into = since % RING_PERIOD_S
    return exp(-into / 0.45).toFloat()
}

private fun easeOut(p: Float) = 1f - (1f - p) * (1f - p) * (1f - p)

/** One chime and its rings; the face's own pulse has the same period. */
internal const val RING_PERIOD_S = 2.8
/** When each note of the chime sounds, from the start of a period. */
internal val CHIME_NOTES_S = doubleArrayOf(0.0, 0.24)
private const val RIPPLE_S = 2.4
/** Rings spread to this many body radii beyond the body. */
private const val RIPPLE_REACH = 0.85f
/** The face's body radius as a share of its canvas, as Face draws it awake. */
private const val BODY = 0.36f * 1.05f * 1.04f
private const val NIGHT_GLOW = 0.6f
