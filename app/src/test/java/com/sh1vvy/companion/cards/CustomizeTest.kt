package com.sh1vvy.companion.cards

import org.junit.Assert.assertEquals
import org.junit.Test

class CustomizeTest {
    private val file = PrefsStoreTest.MemoryPrefs()
    private val store = PrefsStore(file)
    private var requests = 0
    private var relinks = 0

    private fun edit(change: CardPrefs.() -> CardPrefs) {
        store.customize(change, { requests++ }, { relinks++ })
        assertEquals(store.prefs.value, PrefsStore.now(file))
    }

    @Test fun rapidChangesBeforeRedrawKeepJournalRevoked() {
        store.update { it.copy(museJournal = true) }
        val revoke = { edit { copy(museJournal = !museJournal) } }
        val dim = { edit { copy(idleDim = !idleDim) } }
        revoke()
        dim()
        assertEquals(CardPrefs(idleDim = false), PrefsStore.now(file))
        assertEquals(1, relinks)
        assertEquals(0, requests)
    }

    @Test fun repeatedTapsUseLatestStateAndStillRequireRingPermission() {
        store.update { it.copy(ringAway = true) }
        edit { copy(ringAway = !ringAway) }
        repeat(100) {
            edit { copy(museJournal = !museJournal) }
            edit { copy(proximity = !proximity) }
        }
        edit { copy(ringAway = !ringAway) }
        assertEquals(1, requests)
        assertEquals(100, relinks)
        assertEquals(CardPrefs(), PrefsStore(file).prefs.value)
    }

    @Test fun hidingPlaybackStopsLiveMusicAndShowingItDoesNotOptBackIn() {
        edit { toggleCard(CardKind.Playback) }
        edit { toggleLiveMusic() }
        assertEquals(CardPrefs(liveMusic = true), PrefsStore.now(file))
        edit { toggleCard(CardKind.Playback) }
        edit { toggleCard(CardKind.Weather) }
        edit { toggleCard(CardKind.Playback) }
        assertEquals(CardPrefs(shown = CardKind.entries.toSet() - CardKind.Weather), PrefsStore.now(file))
    }

    @Test fun everyBooleanCombinationRoundTrips() {
        for (mask in 0 until (1 shl 13)) {
            fun bit(n: Int) = mask and (1 shl n) != 0
            val expected = CardPrefs(
                liveMusic = bit(0), windDown = bit(1), privateBriefs = bit(2), showAlarm = bit(3),
                ringAway = bit(4), eveningPrompt = bit(5), museJournal = bit(6), roomLight = bit(7),
                proximity = bit(8), motion = bit(9), shiftClock = bit(10), microDim = bit(11), idleDim = bit(12),
                clock24 = when (mask % 3) { 0 -> null; 1 -> true; else -> false },
            )
            store.update { expected }
            assertEquals("mask $mask", expected, PrefsStore(file).prefs.value)
        }
    }

    @Test fun everyCardSubsetRoundTripsWithEachClockMode() {
        for (mask in 0 until (1 shl CardKind.entries.size)) {
            val shown = CardKind.entries.filterTo(mutableSetOf()) { mask and (1 shl it.ordinal) != 0 }
            for (clock in listOf(null, true, false)) {
                val expected = CardPrefs(shown = shown, clock24 = clock, liveMusic = CardKind.Playback in shown)
                store.update { expected }
                assertEquals(expected, PrefsStore.now(file))
            }
        }
    }

    @Test fun damagedToggleFallsBackIndependentlyAfterMixedEdits() {
        val mixed = CardPrefs(
            museJournal = true, motion = true, microDim = false, clock24 = false, roomLight = false,
            proximity = true, shiftClock = false, idleDim = false, eveningPrompt = true, showAlarm = false,
            ringAway = true, privateBriefs = true, windDown = false, liveMusic = true,
        )
        for ((key, expected) in mapOf(
            "muse_journal" to mixed.copy(museJournal = false),
            "roomLight" to mixed.copy(roomLight = true),
            "proximity" to mixed.copy(proximity = false),
            "shiftClock" to mixed.copy(shiftClock = true),
            "idleDim" to mixed.copy(idleDim = true),
            "evening_prompt" to mixed.copy(eveningPrompt = false),
            "alarm" to mixed.copy(showAlarm = true),
            "ring_away" to mixed.copy(ringAway = false),
            "privateBriefs" to mixed.copy(privateBriefs = false),
            "windDown" to mixed.copy(windDown = true),
            "live_music" to mixed.copy(liveMusic = false),
            "motion" to mixed.copy(motion = false),
            "microDim" to mixed.copy(microDim = true),
            "clock" to mixed.copy(clock24 = null),
        )) {
            store.update { mixed }
            file.values[key] = "true"
            PrefsStore(file).update { it.copy(ringAlert = RingAlert.Silent) }
            assertEquals(key, expected.copy(ringAlert = RingAlert.Silent), PrefsStore.now(file))
        }
    }
}
