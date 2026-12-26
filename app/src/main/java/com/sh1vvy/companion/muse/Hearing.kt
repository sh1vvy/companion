package com.sh1vvy.companion.muse

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The words shivvy says in a call, for the listening field to draw. Android's on-device recognizer is fed
 * the call's own microphone frames through a pipe, so it never opens the microphone itself and can't take
 * it from the call. Nothing leaves the phone, and nothing is kept: each new word goes to [onWord] once
 * and is forgotten here. Never log what it hears.
 *
 * Main thread only, except [feed], which any thread may call and which never blocks or throws. Without an
 * on-device recognizer (before Android 13, or none installed) it does nothing, and the field shows sparks.
 */
class Hearing(private val context: Context, private val onWord: (String, Boolean) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val frames = ArrayBlockingQueue<ByteArray>(QUEUE_FRAMES)
    private val feed = WordFeed { onWord(it, true) }
    private var segmented = true
    private val sinkGuard = Any()
    private var sink: ParcelFileDescriptor? = null   // guarded by sinkGuard
    private var source: ParcelFileDescriptor? = null
    private var recognizer: SpeechRecognizer? = null
    private var feeder: Thread? = null
    @Volatile private var started = false
    @Volatile private var stopped = false
    private var sessionAt = 0L
    private var misses = 0

    /** A 24 kHz call frame. Dropped if the recognizer is behind: the call matters, the words don't. */
    fun feed(pcm: ByteArray) {
        if (stopped) return
        if (!frames.offer(pcm)) {
            frames.poll()
            frames.offer(pcm)
        }
        if (stopped) frames.clear()
    }

    fun start() {
        if (started || stopped) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return stop()
        if (!runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)) return stop()
        started = true
        try {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context).apply { setRecognitionListener(listener) }
        } catch (e: RuntimeException) {
            Log.i(TAG, "no on-device recognizer (${e.javaClass.simpleName})")
            stop()
            return
        }
        feeder = Thread(::pump, "call-hearing").apply { isDaemon = true; start() }
        begin()
    }

    fun stop() {
        if (stopped) return
        stopped = true
        main.removeCallbacksAndMessages(this)
        endSession()
        runCatching { recognizer?.destroy() }
        recognizer = null
        feeder?.interrupt()
        feeder = null
        frames.clear()
        feed.reset()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun begin() {
        if (stopped) return
        val r = recognizer ?: return
        try {
            val (read, write) = ParcelFileDescriptor.createPipe()
            // Full means the recognizer isn't reading: drop the frame rather than wait.
            Os.fcntlInt(write.fileDescriptor, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)
            source = read
            synchronized(sinkGuard) { sink = write }
            sessionAt = SystemClock.uptimeMillis()
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                if (segmented) putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, HEARD_RATE)
            })
        } catch (e: Exception) {   // IOException, ErrnoException, a recognizer that's gone
            Log.i(TAG, "can't listen for words (${e.javaClass.simpleName})")
            stop()
        }
    }

    /** Closes this utterance's pipe. The recognizer reads the end of it as the end of the audio. */
    private fun endSession() {
        synchronized(sinkGuard) {
            runCatching { sink?.close() }
            sink = null
        }
        runCatching { source?.close() }
        source = null
    }

    /** After an utterance, or a short miss, go again; keep missing at once and the words aren't to be had. */
    private fun again(heardSomething: Boolean) {
        if (stopped) return
        endSession()
        val quick = SystemClock.uptimeMillis() - sessionAt < 1_000
        misses = if (heardSomething || !quick) 0 else misses + 1
        if (misses >= GIVE_UP) { Log.i(TAG, "on-device words unavailable"); stop(); return }
        val wait = if (misses == 0) 0L else 250L shl misses
        main.postAtTime({ if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) begin() }, this, SystemClock.uptimeMillis() + wait)
    }

    private fun give(words: List<String>) {
        if (!stopped) for (w in words) onWord(w, false)
    }

    private fun Bundle.best(): String? = getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private val listener = object : RecognitionListener {
        override fun onSegmentResults(segmentResults: Bundle) {
            give(feed.final(segmentResults.best().orEmpty()))
        }
        override fun onEndOfSegmentedSession() {
            feed.reset()
            again(heardSomething = true)
        }
        override fun onPartialResults(partialResults: Bundle) { partialResults.best()?.let { give(feed.partial(it)) } }
        override fun onResults(results: Bundle) {
            give(feed.final(results.best().orEmpty()))
            again(heardSomething = true)
        }
        override fun onError(error: Int) {
            feed.reset()
            // Some services reject segmented input. Retry with the ordinary partial/final contract.
            if (segmented && error == SpeechRecognizer.ERROR_CLIENT) {
                segmented = false
                again(heardSomething = true)
                return
            }
            when (error) {
                // No words for this language on the phone, or not allowed: they won't come later in the call.
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> {
                    Log.i(TAG, "on-device words stopped (error $error)")
                    stop()
                }
                // Nothing said, nothing it could make out, or a hiccup: try again, unless it keeps happening.
                else -> again(heardSomething = false)
            }
        }
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    /** Off the microphone's thread: resample and write, dropping whatever the pipe has no room for. */
    private fun pump() {
        try {
            while (!stopped) {
                if (synchronized(sinkGuard) { sink == null }) {
                    Thread.sleep(10)
                    continue
                }
                val frame = frames.poll(200, TimeUnit.MILLISECONDS) ?: continue
                val pcm = to16k(frame)
                synchronized(sinkGuard) {
                    val out = sink ?: return@synchronized
                    try {
                        Os.write(out.fileDescriptor, pcm, 0, pcm.size)
                    } catch (_: ErrnoException) {   // EAGAIN: full; EPIPE: the recognizer let go
                    } catch (_: IOException) {
                    }
                }
            }
        } catch (_: InterruptedException) {
        }
    }

    private companion object {
        const val TAG = "Hearing"
        const val HEARD_RATE = 16_000
        /** At most 400 ms across startup and session changes. */
        const val QUEUE_FRAMES = 10
        const val GIVE_UP = 4
    }
}
