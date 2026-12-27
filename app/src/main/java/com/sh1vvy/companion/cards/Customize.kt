package com.sh1vvy.companion.cards

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.sh1vvy.companion.BuildConfig
import com.sh1vvy.companion.R
import com.sh1vvy.companion.clocks.ClockFace
import com.sh1vvy.companion.clocks.ClockGallery
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What appears when swiping, and how the clock reads. Material 3 Expressive on true black: each group is one
 * extra-large tonal container of list items with M3 switches, choices are connected button groups that morph round
 * when chosen. Lying down it splits into two columns, so most of it is in view without scrolling. Stateless.
 *
 * @param h24 the clock as it reads now, the phone's setting until chosen here
 * @param onTouch any touch, so it stays open while used
 */
@Composable
fun Customize(
    prefs: CardPrefs,
    h24: Boolean,
    onChange: (CardPrefs.() -> CardPrefs) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onTouch: () -> Unit = {},
    musicAccess: Boolean = false,
    onMusicSettings: () -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
) {
    val title = stringResource(R.string.customize)
    BoxWithConstraints(
        modifier.fillMaxSize().background(Roles.Surface).semantics { paneTitle = title }
            // Swallows touches meant for the screen underneath.
            .pointerInput(Unit) { detectTapGestures(onPress = { onTouch() }) },
        contentAlignment = Alignment.TopCenter,
    ) {
        val wide = maxWidth >= TWO_COLUMNS
        val cards = @Composable { CardsGroup(prefs, onChange) }
        val music = @Composable { MusicGroup(prefs, musicAccess, onChange, onMusicSettings) }
        val standby = @Composable { StandbyGroup(prefs, h24, onChange) }
        val calls = @Composable { CallsGroup(prefs, onChange) }
        val display = @Composable { DisplayGroup(prefs, onChange) }
        val journal = @Composable { JournalGroup(prefs, onChange) }
        val wind = @Composable { WindDownGroup(prefs, h24, onChange) }
        val night = @Composable {
            BasicText(stringResource(R.string.customize_night), Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp), style = M3Type.Supporting)
        }
        Column(
            Modifier.widthIn(max = if (wide) 900.dp else 480.dp).fillMaxWidth().verticalScroll(scrollState)
                .padding(horizontal = if (wide) 32.dp else 16.dp, vertical = if (wide) 28.dp else 36.dp),
        ) {
            Row(Modifier.padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(title, Modifier.weight(1f).semantics { heading() }, style = M3Type.HeadlineEmphasized)
                M3Button(stringResource(R.string.done), ButtonKind.Tonal, Modifier.padding(start = 16.dp), onClick = onDone)
            }
            BasicText(stringResource(R.string.customize_about), Modifier.padding(start = 20.dp, top = 4.dp), style = M3Type.Supporting)
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f).semantics { isTraversalGroup = true }) { cards(); music(); display(); wind() }
                    Column(Modifier.weight(1f).semantics { isTraversalGroup = true }) { standby(); calls(); journal(); UpdateCard(); night() }
                }
            } else {
                cards(); music(); standby(); display(); calls(); journal(); wind(); UpdateCard(); night()
            }
        }
    }
}

@Composable
private fun CardsGroup(prefs: CardPrefs, onChange: (CardPrefs.() -> CardPrefs) -> Unit) = Section(stringResource(R.string.customize_cards)) {
    CardKind.entries.forEach { kind ->
        SwitchItem(stringResource(kind.label), kind in prefs.shown) {
            onChange { toggleCard(kind) }
        }
        if (kind == CardKind.Weather && kind in prefs.shown) {
            ConnectedChoices(City.entries, prefs.weatherCity, { it.name }, Modifier.padding(bottom = 8.dp)) {
                onChange { copy(weatherCity = it) }
            }
        }
    }
}

@Composable
private fun MusicGroup(
    prefs: CardPrefs, musicAccess: Boolean, onChange: (CardPrefs.() -> CardPrefs) -> Unit, onMusicSettings: () -> Unit,
) = Section(stringResource(R.string.card_music)) {
    SwitchItem(stringResource(R.string.live_music), prefs.liveMusic, supporting = stringResource(R.string.music_privacy)) {
        onChange { toggleLiveMusic() }
    }
    if (prefs.liveMusic || musicAccess) {
        M3Button(
            stringResource(if (musicAccess) R.string.music_manage else R.string.music_allow), ButtonKind.Tonal,
            Modifier.padding(top = 4.dp, bottom = 12.dp), onClick = onMusicSettings,
        )
    }
}

@Composable
private fun StandbyGroup(prefs: CardPrefs, h24: Boolean, onChange: (CardPrefs.() -> CardPrefs) -> Unit) =
    Section(stringResource(R.string.standby)) {
        SwitchItem(stringResource(R.string.customize_24h), h24) { onChange { copy(clock24 = !(clock24 ?: h24)) } }
        SwitchItem(stringResource(R.string.customize_alarm), prefs.showAlarm) { onChange { copy(showAlarm = !showAlarm) } }
        ClockFaceChoices(prefs.clockFace) { face -> onChange { copy(clockFace = face) } }
        BasicText(stringResource(R.string.customize_recede), Modifier.padding(top = 12.dp, bottom = 12.dp), style = M3Type.BodyLarge)
        ConnectedChoices(CardPrefs.RecedeChoices, prefs.recedeAfterS, { s ->
            if (s < 60) pluralStringResource(R.plurals.seconds, s, s) else pluralStringResource(R.plurals.minutes, s / 60, s / 60)
        }, Modifier.padding(bottom = 12.dp)) { onChange { copy(recedeAfterS = it) } }
    }

/** Hearth (the usual clock) or a face from the gallery, in two connected rows so each name keeps its room. */
@Composable
private fun ClockFaceChoices(chosen: ClockFace?, onChoose: (ClockFace?) -> Unit) {
    BasicText(stringResource(R.string.customize_clock_face), Modifier.padding(top = 12.dp), style = M3Type.BodyLarge)
    BasicText(
        stringResource(R.string.customize_clock_face_about), Modifier.padding(top = 2.dp, bottom = 12.dp),
        style = M3Type.Supporting,
    )
    val options = listOf<ClockFace?>(null) + ClockGallery
    val hearth = stringResource(R.string.clock_hearth)
    for (row in options.chunked(4)) {
        ConnectedChoices(row, chosen, { it?.label ?: hearth }, Modifier.padding(bottom = 8.dp), onChoose)
    }
}

@Composable
private fun CallsGroup(prefs: CardPrefs, onChange: (CardPrefs.() -> CardPrefs) -> Unit) = Section(stringResource(R.string.customize_ring)) {
    ConnectedChoices(RingAlert.entries, prefs.ringAlert, { alert ->
        stringResource(when (alert) {
            RingAlert.Sound -> R.string.ring_sound
            RingAlert.Vibrate -> R.string.ring_vibrate
            RingAlert.Silent -> R.string.ring_silent
        })
    }, Modifier.padding(top = 12.dp, bottom = 4.dp)) { onChange { copy(ringAlert = it) } }
    SwitchItem(
        stringResource(R.string.customize_ring_away), prefs.ringAway, supporting = stringResource(R.string.customize_ring_away_about),
    ) { onChange { copy(ringAway = !ringAway) } }
}

@Composable
private fun DisplayGroup(prefs: CardPrefs, onChange: (CardPrefs.() -> CardPrefs) -> Unit) = Section(null) {
    BasicText(stringResource(R.string.room_note), Modifier.padding(top = 12.dp, bottom = 4.dp), style = M3Type.Supporting)
    SwitchItem(stringResource(R.string.customize_room_light), prefs.roomLight) { onChange { copy(roomLight = !roomLight) } }
    SwitchItem(stringResource(R.string.customize_proximity), prefs.proximity) { onChange { copy(proximity = !proximity) } }
    SwitchItem(stringResource(R.string.customize_motion), prefs.motion) { onChange { copy(motion = !motion) } }
    ItemDivider()
    BasicText(stringResource(R.string.care_note), Modifier.padding(top = 8.dp).semantics { heading() }, style = M3Type.LabelEmphasized)
    SwitchItem(stringResource(R.string.customize_shift_clock), prefs.shiftClock) { onChange { copy(shiftClock = !shiftClock) } }
    SwitchItem(stringResource(R.string.customize_micro_dim), prefs.microDim) { onChange { copy(microDim = !microDim) } }
    SwitchItem(stringResource(R.string.customize_idle_dim), prefs.idleDim) { onChange { copy(idleDim = !idleDim) } }
}

@Composable
private fun JournalGroup(prefs: CardPrefs, onChange: (CardPrefs.() -> CardPrefs) -> Unit) = Section(stringResource(R.string.customize_journal)) {
    SwitchItem(
        stringResource(R.string.customize_evening), prefs.eveningPrompt, supporting = stringResource(R.string.customize_evening_about),
    ) { onChange { copy(eveningPrompt = !eveningPrompt) } }
    SwitchItem(
        stringResource(R.string.customize_muse_journal), prefs.museJournal, supporting = stringResource(R.string.customize_muse_journal_about),
    ) { onChange { copy(museJournal = !museJournal) } }
}

@Composable
private fun WindDownGroup(prefs: CardPrefs, h24: Boolean, onChange: (CardPrefs.() -> CardPrefs) -> Unit) = Section(null) {
    SwitchItem(stringResource(R.string.customize_wind_down, spokenTime(dawn, h24)), prefs.windDown) {
        onChange { copy(windDown = !windDown) }
    }
    if (prefs.windDown) {
        val large = largeText()
        Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // One connected group per row of times; a row is its own radio group, the choice spans them all.
            CardPrefs.Bedtimes.chunked(if (large) 2 else 4).forEach { times ->
                ConnectedChoices(times, prefs.bedtime, { spokenTime(it, h24, tight = true) }) { time ->
                    onChange { copy(bedtime = time) }
                }
            }
        }
        SwitchItem(
            stringResource(R.string.customize_private_briefs), prefs.privateBriefs,
            supporting = stringResource(R.string.customize_private_briefs_about),
        ) { onChange { copy(privateBriefs = !privateBriefs) } }
    }
}

private val TWO_COLUMNS = 700.dp

internal fun githubUpdatesEnabled(values: Map<String, *>) = values["github"] == true

@Composable
private fun UpdateCard() {
    val context = LocalContext.current
    val settings = remember { context.getSharedPreferences("updates", 0) }
    var enabled by remember { mutableStateOf(githubUpdatesEnabled(settings.all.orEmpty())) }
    Section(null) { UpdateItems(context, settings, enabled) { enabled = it } }
}

@Composable
private fun UpdateItems(
    context: android.content.Context, settings: android.content.SharedPreferences, enabled: Boolean, onEnabled: (Boolean) -> Unit,
) {
    BasicText(
        stringResource(R.string.update_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
        Modifier.padding(top = 12.dp), style = M3Type.Supporting,
    )
    SwitchItem(stringResource(R.string.customize_updates), enabled, supporting = stringResource(R.string.customize_updates_about)) {
        onEnabled(it)
        settings.edit { putBoolean("github", it) }
    }
    if (!enabled) return

    var release by remember { mutableStateOf<Update?>(null) }
    var apk by remember { mutableStateOf<File?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(R.string.update_checking) }
    LaunchedEffect(downloading) {
        try {
            val update = release
            if (update == null) {
                val (found, cached) = withContext(Dispatchers.IO) {
                    val found = latest()
                    found to found?.let { cachedUpdate(context, it) }
                }
                release = found
                apk = cached
                message = when {
                    found == null -> R.string.update_none
                    cached != null -> R.string.update_install_hint
                    else -> null
                }
            } else if (downloading) {
                apk = withContext(Dispatchers.IO) { download(context, update) }
                message = R.string.update_install_hint
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = if (downloading) R.string.update_download_failed else R.string.update_check_failed
        } finally {
            downloading = false
        }
    }
    val ready = apk
    ReleaseCard(release?.tag, message?.let { stringResource(it) }.orEmpty(), downloading, ready != null, checking = message == R.string.update_checking) {
        if (ready == null) {
            message = R.string.update_downloading
            downloading = true
        } else {
            try {
                openInstaller(context, ready)
            } catch (_: Exception) {
                apk = null
                message = R.string.update_install_failed
            }
        }
    }
}

@Composable
internal fun ReleaseCard(tag: String?, message: String, downloading: Boolean, ready: Boolean, checking: Boolean = false, onTap: () -> Unit) {
    Column(
        Modifier.padding(top = 4.dp, bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(Shapes.LargeIncreased))
            .background(Roles.SurfaceContainerHigh).padding(16.dp),
    ) {
        if (tag != null) {
            BasicText(stringResource(R.string.update_available, tag), style = M3Type.BodyLarge)
            if (!downloading) {
                M3Button(
                    stringResource(if (!ready) R.string.update_download else R.string.update_install), ButtonKind.Filled,
                    Modifier.padding(top = 12.dp), onClick = onTap,
                )
            }
        }
        if (checking || downloading) UpdateProgress()
        if (message.isNotEmpty()) {
            BasicText(message, Modifier.padding(top = if (tag != null) 8.dp else 0.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = M3Type.Supporting)
        }
    }
}

@Composable
private fun UpdateProgress() {
    val motion = rememberInfiniteTransition(label = "Update")
    val phase by motion.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "Update progress",
    )
    Canvas(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(6.dp).progressSemantics()) {
        val r = size.height / 2
        val span = (size.width - 2 * r).coerceAtLeast(0f)
        val start = r + phase * span * 0.7f
        val end = start + span * 0.3f
        val gap = size.height + 4.dp.toPx()
        fun segment(a: Float, b: Float, active: Boolean = false) {
            if (b > a) drawLine(if (active) Roles.Primary else Roles.OutlineVariant,
                Offset(a, r), Offset(b, r), size.height, StrokeCap.Round)
        }
        segment(r, start - gap)
        segment(start, end, true)
        segment(end + gap, r + span)
    }
}
