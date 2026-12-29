package com.sh1vvy.companion.clocks

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.dp
import com.sh1vvy.companion.Motion
import kotlinx.coroutines.delay

/**
 * The rotation shell: the chosen clock full screen, then (only when there's something to say) [words] with the
 * same clock small in the corner, then the clock again. It drifts and dims like the rest of standby: the whole
 * picture travels with [drift] (-1 to 1 on each axis, ±8 dp across and ±20 dp up and down, standby's sideways
 * drift) and is lit at [ink], 0 to 1, read while drawing.
 *
 * [zoom] is its size this minute, breathing about the middle as the Hearth clock does.
 *
 * Motion is only the 1.2 s flow between the two; at rest nothing animates.
 */
@Composable
fun ClockStandby(
    face: ClockFace,
    moment: ClockMoment,
    drift: () -> Offset,
    ink: () -> Float,
    modifier: Modifier = Modifier,
    words: RotationWords? = null,
    mood: CloudMood? = null,
    shift: Offset = Offset.Zero,
    zoom: () -> Float = { 1f },
    onAvatar: (LayoutCoordinates) -> Unit = {},
) {
    val rotation = rememberRotation(words != null)
    Box(modifier.fillMaxSize().background(Color.Black)) {
        ClockScreen(
            face, moment,
            Modifier.graphicsLayer {
                val at = drift()
                translationX = at.x * CLOCK_DRIFT_X.toPx()
                translationY = at.y * CLOCK_DRIFT_Y.toPx()
                scaleX = zoom()
                scaleY = scaleX
                alpha = ink().coerceIn(0f, 1f)
            },
            mood = mood, words = words, rotation = { rotation.value }, shift = shift, onAvatar = onAvatar,
        )
    }
}

/** Standby's sideways drift, so a clock face burns in no more than the Hearth clock does. */
internal val CLOCK_DRIFT_X = 8.dp
internal val CLOCK_DRIFT_Y = 20.dp

/** 0 with the clock full screen, 1 with it in the corner. Follows [rotationAt] on the wall clock. */
@Composable
private fun rememberRotation(hasWords: Boolean): Animatable<Float, *> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(hasWords) {
        while (true) {
            val (part, left) = rotationAt(System.currentTimeMillis() / 1000, hasWords)
            progress.animateTo(if (part == Rotation.Words) 1f else 0f, tween(ROTATION_FLOW_MS, easing = Motion.emphasized))
            if (!hasWords) break
            delay(left * 1000L)
        }
    }
    return progress
}

private const val ROTATION_FLOW_MS = 1_200
