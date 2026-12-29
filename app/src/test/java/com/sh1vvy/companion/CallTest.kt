package com.sh1vvy.companion

import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.talking
import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.muse.FRAME_BYTES
import com.sh1vvy.companion.muse.PlayQueue
import com.sh1vvy.companion.muse.Signs
import com.sh1vvy.companion.muse.active
import com.sh1vvy.companion.muse.callEnd
import com.sh1vvy.companion.muse.loudness
import com.sh1vvy.companion.muse.rms
import com.sh1vvy.companion.standby.Tap
import com.sh1vvy.companion.standby.tapMeans
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallTest {
    @Test fun `nothing is heard until Muse picks up`() {
        assertEquals(Call.Starting, Signs().call())
        assertEquals(Call.Starting, Signs(thinking = true).call())
        assertEquals("its name was enough", Call.Heard, Signs(heard = true).call())
        assertEquals(Call.On.Listening, Signs(ready = true, heard = true).call())
        assertTrue(Call.Heard.active)
        assertEquals(Call.On.Listening, Signs(ready = true).call())
    }

    @Test fun `a turn goes from listening to thinking to speaking and back`() {
        var signs = Signs(ready = true)
        signs = signs.copy(thinking = true)
        assertEquals(Call.On.Thinking, signs.call())
        // Its voice outlasts the work, and wins while both are true.
        signs = signs.copy(speaking = true)
        assertEquals(Call.On.Speaking, signs.call())
        signs = signs.copy(thinking = false)
        assertEquals(Call.On.Speaking, signs.call())
        assertEquals(Call.On.Listening, signs.copy(speaking = false).call())
    }

    @Test fun `a goodbye says nothing and a failure says which`() {
        assertEquals(Call.Failed(Call.Why.Unreachable), callEnd("unpaired", wasReady = false))
        assertEquals(Call.None, callEnd("ended", wasReady = true))
        assertEquals(Call.None, callEnd("ended", wasReady = false))
        assertEquals(Call.Failed(Call.Why.Dropped), callEnd("unpaired", wasReady = true))
        assertEquals(Call.Failed(Call.Why.Refused), callEnd("refused", wasReady = false))
        assertEquals(Call.Failed(Call.Why.Refused), callEnd("refused", wasReady = true))
        assertEquals(Call.Failed(Call.Why.Audio), callEnd("audio", wasReady = false))
        assertEquals(Call.Failed(Call.Why.Audio), callEnd("audio", wasReady = true))
        assertEquals(Call.Failed(Call.Why.Unreachable), callEnd("failed", wasReady = false))
        assertEquals(Call.Failed(Call.Why.Dropped), callEnd("failed", wasReady = true))
        assertEquals(Call.Failed(Call.Why.Dropped), callEnd("unexpected", wasReady = true))
    }

    @Test fun `only a call in progress is active`() {
        assertTrue(Call.Starting.active)
        assertTrue(Call.On.Thinking.active)
        assertFalse(Call.None.active)
        assertFalse(Call.Failed(Call.Why.Dropped).active)
    }

    @Test fun `a tap on the face talks and another ends it, and nothing else does`() {
        fun tap(inCall: Boolean = false, paired: Boolean = true, onFace: Boolean = true, night: Boolean = false, wasAwake: Boolean = false, again: Boolean = false) =
            tapMeans(inCall, paired, onFace, night, wasAwake, again)
        assertEquals(Tap.Talk, tap())
        assertEquals(Tap.Wake, tap(onFace = false))
        assertEquals(Tap.Wake, tap(paired = false))
        assertEquals(Tap.Wake, tap(night = true))
        assertEquals(Tap.Talk, tap(night = true, wasAwake = true))
        assertEquals(Tap.HangUp, tap(inCall = true, night = true))
        assertEquals(Tap.Wake, tap(inCall = true, onFace = false))
        // A double tap neither starts and drops a call, nor ends one and starts the next.
        assertEquals(Tap.Wake, tap(inCall = true, again = true))
        assertEquals(Tap.Wake, tap(again = true))
    }

    @Test fun `words wait their turn and leave whole`() {
        val queue = PlayQueue()
        val word = ByteArray(FRAME_BYTES) { it.toByte() }
        assertNull(queue.next(960))
        assertTrue(queue.add(word))
        assertEquals(FRAME_BYTES, queue.bytes)
        assertArrayEquals(word, queue.next(1000)!! + queue.next(1000)!!)
        assertNull(queue.next(1000))
        repeat(8) { assertTrue(queue.add(word)) }
        assertFalse(queue.add(word))
        queue.next(960)
        assertEquals(PlayQueue.ROOM - 960, queue.clear())
        assertEquals(0, queue.bytes)
        assertNull(queue.next(960))
    }

    @Test fun `loudness runs from a quiet room to a close voice`() {
        assertEquals(0f, rms(ByteArray(4)), 0f)
        assertEquals(256f, rms(byteArrayOf(0, 1, 0, -1)), 0.01f)
        assertEquals(0f, loudness(100f), 0f)
        assertTrue(loudness(1500f) in 0.4f..0.8f)
        assertEquals(1f, loudness(20_000f), 0f)
    }

    @Test fun `it looks at you, away to think, and moves its mouth only to speak`() {
        val touched = FacePose(wake = 1f, gazeX = 0.9f, gazeY = 0.9f)
        val listening = touched.talking(1.0, 1f, 0f, 0f, voice = 0.8f)
        assertEquals(0f, listening.gazeX, 0f)
        assertEquals(0f, listening.mouth, 0f)
        assertTrue(listening.lift > 0.5f)
        assertEquals("still listening in a silence", 1f, touched.talking(1.0, 1f, 0f, 0f, voice = 0f).attend, 0f)
        val thinking = touched.talking(1.0, 0f, 1f, 0f, voice = 0.8f)
        assertTrue(thinking.gazeY < -0.5f)
        assertEquals(0f, thinking.mouth, 0f)
        assertEquals(0.8f, touched.talking(1.0, 0f, 0f, 1f, voice = 0.8f).mouth, 0f)
        assertEquals(touched, touched.talking(1.0, 0f, 0f, 0f, voice = 0f))
    }
}
