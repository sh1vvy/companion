package com.sh1vvy.companion

import com.sh1vvy.companion.muse.BargeIn
import com.sh1vvy.companion.muse.FRAME_BYTES
import com.sh1vvy.companion.muse.RATE
import com.sh1vvy.companion.muse.rms
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BargeInTest {
    private val gate = BargeIn()
    private val sent = mutableListOf<ByteArray>()
    private fun pcm(sample: (Int) -> Double): ByteArray {
        val data = ByteBuffer.allocate(FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        repeat(FRAME_BYTES / 2) { data.putShort(sample(it).toInt().toShort()) }
        return data.array()
    }
    private fun tone(i: Int, hz: Int) = sin(2 * PI * hz * i / RATE)
    private val muse = pcm { 3500 * tone(it, 200) }
    private val caller = pcm { 2200 * tone(it, 325) + 450 * tone(it, 200) }
    private val quiet = ByteArray(FRAME_BYTES)
    private fun play(frame: ByteArray) = gate.output(frame, rms(frame))
    private fun hear(frame: ByteArray, playing: Boolean = true) =
        gate.input(frame, rms(frame), playing) { sent.add(it) }

    @Test fun delayedInvertedEchoAndRoomTailStayOffTheWire() {
        val echo = pcm { -1300 * tone(it - 157, 200) + 240 * tone(it, 400) }
        repeat(8) { play(muse) }
        repeat(5) {
            play(muse)
            assertFalse(hear(echo))
        }
        gate.flushed()
        repeat(4) {
            play(quiet)
            assertFalse(hear(echo, playing = false))
        }
        assertTrue(sent.all { it.contentEquals(quiet) })
    }

    @Test fun clicksNoiseAndOneVoicedFrameDoNotCutPlayback() {
        val random = Random(23)
        repeat(6) {
            play(muse)
            assertFalse(hear(pcm { random.nextDouble(-3500.0, 3500.0) }))
        }
        assertFalse(hear(caller))
        assertFalse(hear(quiet))
        assertFalse(hear(caller))
        assertTrue(sent.all { it.contentEquals(quiet) })
    }

    @Test fun overlappingSpeechCutsOnceKeepsOnsetAndRearmsForNextReply() {
        repeat(2) {
            play(muse)
            assertFalse(hear(caller))
            play(muse)
            val second = pcm { 1800 * tone(it, 325) }
            assertTrue(hear(second))
            assertTrue(sent.takeLast(2) == listOf(caller, second))
            assertFalse(hear(caller))
            assertFalse(hear(caller, playing = false))
            assertTrue(sent.last() === caller)
        }
    }

    @Test fun keepsWeakConsonantButDoesNotTriggerOnRumble() {
        val rumble = pcm { 1200 * tone(it, 50) }
        repeat(3) {
            play(muse)
            assertFalse(hear(rumble))
        }
        val weak = pcm { 350 * tone(it, 700) }
        assertFalse(hear(weak))
        assertFalse(hear(caller))
        assertTrue(hear(caller))
        assertTrue(sent.takeLast(3) == listOf(weak, caller, caller))
    }

    @Test fun ordinaryCapturePassesThroughBeforeAndAfterPlayback() {
        assertFalse(hear(muse, playing = false))
        play(muse)
        repeat(15) { play(quiet) }
        assertFalse(hear(muse, playing = false))
        assertTrue(sent == listOf(muse, muse))
    }
}
