package com.sh1vvy.companion

import com.sh1vvy.companion.face.eyesMoveSoon
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.face.talking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceBoundsTest {
    @Test fun extremeSecondsKeepStandbyAndCallFramesDrawable() {
        for (t in listOf(Double.MAX_VALUE, -Double.MAX_VALUE, Long.MAX_VALUE / 1e9, Long.MIN_VALUE / 1e9, Double.MIN_VALUE)) {
            val rest = poseAt(t, 0f, 0f)
            assertTrue(rest.breath in -1f..1f)
            assertTrue(rest.gazeX in -1f..1f && rest.gazeY in -1f..1f)
            assertTrue(rest.eyeOpen in 0f..1f)
            val thinking = rest.talking(t, 0f, 1f, 0f, 0f)
            assertTrue(thinking.gazeX in -0.6f..0.6f)
            assertTrue(thinking.lift in 0f..0.45f)
        }
    }

    @Test fun invalidClockSamplesMatchTheFirstFrameIncludingFramePacing() {
        fun frame(t: Double) = poseAt(t, 1f, 1f).talking(t, 0f, 0f, 0f, 0f, ringing = 1f)
        for (t in listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY)) {
            assertEquals(frame(0.0), frame(t))
            assertEquals(eyesMoveSoon(0.0), eyesMoveSoon(t))
        }
    }

    @Test fun interruptedFadesSettleAtTheCurrentMoodEvenWithTheClockStopped() {
        for (sleep in listOf(0f, 0.5f, 1f)) {
            for (wake in listOf(0f, 0.65f, 1f, 1.15f)) {
                // StandbyScreen starts each draw from the clock pose, even on the same frame.
                val base = poseAt(0.0, wake, sleep, -1f, 1f)
                val pickup = base.talking(0.0, 0.6f, 0f, 0f, 0f, ringing = 0.4f)
                assertEquals(0.8f, pickup.attend, 0.0001f)
                val reply = base.talking(0.0, 0.2f, 0.3f, 0.5f, 0.8f)
                assertEquals(0.4f, reply.mouth, 0f)
                assertEquals(0.3f, reply.ponder, 0f)
                assertEquals(0.2f, reply.attend, 0f)
                val listening = base.talking(0.0, 1f, 0f, 0f, 0f)
                assertEquals(0f, listening.mouth, 0f)
                assertEquals(0f, listening.ponder, 0f)
                assertEquals(1f, listening.attend, 0f)
                assertEquals(pickup.eyeOpen, listening.eyeOpen, 0f)
                assertEquals(base, base.talking(0.0, 0f, 0f, 0f, 1f))
            }
        }
    }
}
