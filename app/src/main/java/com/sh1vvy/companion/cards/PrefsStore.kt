package com.sh1vvy.companion.cards

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Keeps [CardPrefs] on the phone. Only choices live here, never card contents. */
class PrefsStore(context: Context) {
    private val file = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(read())
    val prefs: StateFlow<CardPrefs> = _prefs.asStateFlow()

    fun update(change: (CardPrefs) -> CardPrefs) {
        val next = change(_prefs.value)
        _prefs.value = next
        file.edit()
            .putStringSet(SHOWN, next.shown.mapTo(HashSet()) { it.name })
            .putInt(CLOCK, when (next.clock24) { null -> 0; true -> 24; false -> 12 })
            .putBoolean(MUSIC, next.liveMusic)
            .putBoolean(ALARM, next.showAlarm)
            .putInt(RECEDE, next.recedeAfterS)
            .putString(CITY, next.weatherCity.name)
            .putString(RING, next.ringAlert.name)
            .putBoolean(RING_AWAY, next.ringAway)
            .apply()
    }

    private fun read(): CardPrefs {
        val defaults = CardPrefs()
        val shown = file.getStringSet(SHOWN, null)
            ?.mapNotNullTo(HashSet()) { name -> CardKind.entries.firstOrNull { it.name == name } }
        val city = file.getString(CITY, null)
        return CardPrefs(
            weatherCity = City.entries.firstOrNull { it.name == city } ?: defaults.weatherCity,
            shown = shown ?: defaults.shown,
            clock24 = when (file.getInt(CLOCK, 0)) { 24 -> true; 12 -> false; else -> null },
            liveMusic = file.getBoolean(MUSIC, false),
            showAlarm = file.getBoolean(ALARM, defaults.showAlarm),
            recedeAfterS = file.getInt(RECEDE, defaults.recedeAfterS).takeIf { it in CardPrefs.RecedeChoices }
                ?: defaults.recedeAfterS,
            ringAlert = file.getString(RING, null)?.let { name -> RingAlert.entries.firstOrNull { it.name == name } }
                ?: defaults.ringAlert,
            ringAway = file.getBoolean(RING_AWAY, defaults.ringAway),
        )
    }

    companion object {
        private const val FILE = "cards"
        private const val RING_AWAY = "ring_away"

        /**
         * The choices as they are now, for code with no screen (the service, a ring arriving). Android shares one
         * copy of the file per process, so this sees a change the moment Customize makes it.
         */
        fun now(context: Context): CardPrefs = PrefsStore(context).prefs.value

        private const val SHOWN = "shown"
        private const val CLOCK = "clock"
        private const val MUSIC = "live_music"
        private const val ALARM = "alarm"
        private const val RECEDE = "recede"
        private const val CITY = "weather_city"
        private const val RING = "ring"
    }
}
