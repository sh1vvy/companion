package com.sh1vvy.companion

import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.City
import com.sh1vvy.companion.cards.HOME
import com.sh1vvy.companion.standby.Approach
import com.sh1vvy.companion.standby.digitShift
import com.sh1vvy.companion.standby.displayInk
import org.junit.Assert.*
import org.junit.Test

class DisplayCareTest {
    @Test fun defaults() {
        val p = CardPrefs()
        assertFalse(p.motion || p.proximity)
        assertTrue(p.roomLight && p.shiftClock && p.idleDim && p.microDim)
        assertEquals(City.Contai, HOME)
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
}
