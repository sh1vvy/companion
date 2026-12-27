package com.sh1vvy.companion.muse

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A fresh capture and media track for each activation. Close must revoke sending and discard pending frames. */
internal interface CameraTrack : AutoCloseable {
    fun start(live: () -> Unit, failed: () -> Unit)
}

/** Owned by exactly one connected call. A permission result can never start capture. */
internal class CallCamera(private val create: () -> CameraTrack) {
    enum class State { Off, Opening, Live, Failed }

    private val state = MutableStateFlow(State.Off)
    val status = state.asStateFlow()
    private var track: CameraTrack? = null
    private var ended = false

    @Synchronized
    fun enable(foreground: Boolean, permitted: Boolean) {
        if (ended || !foreground || !permitted || track != null) return
        state.value = State.Opening
        try {
            val next = create()
            track = next
            next.start(
                live = { synchronized(this) { if (track === next) state.value = State.Live } },
                failed = { synchronized(this) { if (track === next) stop(State.Failed) } },
            )
        } catch (_: Exception) {
            stop(State.Failed)
        }
    }

    @Synchronized fun off() = stop(State.Off)

    @Synchronized fun end() {
        ended = true
        off()
    }

    private fun stop(next: State) {
        val old = track
        track = null
        try { old?.close() } catch (_: Exception) { /* Never interrupt voice teardown. */ }
        state.value = next
    }
}
