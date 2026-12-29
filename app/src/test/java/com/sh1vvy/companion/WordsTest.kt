package com.sh1vvy.companion

import com.sh1vvy.companion.muse.to16k
import com.sh1vvy.companion.muse.wordsOf
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WordsTest {
    @Test fun `words come out as they were said, without the punctuation around them`() {
        assertEquals(listOf("What’s", "the", "café", "doing", "at", "9"), wordsOf("What’s the café doing at 9?"))
        assertEquals(listOf("rock-'n'-roll", "5:30"), wordsOf("\"rock-'n'-roll\" 5:30,"))
        assertEquals(listOf("আজ", "কী", "আছে"), wordsOf("আজ কী আছে?"))
        assertEquals(emptyList<String>(), wordsOf("  …  "))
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
