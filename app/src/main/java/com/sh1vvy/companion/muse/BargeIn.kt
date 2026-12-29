package com.sh1vvy.companion.muse

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One call's near-end speech detector. It runs after Android's echo canceller and noise suppressor,
 * which can be absent, weak, or fooled by a loud speaker, so it never trusts the microphone while Muse
 * is audible.
 *
 * While Muse is speaking, and for [HANGOVER_SAMPLES] after its last audible sound, the microphone is
 * *guarded*: the SDK gets silence (so neither our gate nor Muse's own voice detection can hear speaker
 * bleed or room noise), and the real frames wait here. A frame counts as shivvy's speech only if it is
 *  - loud enough above the room's noise floor,
 *  - speech-like: a pitch, energy mostly in the voice band, and a peaky rather than flat spectrum,
 *  - not explained by the speaker: clearly louder than the loudest bleed the speaker has produced for
 *    this much output, and not a near-perfect copy of what Muse just played at any plausible delay.
 * Only [CONFIRM_FRAMES] of net speech (about a third of a second) confirms it, so clicks, a door, a cough
 * or a word of Muse's own echo slipping through never cut a reply. On confirmation the held frames are
 * sent in order, so Muse still hears the start of the word.
 *
 * Feed [output] the actual track writes (silence included), never queued audio. Both sides run under
 * CallAudio's guard.
 */
internal class BargeIn(seed: Float = startingCoupling()) {
    private enum class Mode { Open, Guarded, Released }

    private var mode = Mode.Open
    // Output samples since Muse was last audible; starts as long ago.
    private var quietOutput = HANGOVER_SAMPLES
    private var noise = 100f
    // Upper envelope of microphone level / speaker level when only the speaker is heard.
    private var coupling = seed.coerceIn(MIN_COUPLING, MAX_COUPLING)

    // What the speaker played, 20 ms per block: log band energies and level.
    private val refBands = Array(REF_BLOCKS) { FloatArray(BANDS) { SILENT_LOG } }
    private val refLevel = FloatArray(REF_BLOCKS)
    private var refHead = 0   // next slot to write
    private val refPartial = ShortArray(BLOCK)
    private var refFill = 0

    // The microphone's last WINDOW blocks.
    private val micBands = Array(WINDOW) { FloatArray(BANDS) { SILENT_LOG } }
    private var micHead = 0

    // A possible interruption being confirmed.
    private val pending = ArrayDeque<ByteArray>()
    private val lead = ArrayDeque<ByteArray>()
    private val recent = ArrayDeque<Boolean>()   // speech or not, for the frames of the current run
    private var active = false
    // Frames heard with the speaker on. Until there are enough, all of them only teach the bleed level.
    private var calibrated = 0

    private val mic = ShortArray(FRAME_BYTES / 2)
    private val spectrum = Spectrum()

    /** [gain] is the call volume relative to the start of the call, as a linear factor. */
    fun output(pcm: ByteArray, loud: Float, gain: Float = 1f) {
        val count = pcm.size / 2
        if (loud >= AUDIBLE) {
            quietOutput = 0
            if (mode != Mode.Guarded) enterGuard()
        } else {
            quietOutput = minOf(quietOutput + count, HANGOVER_SAMPLES)
        }
        val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (samples.hasRemaining()) {
            val n = minOf(samples.remaining(), BLOCK - refFill)
            samples.get(refPartial, refFill, n)
            refFill += n
            if (refFill == BLOCK) {
                refFill = 0
                val level = spectrum.analyse(refPartial, 0, refBands[refHead])
                refLevel[refHead] = level * gain
                refHead = (refHead + 1) % REF_BLOCKS
            }
        }
    }

    /**
     * Sends exactly one frame per call (the real one, or silence in its place) unless it's releasing held
     * speech, in which case the held frames come first, in order. True only when shivvy has confirmed
     * speaking over Muse while Muse is audible: the caller should stop playback and tell the SDK.
     */
    fun input(frame: ByteArray, loud: Float, playing: Boolean, send: (ByteArray) -> Unit): Boolean {
        ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(mic)
        for (half in 0 until 2) {
            spectrum.analyse(mic, half * BLOCK, micBands[micHead])
            micHead = (micHead + 1) % WINDOW
        }
        val guarded = playing || quietOutput < HANGOVER_SAMPLES
        if (mode != Mode.Open && !guarded) {
            // Muse finished and its echo has died away. Anything that already looked like speech goes now,
            // and the room is open again.
            if (mode == Mode.Guarded && active) releasePending(send)
            reset()
            mode = Mode.Open
        }
        when (mode) {
            Mode.Released -> { send(frame); return false }
            Mode.Open -> {
                if (guarded) enterGuard() else {
                    // Follow a quieter room quickly, a rising floor slowly, so a word
                    // doesn't immediately raise the threshold for the next one.
                    noise += (minOf(loud, 1000f) - noise) * if (loud < noise) 0.2f else 0.01f
                    send(frame)
                    return false
                }
            }
            Mode.Guarded -> Unit
        }

        val echoLevel = refMax()
        val speakerOn = echoLevel >= AUDIBLE
        val echo = if (speakerOn) echoCorrelation() else 0f
        val aboveRoom = loud >= maxOf(MIN_SPEECH, noise * NOISE_MARGIN)
        val aboveEcho = !speakerOn || loud >= ECHO_MARGIN * coupling * echoLevel
        // Correlation alone can't tell two voices apart (any voice starting and stopping looks alike), but
        // a near-perfect match is the speaker, however loud: it catches bleed that outgrew the estimate.
        val unexplained = echo < ECHO_CORRELATION && aboveEcho
        val learning = speakerOn && calibrated < CALIBRATION_FRAMES
        if (speakerOn && calibrated < CALIBRATION_FRAMES) calibrated++
        val speech = !learning && aboveRoom && unexplained && speechLike()

        // Learn how loud the speaker's bleed is, from every frame that isn't a candidate for speech.
        if (speakerOn && !speech) {
            val seen = (loud / echoLevel).coerceIn(MIN_COUPLING, MAX_COUPLING)
            coupling += (seen - coupling) * if (seen > coupling) 0.5f else 0.08f
            learnedCoupling = coupling
        }

        if (speech && !active) {
            active = true
            pending.clear()
            pending.addAll(lead)
        }
        if (active) {
            // Gaps between syllables, consonants and breaths stay part of the run.
            hold(frame)
            recent.addLast(speech)
            if (recent.size > RUN_FRAMES) recent.removeFirst()
            if (recent.size >= GAP_FRAMES && recent.takeLast(GAP_FRAMES).none { it }) reset()
        }
        if (!active) {
            // Keep a possible unvoiced consonant just before the pitch starts.
            if (loud >= maxOf(SOFT_SPEECH, noise * 1.5f) && unexplained) {
                lead.addLast(frame)
                if (lead.size > LEAD_FRAMES) lead.removeFirst()
            } else {
                lead.clear()
            }
        }
        if (active && recent.count { it } >= CONFIRM_FRAMES) {
            releasePending(send)
            reset()
            mode = Mode.Released
            return playing
        }
        send(SILENCE)
        return false
    }

    private fun enterGuard() {
        reset()
        mode = Mode.Guarded
    }

    private fun reset() {
        active = false
        recent.clear()
        pending.clear()
        lead.clear()
    }

    private fun hold(frame: ByteArray) {
        pending.addLast(frame)
        if (pending.size > MAX_PENDING) pending.removeFirst()
    }

    private fun releasePending(send: (ByteArray) -> Unit) {
        pending.forEach(send)
        pending.clear()
    }

    private fun refMax(): Float {
        var most = 0f
        for (level in refLevel) if (level > most) most = level
        return most
    }

    /**
     * How well the microphone's last 200 ms follows what the speaker played, at the best delay up to
     * [MAX_DELAY] blocks. Each band's average over time is removed, so the speaker's and room's fixed
     * colouring doesn't matter, and so is each block's average over bands, so a syllable starting at
     * the same moment as one of Muse's doesn't look like echo. What's left is the moving shape of the
     * spectrum: formants and pitch. 1 is a perfect echo. Reverb and a straining speaker pull real echo
     * down, and another voice can still score fairly high, so only a near-perfect match decides anything.
     */
    private fun echoCorrelation(): Float {
        centre(WINDOW, { t, b -> micBands[(micHead + t) % WINDOW][b] }, micShape)
        var micVar = 0.0
        for (row in micShape) for (v in row) micVar += v * v
        if (micVar < MIN_VARIANCE) return 0f
        var best = 0.0
        for (delay in 0..MAX_DELAY) {
            // The oldest reference block lined up with the oldest microphone block.
            val start = refHead - WINDOW - delay
            centre(WINDOW, { t, b -> refBands[Math.floorMod(start + t, REF_BLOCKS)][b] }, refShape)
            var dot = 0.0
            var refVar = 0.0
            for (t in 0 until WINDOW) for (b in 0 until BANDS) {
                dot += micShape[t][b] * refShape[t][b]
                refVar += refShape[t][b] * refShape[t][b]
            }
            if (refVar < MIN_VARIANCE) continue
            val r = dot / sqrt(micVar * refVar)
            if (r > best) best = r
        }
        return best.toFloat()
    }

    private val micShape = Array(WINDOW) { FloatArray(BANDS) }
    private val refShape = Array(WINDOW) { FloatArray(BANDS) }

    /** Removes row and column means: x[t][b] - mean over t - mean over b + mean of all. */
    private inline fun centre(rows: Int, value: (Int, Int) -> Float, out: Array<FloatArray>) {
        val bandMean = FloatArray(BANDS)
        val rowMean = FloatArray(rows)
        var all = 0f
        for (t in 0 until rows) for (b in 0 until BANDS) {
            val v = value(t, b)
            out[t][b] = v
            bandMean[b] += v
            rowMean[t] += v
            all += v
        }
        for (b in 0 until BANDS) bandMean[b] /= rows
        for (t in 0 until rows) rowMean[t] /= BANDS
        all /= rows * BANDS
        for (t in 0 until rows) for (b in 0 until BANDS) out[t][b] = out[t][b] - bandMean[b] - rowMean[t] + all
    }

    /** A pitch, most energy in the voice band and a peaky spectrum: a voice, not a fan, hiss, rumble or click. */
    private fun speechLike(): Boolean {
        if (!voiced()) return false
        val (voiceShare, flatness) = spectrum.shape(mic)
        return voiceShare >= VOICE_SHARE && flatness <= MAX_FLATNESS
    }

    // A repeating pitch period (roughly 75–400 Hz) rejects clicks and broadband noise.
    private fun voiced(): Boolean {
        // Require several cycles across the frame. A DC offset or a low
        // rumble can otherwise look perfectly periodic at short lags.
        var crossings = 0
        for (i in 1 until mic.size) {
            if (mic[i - 1] < 0 && mic[i] >= 0) crossings++
        }
        if (crossings < 3) return false
        for (delay in RATE / 400..RATE / 75 step 2) {
            var dot = 0.0
            var a = 0.0
            var b = 0.0
            for (i in 0 until mic.size - delay step 3) {
                val p = mic[i].toDouble()
                val q = mic[i + delay].toDouble()
                dot += p * q
                a += p * p
                b += q * q
            }
            if (dot > 0 && dot * dot > VOICING * VOICING * a * b) return true
        }
        return false
    }

    companion object {
        /** The SDK's own line between sound and silence. */
        const val AUDIBLE = 300f
        const val BLOCK = 480   // 20 ms
        const val WINDOW = 10   // 200 ms of pattern to compare
        const val MAX_DELAY = 30   // 600 ms: track buffer, both device latencies and the room
        const val REF_BLOCKS = WINDOW + MAX_DELAY + 1
        /** Echo still arrives after the last loud write: the track's buffer, the device, the room. */
        const val HANGOVER_SAMPLES = RATE * 8 / 10
        /** About a third of a second of speech, within [RUN_FRAMES], before Muse is cut off. */
        const val CONFIRM_FRAMES = 8
        const val RUN_FRAMES = 15
        /** A pause this long ends a run that wasn't confirmed: it was a sound, not someone talking. */
        const val GAP_FRAMES = 8
        /** The first 600 ms of speaker sound in a call only measure the bleed: no interruptions yet. */
        const val CALIBRATION_FRAMES = 15
        const val LEAD_FRAMES = 2
        const val MAX_PENDING = 25
        /** An ordinary voice from the sofa, after the noise filter. 450 made people raise theirs. */
        const val MIN_SPEECH = 300f
        const val SOFT_SPEECH = 150f
        const val NOISE_MARGIN = 2.5f
        /** Speech must be twice (6 dB) as loud as the loudest echo seen for this much output. */
        const val ECHO_MARGIN = 2f
        const val ECHO_CORRELATION = 0.9f
        const val MIN_COUPLING = 0.01f
        const val MAX_COUPLING = 4f
        const val VOICING = 0.45
        const val VOICE_SHARE = 0.5f
        const val MAX_FLATNESS = 0.4f
        const val BANDS = 24
        /** A silent block reads as the floor, so silence and quiet sound don't look wildly different. */
        val SILENT_LOG = ln(Spectrum.FLOOR).toFloat()
        const val MIN_VARIANCE = 1.0

        /**
         * Remembered across calls, since the room and route rarely change. A call starts 6 dB more cautious
         * than the last one ended, and the very first assumes the bleed is as loud as Muse's own signal:
         * starting too low could take bleed for speech. It learns down in a second or two of Muse talking.
         */
        @Volatile private var learnedCoupling: Float? = null
        internal fun startingCoupling(): Float = learnedCoupling?.let { maxOf(it * 2, 0.1f) } ?: 1f

        private val SILENCE = ByteArray(FRAME_BYTES)
    }
}

/** A 512-point FFT over 20 ms blocks, and the few spectral features the detector needs. */
internal class Spectrum {
    private val re = DoubleArray(N)
    private val im = DoubleArray(N)
    private val power = DoubleArray(N / 2)

    /** Fills [bands] with log band energies of one 20 ms block and returns its RMS. */
    fun analyse(samples: ShortArray, from: Int, bands: FloatArray): Float {
        var sum = 0.0
        for (i in 0 until BargeIn.BLOCK) {
            val s = samples[from + i].toDouble()
            sum += s * s
        }
        val rms = sqrt(sum / BargeIn.BLOCK).toFloat()
        if (rms < 1f) { bands.fill(BargeIn.SILENT_LOG); return rms }
        transform(samples, from)
        for (b in 0 until BargeIn.BANDS) {
            var e = 0.0
            for (k in EDGES[b] until EDGES[b + 1]) e += power[k]
            bands[b] = ln(e / (EDGES[b + 1] - EDGES[b]) + FLOOR).toFloat()
        }
        return rms
    }

    /** Share of energy in the voice band, and spectral flatness there (0 peaky to 1 flat), over a 40 ms frame. */
    fun shape(frame: ShortArray): Pair<Float, Float> {
        val voice = DoubleArray(N / 2)
        for (half in 0 until 2) {
            transform(frame, half * BargeIn.BLOCK)
            for (k in power.indices) voice[k] += power[k]
        }
        var total = 0.0
        var inBand = 0.0
        var logSum = 0.0
        for (k in TOTAL_LOW until TOTAL_HIGH) total += voice[k]
        for (k in VOICE_LOW until VOICE_HIGH) {
            inBand += voice[k]
            logSum += ln(voice[k] + 1e-3)
        }
        if (total <= 0.0 || inBand <= 0.0) return 0f to 1f
        val bins = VOICE_HIGH - VOICE_LOW
        val flatness = exp(logSum / bins) / (inBand / bins)
        return (inBand / total).toFloat() to flatness.toFloat()
    }

    private fun transform(samples: ShortArray, from: Int) {
        for (i in 0 until N) {
            re[i] = if (i < BargeIn.BLOCK) samples[from + i] * WINDOW[i] else 0.0
            im[i] = 0.0
        }
        // Iterative radix-2 Cooley–Tukey.
        var j = 0
        for (i in 1 until N) {
            var bit = N shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var len = 2
        while (len <= N) {
            val step = N / len
            for (i in 0 until N step len) {
                for (k in 0 until len / 2) {
                    val c = COS[k * step]
                    val s = SIN[k * step]
                    val a = i + k
                    val b = a + len / 2
                    val tr = re[b] * c + im[b] * s
                    val ti = im[b] * c - re[b] * s
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                }
            }
            len = len shl 1
        }
        for (k in power.indices) power[k] = re[k] * re[k] + im[k] * im[k]
    }

    companion object {
        /** Per-bin power of white noise at RMS 30 under the Hann window: quieter bands all read the same. */
        const val FLOOR = 30.0 * 30.0 * 180
        private const val N = 512
        private const val HZ = RATE.toDouble() / N   // about 47 Hz per bin
        private val WINDOW = DoubleArray(BargeIn.BLOCK) { 0.5 - 0.5 * cos(2 * PI * it / (BargeIn.BLOCK - 1)) }
        private val COS = DoubleArray(N / 2) { cos(2 * PI * it / N) }
        private val SIN = DoubleArray(N / 2) { sin(2 * PI * it / N) }
        /** Log-spaced from 150 Hz to 7 kHz, about a third of an octave each. */
        private val EDGES = IntArray(BargeIn.BANDS + 1) {
            val hz = 150.0 * Math.pow(7000.0 / 150.0, it / BargeIn.BANDS.toDouble())
            (hz / HZ).toInt().coerceAtLeast(3 + it)
        }
        private val TOTAL_LOW = (60 / HZ).toInt().coerceAtLeast(1)
        private val TOTAL_HIGH = (10_000 / HZ).toInt()
        private val VOICE_LOW = (200 / HZ).toInt()
        private val VOICE_HIGH = (4000 / HZ).toInt()
    }
}
