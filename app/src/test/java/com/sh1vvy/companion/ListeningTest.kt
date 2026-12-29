package com.sh1vvy.companion

import com.sh1vvy.companion.standby.Listening
import com.sh1vvy.companion.standby.matters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/** One utterance, heard once and for all. */
internal fun Listening.hear(words: String) = hear(words.split(" "), done = true)

class ListeningTest {
    private val step = 1f / 60

    private fun Listening.run(seconds: Float, voice: (Double) -> Float = { 0f }) {
        var t = 0f
        while (t < seconds) {
            this.voice = voice(time)
            advance(step)
            t += step
        }
    }

    private fun listening() = Listening().apply { on = true }
    /** The mound's highest point, in dp on the docked phone. */
    private fun Listening.peak() = (0..936 step 8).maxOf { hill(it.toFloat(), 936f, 432f) }

    @Test fun `silence and talking alone never make words`() {
        val field = listening()
        field.run(3f)
        assertTrue("a low bank invites speech", field.peak() in 5f..30f)
        val rest = field.peak()
        field.run(6f, ::speech)
        assertEquals("no recognizer, no words", emptyList<String>(), field.words)
        field.run(1f) { 1f }
        assertTrue("the voice raises it", field.peak() > rest * 4)
    }

    @Test fun `the words heard are the words shown`() {
        val field = listening()
        field.hear(listOf("what's"), done = false)
        field.hear(listOf("what's", "on"), done = false)
        field.hear(listOf("what's", "on", "today"), done = true)
        assertEquals(listOf("What's", "on", "today"), field.words)
        field.hear("  ")
        assertEquals(3, field.words.size)
    }

    @Test fun `each thing said announces itself once, and only on shivvy's turn`() {
        val field = Listening()
        var begun = 0
        field.onBegin = { begun++ }
        field.replying = true
        field.hear(listOf("no"), done = false)
        assertEquals("Muse still has the floor", 0, begun)
        field.replying = false
        field.on = true
        for (guess in listOf("no", "no wait", "no wait stop")) field.hear(guess.split(" "), done = false)
        assertEquals(1, begun)
        field.hear(listOf("no", "wait", "stop"), done = true)
        assertEquals("its last word is not a new one", 1, begun)
        field.hear(listOf("tomorrow"), done = false)
        assertEquals(2, begun)
    }

    @Test fun `the recognizer's second thoughts reach every word, not just the last`() {
        val field = listening()
        for (guess in listOf("but", "but the cat", "put the cattle", "put the kettle on")) field.hear(guess.split(" "), done = false)
        assertEquals("Put the kettle on", field.words.joinToString(" "))
        field.hear(listOf("but"), done = false)
        assertEquals("for a moment it may offer less", "Put the kettle on", field.words.joinToString(" "))
        field.hear(listOf("put", "that", "kettle"), done = true)
        assertEquals("its last word stands", "Put that kettle", field.words.joinToString(" "))
        // The next thing said starts over, and leaves what's settled alone.
        field.hear(listOf("i"), done = false)
        field.hear(listOf("i'm", "home"), done = true)
        assertEquals("Put that kettle I'm home", field.words.joinToString(" "))
        field.hear(emptyList(), done = false)
        field.hear(emptyList(), done = true)
        assertEquals(5, field.words.size)
    }

    @Test fun `an utterance heard over a pause doesn't bring back a page that has gone`() {
        val field = listening()
        field.hear(listOf("first", "thought"), done = false)
        field.run(7f)
        field.hear(listOf("worst", "thought", "second"), done = false)
        assertEquals(listOf("Second"), field.words)
    }

    @Test fun `endless words stay bounded`() {
        val field = listening()
        field.hear(listOf("b".repeat(100_000)), done = false)
        assertEquals(24, field.words.single().length)
        field.hear(listOf("c".repeat(100_000)), done = true)
        assertEquals(24, field.words.single().length)
    }

    @Test fun `the last words may come just after the turn, but not long after`() {
        val field = listening()
        field.run(1f, ::speech)
        field.on = false
        field.run(0.5f)
        field.hear("late")
        assertEquals(listOf("Late"), field.words)
        field.run(5f)
        field.hear("stale")
        assertEquals(listOf("Late"), field.words)
    }

    @Test fun `Muse's words come at the pace of its voice and replace mine`() {
        val field = listening()
        field.hear("hello")
        field.on = false
        field.say("Done. Lunch is at ")
        field.say("one, and Ana knows.\n")
        field.run(1f)
        assertEquals("nothing before it's heard", listOf("Hello"), field.words)
        field.replying = true
        field.run(step)
        assertEquals(listOf("Done."), field.words)
        field.run(0.7f)
        assertEquals(listOf("Done.", "Lunch"), field.words.take(2))
        assertTrue(field.words.size < 5)
        field.hear("echo")
        assertFalse("Echo" in field.words || "echo" in field.words)
        field.run(6f)
        assertEquals("Done. Lunch is at one, and Ana knows.", field.words.joinToString(" "))
    }

    /** 400 words, more than ever fit at once. */
    private val story = List(400) { if (it % 12 == 11) "sentence$it." else "word$it" }

    @Test fun `a long reply is shown to its last word, at the pace of the voice`() {
        for (perWord in listOf(.48f, .65f)) {   // these words are long: about 175 and 130 ordinary ones a minute
            val field = Listening().apply { replying = true }
            var shown = 0
            var last = ""
            var second = 0
            field.say(story.joinToString(" ") + "\n")   // all the words at once, the voice a few seconds ahead of itself
            field.sounding(4f)
            while (second < 400 * perWord) {
                field.run(1f)
                second++
                if (second + 4 < 400 * perWord) field.sounding(1f)
                assertTrue("never blank while it talks", field.words.isNotEmpty())
                if (field.words.last() != last) { last = field.words.last(); shown = story.indexOf(last) }
            }
            field.replying = false
            field.on = true
            field.run(2f)
            assertEquals("$perWord s a word", story.last(), field.words.last())
            assertTrue(shown > 300)
        }
    }

    @Test fun `a breath in the middle keeps the page and the words still to come`() {
        val field = Listening().apply { replying = true }
        field.say("Here is the first part of it. ")
        field.run(12f)
        assertTrue("the voice is slower than the words", field.words.isNotEmpty())
        field.replying = false
        field.on = true
        field.run(1.5f)
        assertTrue("a pause doesn't wipe it", field.words.isNotEmpty())
        field.say("And here is the rest.\n")
        field.on = false
        field.replying = true
        field.run(4f)
        assertEquals("rest.", field.words.last())
    }

    @Test fun `it learns how fast Muse talks`() {
        val field = Listening()
        fun secondsFor(words: String): Float {
            field.on = false
            field.replying = true
            field.say("$words\n")
            var t = 0f
            while (field.words.lastOrNull() != words.substringAfterLast(' ')) { field.run(.1f); t += .1f }
            return t
        }
        val first = secondsFor(story.take(60).joinToString(" "))
        field.run(first * .4f)   // its voice takes longer than the words did
        field.replying = false
        field.on = true
        field.run(3f)
        assertTrue(secondsFor(story.subList(100, 160).joinToString(" ")) > first * 1.25f)
    }

    @Test fun `a new reply starts a new page`() {
        val field = Listening().apply { replying = true }
        field.say("One moment.\n")
        field.run(2f)
        field.say("It's four.\n")
        field.run(2f)
        assertEquals(listOf("It's", "four."), field.words)
    }

    @Test fun `interrupted, the rest is never shown`() {
        val field = Listening().apply { replying = true }
        field.say("The long answer goes on and on ")
        field.run(0.3f)
        val shown = field.words
        field.hush()
        field.replying = false
        field.on = true
        field.run(1f)
        assertEquals(shown, field.words)
        field.hear("stop")
        assertEquals(listOf("Stop"), field.words)
    }

    @Test fun `words a reply never reached don't open the next one`() {
        val field = Listening().apply { replying = true }
        field.say("far more words than were ever spoken aloud ")
        field.run(0.2f)
        field.replying = false
        field.on = true
        field.run(3f)
        field.on = false
        field.replying = true
        field.say("Yes. ")
        field.run(0.2f)
        assertEquals("Yes.", field.words.last())
        assertFalse("aloud" in field.words)
    }

    @Test fun `words are forgotten after a reply and after a long silence`() {
        val field = Listening().apply { replying = true }
        field.say("Done.\n")
        field.run(1f)
        field.replying = false
        field.on = true
        field.run(6f)
        assertEquals(emptyList<String>(), field.words)
        field.hear("hmm")
        field.run(21f)
        assertEquals(emptyList<String>(), field.words)
    }

    @Test fun `it sinks away once the turn ends`() {
        val field = listening()
        field.run(3f, ::speech)
        assertTrue(field.busy)
        field.on = false
        field.run(2f)
        assertFalse(field.busy)
        assertEquals(0f, field.peak(), 0f)
    }

    @Test fun `a forgotten call leaves the edge unlit`() {
        val field = listening()
        field.run(3f, ::speech)
        assertEquals(1f, field.alive, 0f)
        field.run(13f)
        assertTrue(field.alive in 0.1f..0.4f)
        field.run(35f)
        assertEquals(0f, field.alive, 0f)
        field.run(.1f) { .5f }
        assertEquals("and speech brings it back", 1f, field.alive, 0f)
    }

    @Test fun `lower at night`() {
        val day = listening()
        val night = listening().apply { this.night = 1f }
        day.run(2f) { 1f }
        night.run(2f) { 1f }
        assertTrue(night.peak() < day.peak() * .8f)
    }

    @Test fun `still with Remove animations on`() {
        val field = listening().apply { moving = false }
        field.run(1f)
        val at = field.peak()
        field.run(1.3f)
        assertEquals(at, field.peak(), 0f)
        field.hear("hello")
        field.run(step)
        assertEquals("in place at once", 1f, field.said, 0f)
    }

    @Test fun `times, days and numbers matter, and a stray one doesn't`() {
        assertTrue(matters("one,", "at"))
        assertTrue(matters("Friday.", null))
        assertTrue(matters("5:30", "the"))
        assertFalse(matters("one", "this"))
        assertFalse(matters("lunch", "at"))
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
