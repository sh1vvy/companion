package com.sh1vvy.companion.muse

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

internal fun grantedNearby(required: Array<String>, answers: Map<String, Boolean>) =
    required.all { answers[it] == true }

// UI actions, Bluetooth callbacks and link teardown can arrive on different threads.
internal class PairingUi(private val directory: File) {
    private val key = File(directory, "sdk_token")
    val paired get() = File(directory, "pairing.json").isFile
    private var active: PairingAttempt? = null
    private val current = MutableStateFlow(saved())
    val state: StateFlow<Pairing> = current

    private fun saved() = when {
        paired -> Pairing.Paired
        key.isFile -> Pairing.Ready
        else -> Pairing.NeedsKey
    }

    @Synchronized fun saveKey(text: String): Boolean {
        if (current.value != Pairing.NeedsKey && current.value != Pairing.WrongKey) return false
        val good = isSdkKey(text)
        if (good) {
            directory.mkdirs()
            key.writeText(text.trim())
        }
        current.value = if (good) Pairing.Ready else Pairing.WrongKey
        return good
    }

    private fun canStart(): Boolean {
        if (current.value != Pairing.Ready && current.value !is Pairing.Failed) return false
        val disk = saved()
        if (disk != Pairing.Ready) current.value = disk
        return disk == Pairing.Ready
    }

    @Synchronized fun fail(why: Pairing.Why) {
        if (canStart()) current.value = Pairing.Failed(why)
    }

    @Synchronized fun begin(attempt: PairingAttempt): Boolean {
        if (!canStart()) return false
        active = attempt
        current.value = Pairing.Opening
        return true
    }

    @Synchronized fun opened(attempt: PairingAttempt, name: String) {
        if (active !== attempt) return
        if (attempt.cancelled) attempt.cancel() else current.value = Pairing.Waiting(name)
    }

    @Synchronized fun cancel() { active?.cancel() }

    @Synchronized fun leave() {
        if (active != null) cancel() else current.value = saved()
    }

    @Synchronized fun finish(attempt: PairingAttempt, end: String): Boolean {
        if (active !== attempt) return false
        active = null
        val disk = saved()
        current.value = when {
            disk == Pairing.Paired || attempt.cancelled || end == "paired" -> disk
            end == "offline" -> Pairing.Failed(Pairing.Why.Offline)
            end == "window_closed" -> Pairing.Failed(Pairing.Why.TimedOut)
            end == "invalid_sdk_token" -> Pairing.WrongKey
            end == "bluetooth:${MuseRadio.OFF}" -> Pairing.Failed(Pairing.Why.BluetoothOff)
            else -> Pairing.Failed(Pairing.Why.Other)
        }
        return disk == Pairing.Paired
    }

    @Synchronized fun linkEnded() {
        if (current.value == Pairing.Paired) current.value = saved()
    }
}
