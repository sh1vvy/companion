package com.sh1vvy.companion.standby

import android.animation.ValueAnimator
import android.text.format.DateFormat
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.eyesMoveSoon
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.muse.Link
import com.sh1vvy.companion.muse.Muse
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

@Composable
fun StandbyScreen(muse: Muse, onConnect: () -> Unit) {
    val context = LocalContext.current
    val first = remember { context.readMoment() }
    val moment by remember { context.moments() }.collectAsStateWithLifecycle(first)
    val night = isNight(moment.now.toLocalTime())
    val link by muse.link.collectAsStateWithLifecycle()
    val connect by rememberUpdatedState(onConnect)

    // Each touch wakes it for a little while; touching again starts the wait over.
    var touches by remember { mutableIntStateOf(0) }
    var touch by remember { mutableStateOf(Offset.Zero) }
    var awake by remember { mutableStateOf(false) }
    LaunchedEffect(touches) {
        if (touches == 0) return@LaunchedEffect
        awake = true
        delay(AWAKE_MS)
        awake = false
    }

    // Left alone for a while, the clock dims: it's the brightest thing here, and the first that would burn in.
    var alone by remember { mutableStateOf(false) }
    LaunchedEffect(touches) {
        alone = false
        delay(ALONE_MS)
        alone = true
    }
    val dayInk = animateFloatAsState(if (alone) 0.6f else 0.82f, tween(4_000), label = "dayInk")

    val moving = remember { ValueAnimator.areAnimatorsEnabled() }
    val wake = animateFloatAsState(
        if (awake) 1f else 0f,
        // Quick and a little springy to wake, slow to settle.
        if (awake) spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow) else tween(2_600, easing = FastOutSlowInEasing),
        label = "wake",
    )
    val sleep = animateFloatAsState(if (night) 1f else 0f, tween(4_000, easing = FastOutSlowInEasing), label = "sleep")
    val seconds = rememberFaceClock(
        pace = when {
            !moving -> Pace.Still
            awake -> Pace.Awake
            night -> Pace.Asleep
            else -> Pace.Resting
        },
    )
    val drift = rememberDrift(moment.now, seconds, moving)

    MatchTheRoom(night, awake)

    val haptics = LocalHapticFeedback.current
    val wakeLabel = stringResource(R.string.wake)
    val connectLabel = stringResource(R.string.connect)
    StandbyLayout(
        time = clockText(moment.now),
        line = if (awake && link == Link.Unpaired) stringResource(R.string.hold_to_connect) else lineText(glanceFor(moment), moment.now),
        faceLabel = stringResource(
            when {
                awake -> R.string.face_awake
                night -> R.string.face_asleep
                else -> R.string.face_resting
            },
        ),
        lightAngle = lightAngleAt(moment.now.toLocalTime()),
        pose = { poseAt(seconds.value, wake.value.coerceIn(0f, 1.15f), sleep.value, touch.x, touch.y) },
        drift = drift,
        ink = { lerp(lerp(dayInk.value, minOf(dayInk.value, 0.64f), sleep.value), 1f, (wake.value * (1f - 0.5f * sleep.value)).coerceIn(0f, 1f)) },
        modifier = Modifier
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { connect() }, onPress = { at ->
                    touch = Offset(
                        (at.x / size.width * 2 - 1).coerceIn(-1f, 1f),
                        (at.y / size.height * 2 - 1).coerceIn(-1f, 1f),
                    )
                    touches++
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                })
            }
            .semantics {
                onClick(wakeLabel) { touch = Offset.Zero; touches++; true }
                onLongClick(connectLabel) { connect(); true }
            },
    )
}

/**
 * Seconds for the face to move by. This screen is on all day, so breathing gets about 12 frames a
 * second and only blinks, glances and waking get every frame. Stops while the app is out of sight.
 */
@Composable
private fun rememberFaceClock(pace: Pace): State<Double> {
    val seconds = remember { mutableDoubleStateOf(0.0) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(pace, owner) {
        if (pace == Pace.Still) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameNanos { it }
            while (true) {
                val smooth = pace == Pace.Awake || (pace == Pace.Resting && eyesMoveSoon(seconds.doubleValue))
                if (!smooth) delay(SLOW_FRAME_MS)
                val frame = withFrameNanos { it }
                seconds.doubleValue += (frame - last) / 1e9
                last = frame
            }
        }
    }
    return seconds
}

private enum class Pace { Still, Asleep, Resting, Awake }

/** Glides to each minute's position too slowly to notice, on the face's own frames so it costs none extra. */
@Composable
internal fun rememberDrift(now: ZonedDateTime, seconds: State<Double>, moving: Boolean): () -> Offset {
    val minute = now.toEpochSecond() / 60
    val target = driftAt(minute).let { (x, y) -> Offset(x, y) }
    var glide by remember { mutableStateOf(Glide(target, target, 0.0)) }
    LaunchedEffect(minute) {
        val here = if (moving) glide.at(seconds.value) else target
        glide = Glide(here, target, seconds.value)
    }
    return { glide.at(seconds.value) }
}

private data class Glide(val from: Offset, val to: Offset, val since: Double) {
    fun at(seconds: Double): Offset =
        lerp(from, to, FastOutSlowInEasing.transform(((seconds - since) / DRIFT_S).coerceIn(0.0, 1.0).toFloat()))
}

/** Follows the light in the room, for this app only. Without a light sensor the phone's setting stays. */
@Composable
private fun MatchTheRoom(night: Boolean, awake: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val context = LocalContext.current
    val lux by remember { context.roomLight() }.collectAsStateWithLifecycle(null)
    val level = remember { Animatable(-1f) }
    val target = lux?.let { brightnessFor(it, night, awake) } ?: return
    // Ignore flicker, so a passing shadow doesn't make the screen pulse.
    var settled by remember { mutableStateOf(target) }
    if (abs(target - settled) > maxOf(0.008f, settled * 0.15f)) settled = target
    LaunchedEffect(settled) {
        if (level.value < 0f) level.snapTo(settled)
        level.animateTo(settled, tween(if (awake) 350 else 1_800)) {
            window.attributes = window.attributes.apply { screenBrightness = value }
        }
        window.attributes = window.attributes.apply { screenBrightness = settled }
    }
}

@Composable
private fun clockText(at: ZonedDateTime): String {
    val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm"
    return at.format(DateTimeFormatter.ofPattern(pattern, currentLocale()))
}

@Composable
private fun lineText(glance: Glance, now: ZonedDateTime): String = when (glance) {
    is Glance.LowBattery -> stringResource(R.string.battery_low, glance.percent)
    is Glance.Alarm -> {
        val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm a"
        val time = glance.at.format(DateTimeFormatter.ofPattern(pattern, currentLocale()))
        stringResource(R.string.alarm_at, time)
    }
    Glance.Date -> {
        val locale = currentLocale()
        now.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale))
    }
}

@Composable
private fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

private const val AWAKE_MS = 8_000L
private const val ALONE_MS = 10 * 60_000L

/** Slightly under 1/12 s, to land on that frame instead of the one after it. */
private const val SLOW_FRAME_MS = 73L
private const val DRIFT_S = 6.0
