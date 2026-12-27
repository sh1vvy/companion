package com.sh1vvy.companion.cards

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Keeps [CardPrefs] on the phone. Only choices live here, never card contents. */
class PrefsStore internal constructor(private val file: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    private val _prefs = MutableStateFlow(read())
    val prefs: StateFlow<CardPrefs> = _prefs.asStateFlow()

    fun update(change: (CardPrefs) -> CardPrefs) {
        val next = change(_prefs.value)
        _prefs.value = next
        file.edit()
            .putStringSet(SHOWN, next.shown.mapTo(HashSet()) { it.name })
            .putStringSet(HIDDEN, (CardKind.entries.toSet() - next.shown).mapTo(HashSet()) { it.name })
            .putInt(CLOCK, when (next.clock24) { null -> 0; true -> 24; false -> 12 })
            .putBoolean(MUSIC, next.liveMusic)
            .putBoolean("windDown", next.windDown)
            .putBoolean("privateBriefs", next.privateBriefs)
            .putInt("bedtime", next.bedtime.toSecondOfDay())
            .putBoolean(ALARM, next.showAlarm)
            .putInt(RECEDE, next.recedeAfterS)
            .putString(CITY, next.weatherCity.name)
            .putString(RING, next.ringAlert.name)
            .putBoolean(RING_AWAY, next.ringAway)
            .putBoolean(EVENING, next.eveningPrompt)
            .putBoolean(MUSE_JOURNAL, next.museJournal)
            .putBoolean("roomLight", next.roomLight)
            .putBoolean("proximity", next.proximity)
            .putBoolean("motion", next.motion)
            .putBoolean("shiftClock", next.shiftClock)
            .putBoolean("microDim", next.microDim)
            .putBoolean("idleDim", next.idleDim)
            .apply()
    }

    private fun read(): CardPrefs {
        val defaults = CardPrefs()
        val shown = resolveShown(
            hidden = if (file.contains(HIDDEN)) file.getStringSet(HIDDEN, emptySet()).orEmpty() else null,
            legacyShown = file.getStringSet(SHOWN, null),
        )
        val city = file.getString(CITY, null)
        return CardPrefs(
            roomLight = file.getBoolean("roomLight", defaults.roomLight),
            proximity = file.getBoolean("proximity", defaults.proximity),
            motion = file.getBoolean("motion", defaults.motion),
            shiftClock = file.getBoolean("shiftClock", defaults.shiftClock),
            microDim = file.getBoolean("microDim", defaults.microDim),
            idleDim = file.getBoolean("idleDim", defaults.idleDim),
            weatherCity = City.entries.firstOrNull { it.name == city } ?: defaults.weatherCity,
            shown = shown,
            clock24 = when (file.getInt(CLOCK, 0)) { 24 -> true; 12 -> false; else -> null },
            liveMusic = file.getBoolean(MUSIC, false),
            windDown = file.getBoolean("windDown", defaults.windDown),
            privateBriefs = file.getBoolean("privateBriefs", false),
            bedtime = CardPrefs.Bedtimes.find { it.toSecondOfDay() == file.getInt("bedtime", -1) } ?: defaults.bedtime,
            showAlarm = file.getBoolean(ALARM, defaults.showAlarm),
            recedeAfterS = file.getInt(RECEDE, defaults.recedeAfterS).takeIf { it in CardPrefs.RecedeChoices }
                ?: defaults.recedeAfterS,
            ringAlert = file.getString(RING, null)?.let { name -> RingAlert.entries.firstOrNull { it.name == name } }
                ?: defaults.ringAlert,
            ringAway = file.getBoolean(RING_AWAY, defaults.ringAway),
            eveningPrompt = file.getBoolean(EVENING, defaults.eveningPrompt),
            museJournal = file.getBoolean(MUSE_JOURNAL, defaults.museJournal),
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
        private const val HIDDEN = "hidden"
        private const val CLOCK = "clock"
        private const val MUSIC = "live_music"
        private const val ALARM = "alarm"
        private const val RECEDE = "recede"
        private const val CITY = "weather_city"
        private const val RING = "ring"
        private const val EVENING = "evening_prompt"
        private const val MUSE_JOURNAL = "muse_journal"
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
