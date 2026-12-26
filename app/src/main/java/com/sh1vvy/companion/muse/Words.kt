package com.sh1vvy.companion.muse

import java.text.Normalizer

/**
 * What was said, made drawable: lowercase a to z, digits and the apostrophe, the letters the listening
 * field has dots for. Accents fall away ("café" is "cafe"); anything else splits words or is dropped.
 */
internal fun wordsOf(text: String): List<String> {
    val plain = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
    val out = ArrayList<String>()
    val word = StringBuilder()
    fun end() {
        val w = word.trim('\'').toString()
        if (w.isNotEmpty()) out.add(w)
        word.clear()
    }
    for (c in plain) when {
        c in 'a'..'z' || c in '0'..'9' -> word.append(c)
        c == '\'' || c == '’' -> word.append('\'')
        Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> Unit   // an accent, after its letter
        else -> end()
    }
    end()
    return out
}

/**
 * One utterance as the recognizer revises it. A partial result's last word may still change, so only the
 * words before it are let go; the final result lets go the rest. Holds a count, never the words.
 */
internal class WordFeed {
    private var given = 0

    /** The words new since the last call that are now settled. */
    fun partial(text: String): List<String> = take(wordsOf(text).dropLast(1))

    /** Everything not yet given, then ready for the next utterance. */
    fun final(text: String): List<String> = take(wordsOf(text)).also { given = 0 }

    fun reset() { given = 0 }

    private fun take(words: List<String>): List<String> {
        if (words.size <= given) return emptyList()
        return words.subList(given, words.size).toList().also { given = words.size }
    }
}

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
