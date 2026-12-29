package com.sh1vvy.companion.muse

/** A conversation with Muse, as the face shows it. */
sealed interface Call {
    data object None : Call
    /** Identity follows a single invitation, including through the permission dialog. */
    class Ringing internal constructor(val until: Long) : Call
    data object Missed : Call
    data object Starting : Call
    /** Woken by its name. Still connecting, but what's said is already being kept for Muse, so there's no need to wait. */
    data object Heard : Call

    /** Someone is there. */
    enum class On : Call { Listening, Thinking, Speaking }
    data class Failed(val why: Why) : Call

    enum class Why { NoMicrophone, MicrophoneBlocked, Audio, Refused, Unreachable, Dropped }
}

/** On the phone right now, or getting there. */
val Call.active: Boolean get() = this == Call.Starting || this == Call.Heard || this is Call.On

/**
 * What a call has told us so far.
 *
 * @param heard it began with Hey Muse
 * @param speaking Muse's voice is coming out of the speaker, which outlasts Muse being done with it
 */
data class Signs(val ready: Boolean = false, val thinking: Boolean = false, val speaking: Boolean = false, val heard: Boolean = false) {
    fun call(): Call = when {
        !ready -> if (heard) Call.Heard else Call.Starting
        speaking -> Call.On.Speaking
        thinking -> Call.On.Thinking
        else -> Call.On.Listening
    }
}

/** What's left to say once `talk` in companion_link.py returns [end]. Goodbyes and long silences need no words. */
fun callEnd(end: String, wasReady: Boolean): Call = when (end) {
    "ended" -> Call.None
    "audio" -> Call.Failed(Call.Why.Audio)
    "refused" -> Call.Failed(Call.Why.Refused)
    else -> Call.Failed(if (wasReady) Call.Why.Dropped else Call.Why.Unreachable)
}

enum class Reply { Answered, Declined, Missed, Cancelled }

/** A stale gesture, timer or permission result must never affect a later invitation. */
internal fun Call.resolve(ring: Call.Ringing, reply: Reply, now: Long, failure: Call.Why? = null): Call {
    if (this !== ring) return this
    return when {
        now >= ring.until || reply == Reply.Missed -> Call.Missed
        failure != null -> Call.Failed(failure)
        reply == Reply.Answered -> Call.Starting
        else -> Call.None
    }
}

internal val Call.available get() = !active && this !is Call.Ringing

/** An End tap can arrive after the call ended and another invitation took its place. */
internal fun Call.afterEndTap(): Call = if (active) Call.None else this
