package com.sh1vvy.companion

import com.sh1vvy.companion.muse.BargeIn
import com.sh1vvy.companion.muse.FRAME_BYTES
import com.sh1vvy.companion.muse.RATE
import com.sh1vvy.companion.muse.rms
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The detector against a simulated room: Muse's voice comes back through the microphone late, smeared by
 * reflections and coloured by a small distorting speaker, mixed with whatever else is in the room.
 */
class BargeInTest {
    private val frame = FRAME_BYTES / 2

    /** A synthetic voice: harmonics of a wandering pitch, shaped by two formants, in syllables with gaps. */
    private fun voice(seconds: Double, pitch: Double, syllables: Double, level: Double, seed: Int): DoubleArray {
        val random = Random(seed)
        val n = (seconds * RATE).toInt()
        val out = DoubleArray(n)
        var phase = 0.0
        var syllableEnd = 0
        var syllableStart = 0
        var amp = 0.0
        var formant = 700.0
        for (i in 0 until n) {
            if (i >= syllableEnd) {
                val length = (RATE / syllables * random.nextDouble(0.6, 1.3)).toInt()
                val gap = (length * random.nextDouble(0.15, 0.5)).toInt()
                syllableStart = i + gap
                syllableEnd = syllableStart + length
                amp = random.nextDouble(0.6, 1.0)
                formant = random.nextDouble(450.0, 900.0)
            }
            val t = i.toDouble() / RATE
            val f0 = pitch * (1 + 0.12 * sin(2 * PI * 0.8 * t + seed) + 0.05 * sin(2 * PI * 3.1 * t))
            phase += 2 * PI * f0 / RATE
            if (i < syllableStart) continue
            val x = (i - syllableStart).toDouble() / (syllableEnd - syllableStart)
            val env = amp * sin(PI * x).let { it * it }
            var s = 0.0
            for (h in 1..18) {
                val hz = f0 * h
                if (hz > 5000) break
                val shape = exp(-((hz - formant) / 300).let { it * it }) + 0.6 * exp(-((hz - 1800) / 500).let { it * it }) + 0.08
                s += shape / h * sin(h * phase)
            }
            out[i] = s * env
        }
        return normalise(out, level)
    }

    /** Scales so the loud half of the signal has this RMS. */
    private fun normalise(x: DoubleArray, level: Double): DoubleArray {
        var sum = 0.0
        var count = 0
        for (v in x) if (abs(v) > 1e-6) { sum += v * v; count++ }
        val g = if (count == 0) 0.0 else level / kotlin.math.sqrt(sum / count)
        return DoubleArray(x.size) { x[it] * g }
    }

    private fun noise(seconds: Double, level: Double, seed: Int, lowpass: Double = 1.0): DoubleArray {
        val random = Random(seed)
        var y = 0.0
        val out = DoubleArray((seconds * RATE).toInt()) {
            y += (random.nextDouble(-1.0, 1.0) - y) * lowpass
            y
        }
        return normalise(out, level)
    }

    /** Through the speaker (soft clipping), late, with room reflections, at the microphone's gain. */
    private fun bleed(muse: DoubleArray, gain: Double, delay: Int = RATE * 23 / 100): DoubleArray {
        val taps = listOf(0 to 1.0, 173 to 0.5, 611 to 0.35, 1490 to 0.22, 3100 to 0.12)
        return DoubleArray(muse.size) { i ->
            var s = 0.0
            for ((lag, g) in taps) {
                val j = i - delay - lag
                if (j >= 0) s += g * 9000 * tanh(muse[j] / 9000)
            }
            s * gain
        }
    }

    private fun mix(vararg parts: DoubleArray): DoubleArray {
        val n = parts.maxOf { it.size }
        return DoubleArray(n) { i -> parts.sumOf { if (i < it.size) it[i] else 0.0 } }
    }

    private fun at(x: DoubleArray, seconds: Double, total: Int): DoubleArray {
        val start = (seconds * RATE).toInt()
        return DoubleArray(total) { if (it in start until start + x.size) x[it - start] else 0.0 }
    }

    private fun pcm(x: DoubleArray, from: Int, count: Int): ByteArray {
        val data = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in from until from + count) {
            data.putShort((if (i < x.size) x[i] else 0.0).coerceIn(-32768.0, 32767.0).toInt().toShort())
        }
        return data.array()
    }

    private class Run(val cutAt: Int?, val sent: List<ByteArray>, val frames: List<ByteArray>)

    /**
     * Plays [muse] and hears [mic] frame by frame, as CallAudio does: two 20 ms writes per 40 ms read.
     * Muse counts as playing while its audio lasts, unless the detector cuts it.
     */
    private fun run(muse: DoubleArray, mic: DoubleArray, gate: BargeIn = BargeIn(0.5f), playingUntil: Int = muse.size): Run {
        val sent = mutableListOf<ByteArray>()
        val frames = mutableListOf<ByteArray>()
        var cutAt: Int? = null
        var i = 0
        while (i < mic.size) {
            val playing = cutAt == null && i < playingUntil
            for (half in 0 until 2) {
                val out = if (playing) pcm(muse, i + half * frame / 2, frame / 2) else ByteArray(frame)
                gate.output(out, rms(out))
            }
            val heard = pcm(mic, i, frame)
            frames.add(heard)
            if (gate.input(heard, rms(heard), playing) { sent.add(it) } && cutAt == null) cutAt = i
            i += frame
        }
        return Run(cutAt, sent, frames)
    }

    private val silence = ByteArray(FRAME_BYTES)
    private fun seconds(samples: Int) = samples.toDouble() / RATE

    private val museSays = voice(6.0, 190.0, 4.5, 3000.0, 1)

    @Test fun strongSpeakerBleedNeverInterruptsMuse() {
        // No echo cancelling at all: the speaker is as loud at the microphone as the voice itself.
        for (gain in listOf(0.15, 0.5, 1.0)) {
            val heard = mix(bleed(museSays, gain), noise(6.0, 40.0, 2))
            val result = run(museSays, heard)
            assertEquals("gain $gain", null, result.cutAt)
            val during = result.sent.take(museSays.size / frame)
            assertTrue("bleed reached Muse at gain $gain", during.all { it.contentEquals(silence) })
        }
    }

    @Test fun roomNoiseAndTransientsDoNotInterrupt() {
        val total = museSays.size
        val random = Random(5)
        val clicks = DoubleArray(total)
        // A door, keys, a tap on the table: loud, broadband, a few milliseconds each.
        repeat(14) {
            val at = random.nextInt(total - 2000)
            for (k in 0 until 600) clicks[at + k] += random.nextDouble(-1.0, 1.0) * 14000 * exp(-k / 120.0)
        }
        // A cough: a short loud noisy burst.
        val cough = DoubleArray(total)
        val start = RATE * 3
        for (k in 0 until RATE / 6) cough[start + k] = random.nextDouble(-1.0, 1.0) * 5000 * sin(PI * k / (RATE / 6))
        val cases = mapOf(
            "fan" to noise(6.0, 1500.0, 7, lowpass = 0.05),
            "hiss" to noise(6.0, 1200.0, 8),
            "clicks" to clicks,
            "cough" to cough,
        )
        for ((name, extra) in cases) {
            val heard = mix(bleed(museSays, 0.3), extra)
            val result = run(museSays, heard)
            assertEquals(name, null, result.cutAt)
        }
    }

    @Test fun aShortSoundOrDistantVoiceDoesNotInterrupt() {
        val total = museSays.size
        // "Mm-hm" (two 100 ms hums) at full voice, and a television across the room.
        val hum = voice(0.1, 120.0, 10.0, 3500.0, 9)
        val nod = mix(at(hum, 2.0, total), at(hum, 2.35, total))
        val tv = voice(6.0, 150.0, 4.0, 380.0, 11)
        for ((name, extra) in mapOf("nod" to nod, "tv" to tv)) {
            val result = run(museSays, mix(bleed(museSays, 0.2), extra))
            assertEquals(name, null, result.cutAt)
        }
    }

    @Test fun speakingOverMuseCutsItAndKeepsTheStartOfTheWords() {
        val total = museSays.size
        val words = voice(1.5, 115.0, 4.0, 3200.0, 21)
        val start = 2.5
        for (gain in listOf(0.05, 0.2)) {
            val heard = mix(bleed(museSays, gain), at(words, start, total), noise(6.0, 40.0, 3))
            val result = run(museSays, heard)
            val cut = result.cutAt
            assertTrue("no cut at gain $gain", cut != null)
            val late = seconds(cut!!) - start
            assertTrue("cut after ${late}s at gain $gain", late in 0.25..0.9)
            // Silence until the cut, then the held frames from the start of the words, in order.
            val firstReal = result.sent.indexOfFirst { !it.contentEquals(silence) }
            val heldFrom = result.frames.indexOfFirst { candidate -> result.sent[firstReal] === candidate }
            assertTrue("onset lost at gain $gain", seconds(heldFrom * frame) <= start + 0.25)
            val following = result.sent.subList(firstReal, result.sent.size)
            assertTrue(following.zip(result.frames.subList(heldFrom, heldFrom + following.size)).all { (a, b) -> a === b })
        }
    }

    @Test fun anOrdinaryVoiceIsEnoughOnceTheEchoIsMostlyGone() {
        val total = museSays.size
        // Not raised, from the sofa, with the phone's echo canceller leaving a few hundredths of Muse behind.
        for (level in listOf(600.0, 900.0, 1500.0)) for (gain in listOf(0.02, 0.05)) {
            val words = voice(1.8, 125.0, 4.0, level, 31)
            val result = run(museSays, mix(bleed(museSays, gain), at(words, 2.5, total), noise(6.0, 20.0, 5)))
            assertTrue("level $level, gain $gain", result.cutAt != null && seconds(result.cutAt) - 2.5 in 0.25..1.2)
        }
    }

    @Test fun aQuietTelevisionDoesNotInterruptWithoutAnyEcho() {
        val tv = voice(6.0, 150.0, 4.0, 220.0, 11)
        assertEquals(null, run(museSays, mix(bleed(museSays, 0.02), tv)).cutAt)
    }

    @Test fun answeringJustAfterMuseFinishesGoesThroughWithoutACut() {
        val reply = voice(2.0, 190.0, 4.5, 3000.0, 4)
        val total = RATE * 4
        val words = voice(1.0, 115.0, 4.0, 3000.0, 22)
        val start = seconds(reply.size) + 0.3
        val heard = mix(at(bleed(reply, 0.2), 0.0, total), at(words, start, total))
        val result = run(reply, heard)
        assertEquals(null, result.cutAt)
        val firstReal = result.sent.indexOfFirst { !it.contentEquals(silence) }
        val heldFrom = result.frames.indexOfFirst { result.sent[firstReal] === it }
        assertTrue(seconds(heldFrom * frame) <= start + 0.25)
        // Every frame of the answer reaches Muse exactly once.
        val answerFrames = result.frames.drop(heldFrom)
        assertTrue(result.sent.drop(firstReal).zip(answerFrames).all { (a, b) -> a === b })
    }

    @Test fun ordinaryCapturePassesStraightThroughWhenMuseIsQuiet() {
        val words = voice(1.0, 115.0, 4.0, 3000.0, 23)
        val result = run(DoubleArray(0), words)
        assertEquals(null, result.cutAt)
        assertEquals(result.frames.size, result.sent.size)
        assertTrue(result.sent.zip(result.frames).all { (a, b) -> a === b })
    }

    @Test fun rearmsForTheNextReplyAfterACut() {
        val gate = BargeIn(0.5f)
        val words = voice(1.2, 115.0, 4.0, 3200.0, 24)
        val heard = mix(bleed(museSays, 0.1), at(words, 1.5, museSays.size))
        assertTrue(run(museSays, heard, gate).cutAt != null)
        // The next reply, with only its own bleed, plays to the end.
        assertEquals(null, run(museSays, bleed(museSays, 0.1), gate).cutAt)
    }

    @Test fun oneFramePerReadUnlessReleasingHeldSpeech() {
        val result = run(museSays, bleed(museSays, 0.4))
        assertEquals(result.frames.size, result.sent.size)
        assertFalse(result.sent.any { it.size != FRAME_BYTES })
    }
}
