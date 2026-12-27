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
    private val state = File(context.filesDir, "musegadget")
    private val key = File(state, "sdk_token")
    private val paired get() = File(state, "pairing.json").isFile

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
    @Volatile private var cancelled = false

    private val _link = MutableStateFlow(if (paired) Link.Connecting else Link.Unpaired)
    val link: StateFlow<Link> = _link

    private val _pairing = MutableStateFlow(start())
    val pairing: StateFlow<Pairing> = _pairing

    init {
        // In case the app stopped halfway through pairing last time.
        stopper.execute { MuseRadio.returnName(context) }
    }

    private fun start(): Pairing = when {
        paired -> Pairing.Paired
        key.isFile -> Pairing.Ready
        else -> Pairing.NeedsKey
    }

    /** Keeps the key in the app's private files. It's never shown, logged or backed up. */
    fun saveKey(text: String): Boolean {
        val good = isSdkKey(text)
        if (good) {
            state.mkdirs()
            key.writeText(text.trim())
        }
        _pairing.value = if (good) Pairing.Ready else Pairing.WrongKey
        return good
    }

    fun fail(why: Pairing.Why) { _pairing.value = Pairing.Failed(why) }

    /** Needs the Bluetooth permissions. Ends in [Pairing.Paired] or [Pairing.Failed]. */
    fun pair() {
        if (_pairing.value == Pairing.Opening || _pairing.value is Pairing.Waiting) return
        cancelled = false
        _pairing.value = Pairing.Opening
        pairWorker.execute {
            val end = runCatching {
                python().callAttr("pair", context.filesDir.path, MuseRadio(context), PairEvents()).toString()
            }.getOrElse { Log.w(TAG, "pairing failed (${it.javaClass.simpleName})"); "error:${it.javaClass.simpleName}" }
            _pairing.value = when {
                end == "paired" -> Pairing.Paired
                cancelled -> start()
                end == "offline" -> Pairing.Failed(Pairing.Why.Offline)
                end == "window_closed" -> Pairing.Failed(Pairing.Why.TimedOut)
                end == "invalid_sdk_token" -> Pairing.WrongKey
                end == "bluetooth:${MuseRadio.OFF}" -> Pairing.Failed(Pairing.Why.BluetoothOff)
                else -> Pairing.Failed(Pairing.Why.Other)
            }
            if (end == "paired") {
                updateLink(Link.Connecting)
                startLink()
            }
        }
    }

    fun cancelPairing() {
        cancelled = true
        stopper.execute { if (Python.isStarted()) quietly("cancel_pairing") }
    }

    /** Leaves the last result behind, for the next time the screen opens. */
    fun reset() {
        if (_pairing.value != Pairing.Opening && _pairing.value !is Pairing.Waiting) _pairing.value = start()
    }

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
                AfterLink.Unpaired -> { _pairing.value = start(); break }
                // Held again, or the network came back, since it started: no reason to wait.
                is AfterLink.Retry -> synchronized(nudge) {
                    if (wanted && nudges == before) {
                        Log.i(TAG, "trying Muse again in ${next.inMs / 1000} s")
                        nudge.wait(next.inMs)
                    }
                }
            }
        }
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
    private var enabled = preferences.all["hey_muse"] == true
    private var resumed = false
    private var input: WakeInput? = null
    private val _wakeWord = MutableStateFlow(Wake.Off)
    val wakeWord: StateFlow<Wake> = _wakeWord

    fun enableWakeWord(on: Boolean) = synchronized(callGuard) {
        enabled = on
        preferences.edit { putBoolean("hey_muse", on) }
        refreshWake()
    }

    fun standbyResumed(now: Boolean) = synchronized(callGuard) {
        if (!now) talking?.camera?.off()
        resumed = now
        refreshWake()
    }

    // Under callGuard. Invalidate the session before queueing any other microphone user.
    private fun refreshWake(recovery: WakeRecovery = WakeRecovery()) {
        if (!canListen(enabled, resumed, _link.value, _call.value)) {
            input?.cancelled = true
            input = null
            _wakeWord.value = Wake.Off
            return
        }
        if (input != null) return
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            enableWakeWord(false)
            return
        }
        _wakeWord.value = Wake.Starting
        lateinit var source: WakeInput
        source = WakeInput(recovery) {
            synchronized(callGuard) { if (input === source) _wakeWord.value = Wake.Listening }
        }
        input = source
        callWorker.execute { detect(source) }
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
                if (source !== input) return
                if (!detected || !paired || !wanted) {
                    if (!detected && paired && wanted && retryWake(source)) return
                    enableWakeWord(false)
                    _wakeWord.value = Wake.Unavailable
                    return
                }
                beginCall()
            }
            runCall(talk, source.take())
        } finally {
            source.close()
        }
    }

    // Under callGuard. A missing model/library fails before the first read.
    // Leave the serial worker free for calls during backoff. Losing standby or
    // toggling off invalidates this exact source, even if listening resumes.
    private fun retryWake(source: WakeInput): Boolean {
        if (!source.attemptedCapture) return false
        val delay = source.recovery.retryDelay() ?: return false
        _wakeWord.value = Wake.Starting
        return main.postDelayed({
            synchronized(callGuard) {
                if (input === source) {
                    input = null
                    refreshWake(source.recovery)
                }
            }
        }, delay)
    }

    private fun setCall(next: Call) {
        if (_call.value.active && !next.active) Cards.clear()
        if (next !== _answering.value) _answering.value = null
        _call.value = next
        refreshWake()
    }

    private fun updateLink(state: Link) = synchronized(callGuard) {
        val changedPairing = (_link.value == Link.Unpaired) != (state == Link.Unpaired)
        if (state == Link.Unpaired) Cards.clear()
        _link.value = state
        if (changedPairing) refreshWake()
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

    private fun beginCall() = Talk().also { talking = it; setCall(Call.Starting) }

    private fun runCall(talk: Talk, listening: AudioRecord? = null) {
        talk.audio.tap = talk.hearing::feed
        val end = when {
            !talk.audio.open(listening) -> "audio"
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
        hangUp()
    }

    /** Silent and deaf at once; telling Muse goodbye happens in the background. */
    fun hangUp() {
        val talk = synchronized(callGuard) {
            (_call.value as? Call.Ringing)?.let { finishRing(it, Reply.Cancelled) }
            talking?.camera?.end()
            setCall(Call.None)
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
     * Gets each word shivvy says in a call, as it settles, on the main thread. Only the screen that draws
     * them sets it; a word is drawn while it flies and then gone. Never log, keep or send them.
     */
    var onHeard: ((String, Boolean) -> Unit)? = null

    private fun heard(talk: Talk, word: String, revision: Boolean) {
        if (synchronized(callGuard) { talking === talk }) onHeard?.invoke(word, revision)
    }

    /** How loud whoever is talking is right now, 0 to 1. */
    fun voice(): Float = synchronized(callGuard) { talking }?.audio?.level ?: 0f

    internal fun callCamera() = synchronized(callGuard) {
        talking?.camera?.takeIf { _call.value is Call.On }
    }

    /** One call. Python calls onReady and onThinking by name. */
    @Keep inner class Talk internal constructor(video: (() -> CallVideoInput)? = null) {
        internal val number = calls.incrementAndGet()
        // voice_video only plays Muse's video. No outbound call track, no switch or permission prompt.
        internal val camera = video?.let { open -> CallCamera { FrontCamera(context, open()) } }
        internal val audio = CallAudio(context) { now -> change { copy(speaking = now) } }
        internal val hearing = Hearing(context) { word, revision -> heard(this@Talk, word, revision) }
        internal val ready get() = signs.ready
        @Volatile private var signs = Signs()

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

        fun onReady() = change { copy(ready = true) }
        fun onThinking(now: Boolean) = change { copy(thinking = now) }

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
    @Keep inner class PairEvents {
        fun onOpen(name: String) { if (!cancelled) _pairing.value = Pairing.Waiting(name) else cancelPairing() }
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
