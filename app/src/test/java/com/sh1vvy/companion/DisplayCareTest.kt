package com.sh1vvy.companion

import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.City
import com.sh1vvy.companion.standby.Approach
import com.sh1vvy.companion.standby.batteryPercentage
import com.sh1vvy.companion.standby.digitShift
import com.sh1vvy.companion.standby.displayInk
import com.sh1vvy.companion.standby.glanceFor
import com.sh1vvy.companion.standby.Glance
import com.sh1vvy.companion.standby.isPluggedIn
import com.sh1vvy.companion.standby.Moment
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class DisplayCareTest {
    @Test fun missingOrNegativePowerSourceCannotHideLowBattery() {
        val low = Moment(ZonedDateTime.now(), batteryPercent = 10)
        for (source in listOf(null, -1, 0)) {
            assertEquals(Glance.LowBattery(10), glanceFor(low.copy(charging = isPluggedIn(source))))
        }
        assertEquals(Glance.Date, glanceFor(low.copy(charging = isPluggedIn(1))))
    }

    @Test fun invalidBatteryReadingsStayUnknown() {
        assertNull(batteryPercentage(-1, 100))
        assertNull(batteryPercentage(0, -1))
        assertNull(batteryPercentage(1, 0))
        assertNull(batteryPercentage(101, 100))
    }

    @Test fun batteryPercentageCannotOverflowIntoALowBatteryWarning() {
        assertEquals(0, batteryPercentage(0, 100))
        assertEquals(33, batteryPercentage(1, 3))
        assertEquals(100, batteryPercentage(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test fun outOfRangeProximityCannotArmAWake() {
        val gate = Approach()
        assertFalse(gate.proximity(6f, 5f, 0))
        assertFalse(gate.proximity(0f, 5f, 1))
    }

    @Test fun defaults() {
        val p = CardPrefs()
        assertFalse(p.motion || p.proximity)
        assertTrue(p.roomLight && p.shiftClock && p.idleDim && p.microDim)
        assertEquals(City.Contai, CardPrefs().weatherCity)
    }

    @Test fun proximityRequiresAnApproachEvenOnBinarySensors() {
        val gate = Approach()
        assertFalse(gate.proximity(0f, 1f, 0))
        assertFalse(gate.proximity(1f, 1f, 1))
        assertFalse(gate.proximity(Float.NaN, 1f, 2))
        assertTrue(gate.proximity(0f, 1f, 3))
        assertFalse(gate.proximity(0f, 1f, 50_000))
        assertFalse(gate.proximity(6f, 10f, 60_000))
        assertTrue(gate.proximity(3f, 10f, 60_001))
    }

    @Test fun pickupNeedsRestAndSharesCooldownWithApproach() {
        val gate = Approach()
        fun move(z: Float, ms: Long) = gate.motion(0f, 0f, z, ms)
        assertFalse(move(13f, 0))
        assertFalse(move(-9.8f, 1))
        assertFalse(move(10.5f, 2))
        assertTrue(move(12f, 3))
        assertFalse(gate.proximity(5f, 5f, 4))
        assertFalse(gate.proximity(0f, 5f, 5))
        assertFalse(move(12f, 31_000))
        assertFalse(move(9.8f, 32_000))
        assertTrue(move(7f, 33_000))
    }

    @Test fun digitsCoverTheGridWithoutBias() {
        val grid = (-17L..17L).map(::digitShift)
        assertEquals(35, grid.distinct().size)
        assertTrue(grid.all { it.x in -3f..3f && it.y in -2f..2f })
        assertEquals(0f, grid.map { it.x }.sum())
        assertEquals(0f, grid.map { it.y }.sum())
        assertEquals(grid.first(), digitShift(18))
    }

    @Test fun quietTimeAndBriefDipsAreIndependent() {
        fun ink(ms: Long) = displayInk(ms, true, true)
        assertEquals(1f, ink(0))
        assertEquals(1f, ink(299_999))
        assertEquals(0.93f, ink(300_000))
        assertEquals(1f, ink(312_000))
        assertTrue(ink(1_800_000) < ink(1_812_000))
        assertEquals(0.84f, displayInk(1_800_000, true, false))
        assertEquals(0.93f, displayInk(1_800_000, false, true))
        assertEquals(1f, displayInk(1_800_000, false, false))
    }

    @Test fun invalidSensorReadingsAndExactBoundaries() {
        val gate = Approach()
        // Establish far state first (cm == minOf(range, 5f) is NOT near -> far).
        assertFalse(gate.proximity(5f, 10f, 0))
        // Non-finite, negative cm, or non-positive range are ignored without clearing far state.
        assertFalse(gate.proximity(-1f, 10f, 1))
        assertFalse(gate.proximity(Float.POSITIVE_INFINITY, 10f, 2))
        assertFalse(gate.proximity(1f, 0f, 3))
        assertFalse(gate.proximity(1f, -5f, 4))
        assertFalse(gate.proximity(1f, Float.NaN, 5))
        // Now a valid near reading triggers immediately.
        assertTrue(gate.proximity(4.9f, 10f, 100))
        // Cooldown lasts exactly 30_000 ms (readyAt = 30_100).
        assertFalse(gate.proximity(5f, 10f, 30_000))
        assertFalse(gate.proximity(1f, 10f, 30_099))
        assertFalse(gate.proximity(5f, 10f, 30_099))
        assertTrue(gate.proximity(1f, 10f, 30_100))

        // Motion: gravity along X axis counts as still; NaN/Infinity ignored; < 2f does not trigger.
        val motion = Approach()
        assertFalse(motion.motion(Float.NaN, 0f, 9.81f, 0))
        assertFalse(motion.motion(Float.POSITIVE_INFINITY, 0f, 0f, 1))
        assertFalse(motion.motion(9.81f, 0f, 0f, 2))
        assertFalse(motion.motion(11.7f, 0f, 0f, 3)) // change ~1.89 < 2f
        assertTrue(motion.motion(12.0f, 0f, 0f, 4))  // change ~2.19 >= 2f

        // displayInk exact dip end and simultaneous deep idle + micro-dim dip.
        assertEquals(0.93f, displayInk(311_999, true, true), 1e-6f)
        assertEquals(1f, displayInk(312_000, true, true), 1e-6f)
        assertEquals(0.84f * 0.93f, displayInk(1_800_000, true, true), 1e-6f)
        assertEquals(0.84f, displayInk(1_812_000, true, true), 1e-6f)
        assertEquals(1f, displayInk(-100, true, true), 1e-6f)
    }

    @Test fun multiPeriodDipsAndWindDownOffKeepCareActive() {
        // Every 5-minute multiple past zero dips for 12s, combining with deep idle from 30 minutes onward.
        for (period in 1L..12L) {
            val start = period * 300_000L
            val base = if (start >= 1_800_000L) 0.84f else 1f
            assertEquals(base * 0.93f, displayInk(start, idleDim = true, microDim = true), 1e-6f)
            assertEquals(base * 0.93f, displayInk(start + 11_999L, idleDim = true, microDim = true), 1e-6f)
            assertEquals(base, displayInk(start + 12_000L, idleDim = true, microDim = true), 1e-6f)
        }
        // With windDown off, 2 am is not night, so daytime shiftClock and displayInk remain active.
        val noWindDown = CardPrefs(windDown = false)
        assertFalse(com.sh1vvy.companion.standby.isNight(java.time.LocalTime.of(2, 0), noWindDown))
        assertTrue(com.sh1vvy.companion.standby.isNight(java.time.LocalTime.of(2, 0), CardPrefs(windDown = true)))
    }
}
