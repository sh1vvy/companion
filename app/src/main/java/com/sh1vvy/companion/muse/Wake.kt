package com.sh1vvy.companion.muse

import android.media.AudioRecord
import androidx.annotation.Keep

enum class Wake { Off, Starting, Listening, Unavailable }

internal fun canListen(enabled: Boolean, visible: Boolean, link: Link, call: Call) =
    enabled && visible && link != Link.Unpaired && call.available

/** One detector run on the same serial worker as calls. Python asks for the first frame
 * only after the model loads. A cancelled run can never hand its recorder to a call. */
@Keep
internal class WakeInput(private val started: () -> Unit) {
    @Volatile var cancelled = false
    private var mic: AudioRecord? = null
    private val frame = ByteArray(FRAME_BYTES)

    fun read(): ByteArray? {
        if (cancelled) return null
        val recorder = mic ?: checkNotNull(openMicrophone()).also {
            mic = it
            if (cancelled) return null
            it.startRecording()
            check(it.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            started()
        }
        // Poll in short intervals so even a stalled device can't block a tap or leaving standby.
        val deadline = android.os.SystemClock.elapsedRealtime() + 2_000L
        var offset = 0
        while (!cancelled && offset < frame.size) {
            val n = recorder.read(frame, offset, frame.size - offset, AudioRecord.READ_NON_BLOCKING)
            check(n >= 0 && android.os.SystemClock.elapsedRealtime() < deadline)
            if (n == 0) Thread.sleep(20) else offset += n
        }
        return if (cancelled) null else frame
    }

    fun take(): AudioRecord = checkNotNull(mic).also { mic = null }

    fun close() {
        mic?.let {
            runCatching { it.stop() }
            it.release()
        }
    }
}
