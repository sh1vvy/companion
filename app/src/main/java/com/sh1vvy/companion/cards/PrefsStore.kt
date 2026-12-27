package com.sh1vvy.companion.cards

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Keeps [CardPrefs] on the phone. Only choices live here, never card contents. */
class PrefsStore(context: Context) {
    private val file = context.applicationContext.getSharedPreferences("cards", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(read())
    val prefs: StateFlow<CardPrefs> = _prefs.asStateFlow()

    fun update(change: (CardPrefs) -> CardPrefs) {
        val next = change(_prefs.value)
        _prefs.value = next
        file.edit()
            .putStringSet(SHOWN, next.shown.mapTo(HashSet()) { it.name })
            .putStringSet(HIDDEN, (CardKind.entries.toSet() - next.shown).mapTo(HashSet()) { it.name })
            .putInt(CLOCK, when (next.clock24) { null -> 0; true -> 24; false -> 12 })
            .putBoolean(ALARM, next.showAlarm)
            .putInt(RECEDE, next.recedeAfterS)
            .putString(RING, next.ringAlert.name)
            .apply()
    }

    private fun read(): CardPrefs {
        val defaults = CardPrefs()
        val shown = resolveShown(
            hidden = if (file.contains(HIDDEN)) file.getStringSet(HIDDEN, emptySet()).orEmpty() else null,
            legacyShown = file.getStringSet(SHOWN, null),
        )
        return CardPrefs(
            shown = shown,
            clock24 = when (file.getInt(CLOCK, 0)) { 24 -> true; 12 -> false; else -> null },
            showAlarm = file.getBoolean(ALARM, defaults.showAlarm),
            recedeAfterS = file.getInt(RECEDE, defaults.recedeAfterS).takeIf { it in CardPrefs.RecedeChoices }
                ?: defaults.recedeAfterS,
            ringAlert = file.getString(RING, null)?.let { name -> RingAlert.entries.firstOrNull { it.name == name } }
                ?: defaults.ringAlert,
        )
    }

    private companion object {
        const val SHOWN = "shown"
        const val HIDDEN = "hidden"
        const val CLOCK = "clock"
        const val ALARM = "alarm"
        const val RECEDE = "recede"
        const val RING = "ring"
    }
}

/**
 * Resolves visible card kinds so newly added kinds default to enabled even if preferences were saved on an
 * older version that only stored [legacyShown].
 */
internal fun resolveShown(hidden: Set<String>?, legacyShown: Set<String>?): Set<CardKind> = when {
    hidden != null -> CardKind.entries.filterTo(HashSet()) { it.name !in hidden }
    legacyShown != null -> legacyShown.mapNotNullTo(HashSet()) { name -> CardKind.entries.firstOrNull { it.name == name } } +
        (CardKind.entries.toSet() - LEGACY_KINDS)
    else -> CardKind.entries.toSet()
}

private val LEGACY_KINDS = setOf(
    CardKind.Weather, CardKind.Today, CardKind.Alarm, CardKind.Playback,
    CardKind.Reminder, CardKind.Delivery, CardKind.Generic,
)
