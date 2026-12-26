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

/** Cumulative hypotheses. Show even the first word immediately. Let the field correct the
 * provisional tail in place, without keeping a copy of the hypothesis here. */
internal class WordFeed(private val revise: (String) -> Unit = {}) {
    private var given = 0

    fun partial(text: String): List<String> {
        val words = wordsOf(text)
        if (words.size < given) return emptyList()
        if (given > 0) revise(words[given - 1])
        return words.drop(given).also { given = words.size }
    }

    fun final(text: String) = partial(text).also { reset() }

    fun reset() { given = 0 }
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
