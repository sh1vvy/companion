package com.sh1vvy.companion

import com.sh1vvy.companion.muse.WordFeed
import com.sh1vvy.companion.muse.to16k
import com.sh1vvy.companion.muse.wordsOf
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WordsTest {
    @Test fun `words come out lowercase, plain and drawable`() {
        assertEquals(listOf("what's", "the", "cafe", "doing", "at", "9"), wordsOf("What’s the café doing at 9?"))
        assertEquals(listOf("rock", "n", "roll"), wordsOf("rock-'n'-roll"))
        assertEquals(emptyList<String>(), wordsOf("  …  "))
    }

    @Test fun `partials stream immediately and correct the tail in place`() {
        val revisions = mutableListOf<String>()
        val feed = WordFeed { revisions.add(it) }
        assertEquals(listOf("what"), feed.partial("what"))
        assertEquals(listOf("on"), feed.partial("what's on"))
        assertEquals(emptyList<String>(), feed.partial("what's on"))
        assertEquals(listOf("to"), feed.partial("what's on to"))
        assertEquals(emptyList<String>(), feed.final("what's on today"))
        assertEquals("today", revisions.last())
        // The next utterance starts over.
        assertEquals(listOf("thanks"), feed.final("thanks"))
    }

    @Test fun `a revision never repeats a word`() {
        val feed = WordFeed()
        assertEquals(listOf("put", "the", "kettle"), feed.partial("put the kettle"))
        assertEquals(emptyList<String>(), feed.partial("but"))
        assertEquals(listOf("on"), feed.final("put the kettle on"))
    }

    @Test fun `rapid recognizer stops discard the partial count before each restart`() {
        var revisions = 0
        val feed = WordFeed { revisions++ }
        repeat(50) {
            assertEquals(3, feed.partial("a b c").size)
            feed.reset()
            feed.reset()
            assertEquals(1, feed.final("d").size)
        }
        assertEquals(0, revisions)
    }

    @Test fun `24 kHz becomes 16 kHz`() {
        fun pcm(vararg s: Int) = ByteBuffer.allocate(s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            .apply { s.forEach { putShort(it.toShort()) } }.array()
        fun samples(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { sb -> IntArray(sb.remaining()) { sb.get().toInt() } }
        // One 40 ms call frame is 960 samples: 640 out.
        assertEquals(640 * 2, to16k(ByteArray(960 * 2)).size)
        // A steady level stays steady, negatives included.
        assertEquals(List(4) { -1200 }, samples(to16k(pcm(-1200, -1200, -1200, -1200, -1200, -1200))).toList())
        assertEquals(List(4) { 30000 }, samples(to16k(pcm(30000, 30000, 30000, 30000, 30000, 30000))).toList())
    }
}
