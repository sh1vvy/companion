package com.sh1vvy.companion.muse

/** What was said, word by word and as it was spelled, in any script. Punctuation around a word falls away. */
internal fun wordsOf(text: String): List<String> =
    text.split(Regex("\\s+")).map { w -> w.trim { !it.isLetterOrDigit() && Character.getType(it) !in marks } }
        .filter { w -> w.any(Char::isLetterOrDigit) }

// Vowel signs end many Indic words, and aren't letters.
private val marks = setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt())

/** 24 kHz 16-bit mono to 16 kHz, what on-device recognizers take: each 3 samples become 2. */
internal fun to16k(pcm: ByteArray): ByteArray {
    val n = pcm.size / 2
    val outN = n / 3 * 2
    val out = ByteArray(outN * 2)
    fun s(i: Int): Int = (pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)
    var o = 0
    var i = 0
    while (i + 2 < n) {
        // Out at 0 and 1.5 input samples, each averaged with a neighbour so nothing above 8 kHz folds back.
        val a = (s(i) * 2 + s(i + 1)) / 3
        val b = (s(i + 1) + s(i + 2)) / 2
        out[o++] = a.toByte(); out[o++] = (a shr 8).toByte()
        out[o++] = b.toByte(); out[o++] = (b shr 8).toByte()
        i += 3
    }
    return out
}
