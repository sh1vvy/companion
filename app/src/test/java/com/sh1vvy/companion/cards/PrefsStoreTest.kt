package com.sh1vvy.companion.cards

import android.content.SharedPreferences
import com.sh1vvy.companion.clocks.ClockFace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import com.sh1vvy.companion.clocks.ClockFont

class PrefsStoreTest {
    class MemoryPrefs : SharedPreferences {
        val values = linkedMapOf<String, Any?>()
        val commits = mutableListOf<Map<String, *>>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(values)
        override fun getString(key: String?, defValue: String?): String? =
            if (values.containsKey(key)) values[key] as? String ?: defValue else defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            if (values.containsKey(key)) (values[key] as? Set<String>)?.toMutableSet() ?: defValues else defValues

        override fun getInt(key: String?, defValue: Int): Int =
            if (values.containsKey(key)) values[key] as? Int ?: defValue else defValue

        override fun getLong(key: String?, defValue: Long): Long =
            if (values.containsKey(key)) values[key] as? Long ?: defValue else defValue

        override fun getFloat(key: String?, defValue: Float): Float =
            if (values.containsKey(key)) values[key] as? Float ?: defValue else defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            if (values.containsKey(key)) values[key] as? Boolean ?: defValue else defValue

        override fun contains(key: String?): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val staged = linkedMapOf<String, Any?>()
            private val removed = linkedSetOf<String>()
            private var cleared = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) staged[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) =
                apply { if (key != null) staged[key] = values?.toSet() }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) staged[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) staged[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) staged[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) staged[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removed += key }
            override fun clear() = apply { cleared = true }
            override fun commit(): Boolean { apply(); commits.add(getAll()); return true }
            override fun apply() {
                if (cleared) values.clear()
                removed.forEach(values::remove)
                for ((k, v) in staged) {
                    if (v == null) values.remove(k) else values[k] = v
                }
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    @Test fun freshInstallUsesSafeDefaultsAndContai() {
        val store = PrefsStore(MemoryPrefs())
        val prefs = store.prefs.value
        assertEquals(CardPrefs(), prefs)
        assertEquals(City.Contai, prefs.weatherCity)
        assertEquals(CardKind.entries.toSet(), prefs.shown)
        assertNull(prefs.clock24)
        assertTrue(prefs.windDown)
        assertEquals(LocalTime.of(22, 30), prefs.bedtime)
        assertEquals(30, prefs.recedeAfterS)
        assertEquals(RingAlert.Sound, prefs.ringAlert)
        // Every privacy-widening or sensor opt-in starts off.
        assertFalse(prefs.liveMusic)
        assertFalse(prefs.privateBriefs)
        assertFalse(prefs.ringAway)
        assertFalse(prefs.eveningPrompt)
        assertFalse(prefs.museJournal)
        assertFalse(prefs.proximity)
        assertFalse(prefs.motion)
        // The Hearth clock stays standby's clock until a gallery face is chosen.
        assertNull(prefs.clockFace)
        assertEquals(
            listOf(
                LocalTime.of(20, 0), LocalTime.of(20, 30),
                LocalTime.of(21, 0), LocalTime.of(21, 30),
                LocalTime.of(22, 0), LocalTime.of(22, 30),
                LocalTime.of(23, 0), LocalTime.of(23, 30),
            ),
            CardPrefs.Bedtimes,
        )
        assertEquals(listOf(10, 30, 60), CardPrefs.RecedeChoices)
    }

    private val custom = CardPrefs(
        shown = setOf(CardKind.Weather, CardKind.Journal),
        clock24 = true,
        windDown = false,
        bedtime = LocalTime.of(21, 0),
        privateBriefs = true,
        showAlarm = false,
        recedeAfterS = 60,
        ringAlert = RingAlert.Vibrate,
        weatherCity = City.Durgapur,
        liveMusic = true,
        ringAway = true,
        eveningPrompt = true,
        museJournal = true,
        roomLight = false,
        proximity = true,
        motion = true,
        shiftClock = false,
        microDim = false,
        idleDim = false,
        clockFace = ClockFace.Tall,
        clockFont = ClockFont.Ink,
    )

    @Test fun roundTripsEveryPreferenceField() {
        val file = MemoryPrefs()
        val store = PrefsStore(file)
        store.update { custom }
        assertEquals(custom, store.prefs.value)
        assertEquals(custom, PrefsStore(file).prefs.value)

        // Test 12-hour clock, Silent ring alert, minimum recede and latest bedtime as well.
        val alternate = custom.copy(
            shown = emptySet(),
            clock24 = false,
            bedtime = LocalTime.of(23, 30),
            recedeAfterS = 10,
            ringAlert = RingAlert.Silent,
            weatherCity = City.Contai,
        )
        store.update { alternate }
        assertEquals(alternate, PrefsStore(file).prefs.value)

        // Resetting clock24 back to system default (null) persists cleanly.
        store.update { it.copy(clock24 = null) }
        assertNull(PrefsStore(file).prefs.value.clock24)

        // Every gallery face persists, and going back to Hearth clears the entry.
        for (face in ClockFace.entries) {
            store.update { it.copy(clockFace = face) }
            assertEquals(face, PrefsStore(file).prefs.value.clockFace)
        }
        store.update { it.copy(clockFace = null) }
        assertNull(PrefsStore(file).prefs.value.clockFace)
        assertFalse(file.values.containsKey("clock_face"))
    }

    @Test fun everyClockFontPersistsAndDamageFallsBackToPlain() {
        assertEquals(ClockFont.entries.size, ClockFont.entries.map { it.id }.toSet().size)
        val file = MemoryPrefs()
        val store = PrefsStore(file)
        assertEquals(ClockFont.Plain, store.prefs.value.clockFont)
        for (font in ClockFont.entries) {
            store.update { it.copy(clockFont = font) }
            assertEquals(font, PrefsStore(file).prefs.value.clockFont)
        }
        assertEquals(ClockFont.Plain, PrefsStore.decode(mapOf("clock_font" to "papyrus")).clockFont)
        assertEquals(ClockFont.Plain, PrefsStore.decode(mapOf("clock_font" to 7)).clockFont)
    }

    @Test fun unknownOrDamagedClockFaceFallsBackToHearth() {
        assertNull(PrefsStore.decode(mapOf("clock_face" to "sundial")).clockFace)
        assertNull(PrefsStore.decode(mapOf("clock_face" to 7)).clockFace)
        assertEquals(ClockFace.Dot, PrefsStore.decode(mapOf("clock_face" to "dot")).clockFace)
    }

    @Test fun migratesLegacyShownOnlyPrefsAndHonorsModernHidden() {
        // Legacy install had only "shown" with a subset and an obsolete unknown name.
        val legacyFile = MemoryPrefs().apply {
            values["shown"] = setOf("Weather", "Today", "DeletedKind")
        }
        val migrated = PrefsStore(legacyFile)
        assertEquals(
            setOf(CardKind.Weather, CardKind.Today, CardKind.Movie, CardKind.Journal),
            migrated.prefs.value.shown,
        )

        // Once saved, "hidden" is persisted so explicitly hiding Movie/Journal sticks.
        migrated.update { it.copy(shown = it.shown - CardKind.Movie - CardKind.Journal) }
        val reloaded = PrefsStore(legacyFile)
        assertEquals(setOf(CardKind.Weather, CardKind.Today), reloaded.prefs.value.shown)

        // Empty legacyShown still enables post-legacy kinds (Movie, Journal).
        assertEquals(
            setOf(CardKind.Movie, CardKind.Journal),
            resolveShown(hidden = null, legacyShown = emptySet()),
        )

        // Modern empty hidden set overrides a stale legacyShown set and shows everything.
        assertEquals(
            CardKind.entries.toSet(),
            resolveShown(hidden = emptySet(), legacyShown = setOf("Weather")),
        )

        // Unknown names in hidden are ignored; hiding every known kind yields empty set.
        assertEquals(
            CardKind.entries.toSet() - CardKind.Alarm,
            resolveShown(hidden = setOf("Alarm", "NoSuchKind"), legacyShown = null),
        )
        assertEquals(
            emptySet<CardKind>(),
            resolveShown(hidden = CardKind.entries.mapTo(HashSet()) { it.name }, legacyShown = null),
        )
    }

    @Test fun corruptOrOutOfRangeValuesFallBackToDefaults() {
        val file = MemoryPrefs().apply {
            values["clock"] = 99
            values["weather_city"] = "Kolkata"
            values["bedtime"] = LocalTime.of(22, 15).toSecondOfDay()
            values["recede"] = 45
            values["ring"] = "Loud"
        }
        val prefs = PrefsStore(file).prefs.value
        assertNull(prefs.clock24)
        assertEquals(City.Contai, prefs.weatherCity)
        assertEquals(LocalTime.of(22, 30), prefs.bedtime)
        assertEquals(30, prefs.recedeAfterS)
        assertEquals(RingAlert.Sound, prefs.ringAlert)

        // Negative values also fall back safely.
        file.values["clock"] = -1
        file.values["bedtime"] = -100
        file.values["recede"] = 0
        val negative = PrefsStore(file).prefs.value
        assertNull(negative.clock24)
        assertEquals(LocalTime.of(22, 30), negative.bedtime)
        assertEquals(30, negative.recedeAfterS)
    }

    @Test fun damagedEntriesFallBackIndividually() {
        val prefs = PrefsStore.decode(mapOf(
            "ring_away" to "true", "muse_journal" to 1, "live_music" to "yes",
            "privateBriefs" to 1L, "weather_city" to 0, "bedtime" to -1,
            "recede" to 42, "microDim" to "false", "clock" to 24, "alarm" to false,
        ))
        assertEquals(CardPrefs(clock24 = true, showAlarm = false), prefs)
    }

    @Test fun malformedHiddenSetFallsBackToLegacyWhileEmptySetWins() {
        val legacy = mapOf("shown" to setOf("Today", "Retired"))
        val prefs = PrefsStore.decode(legacy + ("hidden" to setOf("Today", 1)))
        assertTrue(CardKind.Today in prefs.shown)
        assertFalse(CardKind.Weather in prefs.shown)
        assertTrue(CardKind.Journal in prefs.shown)
        assertEquals(CardPrefs(), PrefsStore.decode(legacy + ("hidden" to emptySet<String>())))
    }

    @Test fun nowReflectsUpdatesDirectly() {
        val file = MemoryPrefs()
        val store = PrefsStore(file)
        assertEquals(CardPrefs(), PrefsStore.now(file))
        store.update { it.copy(ringAway = true, museJournal = true, weatherCity = City.Durgapur) }
        assertEquals(store.prefs.value, PrefsStore.now(file))
    }

    @Test fun wrongTypesAndExtremeScalarsKeepDefaultsAcrossBothReaders() {
        val file = MemoryPrefs()
        PrefsStore(file).update { CardPrefs() }
        val keys = file.values.keys - setOf("shown", "hidden")
        val invalid = listOf(
            null, "true", "false", "24", " Silent", "x".repeat(65536), setOf("true"),
            Int.MIN_VALUE, Int.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE, 1, 24L, 72000L,
            10f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
        )
        for ((index, value) in invalid.withIndex()) {
            for (key in keys) file.values[key] = value
            assertEquals("store case $index", CardPrefs(), PrefsStore(file).prefs.value)
            assertEquals("now case $index", CardPrefs(), PrefsStore.now(file))
        }
    }

    @Test fun onlyExactNumericChoicesSurviveAlongsideValidSettings() {
        for (seconds in listOf(71999, 72000, 72001, 84599, 84600, 84601, 86400)) {
            for (delay in listOf(9, 10, 11, 59, 60, 61)) {
                val prefs = PrefsStore.decode(mapOf(
                    "bedtime" to seconds, "recede" to delay, "clock" to 12, "ring" to "Silent",
                ))
                assertEquals(when (seconds) {
                    72000 -> LocalTime.of(20, 0)
                    84600 -> LocalTime.of(23, 30)
                    else -> LocalTime.of(22, 30)
                }, prefs.bedtime)
                assertEquals(if (delay == 10 || delay == 60) delay else 30, prefs.recedeAfterS)
                assertEquals(false, prefs.clock24)
                assertEquals(RingAlert.Silent, prefs.ringAlert)
            }
        }
    }

    @Test fun strayEntryInHiddenDoesNotRestoreExplicitlyHiddenMovieOrJournal() {
        val file = MemoryPrefs()
        val expected = CardPrefs(shown = CardKind.entries.toSet() - CardKind.Movie - CardKind.Journal)
        PrefsStore(file).update { expected }
        file.values["hidden"] = (file.values["hidden"] as Set<*>) + setOf<Any?>(null)
        assertEquals(expected, PrefsStore.now(file))
        val store = PrefsStore(file)
        assertEquals(expected, store.prefs.value)
        store.update { it.copy(clock24 = true) }
        assertEquals(expected.copy(clock24 = true), PrefsStore(file).prefs.value)
    }

    @Test fun partialAlarmPreferencesKeepClockLineAndCardVisibilityIndependent() {
        val file = MemoryPrefs()
        file.values["hidden"] = setOf("Alarm", "Unknown")
        file.values["alarm"] = "false"
        file.values["future_alarm"] = 42
        val partial = PrefsStore(file)
        assertEquals(CardPrefs().showAlarm, partial.prefs.value.showAlarm)
        assertFalse(CardKind.Alarm in partial.prefs.value.shown)

        partial.update { it.copy(showAlarm = false) }
        file.values.remove("hidden") // Only the legacy visibility list survived.
        val reopened = PrefsStore(file).prefs.value
        assertFalse(reopened.showAlarm)
        assertFalse(CardKind.Alarm in reopened.shown)
        assertEquals(42, file.values["future_alarm"])
    }

    @Test fun partialLegacySaveKeepsUnknownKeysAndDefaultsForNewerChoices() {
        val file = MemoryPrefs()
        file.values["shown"] = emptySet<String>()
        file.values["clock"] = 12
        file.values["ringAway"] = true
        file.values["future"] = setOf("Today")
        val original = file.values.toMap()
        val expected = CardPrefs(shown = setOf(CardKind.Movie, CardKind.Journal), clock24 = false)
        val store = PrefsStore(file)
        assertEquals(expected, store.prefs.value)
        assertEquals(expected, PrefsStore.now(file))
        assertEquals(original, file.values)
        store.update { it.copy(showAlarm = false) }
        assertEquals(true, file.values["ringAway"])
        assertEquals(setOf("Today"), file.values["future"])
        file.values.remove("shown")
        assertEquals(expected.copy(showAlarm = false), PrefsStore(file).prefs.value)
    }

    @Test fun damagedHiddenWithoutUsableBackupKeepsRecognizableCardsHidden() {
        val file = MemoryPrefs()
        file.values["hidden"] = setOf(null, "Journal", "Today", "Retired", 1)
        file.values["shown"] = "Weather"
        val expected = CardPrefs(shown = CardKind.entries.toSet() - CardKind.Journal - CardKind.Today)
        assertEquals(expected, PrefsStore.now(file))
        PrefsStore(file).update { it.copy(clock24 = true) }
        assertEquals(expected.copy(clock24 = true), PrefsStore.now(file))
    }

    @Test fun damagedLegacyListDoesNotRestoreEveryLegacyCard() {
        val prefs = PrefsStore.decode(mapOf("shown" to setOf("Weather", null, "Retired", 42)))
        assertEquals(setOf(CardKind.Weather, CardKind.Movie, CardKind.Journal), prefs.shown)
    }

    @Test fun twoDamagedListsRetainRestrictionsFromBoth() {
        val prefs = PrefsStore.decode(mapOf(
            "shown" to setOf("Weather", "Today", null),
            "hidden" to setOf("Journal", "Today", 1),
        ))
        assertEquals(setOf(CardKind.Weather, CardKind.Movie), prefs.shown)
    }

    private val damaged = listOf(
        null, "true", "false", 0, 1L, 24f, Float.NaN, setOf("true"), "x".repeat(131072),
    )

    @Test fun oneDamagedScalarLeavesEveryOtherChoiceAlone() {
        val saved = MemoryPrefs()
        PrefsStore(saved).update { custom }
        val defaults = MemoryPrefs()
        PrefsStore(defaults).update { CardPrefs() }
        for (key in saved.values.keys - setOf("shown", "hidden")) {
            val expected = PrefsStore.decode(saved.values + (key to defaults.values[key]))
            assertTrue(key, expected != custom)
            for ((index, bad) in (damaged + true).withIndex()) {
                if (bad is Boolean && saved.values[key] is Boolean) continue
                val file = MemoryPrefs()
                file.values.putAll(saved.values)
                file.values[key] = bad
                val store = PrefsStore(file)
                assertEquals("$key case $index", expected, store.prefs.value)
                assertEquals("$key case $index", expected, PrefsStore.now(file))
                store.update { it }
                assertEquals(defaults.values[key], file.values[key])
                assertEquals(expected, PrefsStore(file).prefs.value)
            }
        }
    }

    @Test fun losingOneGroupRestoresOnlyItsDefaults() {
        val groups = listOf(
            listOf("hidden", "shown", "weather_city") to custom.copy(shown = CardPrefs().shown, weatherCity = City.Contai),
            listOf("live_music") to custom.copy(liveMusic = false),
            listOf("clock", "alarm", "recede") to custom.copy(clock24 = null, showAlarm = true, recedeAfterS = 30),
            listOf("ring", "ring_away") to custom.copy(ringAlert = RingAlert.Sound, ringAway = false),
            listOf("evening_prompt", "muse_journal") to custom.copy(eveningPrompt = false, museJournal = false),
            listOf("windDown", "privateBriefs", "bedtime") to custom.copy(
                windDown = true, privateBriefs = false, bedtime = LocalTime.of(22, 30),
            ),
            listOf("roomLight", "proximity", "motion", "shiftClock", "microDim", "idleDim") to custom.copy(
                roomLight = true, proximity = false, motion = false, shiftClock = true, microDim = true, idleDim = true,
            ),
        )
        for ((keys, expected) in groups) {
            val file = MemoryPrefs()
            PrefsStore(file).update { custom }
            keys.forEach(file.values::remove)
            assertEquals(expected, PrefsStore.now(file))
            keys.forEach { file.values[it] = Long.MAX_VALUE }
            assertEquals(expected, PrefsStore(file).prefs.value)
        }
    }

    @Test fun oversizedVisibilitySetsKeepKnownNamesEvenAtTheEnd() {
        val noise = (1..10000).map { "obsolete-$it" } + "x".repeat(131072)
        for (kind in CardKind.entries) {
            val names = (noise + kind.name).toSet()
            val hidden = CardPrefs(shown = CardKind.entries.toSet() - kind)
            val legacy = CardPrefs(shown = setOf(kind, CardKind.Movie, CardKind.Journal))
            for (stored in listOf(names, names + setOf(null, 42))) {
                assertEquals(hidden, PrefsStore.decode(mapOf("hidden" to stored)))
                assertEquals(legacy, PrefsStore.decode(mapOf("shown" to stored)))
            }
        }
    }

    @Test fun restoringDefaultsRewritesBothListsAndAllScalarsWithoutClearingOtherKeys() {
        val defaults = MemoryPrefs()
        PrefsStore(defaults).update { CardPrefs() }
        for (bad in damaged + listOf(setOf("Journal", null, 42))) {
            val file = MemoryPrefs()
            PrefsStore(file).update { custom }
            file.values["asked_calendar"] = true
            file.values["hidden"] = bad
            file.values["shown"] = bad
            file.values["clock"] = bad
            file.values["muse_journal"] = bad
            val store = PrefsStore(file)
            store.update { CardPrefs() }
            assertEquals(CardPrefs(), store.prefs.value)
            assertEquals(defaults.values + ("asked_calendar" to true), file.values)
            assertEquals(CardPrefs(), PrefsStore.now(file))
            assertEquals(CardPrefs(), PrefsStore(file).prefs.value)
        }
    }

    @Test fun githubChecksRequireExplicitBooleanOptIn() {
        val file = MemoryPrefs()
        assertFalse(githubUpdatesEnabled(file.all))
        for (bad in damaged + false) {
            file.values["github"] = bad
            assertFalse(githubUpdatesEnabled(file.all))
        }
        file.edit().putBoolean("github", true).apply()
        assertTrue(githubUpdatesEnabled(file.all))
        file.edit().remove("github").apply()
        assertFalse(githubUpdatesEnabled(file.all))
    }
}
