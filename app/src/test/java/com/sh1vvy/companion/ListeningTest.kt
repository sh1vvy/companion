package com.sh1vvy.companion

import com.sh1vvy.companion.muse.WordFeed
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

    @Test fun `talking alone makes sparks, never made-up words`() {
        val field = Listening().apply { on = true }
        field.run(6f, ::speech)
        assertEquals("no recognizer, no words", 0, field.landed)
        assertEquals(0, field.wordsInFlight)
        assertTrue("sparks still reach the ear", field.earGlow > 0f)
    }

    @Test fun `the words heard are the words drawn`() {
        val field = Listening().apply { on = true }
        field.run(0.5f, ::speech)
        for (w in listOf("what's", "on", "today")) field.hear(w)
        field.run(0.8f, ::speech)
        assertEquals(setOf("what's", "on", "today"), field.liveWords.toSet())
        field.run(4f, ::speech)
        assertEquals("each letter lands", "whatsontoday".length + 1, field.landed)
    }

    @Test fun `a word is forgotten once it lands`() {
        val field = Listening().apply { on = true }
        field.run(0.2f, ::speech)
        field.hear("Kettle")
        field.run(0.4f, ::speech)
        assertEquals(listOf("kettle"), field.held)
        field.run(4f, ::speech)
        assertEquals(emptyList<String>(), field.held)
    }

    @Test fun `only drawable letters, and never too long`() {
        val field = Listening().apply { on = true }
        field.run(0.2f)
        field.hear("Hi!")
        field.hear("???")
        field.hear("supercalifragilistic")
        assertEquals(listOf("hi", "supercalifra"), field.held)
    }

    @Test fun `words that come once the turn is long over are dropped`() {
        val field = Listening().apply { on = true }
        field.run(1f, ::speech)
        field.on = false
        field.run(0.5f)
        field.hear("late")
        assertEquals("the last words come just after", listOf("late"), field.held)
        field.run(5f)
        assertFalse(field.busy)
        field.hear("stale")
        assertEquals(emptyList<String>(), field.held)
    }

    @Test fun `first partial survives opening and revisions update queued and gathered words`() {
        val field = Listening().apply { on = true }
        field.hear("to")
        field.run(step)
        assertEquals(listOf("to"), field.liveWords)
        field.revise("today")
        field.hear("i")
        field.revise("i'm")
        field.run(0.2f)
        assertEquals(listOf("today", "i'm"), field.liveWords)
    }

    @Test fun `blank partials preserve the tail and a blank final starts the next utterance fresh`() {
        val field = Listening().apply { on = true }
        val feed = WordFeed(field::revise)
        feed.partial("a b").forEach(field::hear)
        feed.partial("  \t ").forEach(field::hear)
        feed.partial("a bc").forEach(field::hear)
        feed.final("").forEach(field::hear)
        feed.final("d").forEach(field::hear)
        field.run(0.4f)
        assertTrue(field.liveWords == listOf("a", "bc", "d"))
    }

    @Test fun `long partial and final stay bounded in the queue and in flight`() {
        val field = Listening().apply { on = true }
        val feed = WordFeed(field::revise)
        feed.partial("a").forEach(field::hear)
        feed.partial("b".repeat(100_000)).forEach(field::hear)
        field.run(step)
        assertTrue(field.liveWords == listOf("b".repeat(12)))
        feed.final("c".repeat(100_000)).forEach(field::hear)
        assertTrue(field.liveWords == listOf("c".repeat(12)))
        field.run(3f)
        assertEquals(12, field.landed)
        assertTrue(field.held.isEmpty())
    }

    @Test fun `corrections only store drawable glyphs in both slots and queue`() {
        val field = Listening().apply { on = true }
        field.hear("a")
        field.revise("B!")
        field.run(step)
        assertTrue(field.liveWords == listOf("b"))
        field.revise("C?")
        assertTrue(field.liveWords == listOf("c"))
    }

    @Test fun `empty corrections cannot erase a gathered word or create a blank slot`() {
        val field = Listening().apply { on = true }
        field.hear("a")
        field.run(step)
        field.revise("")
        field.hear("b")
        field.revise("  ")
        field.run(0.2f)
        assertTrue(field.liveWords == listOf("a", "b"))
    }

    @Test fun `a word skipped while motion is off cannot redirect its final to an older word`() {
        val field = Listening().apply { on = true }
        val feed = WordFeed(field::revise)
        feed.final("a").forEach(field::hear)
        field.run(step)
        field.moving = false
        feed.partial("b").forEach(field::hear)
        field.run(step)
        field.moving = true
        feed.final("bc").forEach(field::hear)
        assertTrue(field.held == listOf("a"))
    }

    @Test fun `rapid replies drop queued tails and late corrections before listening resumes`() {
        val field = Listening().apply { on = true }
        val feed = WordFeed(field::revise)
        feed.partial("a b").forEach(field::hear)
        field.run(step)
        field.on = false
        field.replying = true
        feed.final("a bc d").forEach(field::hear)
        field.replying = false
        field.on = true
        feed.final("e").forEach(field::hear)
        field.run(0.2f)
        assertTrue(field.liveWords == listOf("a", "e"))
    }

    @Test fun `a response ends the queue and blocks late results`() {
        val field = Listening().apply { on = true }
        field.hear("one")
        field.run(0.1f)
        field.hear("two")
        field.on = false
        field.replying = true
        field.hear("three")
        assertEquals(listOf("one"), field.held)
        field.run(3f)
        assertTrue(field.held.isEmpty())
    }

    @Test fun `a fast talker is kept up with`() {
        val field = Listening().apply { on = true }
        field.run(0.2f, ::speech)
        repeat(20) { field.hear("word$it") }
        field.run(0.1f, ::speech)
        assertEquals(20, field.held.size)
        field.run(6f)
        assertEquals(110, field.landed)
        assertTrue(field.held.isEmpty())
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
        field.run(1f, ::speech)
        field.hear("hello")
        field.run(3f, ::speech)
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
