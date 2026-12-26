package com.sh1vvy.companion

import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.muse.Link
import com.sh1vvy.companion.muse.canListen
import com.sh1vvy.companion.muse.WakeGain
import com.sh1vvy.companion.muse.WakeRecovery
import com.sh1vvy.companion.muse.FRAME_BYTES
import com.sh1vvy.companion.muse.rms
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeTest {
    @Test fun onlyOptedInPairedStandby() {
        assertFalse(canListen(false, true, Link.Connected, Call.None))
        assertFalse(canListen(true, false, Link.Connected, Call.None))
        assertFalse(canListen(true, true, Link.Unpaired, Call.None))
        assertTrue(canListen(true, true, Link.Connecting, Call.None))
        assertTrue(canListen(true, true, Link.Connected, Call.None))
    }

    @Test fun invitationAndCallHaveExclusiveUse() {
        for (call in listOf(Call.Ringing(1), Call.Starting, Call.On.Listening, Call.On.Thinking, Call.On.Speaking))
            assertFalse(canListen(true, true, Link.Connected, call))
        assertTrue(canListen(true, true, Link.Connected, Call.Missed))
        assertTrue(canListen(true, true, Link.Connected, Call.Failed(Call.Why.Unreachable)))
    }

    private fun frame(level: Int): ByteArray {
        val buffer = ByteBuffer.allocate(FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        repeat(FRAME_BYTES / 4) { buffer.putShort(level.toShort()).putShort((-level).toShort()) }
        return buffer.array()
    }

    @Test fun steadyRoomAndSilenceStayUnchanged() {
        for (level in listOf(0, 35, 200)) {
            val gain = WakeGain()
            gain.apply(frame(0))
            repeat(100) {
                val pcm = frame(level)
                gain.apply(pcm)
                assertEquals(level.toFloat(), rms(pcm), 0f)
            }
        }
    }

    @Test fun quietPhraseGetsBoundedGainOnlyAboveRoom() {
        val gain = WakeGain()
        gain.apply(frame(40))
        assertEquals(100f, rms(frame(100).also(gain::apply)), 0f)
        val onset = rms(frame(240).also(gain::apply))
        assertTrue(onset > 240f && onset < 480f)
        repeat(20) { assertEquals(480f, rms(frame(240).also(gain::apply)), 0f) }
        gain.apply(frame(40))
        assertEquals(40f, rms(frame(40).also(gain::apply)), 0f)
    }

    @Test fun loudOnsetCannotWrap() {
        val gain = WakeGain()
        gain.apply(frame(20))
        gain.apply(frame(200))
        val loud = frame(32_767)
        ByteBuffer.wrap(loud).order(ByteOrder.LITTLE_ENDIAN).putShort(Short.MIN_VALUE)
        assertTrue(loud.copyOf().also(gain::apply).contentEquals(loud))
    }

    @Test fun isolatedPeakLimitsTheWholeRamp() {
        val gain = WakeGain()
        gain.apply(frame(20))
        gain.apply(frame(200))
        val burst = frame(100)
        val samples = ByteBuffer.wrap(burst).order(ByteOrder.LITTLE_ENDIAN)
        samples.putShort(FRAME_BYTES - 2, -20_000)
        gain.apply(burst)
        assertEquals(-30_000, samples.getShort(FRAME_BYTES - 2).toInt())
    }

    @Test fun shortRunsCannotRetryForeverButHealthyStreamRearms() {
        val recovery = WakeRecovery()
        for (delay in listOf(250L, 1000L, 4000L)) {
            repeat(249) { recovery.frameRead() }
            assertEquals(delay, recovery.retryDelay())
        }
        assertNull(recovery.retryDelay())
        repeat(250) { recovery.frameRead() }
        assertEquals(250L, recovery.retryDelay())
    }
}
