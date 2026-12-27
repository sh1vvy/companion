package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test

class PrefsStoreTest {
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
}
