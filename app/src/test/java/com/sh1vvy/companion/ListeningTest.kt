package com.sh1vvy.companion

import com.sh1vvy.companion.standby.Listening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

class ListeningTest {
    private val step = 1f / 60

    /** The OnePlus 7 in portrait, px. */
    private fun Listening.run(seconds: Float, voice: (Double) -> Float = { 0f }) {
        var t = 0f
        while (t < seconds) {
            this.voice = voice(time)
            advance(step, 1080f, 2340f, 2.625f)
            t += step
        }
    }

    @Test fun `silence makes no words`() {
        val field = Listening().apply { on = true }
        field.run(6f)
        assertEquals(0, field.wordsInFlight)
        assertEquals(0, field.landed)
        assertTrue("the hill invites speech", field.litDots() > 0)
    }

    @Test fun `talking sends words into the ear`() {
        val field = Listening().apply { on = true }
        field.run(6f, ::speech)
        assertTrue(field.landed > 10)
        assertTrue(field.earGlow > 0f)
    }

    @Test fun `the words are real letters, never symbols`() {
        val field = Listening().apply { on = true }
        val seen = mutableSetOf<String>()
        var t = 0f
        while (t < 8f) {
            field.run(0.25f, ::speech)
            seen += field.liveWords
            t += 0.25f
        }
        assertTrue("several words made", seen.size >= 4)
        for (word in seen) {
            assertTrue(word, word.length in 2..8)
            assertTrue(word, word.all { it in "aeioulmnrstvkdh" })
        }
    }

    @Test fun `it sinks away once the turn ends, and nothing is left in flight`() {
        val field = Listening().apply { on = true }
        field.run(3f, ::speech)
        assertTrue(field.busy)
        field.on = false
        field.run(4f, ::speech)
        assertFalse(field.busy)
        assertEquals(0, field.litDots())
    }

    @Test fun `done talking, the edge dims to embers and then goes dark`() {
        val field = Listening().apply { on = true }
        field.run(3f, ::speech)
        val talking = field.litDots()
        field.run(8f)
        assertTrue(field.alive < 0.4f)
        assertTrue(field.litDots() < talking)
        field.run(45f)
        assertEquals(0f, field.alive, 0.01f)
        assertEquals("a forgotten call leaves the edge unlit", 0, field.litDots())
    }

    @Test fun `never spoken to, it rests after inviting`() {
        val field = Listening().apply { on = true }
        field.run(50f)
        assertEquals(0, field.litDots())
    }

    @Test fun `a lower hill at night`() {
        val day = Listening().apply { on = true }
        val night = Listening().apply { on = true; this.night = 1f }
        day.run(2f) { 1f }
        night.run(2f) { 1f }
        assertTrue(night.litDots() < day.litDots())
    }

    @Test fun `still with Remove animations on`() {
        val field = Listening().apply { on = true; moving = false }
        field.run(4f, ::speech)
        assertEquals(0, field.wordsInFlight)
        assertEquals(0, field.landed)
        assertTrue(field.litDots() > 0)
    }

    companion object {
        /** Phrases of syllables with breaths between, like someone talking. */
        fun speech(t: Double): Float {
            val inPhrase = t % 2.6
            if (inPhrase > 1.9) return 0f
            val syllable = max(0.0, sin(t * 2 * PI * 4.1))
            return (0.45 + 0.5 * syllable).toFloat()
        }
    }
}
