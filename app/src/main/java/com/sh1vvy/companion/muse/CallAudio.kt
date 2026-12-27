package com.sh1vvy.companion.muse

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.annotation.Keep
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * The microphone and speaker for one call: 16-bit mono at 24 kHz, in frames of 40 ms. PhoneAudio in
 * companion_link.py calls it by name. Any thread may use it, and nothing here throws once it's closed.
 *
 * The speaker never runs dry: it plays silence between Muse's words. So Android's rules about how much
 * must be waiting before sound starts never apply, and even the shortest word is heard.
 */
@Keep
class CallAudio(private val context: Context, private val onSpeaking: (Boolean) -> Unit) {
    private val guard = Any()
    private var closed = false
    private var opened = false
    private val captured = ArrayDeque<ByteArray>()
    private val queue = PlayQueue()
    private val detector = BargeIn()
    private var cutPending = false
    private var flushTrack = false
    private var aec: AcousticEchoCanceler? = null
    private var suppressor: NoiseSuppressor? = null
    private var route: Route? = null
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var focus: AudioFocusRequest? = null

    /** How loud whoever is talking is right now, 0 to 1. */
    @Volatile var level = 0f
        private set
    @Volatile private var speaking = false
    /** Something else needed the sound, such as a phone call: not a fault. */
    @Volatile var interrupted = false
        private set

    private var captureLimit = CAPTURE_FRAMES

    /**
     * Shown each captured frame after the call has it, silence while Muse is speaking so its own voice isn't
     * taken for shivvy's. Must be quick and must not keep or change the frame; anything it throws is ignored.
     */
    @Volatile var tap: ((ByteArray) -> Unit)? = null

    /** False if the microphone or speaker can't be had. Closed before it opened counts as fine: nobody's waiting. */
    fun open(listening: AudioRecord? = null): Boolean {
        try {
            // A wake passes its running recorder directly to the call. Keep up to ten seconds
            // of post-detection speech while connecting, then go back to the usual small queue.
            if (listening != null) {
                val alreadyClosed = synchronized(guard) {
                    // WakeInput has transferred ownership, even if hang-up won the race.
                    if (closed) true else {
                        record = listening
                        captureLimit = RATE * 2 * 10 / FRAME_BYTES
                        false
                    }
                }
                if (alreadyClosed) {
                    runCatching { listening.stop() }
                    runCatching { listening.release() }
                    return true
                }
            }
            // Before the microphone opens: the echo canceller only gets the speaker's signal as its
            // reference on the communication route, and some phones pick their input processing then.
            val held = Route.take(context)
            synchronized(guard) { if (closed) { held?.restore(); return true } else route = held }
            val mic = listening ?: openMicrophone() ?: return false
            synchronized(guard) {
                if (closed) {
                    if (listening == null) mic.release()
                    return true
                }
                record = mic
            }
            val out = openSpeaker()
            synchronized(guard) { if (closed) { out.release(); return true } else track = out }
            // Also attach to an already running wake recorder. Some ROMs advertise an
            // effect but refuse creation or enabling. The software check always runs.
            val effect = runCatching {
                if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(mic.audioSessionId) else null
            }.getOrNull()
            val quieter = runCatching {
                if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(mic.audioSessionId) else null
            }.getOrNull()
            synchronized(guard) {
                if (closed) { effect?.release(); quieter?.release(); return true }
                aec = effect
                suppressor = quieter
                runCatching { effect?.setEnabled(true) }
                runCatching { quieter?.setEnabled(true) }
            }
            requestFocus()
            if (listening == null) mic.startRecording()
            out.play()
            synchronized(guard) { if (closed) return true else opened = true }
            Thread({ listen(mic) }, "call-microphone").start()
            Thread({ speak(out) }, "call-speaker").start()
            return true
        } catch (e: RuntimeException) {   // IllegalState, UnsupportedOperation, Security
            val gone = synchronized(guard) { closed }
            if (!gone) Log.w(TAG, "call audio wouldn't start (${e.javaClass.simpleName})")
            return gone
        }
    }

    fun isOpen(): Boolean = synchronized(guard) { opened && !closed }

    /** The next frame, empty for a local interruption, or null if there is no frame yet. */
    fun read(): ByteArray? = synchronized(guard) {
        // Empty PCM is a control marker. Fence stale writes until Python takes it,
        // then the SDK flushes synchronously before its first cancellation await.
        if (cutPending) {
            cutPending = false
            // SDK cancellation can wait one second on the wire. Keep the onset
            // during that wait, then let the SDK catch up as for a wake call.
            captureLimit = maxOf(captureLimit, CAPTURE_FRAMES + RATE * 2 / FRAME_BYTES)
            return ByteArray(0)
        }
        if (captured.size <= CAPTURE_FRAMES) captureLimit = CAPTURE_FRAMES
        captured.removeFirstOrNull()
    }
    fun capturedBytes(): Int = synchronized(guard) { captured.size * FRAME_BYTES }
    fun clearCapture() = synchronized(guard) { captured.clear() }

    /** False when it's closed, or fuller than [queueBytes]. */
    fun write(pcm: ByteArray): Boolean = synchronized(guard) { !closed && (cutPending || queue.add(pcm)) }
    fun queuedBytes(): Int = synchronized(guard) { queue.bytes }
    fun flush(): Int = synchronized(guard) {
        flushTrack = true
        queue.clear()
    }
    fun queueBytes(): Int = PlayQueue.ROOM

    /** Seconds from leaving the queue to being heard, and from being said to reaching [read]. */
    fun outputLatency(): Double = (synchronized(guard) { track }?.let { runCatching { it.bufferSizeInFrames }.getOrNull() } ?: 0) / RATE.toDouble() + DEVICE_S
    fun inputLatency(): Double = FRAME_BYTES / 2 / RATE.toDouble() + DEVICE_S

    fun close() {
        val mic: AudioRecord?
        val out: AudioTrack?
        val request: AudioFocusRequest?
        val threads: Boolean
        val held: Route?
        synchronized(guard) {
            if (closed) return
            closed = true
            threads = opened
            cutPending = false
            runCatching { aec?.release() }
            runCatching { suppressor?.release() }
            aec = null
            suppressor = null
            held = route; route = null
            captured.clear()
            queue.clear()
            mic = record; record = null
            out = track; track = null
            request = focus; focus = null
        }
        level = 0f
        // Stopping them makes a blocked read or write return; each thread then lets its own device go.
        runCatching { mic?.stop() }
        runCatching { out?.pause(); out?.flush() }
        if (!threads) {
            runCatching { mic?.release() }
            runCatching { out?.release() }
        }
        runCatching { request?.let { context.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) } }
        held?.restore()
    }

    private fun listen(mic: AudioRecord) {
        try {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            while (isOpen()) {
                val frame = ByteArray(FRAME_BYTES)
                var filled = 0
                while (filled < frame.size) {
                    val n = mic.read(frame, filled, frame.size - filled)
                    if (n <= 0) return
                    filled += n
                }
                val loud = rms(frame)
                if (!speaking) level = loudness(loud)
                synchronized(guard) {
                    if (closed) return
                    val cut = detector.input(frame, loud, speaking) { pcm ->
                        if (captured.size >= captureLimit) captured.removeFirst()
                        captured.addLast(pcm)
                    }
                    if (cut) {
                        cutPending = true
                        queue.clear()
                        flushTrack = true
                    }
                }
                tap?.let { runCatching { it(if (speaking) SILENT_FRAME else frame) } }
            }
        } catch (e: RuntimeException) {
            if (isOpen()) Log.w(TAG, "call audio stopped (${e.javaClass.simpleName})")
        } finally {
            close()
            runCatching { mic.release() }
        }
    }

    private fun speak(out: AudioTrack) {
        val silence = ByteArray(FRAME_BYTES / 4)
        var quietBytes = 0
        var writes = 0
        var gain = 1f
        try {
            val volume = Volume(context)
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            while (isOpen()) {
                // Turning the phone up makes the bleed louder too; the detector scales its estimate.
                if (writes++ % 25 == 0) gain = volume.gain()
                // Only this thread touches the running track. A cut waits at most the
                // current short write, then discards even the audio buffered by Android.
                val reset: Boolean
                val sound: ByteArray
                val loud: Float
                val now: Boolean
                val changed: Boolean
                synchronized(guard) {
                    if (closed) return
                    reset = flushTrack
                    flushTrack = false
                    sound = queue.next(FRAME_BYTES / 2) ?: silence
                    loud = if (sound === silence) 0f else rms(sound)
                    quietBytes = if (loud >= AUDIBLE) 0 else quietBytes + sound.size
                    now = loud >= AUDIBLE || (!reset && speaking && (queue.bytes > 0 || quietBytes < PAUSE_BYTES))
                    changed = now != speaking
                    speaking = now
                    detector.output(sound, loud, gain)
                }
                if (reset) {
                    out.pause()
                    out.flush()
                    if (!isOpen()) return
                    out.play()
                }
                if (changed) onSpeaking(now)
                if (now) level = loudness(loud)
                if (out.write(sound, 0, sound.size) < 0) return
            }
        } catch (e: RuntimeException) {
            if (isOpen()) Log.w(TAG, "call audio stopped (${e.javaClass.simpleName})")
        } finally {
            close()
            runCatching { out.release() }
        }
    }

    private fun openSpeaker(): AudioTrack {
        val least = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        return AudioTrack.Builder().setAudioAttributes(Speech).setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(least, FRAME_BYTES * 2)).build()
    }

    /** Pauses music for the call. A phone call or another app taking over ends it; being refused doesn't stop it. */
    private fun requestFocus() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(Speech)
            .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS) { interrupted = true; close() } }.build()
        val manager = context.getSystemService(AudioManager::class.java) ?: return
        manager.requestAudioFocus(request)
        val late = synchronized(guard) { if (!closed) focus = request; closed }
        if (late) manager.abandonAudioFocusRequest(request)
    }

    private companion object {
        const val TAG = "CallAudio"
        const val CAPTURE_FRAMES = 8
        /** Roughly what the phone's own sound hardware adds each way. */
        const val DEVICE_S = 0.08
        /** The SDK's own line between sound and silence. */
        const val AUDIBLE = BargeIn.AUDIBLE
        /** A breath between sentences isn't the end of speaking. */
        const val PAUSE_BYTES = RATE * 2 * 6 / 10
        val SILENT_FRAME = ByteArray(FRAME_BYTES)
        // A voice call, not media: Android's echo canceller takes this stream as its reference.
        val Speech: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}

/** The call volume now, relative to when the call started, as a linear factor. */
private class Volume(context: Context) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val start = db()

    fun gain(): Float {
        val now = db()
        if (start == null || now == null) return 1f
        return Math.pow(10.0, (now - start) / 20.0).toFloat().coerceIn(0.05f, 20f)
    }

    private fun db(): Float? {
        if (manager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return runCatching {
            val stream = AudioManager.STREAM_VOICE_CALL
            manager.getStreamVolumeDb(stream, manager.getStreamVolume(stream), AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        }.getOrNull()?.takeIf { it.isFinite() }
    }
}

/**
 * The phone in communication mode, on the loudspeaker unless a headset or Bluetooth is in use, for one
 * call. [restore] puts back what was there before, once.
 */
private class Route(private val manager: AudioManager, private val mode: Int, private val speakerWas: Boolean?) {
    private var restored = false

    fun restore() {
        synchronized(this) { if (restored) return else restored = true }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                manager.clearCommunicationDevice()
            } else if (speakerWas != null) {
                @Suppress("DEPRECATION")
                manager.isSpeakerphoneOn = speakerWas
            }
            manager.mode = mode
        }
    }

    companion object {
        /** Null if there's no audio manager or it refuses: the call still works, with weaker echo cancelling. */
        fun take(context: Context): Route? {
            val manager = context.getSystemService(AudioManager::class.java) ?: return null
            return runCatching {
                val before = manager.mode
                manager.mode = AudioManager.MODE_IN_COMMUNICATION
                var speakerWas: Boolean? = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // Communication audio defaults to the earpiece. A docked phone talks out loud.
                    val current = manager.communicationDevice?.type
                    if (current == null || current == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                        manager.availableCommunicationDevices
                            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                            ?.let { manager.setCommunicationDevice(it) }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    if (!manager.isWiredHeadsetOn && !manager.isBluetoothScoOn) {
                        speakerWas = manager.isSpeakerphoneOn
                        manager.isSpeakerphoneOn = true
                    }
                }
                Route(manager, before, speakerWas)
            }.getOrNull()
        }
    }
}

internal const val RATE = 24_000
internal const val FRAME_BYTES = 960 * 2

/** Muse's words waiting for the speaker. */
internal class PlayQueue {
    private val parts = ArrayDeque<ByteArray>()
    private var used = 0   // how much of the first part is gone
    var bytes = 0
        private set

    fun add(pcm: ByteArray): Boolean {
        if (bytes + pcm.size > ROOM) return false
        if (pcm.isNotEmpty()) parts.addLast(pcm)
        bytes += pcm.size
        return true
    }

    /** Up to [most] bytes, or null when there's nothing to say. */
    fun next(most: Int): ByteArray? {
        val part = parts.firstOrNull() ?: return null
        val end = minOf(part.size, used + most)
        val out = part.copyOfRange(used, end)
        used = end
        if (used == part.size) { parts.removeFirst(); used = 0 }
        bytes -= out.size
        return out
    }

    /** Forgets everything waiting, and says how many bytes that was. */
    fun clear(): Int {
        val dropped = bytes
        parts.clear()
        used = 0
        bytes = 0
        return dropped
    }

    companion object { const val ROOM = FRAME_BYTES * 8 }
}

/** 0 to 32767. */
internal fun rms(pcm: ByteArray): Float {
    val count = pcm.size ushr 1
    if (count == 0) return 0f
    var sum = 0.0
    var i = 0
    val limit = count shl 1
    while (i < limit) {
        val sample = ((pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)).toShort().toDouble()
        sum += sample * sample
        i += 2
    }
    return sqrt(sum / count).toFloat()
}

/** Ears are logarithmic: a quiet room is 0, a voice close by is about 1. */
internal fun loudness(rms: Float): Float = ((20 * log10(rms.coerceAtLeast(1f)) - 45f) / 30f).coerceIn(0f, 1f)

// The screen asks for the permission before it starts a call; a refusal here is caught in open().
@SuppressLint("MissingPermission")
internal fun openMicrophone(): AudioRecord? {
    val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    if (least <= 0) return null
    // The first one takes the speaker's echo out, where the phone can.
    for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)) {
        val mic = AudioRecord(
            source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, FRAME_BYTES * 5),
        )
        if (mic.state == AudioRecord.STATE_INITIALIZED) return mic
        mic.release()
    }
    return null
}
