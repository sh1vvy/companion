package com.sh1vvy.companion.standby

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.sqrt

/** One visual wake per approach or pickup. Require a far/still reading first, including on resume. */
internal class Approach {
    private var far = false
    private var still = false
    private var readyAt = 0L

    fun proximity(cm: Float, range: Float, ms: Long): Boolean {
        if (!cm.isFinite() || cm < 0 || cm > range || !range.isFinite() || range <= 0) return false
        val near = cm < minOf(range, 5f)
        val edge = far && near
        far = !near
        return edge && accept(ms)
    }

    fun motion(x: Float, y: Float, z: Float, ms: Long): Boolean {
        val change = abs(sqrt(x * x + y * y + z * z) - 9.81f)
        if (!change.isFinite()) return false
        if (change < 0.45f) still = true
        if (!still || change < 2f) return false
        still = false
        return accept(ms)
    }

    private fun accept(ms: Long): Boolean {
        if (ms < readyAt) return false
        readyAt = ms + 30_000
        return true
    }
}

/** Physical pixels, on top of the whole stack's 47/71 minute glide. Visit all 35 positions. */
internal fun digitShift(minute: Long): Offset {
    val step = Math.floorMod(minute, 35L).toInt()
    return Offset((step * 2 % 7 - 3).toFloat(), (step * 3 % 5 - 2).toFloat())
}

internal const val DIM_PERIOD_MS = 300_000L
internal const val DIP_MS = 12_000L
internal const val DEEP_IDLE_MS = 1_800_000L

internal fun displayInk(idleMs: Long, idleDim: Boolean, microDim: Boolean): Float {
    val base = if (idleDim && idleMs >= DEEP_IDLE_MS) 0.84f else 1f
    val dip = microDim && idleMs >= DIM_PERIOD_MS && idleMs % DIM_PERIOD_MS < DIP_MS
    return if (dip) base * 0.93f else base
}

/** Milliseconds until the next dim transition, or null when no further transition will happen. */
internal fun nextDisplayCareDelayMs(idleMs: Long, idleDim: Boolean, microDim: Boolean): Long? {
    val phase = idleMs % DIM_PERIOD_MS
    return when {
        microDim && idleMs >= DIM_PERIOD_MS && phase < DIP_MS -> DIP_MS - phase
        microDim -> DIM_PERIOD_MS - phase
        idleDim && idleMs < DEEP_IDLE_MS -> DEEP_IDLE_MS - idleMs
        else -> null
    }
}
