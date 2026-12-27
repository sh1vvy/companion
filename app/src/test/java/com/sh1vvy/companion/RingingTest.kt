package com.sh1vvy.companion

import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.RingAlert
import com.sh1vvy.companion.standby.CHIME_NOTES_S
import com.sh1vvy.companion.standby.RING_PERIOD_S
import com.sh1vvy.companion.standby.answerSwell
import com.sh1vvy.companion.standby.chimeSamples
import com.sh1vvy.companion.standby.elapsedText
import com.sh1vvy.companion.standby.ringBrightness
import com.sh1vvy.companion.standby.rippleAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RingingTest {
    @Test fun ringsLeaveWithEachNoteOfTheChime() {
        assertEquals(0f, rippleAt(0.0, 0))
        assertNull(rippleAt(0.1, 1))   // the second note hasn't sounded yet
        assertNotNull(rippleAt(CHIME_NOTES_S[1] + 0.01, 1))
        // Each ring has faded before the next chime, and the next chime sends new ones.
        assertNull(rippleAt(RING_PERIOD_S - 0.05, 0))
        assertEquals(0f, rippleAt(RING_PERIOD_S, 0)!!, 1e-4f)
        assertNull(rippleAt(-1.0, 0))
        val later = rippleAt(1.5, 0)!!
        assertTrue(later > rippleAt(0.5, 0)!! && later < 1f)
    }

    @Test fun answerSwellsWithTheChimeAndSettlesBetween() {
        assertEquals(1f, answerSwell(0.0), 1e-6f)
        assertEquals(1f, answerSwell(RING_PERIOD_S), 1e-4f)
        assertTrue(answerSwell(2.0) < 0.05f)
    }

    @Test fun chimeLoopsWithoutAClickAndNeverClips() {
        val rate = 24_000
        val day = chimeSamples(rate, 0.7f)
        assertEquals((RING_PERIOD_S * rate).toInt(), day.size)
        assertEquals(0, day.first().toInt())
        assertTrue(abs(day.last().toInt()) < 30)
        val peak = day.maxOf { abs(it.toInt()) }
        assertTrue(peak in 8_000 until 32_767)
        // Night is quieter, and the long quiet before the next chime really is quiet.
        assertTrue(chimeSamples(rate, 0.35f).maxOf { abs(it.toInt()) } < peak)
        assertTrue(day.copyOfRange((2.4 * rate).toInt(), day.size).all { abs(it.toInt()) < 400 })
    }

    @Test fun callTimeReadsLikeAClock() {
        assertEquals("0:00", elapsedText(0))
        assertEquals("4:05", elapsedText(245))
        assertEquals("59:59", elapsedText(3_599))
        assertEquals("1:02:07", elapsedText(3_727))
    }

    @Test fun ringingIsNoticeableButGentleAtNight() {
        assertTrue(ringBrightness(night = true) < ringBrightness(night = false))
        assertTrue(ringBrightness(night = true) >= 0.2f)
        assertEquals(RingAlert.Sound, CardPrefs().ringAlert)
    }

    @Test fun rippleNoteOffsetAnswerSwellNegativeAndChimeGainBounds() {
        // At 2.5s: note 0 has ended (2.5 >= 2.4), note 1 is still active (2.5 - 0.24 = 2.26 < 2.4).
        assertNull(rippleAt(2.4, 0))
        assertNull(rippleAt(2.5, 0))
        assertNotNull(rippleAt(2.5, 1))
        // Both notes are silent during the stillness before the next chime (2.64..2.80).
        assertNull(rippleAt(2.65, 0))
        assertNull(rippleAt(2.65, 1))
        assertEquals(0f, rippleAt(RING_PERIOD_S + CHIME_NOTES_S[1], 1)!!, 1e-4f)

        // Negative elapsed time gives zero swell; swell decays monotonically across a period.
        assertEquals(0f, answerSwell(-0.5), 0f)
        assertTrue(answerSwell(0.2) > answerSwell(0.8))
        assertTrue(answerSwell(0.8) > answerSwell(1.6))

        // Zero gain is pure silence; excessive gain clamps cleanly without wrapping.
        assertTrue(chimeSamples(24_000, 0f).all { it == 0.toShort() })
        val loud = chimeSamples(24_000, 10f)
        assertTrue(loud.all { it in (-32_767).toShort()..32_767.toShort() })
        assertEquals(32_767, loud.maxOf { abs(it.toInt()) })

        // Additional elapsedText boundaries.
        assertEquals("0:59", elapsedText(59))
        assertEquals("1:00", elapsedText(60))
        assertEquals("1:00:00", elapsedText(3_600))
        assertEquals("10:00:00", elapsedText(36_000))
    }
}
