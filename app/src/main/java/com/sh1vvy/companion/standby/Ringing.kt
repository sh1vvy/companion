package com.sh1vvy.companion.standby

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.em
import com.sh1vvy.companion.face.CELL_H
import com.sh1vvy.companion.face.CELL_W
import com.sh1vvy.companion.face.Characters
import com.sh1vvy.companion.face.DEALS
import com.sh1vvy.companion.face.INK_RGB
import com.sh1vvy.companion.face.Seat
import com.sh1vvy.companion.face.chance
import com.sh1vvy.companion.face.noiseGlyph
import com.sh1vvy.companion.face.rememberCharacters
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.Avatar
import com.sh1vvy.companion.face.FacePose
import kotlin.math.exp
import kotlin.math.pow

/**
 * Muse is calling. Its name big, Muse itself, and two big words: Answer and Decline, set far apart. Tapping Muse
 * answers too. Each chime sends rings of characters out of it. A brush anywhere else does nothing, so a call is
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
    ) {
        val wide = maxWidth > maxHeight
        val w = maxWidth
        val h = maxHeight
        val answerLabel = stringResource(R.string.answer)
        val x = if (wide) .77f else .5f
        val y = if (wide) .47f else .52f
        val radius = if (wide) min(h * .25f, w * .125f) else min(w * .26f, h * .14f)
        val chars = rememberCharacters()
        Canvas(Modifier.fillMaxSize()) { ripples(chars, Offset(size.width * x, size.height * y), radius.toPx(), since(), glow) }
        Avatar(
            pose, lightAngle, Modifier.fillMaxSize(), ink = { lerp(.7f, 1f, glow) },
            seat = { Seat(Offset(size.width * x, size.height * y), radius.toPx()) },
        )
        val target = radius * 2.4f
        Box(
            Modifier.offset(w * x - target / 2, h * y - target / 2).size(target).onGloballyPositioned { at.face = it }.semantics {
                contentDescription = faceLabel
                onClick(answerLabel) { onTouch(); onAnswer(); true }
            },
        )
        val margin = if (wide) MARGIN else 32.dp
        Column(Modifier.padding(start = margin, end = margin, top = h * if (wide) .1f else .09f).width(if (wide) w * .52f else w - margin * 2)) {
            BigLine(name, if (wide) h.value * .27f else 92f, RingCallColors.OnSurface.copy(alpha = glow))
            BigLine(stringResource(R.string.ring_calling), if (wide) h.value * .11f else 38f, RingCallColors.OnSurfaceVariant.copy(alpha = glow))
        }
        Row(
            // Thumb height on a phone stood up on a desk, clear of the bottom edge.
            Modifier.align(Alignment.BottomStart).padding(start = margin, end = margin, bottom = if (wide) 22.dp else h * .07f)
                .width(if (wide) w * .5f else w - margin * 2),
            Arrangement.SpaceBetween,
        ) {
            BigWord(R.string.answer, RingCallColors.OnSurface.copy(alpha = lerp(.8f, 1f, glow)), since, onAnswer)
            BigWord(R.string.decline, RingCallColors.Error.copy(alpha = lerp(.85f, 1f, glow)), null, onDecline)
        }
    }
}

private class Places {
    var screen: LayoutCoordinates? = null
    var face: LayoutCoordinates? = null
}

@Composable
private fun BigLine(text: String, size: Float, ink: Color) {
    BasicText(
        text, style = dialStyle.copy(color = ink, lineHeight = 1.08.em),
        autoSize = fitLine(20, size.toInt().coerceAtLeast(21)), maxLines = 1,
    )
}

/** A big word to press, with room all round it. Answer breathes with the chime. */
@Composable
private fun BigWord(label: Int, ink: Color, pulse: (() -> Double)?, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier.heightIn(min = 80.dp).widthIn(min = 96.dp).clickable(source, null, role = Role.Button, onClick = onClick),
        Alignment.CenterStart,
    ) {
        BasicText(
            stringResource(label),
            Modifier.graphicsLayer { alpha = if (pressed) .5f else pulse?.let { lerp(.8f, 1f, answerSwell(it())) } ?: 1f },
            style = dialStyle.copy(color = ink), autoSize = fitLine(24, 44), maxLines = 1,
        )
    }
}

/** A ring of characters for each note of the chime, widening out of Muse and thinning as it goes. */
private fun DrawScope.ripples(chars: Characters, at: Offset, body: Float, since: Double, glow: Float) {
    val unit = density
    for (note in CHIME_NOTES_S.indices) {
        val p = rippleAt(since, note) ?: continue
        val radius = body * (1.2f + RIPPLE_REACH * easeOut(p))
        val fade = (1f - p).pow(1.6f) * .7f * glow
        val steps = (2 * PI * radius / (CELL_W * unit * 1.7f)).toInt()
        for (i in 0 until steps) {
            val turn = i * 2 * PI / steps
            val loose = (chance(i, 3 + note) - .5f) * 26f * unit * p
            chars.put(
                noiseGlyph(i, (since * DEALS).toInt()),
                at.x + (cos(turn) * (radius + loose)).toFloat() - CELL_W * unit / 2,
                at.y + (sin(turn) * (radius + loose)).toFloat() + CELL_H * unit / 3,
                unit, INK_RGB, fade * (.4f + .6f * chance(i, 7)),
            )
        }
    }
    chars.flush(this)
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
private const val NIGHT_GLOW = 0.6f
