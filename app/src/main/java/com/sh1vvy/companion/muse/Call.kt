package com.sh1vvy.companion.muse

/** A conversation with Muse, as the face shows it. */
sealed interface Call {
    data object None : Call
    data object Starting : Call

    /** Someone is there. */
    enum class On : Call { Listening, Thinking, Speaking }
    data class Failed(val why: Why) : Call

    enum class Why { NoMicrophone, MicrophoneBlocked, Audio, Refused, Unreachable, Dropped }
}

/** On the phone right now, or getting there. */
val Call.active: Boolean get() = this == Call.Starting || this is Call.On

/**
 * What a call has told us so far.
 *
 * @param speaking Muse's voice is coming out of the speaker, which outlasts Muse being done with it
 */
data class Signs(val ready: Boolean = false, val thinking: Boolean = false, val speaking: Boolean = false) {
    fun call(): Call = when {
        !ready -> Call.Starting
        speaking -> Call.On.Speaking
        thinking -> Call.On.Thinking
        else -> Call.On.Listening
    }
}

/** What's left to say once `talk` in companion_link.py returns [end]. Goodbyes and long silences need no words. */
fun callEnd(end: String, wasReady: Boolean): Call = when (end) {
    "ended", "unpaired" -> Call.None
    "audio" -> Call.Failed(Call.Why.Audio)
    "refused" -> Call.Failed(Call.Why.Refused)
    else -> Call.Failed(if (wasReady) Call.Why.Dropped else Call.Why.Unreachable)
}
