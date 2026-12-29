package com.sh1vvy.companion.face

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.sh1vvy.companion.face.Expression.*
import com.sh1vvy.companion.standby.Pace
import com.sh1vvy.companion.standby.rememberFaceClock
import kotlin.math.min
import kotlin.math.sin

enum class Expression {
    Idle, Listening, Thinking, Speaking, Happy, Wink, Love, StarStruck, Surprised,
    Sleepy, Celebrating, Concerned, Dizzy,
}

enum class Presence { Small, Large }

/**
 * Pass an existing seconds clock to synchronise several avatars. Otherwise use the same
 * lifecycle and low-power pacing as standby. Voice is a normalised envelope, read at draw time.
 */
@Composable
fun Avatar(
    expression: Expression,
    modifier: Modifier = Modifier,
    presence: Presence = Presence.Large,
    voice: (() -> Float)? = null,
    seconds: (() -> Double)? = null,
) {
    val clock = if (seconds == null) {
        val pace = when {
            !ValueAnimator.areAnimatorsEnabled() -> Pace.Still
            expression == Idle -> Pace.Resting
            expression == Sleepy -> Pace.Asleep
            else -> Pace.Awake
        }
        rememberFaceClock(pace)
    } else null
    // Independent weights let an interrupted reaction fade from its current frame.
    val weights = Expression.entries.map {
        animateFloatAsState(if (it == expression) 1f else 0f, tween(320), label = it.name)
    }
    val mix = remember(weights) { Mix { weights[it.ordinal].value } }
    Avatar(
        pose = {
            val t = seconds?.invoke() ?: requireNotNull(clock).doubleValue
            val level = voice?.invoke()?.coerceIn(0f, 1f) ?: (.55f + .4f * sin(t * 13).toFloat())
            poseAt(t, 1f - mix[Idle] - mix[Sleepy], mix[Sleepy])
                .talking(t, mix[Listening], mix[Thinking], mix[Speaking], level)
        },
        lightAngle = -2f,
        modifier = modifier.size(if (presence == Presence.Small) 76.dp else 280.dp),
        mix = mix,
    )
}

internal class Mix(private val weight: (Expression) -> Float) {
    operator fun get(expression: Expression) = weight(expression)
    companion object { val Neutral = Mix { 0f } }
}

/** Standby already interpolates wake, touch, night, call and ring independently on its own clock. */
@Composable
internal fun Avatar(
    pose: () -> FacePose,
    lightAngle: Float,
    modifier: Modifier,
    mix: Mix = Mix.Neutral,
    form: Form = Form.Cloud,
    level: () -> Float = { 1f },
    ink: () -> Float = { 1f },
    seat: (DrawScope.(FacePose) -> Seat)? = null,
) {
    val chars = rememberCharacters()
    val shape = rememberShape(form)
    Canvas(modifier) {
        val now = pose()
        val at = seat?.invoke(this, now) ?: Seat(center, size.minDimension * SEAT_SHARE)
        // The characters keep their size, except on a body too small to be made of them.
        val unit = min(density, at.radius / SMALLEST_RADIUS)
        drawMuse(chars, now, at, unit, lightAngle, shape.now, shape.was, shape.turned.value, mix, ink(), level())
    }
}

/** What it is, what it was, and how far it has turned from one to the other. */
@Stable
internal class Shape(form: Form) {
    var now by mutableStateOf(form)
    var was by mutableStateOf(form)
    val turned = Animatable(1f)
}

@Composable
internal fun rememberShape(form: Form): Shape {
    val shape = remember { Shape(form) }
    LaunchedEffect(form) {
        if (shape.now == form) return@LaunchedEffect
        shape.turned.snapTo(0f)
        shape.was = shape.now
        shape.now = form
        shape.turned.animateTo(1f, tween(900, easing = LinearEasing))
    }
    return shape
}

/** The body's radius in a square box that holds all of it. */
internal const val SEAT_SHARE = .39f
/** In dp. Below this the characters shrink with the body, so it still has a shape. */
private const val SMALLEST_RADIUS = 40f
