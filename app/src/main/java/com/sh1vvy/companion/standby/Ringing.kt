package com.sh1vvy.companion.standby

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.InstrumentSans
import com.sh1vvy.companion.Palette
import com.sh1vvy.companion.R
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.cards.GlyphIcon
import com.sh1vvy.companion.cards.pressable
import com.sh1vvy.companion.face.Face
import com.sh1vvy.companion.face.FacePose
import kotlin.math.exp
import kotlin.math.pow

/**
 * Muse calling: the whole screen is about it for up to 30 seconds. The face comes forward, large, and light
 * rings out of it in time with the chime. Answer and Decline are big and far apart; tapping the face answers
 * too. A brush anywhere else does nothing, so a call is never declined by accident. Stateless, so tests can
 * draw it.
 *
 * Lit pixels are few and it never lasts long: the rings are thin, Answer is the one filled shape.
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
        modifier.fillMaxSize().background(Color.Black)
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
        val faceSize = if (wide) min(maxHeight * 0.72f, maxWidth * 0.40f) else min(maxWidth * 0.86f, maxHeight * 0.46f)
        val answerLabel = stringResource(R.string.answer)
        val face = @Composable {
            Box(Modifier.size(faceSize).drawBehind { drawRipples(since(), glow) }) {
                Face(
                    pose, lightAngle,
                    Modifier.size(faceSize).onGloballyPositioned { at.face = it }.semantics {
                        contentDescription = faceLabel
                        onClick(answerLabel) { onTouch(); onAnswer(); true }
                    },
                )
            }
        }
        val title = @Composable { Title(name, if (wide) 52.sp else 58.sp) }
        val buttons = @Composable { gap: Dp -> Buttons(since, glow, gap, onAnswer, onDecline) }

        if (wide) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                face()
                Spacer(Modifier.width(w * 0.08f))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    title()
                    Spacer(Modifier.height(min(54.dp, h * 0.13f)))
                    buttons(w * 0.08f)
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(0.9f))
                title()
                Spacer(Modifier.weight(0.5f))
                face()
                Spacer(Modifier.weight(0.9f))
                buttons(w * 0.26f)
                // Thumb height on a phone stood up on a desk, clear of the bottom edge.
                Spacer(Modifier.height(min(96.dp, h * 0.1f)))
            }
        }
    }
}

private class Places {
    var screen: LayoutCoordinates? = null
    var face: LayoutCoordinates? = null
}

@Composable
private fun Title(name: String, size: androidx.compose.ui.unit.TextUnit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            name,
            style = TextStyle(
                color = RingInk, fontFamily = InstrumentSans, fontSize = size, lineHeight = size,
                letterSpacing = (-0.035).em, textAlign = TextAlign.Center,
            ),
            maxLines = 1,
        )
        Spacer(Modifier.height(10.dp))
        BasicText(
            stringResource(R.string.ring_calling),
            style = TextStyle(color = RingLine, fontFamily = InstrumentSans, fontSize = 19.sp, lineHeight = 24.sp, textAlign = TextAlign.Center),
            maxLines = 1,
        )
    }
}

@Composable
private fun Buttons(since: () -> Double, glow: Float, gap: Dp, onAnswer: () -> Unit, onDecline: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Top) {
        RoundButton(stringResource(R.string.decline), onDecline) { shape ->
            Box(
                Modifier.size(BUTTON).border(1.5.dp, DeclineInk.copy(alpha = 0.9f), shape),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.Phone, 32.dp, DeclineInk, Modifier.graphicsLayer { rotationZ = 135f }) }
        }
        RoundButton(stringResource(R.string.answer), onAnswer) { shape ->
            Box(
                Modifier.size(BUTTON)
                    // Swells a little with each chime, and a soft light spills round it.
                    .drawBehind {
                        val swell = answerSwell(since())
                        val r = size.minDimension / 2
                        drawCircle(
                            Brush.radialGradient(
                                0f to Palette.Glow.copy(alpha = 0.30f * glow * (0.5f + swell)),
                                1f to Color.Transparent,
                                center = center, radius = r * 1.9f,
                            ),
                            radius = r * 1.9f,
                        )
                    }
                    .graphicsLayer { val s = 1f + 0.06f * answerSwell(since()); scaleX = s; scaleY = s }
                    .background(AnswerFill.copy(alpha = lerp(0.7f, 1f, glow)), shape),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.Phone, 32.dp, AnswerInk) }
        }
    }
}

@Composable
private fun RoundButton(label: String, onClick: () -> Unit, circle: @Composable (RoundedCornerShape) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val corner by animateFloatAsState(if (pressed) 22f else 38f, spring(0.75f, 750f), label = "ring button")
    Column(
        Modifier.pressable(label, source = source, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        circle(RoundedCornerShape(corner.toInt()))
        Spacer(Modifier.height(14.dp))
        BasicText(label, style = TextStyle(color = RingLine, fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp))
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
            Palette.Glow.copy(alpha = 0.10f * fade * glow),
            radius = radius, center = center, style = Stroke(lerp(18.dp.toPx(), 34.dp.toPx(), p)),
        )
        drawCircle(
            Palette.Light.copy(alpha = 0.55f * fade * glow),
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
private val BUTTON = 80.dp

private val RingInk = Color(0xFFF4E4CC)
private val RingLine = RingInk.copy(alpha = 0.72f)
private val AnswerFill = Color(0xFFEDBF88)
private val AnswerInk = Color(0xFF1A120A)
private val DeclineInk = Color(0xFFE0907E)
