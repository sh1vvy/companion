package com.sh1vvy.companion.muse

import android.Manifest
import android.annotation.SuppressLint
import com.sh1vvy.companion.cards.Cards
import com.sh1vvy.companion.cards.PrefsStore
import com.sh1vvy.companion.cards.museCard
import com.sh1vvy.companion.cards.museReminder
import com.sh1vvy.companion.cards.museJournal
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.Keep
import androidx.core.content.edit
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.sh1vvy.companion.R
import com.sh1vvy.companion.standby.readMoment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class Link { Unpaired, Connecting, Connected }

/** Where pairing has got to. */
sealed interface Pairing {
    data object NeedsKey : Pairing
    data object WrongKey : Pairing
    data object Ready : Pairing
    data object Opening : Pairing
    data class Waiting(val name: String) : Pairing
    data object Paired : Pairing
    data class Failed(val why: Why) : Pairing

    enum class Why { Offline, BluetoothOff, NoPermission, TimedOut, Other }
}

/** An SDK token as gadgets.muse.ai issues them. The same check as Meta's SDK. */
fun isSdkKey(text: String): Boolean = SdkKey.matches(text.trim())
private val SdkKey = Regex("mgst_[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]")

/** This phone's connection to Muse. Python, and everything that waits, stays off the main thread. */
class Muse private constructor(private val context: Context) {
    private val setup = PairingUi(File(context.filesDir, "musegadget"))
    private val paired get() = setup.paired

    private val pairWorker = Executors.newSingleThreadExecutor { Thread(it, "muse-pair") }
    private val linkWorker = Executors.newSingleThreadExecutor { Thread(it, "muse-link") }
    private val callWorker = Executors.newSingleThreadExecutor { Thread(it, "muse-call") }
    private val stopper = Executors.newSingleThreadExecutor { Thread(it, "muse-stop") }
    private val holders = Holders()
    private val wanted get() = holders.any
    private val linking = AtomicBoolean(false)
    private val backoff = Backoff()
    private val nudge = Object()
    private var nudges = 0   // guarded by nudge
    private val _link = MutableStateFlow(if (paired) Link.Connecting else Link.Unpaired)
    val link: StateFlow<Link> = _link

    val pairing: StateFlow<Pairing> = setup.state

    init {
        // In case the app stopped halfway through pairing last time.
        stopper.execute { MuseRadio.returnName(context) }
    }

    fun saveKey(text: String) = setup.saveKey(text)

    fun fail(why: Pairing.Why) = setup.fail(why)

    /** Needs the Bluetooth permissions. Ends in [Pairing.Paired] or [Pairing.Failed]. */
    fun pair() {
        val attempt = PairingAttempt(stopper) { if (Python.isStarted()) quietly("cancel_pairing") }
        if (!setup.begin(attempt)) return
        pairWorker.execute {
            val end = runCatching {
                python().callAttr("pair", context.filesDir.path, MuseRadio(context), PairEvents(attempt)).toString()
            }.getOrElse { Log.w(TAG, "pairing failed (${it.javaClass.simpleName})"); "error:${it.javaClass.simpleName}" }
            attempt.finish()
            if (setup.finish(attempt, end)) {
                updateLink(Link.Connecting)
                startLink()
            }
        }
    }

    fun cancelPairing() = setup.cancel()

    fun leavePairing() = setup.leave()

    /**
     * Connects if this phone is paired, and stays connected for as long as anyone holds it: the screen while it's
     * in front, the foreground service while the app is behind it or the screen is off.
     */
    fun hold(who: Holder) {
        holders.hold(who)
        startLink()
    }

    fun release(who: Holder) {
        if (!holders.release(who)) return
        // Nobody left to keep the link, so nobody left to ring for.
        synchronized(callGuard) { (_call.value as? Call.Ringing)?.let { finishRing(it, Reply.Cancelled) } }
        wake()
        stopper.execute { if (!wanted && Python.isStarted()) quietly("disconnect") }
    }

    /** Skips the rest of a wait between attempts, for when the network comes back. */
    fun retryNow() {
        wake()
        stopper.execute {
            if (wanted && Python.isStarted()) quietly("network_available")
        }
    }

    /**
     * Connects again, if connected, so Muse hears what this phone now offers (a switch in Customize changed it).
     * Commands are checked again as they arrive, so nothing waits on this to take effect.
     */
    fun relink() = stopper.execute {
        if (wanted && Python.isStarted()) quietly("disconnect")
        wake()
    }

    private fun startLink() {
        if (!wanted || !paired) return
        if (!linking.compareAndSet(false, true)) return wake()
        linkWorker.execute {
            try {
                keepLinked()
            } finally {
                linking.set(false)
            }
            startLink()   // in case it was held again as it finished
        }
    }

    /** One link at a time, on [linkWorker]. The SDK retries dropped connections itself; this is for when it gives up. */
    private fun keepLinked() {
        while (wanted && paired) {
            updateLink(Link.Connecting)
            val before = synchronized(nudge) { nudges }
            val end = runCatching {
                python().callAttr("connect", context.filesDir.path, context.getString(R.string.app_name), LinkEvents())
                    .toString()
            }.getOrElse { Log.w(TAG, "connection stopped (${it.javaClass.simpleName})"); "error" }
            // Also clear a stale registration if the bridge exited without its last callback.
            updateLink(if (paired) Link.Connecting else Link.Unpaired)
            when (val next = afterLink(end, wanted, paired, backoff)) {
                AfterLink.Stop -> break
                AfterLink.Unpaired -> break
                // Held again, or the network came back, since it started: no reason to wait.
                is AfterLink.Retry -> synchronized(nudge) {
                    if (wanted && nudges == before) {
                        Log.i(TAG, "trying Muse again in ${next.inMs / 1000} s")
                        nudge.wait(next.inMs)
                    }
                }
            }
        }
        setup.linkEnded()
        updateLink(if (paired) Link.Connecting else Link.Unpaired)
    }

    private fun wake() = synchronized(nudge) {
        nudges++
        nudge.notifyAll()
    }

    private val _call = MutableStateFlow<Call>(Call.None)
    val call: StateFlow<Call> = _call
    private val callGuard = Any()
    private var talking: Talk? = null   // guarded by callGuard, with _call

    private val main = Handler(Looper.getMainLooper())
    private val _standby = MutableStateFlow(false)
    /** Standby is on screen, so it draws and sounds any ring itself. */
    val standbyShown: StateFlow<Boolean> = _standby
    private val standby get() = _standby.value
    private val ringAway get() = PrefsStore.now(context).ringAway
    private var respond: ((Reply) -> Unit)? = null

    private val preferences = context.getSharedPreferences("standby", Context.MODE_PRIVATE)
    private val _wakeWord = MutableStateFlow(Wake.Off)
    val wakeWord: StateFlow<Wake> = _wakeWord
    private val _room = MutableStateFlow(0)
    /** While listening for its name, how loud the room is, 0 to 4: proof on the screen that it hears. Never kept. */
    val room: StateFlow<Int> = _room
    private val wake: WakeController<WakeInput> = WakeController(
        enabled = wakeEnabled(preferences.all),
        initialLink = _link.value,
        persistEnabled = { on -> preferences.edit { putBoolean("hey_muse", on) } },
        hasPermission = { context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
        onState = { _wakeWord.value = it; if (it != Wake.Listening) _room.value = 0 },
        create = { recovery ->
            lateinit var source: WakeInput
            source = WakeInput(recovery, { if (!source.cancelled) _room.value = it }) {
                synchronized(callGuard) { wake.onFirstFrame(source) }
            }
            source
        },
        cancelToken = { source ->
            source.cancelled = true
            main.removeCallbacksAndMessages(source)
        },
        start = { source -> callWorker.execute { detect(source) } },
        scheduleRetry = { source, delay ->
            main.postAtTime({ synchronized(callGuard) { wake.onRetryTimer(source) } }, source, SystemClock.uptimeMillis() + delay)
        },
    )

    fun enableWakeWord(on: Boolean) = synchronized(callGuard) { wake.setEnabled(on) }

    fun standbyResumed(now: Boolean) = synchronized(callGuard) {
        if (!now) talking?.camera?.off()
        wake.setResumed(now)
    }

    private fun detect(source: WakeInput) {
        try {
            if (source.cancelled) return
            val detected = runCatching {
                python().callAttr("listen_for_wake", context.applicationInfo.nativeLibraryDir, source).toBoolean()
            }.getOrElse {
                Log.w(TAG, "wake detector stopped (${it.javaClass.simpleName})")
                false
            }
            val talk = synchronized(callGuard) {
                if (!wake.onFinished(source, detected, source.attemptedCapture, paired, wanted, talking == null)) return
                beginCall(heard = true)
            }
            runCall(talk, source.take())
        } finally {
            source.close()
        }
    }

    private fun setCall(next: Call) {
        if (_call.value.active && !next.active) Cards.clear()
        if (next !== _answering.value) _answering.value = null
        _call.value = next
        wake.setCall(next)
    }

    private fun updateLink(state: Link) = synchronized(callGuard) {
        if (state == Link.Unpaired) Cards.clear()
        _link.value = state
        wake.setLink(state)
        // Only the invitation belongs to standby. An answered call has its own session.
        if (state != Link.Connected) (_call.value as? Call.Ringing)?.let { finishRing(it, Reply.Cancelled) }
    }

    fun standbyVisible(visible: Boolean) = synchronized(callGuard) {
        _standby.value = visible
        // With ringing away allowed, the notification takes over from the screen.
        if (!visible && !ringAway) (_call.value as? Call.Ringing)?.let { finishRing(it, Reply.Cancelled) }
    }

    /** For an authenticated standby invitation. Null means busy. Replies arrive on the main thread. */
    fun incomingCall(onReply: (Reply) -> Unit): Call.Ringing? = synchronized(callGuard) {
        if (!mayRing(standby, ringAway, wanted, link.value, _call.value)) return null
        val ring = Call.Ringing(SystemClock.uptimeMillis() + 30_000L)
        respond = onReply
        setCall(ring)
        main.postAtTime({ synchronized(callGuard) { finishRing(ring, Reply.Missed) } }, ring, ring.until)
        ring
    }

    fun cancel(ring: Call.Ringing) = synchronized(callGuard) { finishRing(ring, Reply.Cancelled) }
    fun decline(ring: Call.Ringing) = synchronized(callGuard) { finishRing(ring, Reply.Declined) }

    /** Decline from the notification. [until] names the ring it was posted for. */
    fun declineRing(until: Long) = synchronized(callGuard) { sameRing(_call.value, until)?.let { finishRing(it, Reply.Declined) } }

    private val _answering = MutableStateFlow<Call.Ringing?>(null)
    /**
     * A ring Answer was pressed for in the notification. Standby answers it as soon as it shows, the same way
     * as its own Answer button, so the microphone is only ever opened from the screen.
     */
    val answering: StateFlow<Call.Ringing?> = _answering

    fun askToAnswer(until: Long) = synchronized(callGuard) { _answering.value = sameRing(_call.value, until) }

    fun answeringHandled() { _answering.value = null }

    // Under callGuard. Never run link code while holding the lock.
    private fun finishRing(ring: Call.Ringing, reply: Reply, failure: Call.Why? = null) {
        val current = _call.value
        val next = current.resolve(ring, reply, SystemClock.uptimeMillis(), failure)
        if (current === next) return
        main.removeCallbacksAndMessages(ring)
        val send = respond
        respond = null
        setCall(next)
        main.post { send?.invoke(if (next == Call.Missed) Reply.Missed else reply) }
    }

    fun talk(ring: Call.Ringing? = null) {
        val talk = synchronized(callGuard) {
            if (talking != null || !paired || !wanted) return
            if (ring != null) {
                if (_call.value !== ring) return
                finishRing(ring, Reply.Answered)
                if (_call.value != Call.Starting) return
            } else if (!_call.value.available) return
            beginCall()
        }
        callWorker.execute { runCall(talk) }
    }

    private fun beginCall(heard: Boolean = false) = Talk(heard).also { talking = it; setCall(Signs(heard = heard).call()) }

    private fun runCall(talk: Talk, listening: AudioRecord? = null) {
        if (synchronized(callGuard) { talking !== talk }) {
            listening?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            talk.audio.close()
            return
        }
        talk.audio.tap = talk.hearing::feed
        val end = when {
            !talk.audio.open(listening) -> "audio"
            !talk.audio.isOpen() -> "ended"
            else -> {
                main.post(talk.hearing::start)
                runCatching {
                    python().callAttr("talk", context.filesDir.path, talk.number, talk.audio, talk, listening != null).toString()
                }.getOrElse { Log.w(TAG, "call stopped (${it.javaClass.simpleName})"); "failed" }
            }
        }
        talk.camera?.end()
        talk.audio.close()
        talk.audio.tap = null
        main.post(talk.hearing::stop)
        synchronized(callGuard) {
            if (talking === talk) {
                talking = null
                setCall(callEnd(if (talk.audio.interrupted) "ended" else end, talk.ready))
            }
        }
    }

    /**
     * The app went behind something or the screen went off. A call ends, since nothing listens from the
     * background. A ring goes on as a notification if shivvy allowed that, and ends otherwise.
     */
    fun leftScreen() {
        if (ringAway && synchronized(callGuard) { _call.value is Call.Ringing }) return
        endCall(leavingScreen = true)
    }

    /** Silent and deaf at once; telling Muse goodbye happens in the background. */
    fun hangUp() = endCall(leavingScreen = false)

    private fun endCall(leavingScreen: Boolean) {
        val talk = synchronized(callGuard) {
            val current = _call.value
            val next = if (leavingScreen) Call.None else current.afterEndTap()
            if (!leavingScreen && next === current) return
            (current as? Call.Ringing)?.let { finishRing(it, Reply.Cancelled) }
            talking?.camera?.end()
            setCall(next)
            talking.also { talking = null }
        } ?: return
        talk.audio.tap = null
        main.post(talk.hearing::stop)
        stopper.execute {
            talk.audio.close()
            if (Python.isStarted()) quietly("hang_up", talk.number)
        }
    }

    fun failCall(why: Call.Why, ring: Call.Ringing? = null) = synchronized(callGuard) {
        if (ring != null) finishRing(ring, Reply.Declined, why)
        else if (_call.value.available) _call.value = Call.Failed(why)
    }

    /** Once a failure or missed call has been read. */
    fun forgetCall() = synchronized(callGuard) { if (_call.value is Call.Failed || _call.value == Call.Missed) _call.value = Call.None }

    /**
     * Gets what shivvy is saying in a call, all of it again each time the recognizer thinks better of it, and whether
     * that's final, on the main thread. Only the screen that draws the words sets it, and it forgets them when the next
     * turn starts. Never log, keep or send them.
     */
    var onHeard: ((List<String>, Boolean) -> Unit)? = null

    /** The same for what Muse says, in pieces; null when it was interrupted. Never log, keep or send them. */
    var onSpoken: ((String?) -> Unit)? = null
    /** How many more seconds of Muse's voice have come, so its words can keep pace. */
    var onVoice: ((Float) -> Unit)? = null

    /** shivvy talked over Muse and it stopped, on the main thread. */
    var onCut: (() -> Unit)? = null

    private fun spoken(talk: Talk, text: String?) {
        main.post { if (synchronized(callGuard) { talking === talk }) onSpoken?.invoke(text) }
    }

    private fun heard(talk: Talk, words: List<String>, done: Boolean) {
        if (synchronized(callGuard) { talking === talk }) onHeard?.invoke(words, done)
    }

    /** How loud whoever is talking is right now, 0 to 1. */
    fun voice(): Float = synchronized(callGuard) { talking }?.audio?.level ?: 0f

    internal fun callCamera() = synchronized(callGuard) {
        talking?.camera?.takeIf { _call.value is Call.On }
    }

    /** One call. Python calls onReady, onThinking, onSpoken, onVoice and onHush by name. */
    @Keep inner class Talk internal constructor(heard: Boolean = false, video: (() -> CallVideoInput)? = null) {
        internal val number = calls.incrementAndGet()
        // voice_video only plays Muse's video. No outbound call track, no switch or permission prompt.
        internal val camera = video?.let { open -> CallCamera { FrontCamera(context, open()) } }
        internal val audio = CallAudio(context, onCut = ::cut) { now -> change { copy(speaking = now) } }
        internal val hearing = Hearing(context) { words, done -> heard(this@Talk, words, done) }
        internal val ready get() = signs.ready
        @Volatile private var signs = Signs(heard = heard)

        fun showCard(json: String) = synchronized(callGuard) {
            check(talking === this)
            Cards.show(museCard(json, defaultPlayback = context.getString(R.string.card_playback)))
        }
        fun clearCard() = synchronized(callGuard) {
            check(talking === this)
            Cards.clear()
        }
        // Asked for aloud, in the call; it shows straight away as Muse's card.
        fun addReminder(json: String): Boolean {
            check(synchronized(callGuard) { talking === this })
            return context.museReminder(json)   // a disk write, so outside the lock
        }
        fun journalAllowed(): Boolean = PrefsStore.now(context).museJournal
        // Add only. Nothing about the journal goes back, and its words are never logged.
        fun addJournal(json: String): Boolean {
            check(synchronized(callGuard) { talking === this })
            return context.museJournal(json, journalAllowed())
        }

        /** Straight to listening: Python hears of it a moment later, and only then stops the reply at Muse's end. */
        private fun cut() {
            change { copy(speaking = false, thinking = false) }
            main.post { if (synchronized(callGuard) { talking === this }) onCut?.invoke() }
        }

        fun onReady() = change { copy(ready = true) }
        fun onThinking(now: Boolean) = change { copy(thinking = now) }
        /** Straight to the screen that's drawing the call, and nowhere else. */
        fun onSpoken(text: String) = spoken(this, text)
        fun onHush() = spoken(this, null)
        fun onVoice(seconds: Double) { main.post { if (synchronized(callGuard) { talking === this }) this@Muse.onVoice?.invoke(seconds.toFloat()) } }

        private fun change(to: Signs.() -> Signs) = synchronized(callGuard) {
            signs = signs.to()
            if (talking === this) _call.value = signs.call()
        }
    }

    /**
     * For [stopper]: nothing else catches there, and an uncaught PyException would crash the app with the Python
     * error's text in logcat. Class names only.
     */
    private fun quietly(name: String, vararg args: Any) {
        runCatching { python().callAttr(name, *args) }
            .onFailure { Log.w(TAG, "$name failed (${it.javaClass.simpleName})") }
    }

    private fun python(): PyObject {
        synchronized(Python::class.java) {
            if (!Python.isStarted()) Python.start(AndroidPlatform(context))
        }
        return Python.getInstance().getModule("companion_link")
    }

    /** Called from Python by name. */
    @Keep inner class PairEvents internal constructor(private val attempt: PairingAttempt) {
        fun onOpen(name: String) = setup.opened(attempt, name)
    }

    @Keep inner class LinkEvents {
        fun wanted(): Boolean = wanted
        fun onLink(to: String) {
            if (to == "connected") backoff.reset()
            updateLink(if (to == "connected") Link.Connected else Link.Connecting)
        }
        // Acknowledge the invitation immediately. Only the local answer gesture starts talk().
        fun ring(): Boolean = paired && incomingCall {} != null

        fun showCard(json: String) = Cards.show(museCard(json, defaultPlayback = context.getString(R.string.card_playback)))
        fun clearCard() = Cards.clear()
        fun addReminder(json: String): Boolean = context.museReminder(json)
        fun journalAllowed(): Boolean = PrefsStore.now(context).museJournal
        // Add only. Nothing about the journal goes back, and its words are never logged.
        fun addJournal(json: String): Boolean = context.museJournal(json, journalAllowed())

        fun health(): String {
            val now = context.readMoment()
            return JSONObject().put("battery_percent", now.batteryPercent).put("charging", now.charging).toString()
        }
    }

    companion object {
        private const val TAG = "Muse"
        private val calls = AtomicInteger()
        // Holds only the application context (see get), which lives as long as the process: no leak.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var only: Muse? = null
        fun get(context: Context): Muse =
            only ?: synchronized(this) { only ?: Muse(context.applicationContext).also { only = it } }
    }
}
