package com.sh1vvy.companion.cards

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sh1vvy.companion.R

// Android uses this component to authorize MediaSessionManager. No notification content is requested or read.
class PlaybackListener : NotificationListenerService()

internal const val LOCAL_PLAYBACK = "local-playback"
internal const val TIDAL = "com.aspiro.tidal"

internal val CardPrefs.followPlayback get() = liveMusic && CardKind.Playback in shown

internal fun showDuringTalk(
    playing: Boolean, talking: Boolean, showing: String?, customizing: Boolean, offered: Boolean = false,
) = playing && talking && !offered && showing == null && !customizing

/** Android orders sessions by priority. Prefer a playing player, then TIDAL within the same state. */
internal fun <T> List<T>.preferredPlayer(playing: (T) -> Boolean, tidal: (T) -> Boolean): T? =
    maxWithOrNull(compareBy<T>(playing).thenBy(tidal))

data class Controls(val previous: Boolean, val toggle: Boolean, val next: Boolean, val seek: Boolean)

internal fun controls(actions: Long, playing: Boolean, length: Int): Controls {
    fun has(flag: Long) = actions and flag != 0L
    return Controls(
        has(PlaybackState.ACTION_SKIP_TO_PREVIOUS),
        has(PlaybackState.ACTION_PLAY_PAUSE) || has(if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY),
        has(PlaybackState.ACTION_SKIP_TO_NEXT),
        length > 0 && has(PlaybackState.ACTION_SEEK_TO),
    )
}

internal sealed interface TransportRequest {
    data object Play : TransportRequest
    data object Pause : TransportRequest
    data object Next : TransportRequest
    data object Previous : TransportRequest
    data class Seek(val ms: Long) : TransportRequest
}

internal fun PlaybackCard.request(action: CardAction): TransportRequest? {
    if (id != LOCAL_PLAYBACK) return null
    return when {
        action == CardAction.PlayPause && controls.toggle ->
            if (playing) TransportRequest.Pause else TransportRequest.Play
        action == CardAction.Next && controls.next -> TransportRequest.Next
        action == CardAction.Previous && controls.previous -> TransportRequest.Previous
        action is CardAction.Seek && controls.seek && lengthS > 0 ->
            TransportRequest.Seek(action.toS.coerceIn(0, lengthS) * 1000L)
        else -> null
    }
}

// A seek or skip can briefly leave PLAYING. Keep the card in place with the clock stopped.
internal fun playbackRate(state: Int, speed: Float): Float? = when (state) {
    PlaybackState.STATE_PLAYING -> speed.takeIf { it.isFinite() } ?: 1f
    PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_SKIPPING_TO_NEXT,
    PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> 0f
    else -> null
}

internal fun playbackLabels(read: (String) -> CharSequence?): Pair<String, String>? {
    fun text(key: String): String? {
        val raw = try {
            read(key)?.toString() ?: return null
        } catch (_: ClassCastException) {
            return null
        }
        // Invisible padding must not consume the whole label and leave just a clipping ellipsis.
        // Keep joiners inside readable text.
        val label = raw.trimStart { it.isWhitespace() || it.isISOControl() || it.category == CharCategory.FORMAT }
        return cardText(label).ifEmpty { null }
    }
    val title = text(MediaMetadata.METADATA_KEY_TITLE) ?: text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: return null
    val artist = text(MediaMetadata.METADATA_KEY_ARTIST) ?: text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        ?: text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
    return title to artist
}

internal fun playbackSeconds(ms: Long) = (ms / 1000).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

internal data class PlayerCard<T>(val player: T, val card: PlaybackCard, val tidal: Boolean)

// Callbacks are invalidations only. Re-read the current sessions even for a delayed report.
internal fun <T> List<T>.currentPlayback(packageOf: (T) -> String, read: (T, Boolean) -> PlaybackCard?) =
    mapNotNull { player ->
        runCatching {
            val tidal = packageOf(player) == TIDAL
            read(player, tidal)?.let { PlayerCard(player, it, tidal) }
        }.getOrNull()
    }.preferredPlayer({ it.card.playing }, { it.tidal })

private fun MediaController.readCard(service: String): PlaybackCard? {
    val state = playbackState ?: return null
    val rate = playbackRate(state.state, state.playbackSpeed) ?: return null
    val playing = state.state != PlaybackState.STATE_PAUSED
    val meta = metadata ?: return null
    val (title, artist) = playbackLabels(meta::getText) ?: return null
    val length = playbackSeconds(meta.getLong(MediaMetadata.METADATA_KEY_DURATION))
    return PlaybackCard(
        LOCAL_PLAYBACK, title, artist, length, playbackSeconds(state.position),
        state.lastPositionUpdateTime.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(), playing,
        service,
        controls(state.actions, playing, length), rate,
    )
}

/** Owned by the resumed screen. A late tap can never be redirected to another session. */
internal class Playback(private val context: Context) {
    private val component = ComponentName(context, PlaybackListener::class.java)
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    var granted by mutableStateOf(false)
        private set
    var card by mutableStateOf<PlaybackCard?>(null)
        private set
    private var generation = 0L
    private var selected: MediaController? = null
    private var watching = false
    private var players = emptyList<MediaController>()
    private val changes = MediaSessionManager.OnActiveSessionsChangedListener { if (watching) refresh() }
    private val reports = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = update()
        override fun onPlaybackStateChanged(state: PlaybackState?) = update()
        override fun onSessionDestroyed() { if (watching) refresh() }
    }

    fun settings() {
        runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }

    // Before API 27 the check doesn't exist and runCatching already answered false; say so where lint can see it.
    private fun authorized() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && runCatching {
        context.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(component) == true
    }.getOrDefault(false)

    fun start(enabled: Boolean) {
        granted = authorized()
        if (!enabled || !granted || manager == null) return
        watching = true
        runCatching {
            manager.addOnActiveSessionsChangedListener(changes, component)
            refresh()
        }.onFailure { stop() }
    }

    private fun refresh() {
        runCatching {
            val active = manager?.getActiveSessions(component).orEmpty()
            players.forEach { it.unregisterCallback(reports) }
            players = active
            players.forEach { it.registerCallback(reports) }
            update()
        }.onFailure { stop(); granted = authorized() }
    }

    private fun update() {
        if (!watching) return
        if (!authorized()) {
            granted = false
            stop()
            return
        }
        val fallbackService = context.getString(R.string.card_music)
        val best = players.currentPlayback({ it.packageName }) { player, tidal ->
            player.readCard(if (tidal) "TIDAL" else fallbackService)
        }
        if (selected?.sessionToken != best?.player?.sessionToken) generation++
        selected = best?.player
        card = best?.card?.copy(sessionGeneration = generation)
    }

    fun act(displayed: PlaybackCard, action: CardAction) {
        val player = selected ?: return
        if (displayed !== card || !authorized()) return
        val request = displayed.request(action) ?: return
        runCatching {
            val remote = player.transportControls
            when (request) {
                TransportRequest.Play -> remote.play()
                TransportRequest.Pause -> remote.pause()
                TransportRequest.Next -> remote.skipToNext()
                TransportRequest.Previous -> remote.skipToPrevious()
                is TransportRequest.Seek -> remote.seekTo(request.ms)
            }
        }.onFailure { refresh() }
    }

    fun stop() {
        if (!watching) return
        watching = false
        runCatching { manager?.removeOnActiveSessionsChangedListener(changes) }
        players.forEach { runCatching { it.unregisterCallback(reports) } }
        players = emptyList()
        selected = null
        card = null
    }
}

@Composable
internal fun rememberPlayback(prefs: CardPrefs): Playback {
    val context = LocalContext.current
    val playback = remember(context) { Playback(context) }
    LifecycleResumeEffect(playback, prefs.followPlayback) {
        playback.start(prefs.followPlayback)
        onPauseOrDispose { playback.stop() }
    }
    return playback
}
