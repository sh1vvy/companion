package com.sh1vvy.companion.cards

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
}
