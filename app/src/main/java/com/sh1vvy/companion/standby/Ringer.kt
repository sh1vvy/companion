package com.sh1vvy.companion.standby

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.sh1vvy.companion.cards.RingAlert
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The sound and feel of Muse calling: a soft two-note chime made here (no ringtone file), and a light double
 * buzz, both once every [RING_PERIOD_S] in step with the rings on screen. Follows the phone's ring volume
 * and its silent and vibrate switch. Quieter at night.
 */
internal class Ringer internal constructor(
    audioService: () -> AudioManager?,
    vibratorService: () -> Vibrator?,
) {
    constructor(context: Context) : this(
        audioService = { (context.applicationContext ?: context).getSystemService(AudioManager::class.java) },
        vibratorService = {
            val app = context.applicationContext ?: context
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else @Suppress("DEPRECATION") app.getSystemService(Vibrator::class.java)
        },
    )

    private val audio: AudioManager? by lazy(audioService)
    private val vibrator: Vibrator? by lazy(vibratorService)
    private var track: AudioTrack? = null
    private var vibrating = false

    fun start(alert: RingAlert, night: Boolean) {
        stop()
        if (alert == RingAlert.Silent) return
        val mode = audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (alert == RingAlert.Sound && mode == AudioManager.RINGER_MODE_NORMAL) {
            runCatching { track = chime(if (night) NIGHT_GAIN else DAY_GAIN).also { it.play() } }
                .onFailure { Log.w(TAG, "chime failed (${it.javaClass.simpleName})"); stopSound() }
        }
        if (mode != AudioManager.RINGER_MODE_SILENT) buzz(night)
    }

    fun stop() {
        stopSound()
        if (vibrating) {
            vibrating = false
            runCatching { vibrator?.cancel() }
        }
    }

    private fun stopSound() {
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
    }

    private fun chime(gain: Float): AudioTrack {
        val samples = chimeSamples(RATE, gain)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
            .apply {
                write(samples, 0, samples.size)
                setLoopPoints(0, samples.size, -1)
            }
    }

    private fun buzz(night: Boolean) {
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        val strength = if (night) 70 else 140
        // Two short taps with each chime, then quiet until the next.
        val period = (RING_PERIOD_S * 1000).toLong()
        val effect = VibrationEffect.createWaveform(
            longArrayOf(0, 90, 150, 90, period - 330),
            intArrayOf(0, strength, 0, strength, 0),
            0,
        )
        vibrating = true
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
            }
        }.onFailure {
            vibrating = false
            Log.w(TAG, "buzz failed (${it.javaClass.simpleName})")
        }
    }

    private companion object {
        const val TAG = "Ringer"
        const val RATE = 24_000
        const val DAY_GAIN = 0.7f
        const val NIGHT_GAIN = 0.35f
    }
}

/**
 * One period of the chime, looped while it rings: two soft bell-like notes a fifth apart (G5, D6), each a sine
 * with a little of its octave, a quick start and a long fade, then silence. Starts and ends at zero, so the
 * loop never clicks.
 */
internal fun chimeSamples(rate: Int, gain: Float): ShortArray {
    val n = (RING_PERIOD_S * rate).roundToInt()
    val out = ShortArray(n)
    val notes = doubleArrayOf(783.99, 1174.66)
    for (i in 0 until n) {
        val t = i.toDouble() / rate
        var v = 0.0
        for (k in notes.indices) {
            val age = t - CHIME_NOTES_S[k]
            if (age < 0) continue
            val f = notes[k]
            val attack = (age / 0.008).coerceAtMost(1.0)
            val env = attack * exp(-age / 0.42)
            v += env * (sin(2 * PI * f * age) + 0.22 * sin(2 * PI * 2 * f * age) * exp(-age / 0.12)) * if (k == 0) 0.5 else 0.42
        }
        // Fade the last few milliseconds to nothing, whatever is left of the tail.
        val edge = ((n - 1 - i) / (0.02 * rate)).coerceAtMost(1.0)
        out[i] = (v * edge * gain * Short.MAX_VALUE).coerceIn(-32767.0, 32767.0).toInt().toShort()
    }
    return out
}
