package com.sh1vvy.companion.face

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/**
 * Everything the face needs for one frame. Poses are pure functions of time and mood, so they look
 * the same at any frame rate and can be drawn in a test.
 */
data class FacePose(
    /** -1 (breathed out) to 1 (breathed in). */
    val breath: Float = 0f,
    /** 0 closed, 1 open. */
    val eyeOpen: Float = 1f,
    /** Where it looks, -1 to 1 on each axis. */
    val gazeX: Float = 0f,
    val gazeY: Float = 0f,
    /** 0 resting, 1 fully awake. */
    val wake: Float = 0f,
    /** 0 up, 1 asleep. */
    val sleep: Float = 0f,
    /** 0 a smile, 1 wide open mid-word. */
    val mouth: Float = 0f,
    /** Extra light around it, 0 to 1. */
    val lift: Float = 0f,
    /** 0 smiling, 1 the small mouth of someone working something out. */
    val ponder: Float = 0f,
    /** 0 at ease, 1 all ears: head tilted, a little closer, eyes wide. Held through the silences. */
    val attend: Float = 0f,
    val seconds: Double = 0.0,
    val speaking: Float = 0f,
)

// Keep the phase and noise multiplications finite. A broken clock draws the first frame.
private fun frameTime(t: Double): Double =
    if (t in -Double.MAX_VALUE / 128.0..Double.MAX_VALUE / 128.0) t else 0.0

/**
 * @param t seconds since the face appeared
 * @param touchX where it was last touched, -1 to 1; it looks there while awake
 */
fun poseAt(t: Double, wake: Float, sleep: Float, touchX: Float = 0f, touchY: Float = 0f): FacePose {
    val seconds = frameTime(t)
    // Woken at night it only half opens its eyes.
    val lids = (1f - sleep) + sleep * wake * 0.45f
    val wander = 1f - wake
    val awakeEnough = 1f - sleep
    return FacePose(
        seconds = seconds,
        breath = sin(2.0 * PI * seconds / BREATH_S).toFloat(),
        eyeOpen = lids * (1f - blinkAt(seconds)),
        gazeX = glance(seconds, seed = 11) * wander * awakeEnough + touchX * wake,
        gazeY = glance(seconds, seed = 47) * 0.5f * wander * awakeEnough + touchY * wake,
        wake = wake,
        sleep = sleep,
    )
}

/**
 * The same face in a conversation. The three moods are how far into each one it is, 0 to 1, and fade
 * into each other.
 *
 * @param voice how loud whoever is talking is, 0 to 1
 */
fun FacePose.talking(t: Double, listening: Float, thinking: Float, speaking: Float, voice: Float, ringing: Float = 0f): FacePose {
    // Most frames are plain standby. Still clear any previous call expression on a reused pose.
    if (listening == 0f && thinking == 0f && speaking == 0f && ringing == 0f &&
        mouth == 0f && lift == 0f && ponder == 0f && attend == 0f && this.speaking == 0f
    ) return this

    val seconds = frameTime(t)
    val elsewhere = (1f - listening - thinking - speaking - ringing).coerceIn(0f, 1f)
    // It looks at you while either of you speaks, and up and away while it thinks.
    val pondering = sin(2.0 * PI * seconds / PONDER_S).toFloat()
    val pulse = 0.5f + 0.5f * sin(2.0 * PI * seconds / PULSE_S).toFloat()
    // At night it opens its eyes further to talk, but its light stays as low as when it's only woken.
    val open = 1f + 0.7f * sleep * (1f - elsewhere)
    return copy(
        eyeOpen = eyeOpen * open,
        gazeX = gazeX * elsewhere + thinking * 0.6f * pondering,
        gazeY = gazeY * elsewhere - thinking * 0.85f,
        speaking = speaking,
        mouth = speaking * voice,
        lift = (ringing * pulse * 0.55f + listening * voice + thinking * 0.45f * pulse + speaking * 0.35f * voice).coerceIn(0f, 1f) * (1f - 0.6f * sleep),
        ponder = thinking,
        attend = listening + ringing * (0.35f + 0.3f * pulse),
    )
}

/**
 * True while the eyes are blinking or looking somewhere new, or are about to. Breathing is slow enough
 * to draw with few frames; these aren't.
 */
fun eyesMoveSoon(t: Double): Boolean {
    val seconds = frameTime(t)
    val soon = seconds + LOOK_AHEAD_S
    if (blinkAt(seconds) > 0f || blinkAt(soon) > 0f) return true
    return glanceMoving(seconds) || glanceMoving(soon)
}

private fun glanceMoving(t: Double): Boolean {
    val cell = floor(t / GLANCE_EVERY_S)
    if (t - cell * GLANCE_EVERY_S > GLANCE_MOVE_S) return false
    return glanceTarget(cell - 1, 11) != glanceTarget(cell, 11)
}

/** 0 when the eyes are open, up to 1 mid-blink. One blink in each stretch of [BLINK_EVERY_S]. */
internal fun blinkAt(t: Double): Float {
    val cell = floor(t / BLINK_EVERY_S)
    val into = t - cell * BLINK_EVERY_S
    val start = 0.6 + noise(cell, 3) * (BLINK_EVERY_S - 1.6)
    val p = (into - start) / BLINK_S
    return if (p in 0.0..1.0) sin(PI * p).toFloat() else 0f
}

/** Mostly looks ahead, and now and then somewhere else, easing between the two. */
internal fun glance(t: Double, seed: Int): Float {
    val cell = floor(t / GLANCE_EVERY_S)
    val from = glanceTarget(cell - 1, seed)
    val to = glanceTarget(cell, seed)
    val p = ((t - cell * GLANCE_EVERY_S) / GLANCE_MOVE_S).coerceIn(0.0, 1.0)
    val eased = (p * p * (3 - 2 * p)).toFloat()
    return from + (to - from) * eased
}

private fun glanceTarget(cell: Double, seed: Int): Float =
    // Both axes share the decision to look away, so the eyes move once, not twice.
    if (noise(cell, 5) < 0.55) 0f else ((noise(cell, seed) * 2 - 1) * 0.8).toFloat()

/** Repeatable noise, 0 to 1. */
private fun noise(cell: Double, seed: Int): Double {
    val x = sin(cell * 127.1 + seed * 311.7) * 43758.5453
    return x - floor(x)
}

/** Longer than one resting frame, so a blink is never joined halfway. */
private const val LOOK_AHEAD_S = 0.12
private const val BREATH_S = 6.0
private const val PONDER_S = 6.5
private const val PULSE_S = 2.8
private const val BLINK_EVERY_S = 5.5
private const val BLINK_S = 0.24
private const val GLANCE_EVERY_S = 8.0
private const val GLANCE_MOVE_S = 0.7
