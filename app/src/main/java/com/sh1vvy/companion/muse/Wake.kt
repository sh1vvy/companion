package com.sh1vvy.companion.muse

import android.media.AudioRecord
import androidx.annotation.Keep
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

enum class Wake { Off, Starting, Listening, Unavailable }

internal fun canListen(enabled: Boolean, visible: Boolean, link: Link, call: Call) =
    enabled && visible && link != Link.Unpaired && call.available

/** Standby only. Learn the room from unmodified 40 ms frames, following drops
 * quickly and rises slowly so a phrase doesn't immediately become the noise floor.
 * Never gate the detector, even on frames too quiet to boost. */
internal class WakeGain {
    private var floor = 0f
    private var gain = 1f

    fun apply(frame: ByteArray) {
        val level = rms(frame)
        // Digital silence at startup or during capture suppression isn't room tone.
        if (level == 0f) {
            gain = 1f
            return
        }
        if (floor == 0f) floor = level
        floor += (level - floor) * (if (level < floor) 0.25f else 0.01f)
        // Require about 10 dB above the room. Aim for -30 dBFS, at most +6 dB.
        val target = if (level >= maxOf(80f, floor * 3f)) (1024f / level).coerceIn(1f, 2f) else 1f
        if (target == 1f && gain == 1f) return

        val samples = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var peak = 1
        for (i in 0 until samples.limit()) peak = maxOf(peak, abs(samples[i].toInt()))
        // Limit both ends of the ramp so a sudden loud syllable can't clip.
        val limit = (30_000f / peak).coerceAtLeast(1f)
        val start = minOf(gain, limit)
        gain = minOf(target, limit)
        for (i in 0 until samples.limit()) {
            val scale = start + (gain - start) * (i + 1) / samples.limit()
            samples.put(i, (samples[i] * scale).toInt().toShort())
        }
    }
}

/** Shared only across retries of the same standby session. */
internal class WakeRecovery {
    private var failures = 0
    private var frames = 0

    fun frameRead() {
        if (++frames == 250) failures = 0 // ten uninterrupted seconds
    }

    fun retryDelay(): Long? {
        frames = 0
        return when (failures++) {
            0 -> 250L
            1 -> 1_000L
            2 -> 4_000L
            else -> null
        }
    }
}

/** One detector run on the same serial worker as calls. Python asks for the first frame
 * only after the model loads. A cancelled run can never hand its recorder to a call. */
@Keep
internal class WakeInput(val recovery: WakeRecovery, private val started: () -> Unit) {
    @Volatile var cancelled = false
    private val gain = WakeGain()
    var attemptedCapture = false
        private set
    private var mic: AudioRecord? = null
    private var firstFrame = true
    private val frame = ByteArray(FRAME_BYTES)

    fun read(): ByteArray? {
        if (cancelled) return null
        attemptedCapture = true
        val recorder = mic ?: checkNotNull(openMicrophone()).also {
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
        return frame
    }

    fun take(): AudioRecord = checkNotNull(mic).also { mic = null }

    fun close() {
        mic?.let {
            runCatching { it.stop() }
            it.release()
        }
    }
}
