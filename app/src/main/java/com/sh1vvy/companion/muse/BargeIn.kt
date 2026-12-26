package com.sh1vvy.companion.muse

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One call's near-end speech detector, after Android's echo canceller (which can be absent
 * or ineffective on the media route). Feed the actual track writes, never future queued TTS.
 * Both sides run under CallAudio's guard.
 */
internal class BargeIn {
    // Include track buffering, input latency and room reflections. Keep sample resolution
    // for the delay search even though we only compare every sixth sample.
    private val history = ShortArray(RATE * 4 / 10)
    private val mic = ShortArray(FRAME_BYTES / 2)
    private var tail = 0
    private var noise = 100f
    private var lead: ByteArray? = null
    private var first: ByteArray? = null
    private var stopped = false

    fun output(pcm: ByteArray, loud: Float) {
        if (loud >= 300f) {
            tail = history.size
            stopped = false
        }
        if (tail == 0) return
        val count = pcm.size / 2
        history.copyInto(history, 0, count)
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            .get(history, history.size - count, count)
        if (loud < 300f) tail = (tail - count).coerceAtLeast(0)
    }

    fun flushed() {
        stopped = true
        lead = null
        first = null
    }

    /** Keep the SDK clock running with silence during output. Two voiced frames (80 ms)
     * confirm a cut. Return both, in order, so the caller keeps the start of the word. */
    fun input(frame: ByteArray, loud: Float, playing: Boolean, send: (ByteArray) -> Unit): Boolean {
        if (tail == 0 && !playing) {
            // Follow a quieter room quickly, a rising floor slowly so a word
            // doesn't immediately raise the threshold for the next one.
            noise += (minOf(loud, 1000f) - noise) * if (loud < noise) 0.2f else 0.01f
            lead = null
            first = null
            send(frame)
            return false
        }
        ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(mic)
        val echo = tail > 0 && loud >= 150f && matchesSpeaker()
        if (stopped || !playing) {
            // Still reject the acoustic tail after a cut, without requiring another onset.
            send(if (echo) silence else frame)
        } else if (!echo && loud >= maxOf(450f, noise * 3) && voiced()) {
            val onset = first
            if (onset != null) {
                lead?.let(send)
                flushed()
                send(onset)
                send(frame)
                return true
            }
            first = frame
            send(silence)
        } else {
            // Keep a possible unvoiced consonant just before the pitch starts.
            lead = if (!echo && loud >= maxOf(150f, noise * 1.5f)) frame else null
            first = null
            send(silence)
        }
        return false
    }

    // Normalised correlation is insensitive to speaker volume and polarity. Search across
    // delays because neither AudioTrack buffering nor the acoustic path has a fixed lag.
    private fun matchesSpeaker(): Boolean {
        for (start in history.size - mic.size downTo 0 step 2) {
            if (correlated(history, start, 0, 0.52, absolute = true)) return true
        }
        return false
    }

    // A repeating pitch period (roughly 75–400 Hz) rejects clicks and broadband noise.
    private fun voiced(): Boolean {
        // Require several cycles across the frame. A DC offset or a low
        // rumble can otherwise look perfectly periodic at short lags.
        var crossings = 0
        for (i in 1 until mic.size) {
            if (mic[i - 1] < 0 && mic[i] >= 0) crossings++
        }
        if (crossings < 3) return false
        for (delay in RATE / 400..RATE / 75 step 2) {
            if (correlated(mic, 0, delay, 0.45, absolute = false)) return true
        }
        return false
    }

    private fun correlated(other: ShortArray, start: Int, offset: Int, threshold: Double, absolute: Boolean): Boolean {
        var dot = 0.0
        var a = 0.0
        var b = 0.0
        for (i in 0 until mic.size - offset step 6) {
            val x = mic[i + offset].toDouble()
            val y = other[start + i].toDouble()
            dot += x * y
            a += x * x
            b += y * y
        }
        return (absolute || dot > 0) && dot * dot > threshold * threshold * a * b
    }

    private val silence = ByteArray(FRAME_BYTES)
}
