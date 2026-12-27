package com.sh1vvy.companion.cards

import android.media.MediaMetadata.*
import android.media.session.PlaybackState
import org.junit.Assert.*
import org.junit.Test

class PlaybackTest {
    private val song = PlaybackCard(LOCAL_PLAYBACK, "Winter", "June", 180, 20, 1000, true)

    @Test fun accessIsOptInAndHidingMusicStopsIt() {
        assertFalse(CardPrefs().followPlayback)
        val prefs = CardPrefs(liveMusic = true)
        assertTrue(prefs.followPlayback)
        assertFalse(prefs.copy(shown = prefs.shown - CardKind.Playback).followPlayback)
    }

    @Test fun playingWinsThenTidalThenSystemOrder() {
        data class Player(val name: String, val playing: Boolean)
        fun pick(vararg players: Player) = players.toList().preferredPlayer(Player::playing) { it.name == TIDAL }
        val other = Player("player", true)
        val tidal = Player(TIDAL, true)
        assertNull(pick())
        assertEquals(other, pick(tidal.copy(playing = false), other))
        assertEquals(tidal, pick(other, tidal))
        assertEquals(other, pick(other, Player("second", true)))
        assertEquals(tidal.copy(playing = false), pick(other.copy(playing = false), tidal.copy(playing = false)))
    }

    @Test fun onlyBringPlayingMusicToAnUnoccupiedConversation() {
        assertTrue(showDuringTalk(true, true, null, false))
        assertFalse(showDuringTalk(false, true, null, false))
        assertFalse(showDuringTalk(true, false, null, false))
        assertFalse(showDuringTalk(true, true, MUSE_SLOT, false))
        assertFalse(showDuringTalk(true, true, TODAY_CARD, false))
        assertFalse(showDuringTalk(true, true, null, true))
        assertFalse(showDuringTalk(true, true, null, false, offered = true))
    }

    @Test fun transportFollowsReportedActionsAndState() {
        val actions = PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SEEK_TO
        val live = song.copy(controls = controls(actions, true, 180))
        assertEquals(TransportRequest.Pause, live.request(CardAction.PlayPause))
        assertEquals(TransportRequest.Next, live.request(CardAction.Next))
        assertEquals(TransportRequest.Seek(10000), live.request(CardAction.Seek(10)))
        assertNull(live.request(CardAction.Previous))
        assertNull(live.request(CardAction.Done))
        assertFalse(controls(actions, false, 180).toggle)
        assertTrue(controls(PlaybackState.ACTION_PLAY_PAUSE, false, 180).toggle)
        assertTrue(controls(PlaybackState.ACTION_PLAY, false, 180).toggle)
        assertFalse(controls(actions, true, 0).seek)
        assertNull(song.copy(id = MUSE_SLOT).request(CardAction.PlayPause))
        assertNull(song.copy(id = MUSE_SLOT).request(CardAction.Seek(10)))
    }

    @Test fun seekIsBoundedAndConvertedToMilliseconds() {
        assertEquals(TransportRequest.Seek(0), song.request(CardAction.Seek(-3)))
        assertEquals(TransportRequest.Seek(180000), song.request(CardAction.Seek(Int.MAX_VALUE)))
        assertNull(song.copy(lengthS = 0).request(CardAction.Seek(10)))
        assertEquals(TransportRequest.Play, song.copy(playing = false).request(CardAction.PlayPause))
        assertEquals(TransportRequest.Previous, song.request(CardAction.Previous))
    }

    @Test fun bufferingAndSkippingFreezeTheClockButStoppedSessionsLeave() {
        assertEquals(0f, playbackRate(PlaybackState.STATE_BUFFERING, 1f))
        assertEquals(0f, playbackRate(PlaybackState.STATE_SKIPPING_TO_NEXT, 1f))
        assertEquals(1.5f, playbackRate(PlaybackState.STATE_PLAYING, 1.5f))
        assertNull(playbackRate(PlaybackState.STATE_STOPPED, 1f))
        assertNull(playbackRate(PlaybackState.STATE_ERROR, 1f))
    }

    @Test fun progressUsesReportedSpeedAndStopsAtTheEnd() {
        assertEquals(26, song.copy(speed = 1.5f).positionAt(5000))
        assertEquals(20, song.copy(playing = false).positionAt(5000))
        assertEquals(20, song.positionAt(0))
        assertEquals(180, song.positionAt(999999))
        assertEquals(0, song.copy(lengthS = 0).positionAt(5000))
    }

    @Test fun partialMetadataUsesTheFirstReadableLabel() {
        val fields = mutableMapOf<String, String>()
        assertNull(playbackLabels(fields::get))
        fields[METADATA_KEY_ALBUM_ARTIST] = "June"
        fields[METADATA_KEY_TITLE] = " \n\u202e"
        assertNull(playbackLabels(fields::get))
        fields[METADATA_KEY_DISPLAY_TITLE] = " Winter\nSun "
        assertEquals("Winter Sun" to "June", playbackLabels(fields::get))
        fields[METADATA_KEY_DISPLAY_SUBTITLE] = "Live"
        fields[METADATA_KEY_TITLE] = "Song"
        assertEquals("Song" to "Live", playbackLabels(fields::get))
        fields[METADATA_KEY_ARTIST] = "Artist"
        assertEquals("Song" to "Artist", playbackLabels(fields::get))
        assertEquals("Song" to "", playbackLabels(mapOf(METADATA_KEY_TITLE to "Song")::get))
    }

    @Test fun invisibleLabelsDoNotMaskDisplayMetadata() {
        val fields = mapOf(
            METADATA_KEY_TITLE to "\u200b\ufeff",
            METADATA_KEY_DISPLAY_TITLE to "Winter",
            METADATA_KEY_ARTIST to "\u200e",
            METADATA_KEY_DISPLAY_SUBTITLE to "June",
        )
        assertEquals("Winter" to "June", playbackLabels(fields::get))
        val joined = "👩‍🎤"
        assertEquals(joined to "", playbackLabels(mapOf(METADATA_KEY_TITLE to joined)::get))
    }

    @Test fun sessionTimesSaturateBeforeConversionToInt() {
        assertEquals(0, playbackSeconds(Long.MIN_VALUE))
        assertEquals(0, playbackSeconds(-1))
        assertEquals(1, playbackSeconds(1999))
        assertEquals(Int.MAX_VALUE, playbackSeconds(Long.MAX_VALUE))
        val huge = song.copy(positionS = playbackSeconds(Long.MAX_VALUE))
        assertEquals(180, huge.positionAt(Long.MAX_VALUE))
        assertEquals(0, huge.copy(lengthS = playbackSeconds(-1)).positionAt(Long.MAX_VALUE))
        assertEquals(Int.MAX_VALUE, song.copy(lengthS = playbackSeconds(Long.MAX_VALUE)).positionAt(Long.MAX_VALUE))
    }

    @Test fun clippingCannotMakeAnInvisibleTitleReadable() {
        val fields = mapOf(
            METADATA_KEY_TITLE to "\u200b".repeat(50000),
            METADATA_KEY_DISPLAY_TITLE to "Winter",
            METADATA_KEY_ARTIST to "\ufeff".repeat(300),
        )
        assertEquals("Winter" to "", playbackLabels(fields::get))
        val padded = "\u200b\u0000 ".repeat(5000) + "Winter"
        assertEquals("Winter" to "", playbackLabels(mapOf(METADATA_KEY_TITLE to padded)::get))
        assertNull(playbackLabels { " \t\n".repeat(5000) })
        val long = "a".repeat(50000)
        assertEquals("a".repeat(199) + "…" to "", playbackLabels(mapOf(METADATA_KEY_TITLE to long)::get))
    }

    @Test fun wrongTypedFieldDoesNotLoseTheOtherLabels() {
        assertEquals("Winter" to "June", playbackLabels {
            when (it) {
                METADATA_KEY_DISPLAY_TITLE -> "Winter"
                METADATA_KEY_ALBUM_ARTIST -> "June"
                else -> throw ClassCastException()
            }
        })
    }

    @Test fun delayedReportsReadTheCurrentTrackAndNeverRestoreRemovedPlayers() {
        var current: PlaybackCard? = song
        var active = listOf(TIDAL)
        fun refresh() = active.currentPlayback({ it }) { _, _ -> current }?.card

        assertEquals(song, refresh())
        val delayed = ::refresh
        current = song.copy(title = "Spring", positionS = 0)
        assertEquals("Spring", refresh()?.title)
        current = song.copy(title = "Summer", positionS = 1)
        assertEquals(current, delayed())
        current = null
        assertNull(delayed())
        current = song
        active = emptyList()
        assertNull(delayed())
    }

    @Test fun aBrokenSessionCannotHideAHealthyPlayer() {
        val players = listOf("gone", "malformed", TIDAL, "other")
        val best = players.currentPlayback({ if (it == "gone") throw IllegalStateException() else it }) { player, tidal ->
            if (player == "malformed") throw ClassCastException()
            song.copy(playing = !tidal)
        }
        assertEquals("other", best?.player)
        assertEquals(song, best?.card)
    }
}
