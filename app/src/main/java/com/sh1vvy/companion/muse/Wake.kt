package com.sh1vvy.companion.muse

import android.media.AudioRecord
import androidx.annotation.Keep
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** [Waiting]: it's on, but the microphone can't be had just now, so it tries again every little while. */
enum class Wake { Off, Starting, Listening, Waiting, Unavailable }

internal fun wakeEnabled(preferences: Map<String, *>) = preferences["hey_muse"] == true

internal fun canListen(enabled: Boolean, visible: Boolean, link: Link, call: Call) =
    enabled && visible && link != Link.Unpaired && call.available

/**
 * Standby only. Lifts everything by the same steady amount, so a soft voice reaches the detector with its shape intact.
 * A loud one eases the lift down at once, and it creeps back over several seconds. It must never follow the words:
 * a boost that jumped as they began made the detector miss more soft voices than no boost at all.
 */
internal class WakeGain {
    private var floor = 0f
    private var gain = STEADY
    /** How far the room is above its own quiet right now, 0 to 4. Falls a step at a time. Only this leaves here, never sound. */
    var loud = 0
        private set

    fun apply(frame: ByteArray) {
        val level = rms(frame)
        val above = if (floor == 0f || level < 25f) 0f else level / floor
        loud = maxOf(if (above < 2f) 0 else if (above < 4f) 1 else if (above < 8f) 2 else if (above < 16f) 3 else 4, loud - 1)
        // Digital silence at startup or during capture suppression isn't room tone.
        if (level == 0f) return
        if (floor == 0f) floor = level
        // Learn the room: drops quickly, rises slowly, so a phrase doesn't become its quiet.
        floor += (level - floor) * (if (level < floor) 0.25f else 0.01f)

        val samples = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var peak = 1
        for (i in 0 until samples.limit()) peak = maxOf(peak, abs(samples[i].toInt()))
        val target = minOf(STEADY, PEAK / peak)
        // Down for the whole frame, so nothing clips; up a little at a time.
        val start = minOf(gain, target)
        gain = start + (target - start) * 0.01f
        for (i in 0 until samples.limit()) {
            val scale = start + (gain - start) * (i + 1) / samples.limit()
            samples.put(i, (samples[i] * scale).toInt().toShort())
        }
    }

    private companion object {
        const val STEADY = 4f
        const val PEAK = 24_000f
    }
}

/**
 * The same sound a tenth faster, and so a little higher, for the second detector. Meta's model learned from brisk synthetic
 * voices and often misses a real, unhurried one. Frames join without a seam: a sample may fall between two of them.
 */
internal class Quicker {
    private var at = 0      // the next sample to take, in tenths, counted from the start of the coming frame
    private var last = 0    // the sample just before it

    fun of(frame: ByteArray): ByteArray {
        val from = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val end = from.limit()
        val out = ByteBuffer.allocate(frame.size).order(ByteOrder.LITTLE_ENDIAN)
        while (at <= (end - 1) * 10) {
            val i = Math.floorDiv(at, 10)
            val part = Math.floorMod(at, 10)
            val a = if (i < 0) last else from[i].toInt()
            val b = if (part == 0) a else from[i + 1].toInt()
            out.putShort((a + (b - a) * part / 10).toShort())
            at += 11
        }
        at -= end * 10
        last = from[end - 1].toInt()
        return out.array().copyOf(out.position())
    }
}

/** Shared only across retries of the same standby session. Quick at first, then every half minute until it works. */
internal class WakeRecovery {
    private var failures = 0
    private var frames = 0

    fun frameRead() {
        if (frames < 250 && ++frames == 250) failures = 0 // ten uninterrupted seconds
    }

    /** The quick tries are used up: something else has the microphone, or it isn't working. */
    val waiting get() = failures > 3

    fun retryDelay(): Long {
        frames = 0
        if (failures < 4) failures++
        return when (failures) {
            1 -> 250L
            2 -> 1_000L
            3 -> 4_000L
            else -> 30_000L
        }
    }
}

/**
 * Coordinates the standby wakeword lifecycle: start/stop/recreate, double-start prevention,
 * retry backoff cancellation, and indicator truth. Callers synchronize all calls under one lock.
 */
internal class WakeController<T : Any>(
    private var enabled: Boolean,
    initialLink: Link,
    private val persistEnabled: (Boolean) -> Unit,
    private val hasPermission: () -> Boolean,
    private val onState: (Wake) -> Unit,
    private val create: (WakeRecovery) -> T,
    private val cancelToken: (T) -> Unit,
    private val start: (T) -> Unit,
    private val scheduleRetry: (T, Long) -> Boolean,
) {
    private var resumed = false
    private var link = initialLink
    private var call: Call = Call.None
    private var active: T? = null
    private var activeRecovery: WakeRecovery? = null
    var state: Wake = Wake.Off
        private set

    fun setEnabled(on: Boolean) {
        enabled = on
        persistEnabled(on)
        refresh()
    }

    fun setResumed(now: Boolean) {
        resumed = now
        refresh()
    }

    fun setLink(next: Link) {
        val changed = (link == Link.Unpaired) != (next == Link.Unpaired)
        link = next
        if (changed) refresh()
    }

    fun setCall(next: Call) {
        call = next
        refresh()
    }

    /** True only when the active detector has just read its first frame. */
    fun onFirstFrame(token: T) {
        if (active === token) update(Wake.Listening)
    }

    /**
     * Called when [token]'s detector run exits. Returns true iff this run should hand off into a call.
     * Stale/cancelled runs are ignored; missing pairing or holder stops cleanly without erasing the
     * user's opt-in preference or falsely reporting [Wake.Unavailable].
     */
    fun onFinished(
        token: T,
        detected: Boolean,
        attemptedCapture: Boolean,
        paired: Boolean,
        wanted: Boolean,
        canBeginCall: Boolean,
    ): Boolean {
        if (active !== token) return false
        if (!paired || !wanted || (detected && !canBeginCall)) {
            clearActive()
            update(Wake.Off)
            return false
        }
        if (detected) return true
        val recovery = activeRecovery
        if (attemptedCapture && recovery != null) {
            val delay = recovery.retryDelay()
            update(if (recovery.waiting) Wake.Waiting else Wake.Starting)
            // The choice to listen is shivvy's: a busy microphone never switches it off.
            if (scheduleRetry(token, delay)) return false
        }
        enabled = false
        persistEnabled(false)
        clearActive()
        update(Wake.Unavailable)
        return false
    }

    fun onRetryTimer(token: T) {
        if (active !== token) return
        val recovery = activeRecovery ?: WakeRecovery()
        active = null
        activeRecovery = null
        refresh(recovery)
    }

    private fun refresh(recovery: WakeRecovery = WakeRecovery()) {
        if (!canListen(enabled, resumed, link, call)) {
            clearActive()
            update(Wake.Off)
            return
        }
        if (active != null) return
        if (!hasPermission()) {
            enabled = false
            persistEnabled(false)
            clearActive()
            update(Wake.Off)
            return
        }
        if (!recovery.waiting) update(Wake.Starting)
        val token = create(recovery)
        active = token
        activeRecovery = recovery
        start(token)
    }

    private fun clearActive() {
        active?.let(cancelToken)
        active = null
        activeRecovery = null
    }

    private fun update(next: Wake) {
        if (state == next) return
        state = next
        onState(next)
    }
}

/** One detector run on the same serial worker as calls. Python asks for the first frame
 * only after the model loads. A cancelled run can never hand its recorder to a call. */
@Keep
internal class WakeInput(val recovery: WakeRecovery, private val onRoom: (Int) -> Unit = {}, private val started: () -> Unit) {
    @Volatile var cancelled = false
    private val gain = WakeGain()
    private val quicker = Quicker()
    var attemptedCapture = false
        private set
    private var mic: AudioRecord? = null
    private var firstFrame = true
    private val frame = ByteArray(FRAME_BYTES)

    fun read(): ByteArray? {
        if (cancelled) return null
        attemptedCapture = true
        val recorder = mic ?: checkNotNull(openMicrophone(forItsName = true)).also {
            mic = it
            if (cancelled) return null
            it.startRecording()
            check(it.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        }
        // Poll in short intervals so even a stalled device can't block a tap or leaving standby.
        val deadline = android.os.SystemClock.elapsedRealtime() + 2_000L
        var offset = 0
        while (!cancelled && offset < frame.size) {
            val n = recorder.read(frame, offset, frame.size - offset, AudioRecord.READ_NON_BLOCKING)
            check(n >= 0 && android.os.SystemClock.elapsedRealtime() < deadline)
            if (n == 0) Thread.sleep(20) else offset += n
        }
        if (cancelled) return null
        if (firstFrame) {
            firstFrame = false
            started()
        }
        recovery.frameRead()
        gain.apply(frame)
        onRoom(gain.loud)
        return frame
    }

    /** The frame [read] just gave, a tenth faster. Once a frame, or the joins break. */
    fun faster(): ByteArray = quicker.of(frame)

    fun take(): AudioRecord? = mic.also { mic = null }

    fun close() {
        mic?.let {
            mic = null
            runCatching { it.stop() }
            runCatching { it.release() }
        }
    }
}
