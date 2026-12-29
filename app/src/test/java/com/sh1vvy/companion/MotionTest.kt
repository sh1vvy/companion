package com.sh1vvy.companion

import androidx.compose.animation.core.Animatable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.sh1vvy.companion.face.eyesMoveSoon
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.face.talking
import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.standby.Pace
import com.sh1vvy.companion.standby.callFeedback
import com.sh1vvy.companion.standby.frameDelayMs
import com.sh1vvy.companion.standby.matchBrightness
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertSame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test fun idleBrightnessNeedsNoFrameClock() = runBlocking {
        val level = Animatable(-1f)
        val writes = mutableListOf<Float>()
        level.matchBrightness(0.04f, false) { writes.add(it) }
        assertEquals(0.04f, level.value, 0f)
        level.matchBrightness(0.04f, true) { writes.add(it) }
        assertEquals(listOf(0.04f, 0.04f), writes)
    }

    @Test fun idleFramesReuseThePoseOnlyAfterCallEffectsFade() {
        for (sleep in listOf(0f, 0.5f, 1f)) {
            val pose = poseAt(2.0, 0f, sleep)
            assertSame(pose, pose.talking(2.0, 0f, 0f, 0f, voice = 0.5f))
            val fading = pose.talking(2.0, 0.001f, 0f, 0f, voice = 0f)
            assertEquals(0.001f, fading.attend, 0f)
            assertEquals(0f, fading.talking(2.0, 0f, 0f, 0f, 0f).attend, 0f)
        }
    }

    @Test fun callFeedbackOnlyOnPickupFailureAndEnd() {
        val failed = Call.Failed(Call.Why.Dropped)
        assertNull(callFeedback(Call.None, Call.Starting))
        // Its name is answered at once, and only once.
        assertEquals(HapticFeedbackType.Confirm, callFeedback(Call.None, Call.Heard))
        assertNull(callFeedback(Call.Heard, Call.On.Listening))
        assertEquals(HapticFeedbackType.GestureEnd, callFeedback(Call.Heard, Call.None))
        for (on in Call.On.entries) {
            assertEquals(HapticFeedbackType.Confirm, callFeedback(Call.Starting, on))
            for (next in Call.On.entries) assertNull(callFeedback(on, next))
            assertEquals(HapticFeedbackType.GestureEnd, callFeedback(on, Call.None))
            assertEquals(HapticFeedbackType.Reject, callFeedback(on, failed))
        }
        assertNull(callFeedback(failed, Call.None))
        assertNull(callFeedback(failed, failed))
        assertEquals(HapticFeedbackType.Reject, callFeedback(failed, Call.Failed(Call.Why.Audio)))
        assertEquals(HapticFeedbackType.GestureEnd, callFeedback(Call.Starting, Call.None))
        assertNull(callFeedback(Call.Ringing(10L), Call.None))
        assertEquals(HapticFeedbackType.Confirm, callFeedback(Call.Ringing(10L), Call.On.Listening))
    }

    @Test fun dispatchTimeComesOutOfTheRestBudget() {
        assertEquals(73L, frameDelayMs(Pace.Asleep, 0.0, 0L))
        assertEquals(61L, frameDelayMs(Pace.Asleep, 0.0, 12_000_000L))
        assertEquals(0L, frameDelayMs(Pace.Asleep, 0.0, 100_000_000L))
    }

    @Test fun tenMinutesOnASixtyHertzDisplay() {
        for (pace in listOf(Pace.Asleep, Pace.Resting, Pace.Awake)) {
            var frame = 0
            var draws = 0
            while (frame < 600 * 60) {
                val seconds = frame / 60.0
                // Simulate a 12 ms dispatch delay every seventh draw, still within a vsync.
                val dispatch = if (draws % 7 == 0) 12 else 0
                val wait = frameDelayMs(pace, seconds, dispatch * 1_000_000L)
                val step = 1 + (dispatch + wait).toInt() * 60 / 1000
                val smooth = pace == Pace.Awake || (pace == Pace.Resting && eyesMoveSoon(seconds))
                assertEquals(if (smooth) 1 else 5, step)
                frame += step
                draws++
            }
            println("$pace draws in 600 simulated seconds = $draws")
            when (pace) {
                Pace.Asleep -> assertEquals(7200, draws)
                Pace.Resting -> assertTrue(draws in 7201..13200)
                Pace.Awake -> assertEquals(36000, draws)
                Pace.Still -> error("No clock when motion is disabled")
            }
        }
    }
}
