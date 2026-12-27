package com.sh1vvy.companion

import com.sh1vvy.companion.standby.Approach
import com.sh1vvy.companion.standby.brightnessFor
import com.sh1vvy.companion.standby.lightEvents
import com.sh1vvy.companion.standby.lightLux
import com.sh1vvy.companion.standby.wakeEvents
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SensorReadingTest {
    private val invalid = listOf(-1f, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)

    @Test(timeout = 5_000) fun missingSensorManagerLeavesBrightnessAndWakeAlone() = runBlocking {
        assertTrue(null.wakeEvents(proximity = true, motion = true).toList().isEmpty())
        assertTrue(null.lightEvents().toList().isEmpty())
    }

    @Test fun impossibleLightSpikeCannotBrightenADarkRoom() {
        val targets = listOf(0f, Float.MAX_VALUE, 500f, 0f)
            .mapNotNull { lightLux(floatArrayOf(it), 500f) }
            .map { brightnessFor(it, night = false, awake = false) }
        val dark = brightnessFor(0f, false, false)
        assertEquals(listOf(dark, brightnessFor(500f, false, false), dark), targets)
    }

    @Test fun malformedLightSamplesAndRangesEmitNothing() {
        assertNull(lightLux(floatArrayOf(), 5f))
        for (bad in invalid) {
            assertNull(lightLux(floatArrayOf(bad), 5f))
            assertNull(lightLux(floatArrayOf(0f), bad))
        }
        assertNull(lightLux(floatArrayOf(0f), 0f))
    }

    @Test fun invalidProximityCannotArmOrConsumeAnApproach() {
        val gate = Approach()
        fun noise() {
            for (bad in invalid + 6f) assertFalse(gate.proximity(bad, 5f, 0))
            for (bad in invalid + 0f) assertFalse(gate.proximity(0f, bad, 0))
        }
        noise()
        assertFalse(gate.proximity(0f, 5f, 0))
        assertFalse(gate.proximity(5f, 5f, 0))
        noise()
        assertTrue(gate.proximity(0f, 5f, 1))
    }

    @Test fun flappingDuringCooldownDoesNotQueueAWake() {
        val gate = Approach()
        for (ms in 0L until 30_000L step 10) {
            assertFalse(gate.proximity(1f, 1f, ms))
            assertEquals(ms == 0L, gate.proximity(0f, 1f, ms + 1))
            assertFalse(gate.motion(0f, 0f, 9.81f, ms + 2))
            assertFalse(gate.motion(0f, 0f, 13f, ms + 3))
        }
        assertFalse(gate.proximity(0f, 1f, 30_001))
        assertFalse(gate.motion(0f, 0f, 13f, 30_002))
        assertFalse(gate.proximity(1f, 1f, 30_003))
        assertTrue(gate.proximity(0f, 1f, 30_004))
    }
}
