package com.sh1vvy.companion.cards

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.sh1vvy.companion.clocks.ClockFace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.sh1vvy.companion.clocks.ClockFont

/** Keeps [CardPrefs] on the phone. Only choices live here, never card contents. */
class PrefsStore internal constructor(private val file: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    private val _prefs = MutableStateFlow(decode(file.all.orEmpty()))
    val prefs: StateFlow<CardPrefs> = _prefs.asStateFlow()

    // Two taps can arrive before Customize redraws. Apply each edit to the latest choices.
    internal fun customize(change: CardPrefs.() -> CardPrefs, allowRingAway: () -> Unit, relink: () -> Unit) {
        val current = prefs.value
        val next = current.change()
        if (next.ringAway && !current.ringAway) allowRingAway() else update { next }
        if (next.museJournal != current.museJournal) relink()
    }

    fun update(change: (CardPrefs) -> CardPrefs) {
        val next = change(_prefs.value)
        _prefs.value = next
        file.edit {
            putStringSet(SHOWN, next.shown.mapTo(HashSet()) { it.name })
            putStringSet(HIDDEN, (CardKind.entries.toSet() - next.shown).mapTo(HashSet()) { it.name })
            putInt(CLOCK, when (next.clock24) { null -> 0; true -> 24; false -> 12 })
            putBoolean(MUSIC, next.liveMusic)
            putBoolean("windDown", next.windDown)
            putBoolean("privateBriefs", next.privateBriefs)
            putInt("bedtime", next.bedtime.toSecondOfDay())
            putBoolean(ALARM, next.showAlarm)
            putInt(RECEDE, next.recedeAfterS)
            putString(CITY, next.weatherCity.name)
            putString(RING, next.ringAlert.name)
            putBoolean(RING_AWAY, next.ringAway)
            putBoolean(EVENING, next.eveningPrompt)
            putBoolean(MUSE_JOURNAL, next.museJournal)
            putBoolean("roomLight", next.roomLight)
            putBoolean("proximity", next.proximity)
            putBoolean("motion", next.motion)
            putBoolean("shiftClock", next.shiftClock)
            putBoolean("microDim", next.microDim)
            putBoolean("idleDim", next.idleDim)
            if (next.clockFace == null) remove(CLOCK_FACE) else putString(CLOCK_FACE, next.clockFace.id)
            putString(CLOCK_FONT, next.clockFont.id)
        }
    }

    companion object {
        private const val FILE = "cards"
        private const val RING_AWAY = "ring_away"

        /**
         * The choices as they are now, for code with no screen (the service, a ring arriving). Android shares one
         * copy of the file per process, so this sees a change the moment Customize makes it.
         */
        fun now(context: Context): CardPrefs =
            now(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

        internal fun now(file: SharedPreferences): CardPrefs = decode(file.all.orEmpty())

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
        private const val CLOCK_FACE = "clock_face"
        private const val CLOCK_FONT = "clock_font"

        internal fun decode(values: Map<String, *>): CardPrefs {
            val defaults = CardPrefs()
            // A typed SharedPreferences getter throws if an older or damaged entry has another type.
            fun names(key: String): Set<String>? {
                val stored = values[key] as? Set<*> ?: return null
                return stored.mapTo(HashSet()) { it as? String ?: return null }
            }
            val hidden = names(HIDDEN)
            val shown = if (hidden != null) {
                resolveShown(hidden, null)
            } else {
                fun strings(key: String) = (values[key] as? Set<*>)?.filterIsInstance<String>()?.toSet()
                val legacy = names(SHOWN)
                val recovered = resolveShown(null, legacy ?: strings(SHOWN))
                // An intact shown list wins explicit conflicts. Movie and Journal may only
                // be visible by legacy default, so honor surviving hides for those too.
                val survivingHides = strings(HIDDEN).orEmpty() - legacy.orEmpty()
                recovered.filterTo(HashSet()) { it.name !in survivingHides }
            }
            val city = values[CITY]
            return CardPrefs(
                roomLight = values["roomLight"] as? Boolean ?: defaults.roomLight,
                proximity = values["proximity"] as? Boolean ?: defaults.proximity,
                motion = values["motion"] as? Boolean ?: defaults.motion,
                shiftClock = values["shiftClock"] as? Boolean ?: defaults.shiftClock,
                microDim = values["microDim"] as? Boolean ?: defaults.microDim,
                idleDim = values["idleDim"] as? Boolean ?: defaults.idleDim,
                weatherCity = City.entries.firstOrNull { it.name == city } ?: defaults.weatherCity,
                shown = shown,
                clock24 = when (values[CLOCK]) { 24 -> true; 12 -> false; else -> null },
                liveMusic = values[MUSIC] as? Boolean ?: false,
                windDown = values["windDown"] as? Boolean ?: defaults.windDown,
                privateBriefs = values["privateBriefs"] as? Boolean ?: false,
                bedtime = CardPrefs.Bedtimes.find { it.toSecondOfDay() == values["bedtime"] } ?: defaults.bedtime,
                showAlarm = values[ALARM] as? Boolean ?: defaults.showAlarm,
                recedeAfterS = (values[RECEDE] as? Int)?.takeIf { it in CardPrefs.RecedeChoices }
                    ?: defaults.recedeAfterS,
                ringAlert = RingAlert.entries.firstOrNull { it.name == values[RING] }
                    ?: defaults.ringAlert,
                ringAway = values[RING_AWAY] as? Boolean ?: defaults.ringAway,
                eveningPrompt = values[EVENING] as? Boolean ?: defaults.eveningPrompt,
                museJournal = values[MUSE_JOURNAL] as? Boolean ?: defaults.museJournal,
                clockFace = ClockFace.fromId(values[CLOCK_FACE] as? String),
                clockFont = ClockFont.fromId(values[CLOCK_FONT] as? String),
            )
        }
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
