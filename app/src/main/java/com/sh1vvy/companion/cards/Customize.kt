package com.sh1vvy.companion.cards

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.sh1vvy.companion.BuildConfig
import com.sh1vvy.companion.InstrumentSans
import com.sh1vvy.companion.R
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What appears when swiping, and how the clock reads. Plain words on black, gathered into a few quiet groups, a soft
 * switch per line. Lying down it splits into two columns, so most of it is in view without scrolling. Stateless.
 *
 * @param h24 the clock as it reads now, the phone's setting until chosen here
 * @param onTouch any touch, so it stays open while used
 */
@Composable
fun Customize(
    prefs: CardPrefs,
    h24: Boolean,
    onChange: (CardPrefs) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    onTouch: () -> Unit = {},
    musicAccess: Boolean = false,
    onMusicSettings: () -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
) {
    val title = stringResource(R.string.customize)
    BoxWithConstraints(
        modifier.fillMaxSize().background(Color.Black).semantics { paneTitle = title }
            // Swallows touches meant for the screen underneath.
            .pointerInput(Unit) { detectTapGestures(onPress = { onTouch() }) },
        contentAlignment = Alignment.TopCenter,
    ) {
        val wide = maxWidth >= TWO_COLUMNS
        val cards = @Composable { CardsGroup(prefs, onChange) }
        val music = @Composable { MusicGroup(prefs, musicAccess, onChange, onMusicSettings) }
        val standby = @Composable { StandbyGroup(prefs, h24, onChange) }
        val calls = @Composable { CallsGroup(prefs, onChange) }
        val display = @Composable {
            Spacer(Modifier.padding(top = 20.dp, bottom = 6.dp).fillMaxWidth().height(1.dp).background(Rule))
            BasicText(stringResource(R.string.room_note), Modifier.padding(bottom = 8.dp), style = Note)
            Switch(stringResource(R.string.customize_room_light), prefs.roomLight) { onChange(prefs.copy(roomLight = it)) }
            Switch(stringResource(R.string.customize_proximity), prefs.proximity) { onChange(prefs.copy(proximity = it)) }
            Switch(stringResource(R.string.customize_motion), prefs.motion) { onChange(prefs.copy(motion = it)) }
            BasicText(stringResource(R.string.care_note), Modifier.padding(top = 18.dp, bottom = 8.dp), style = Note)
            Switch(stringResource(R.string.customize_shift_clock), prefs.shiftClock) { onChange(prefs.copy(shiftClock = it)) }
            Switch(stringResource(R.string.customize_micro_dim), prefs.microDim) { onChange(prefs.copy(microDim = it)) }
            Switch(stringResource(R.string.customize_idle_dim), prefs.idleDim) { onChange(prefs.copy(idleDim = it)) }
        }
        val journal = @Composable {
            Spacer(Modifier.padding(top = 20.dp, bottom = 6.dp).fillMaxWidth().height(1.dp).background(Rule))
            BasicText(stringResource(R.string.customize_journal), Modifier.padding(top = 12.dp), style = Body.copy(color = Low))
            Switch(stringResource(R.string.customize_evening), prefs.eveningPrompt) { onChange(prefs.copy(eveningPrompt = it)) }
            BasicText(stringResource(R.string.customize_evening_about), style = Note)
            Switch(stringResource(R.string.customize_muse_journal), prefs.museJournal, Modifier.padding(top = 10.dp)) {
                onChange(prefs.copy(museJournal = it))
            }
            BasicText(stringResource(R.string.customize_muse_journal_about), style = Note)
        }
        val wind = @Composable {
            Spacer(Modifier.padding(top = 20.dp, bottom = 6.dp).fillMaxWidth().height(1.dp).background(Rule))
            Switch(stringResource(R.string.customize_wind_down, spokenTime(dawn, h24)), prefs.windDown) {
                onChange(prefs.copy(windDown = it))
            }
            if (prefs.windDown) {
                val largeText = LocalDensity.current.fontScale > LARGE_TEXT_SCALE
                Column(
                    Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(if (largeText) 6.dp else 0.dp),
                ) {
                    CardPrefs.Bedtimes.chunked(if (largeText) 2 else 4).forEach { times ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            times.forEach { time ->
                                val on = time == prefs.bedtime
                                Box(
                                    Modifier.weight(1f).heightIn(min = 48.dp)
                                        .background(if (on) Chosen else Color.Black, PillShape)
                                        .selectable(on, role = Role.RadioButton) { onChange(prefs.copy(bedtime = time)) }
                                        .then(if (largeText) Modifier.padding(horizontal = 8.dp, vertical = 4.dp) else Modifier),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(spokenTime(time, h24, tight = true),
                                        style = Body.copy(
                                            fontSize = 14.sp,
                                            color = if (on) ChosenInk else Low,
                                            textAlign = if (largeText) TextAlign.Center else TextAlign.Unspecified,
                                        ))
                                }
                            }
                        }
                    }
                }
                Switch(stringResource(R.string.customize_private_briefs), prefs.privateBriefs) {
                    onChange(prefs.copy(privateBriefs = it))
                }
                BasicText(stringResource(R.string.customize_private_briefs_about), style = Note)
            }
        }
        val night = @Composable {
            BasicText(stringResource(R.string.customize_night), Modifier.padding(top = 28.dp), style = Note)
        }
        Column(
            Modifier.widthIn(max = if (wide) 860.dp else 460.dp).fillMaxWidth().verticalScroll(scrollState)
                .padding(horizontal = if (wide) 40.dp else 28.dp, vertical = if (wide) 28.dp else 40.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(title, Modifier.weight(1f).semantics { heading() }, style = Title)
                Box(
                    Modifier.padding(start = 16.dp).heightIn(min = 48.dp).border(1.dp, Border, RoundedCornerShape(50))
                        .pressable(null, onClick = onDone).padding(horizontal = 22.dp, vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) { BasicText(stringResource(R.string.done), style = Small.copy(color = Light)) }
            }
            BasicText(stringResource(R.string.customize_about), Modifier.padding(top = 6.dp), style = Note)
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(56.dp)) {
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
private fun CardsGroup(prefs: CardPrefs, onChange: (CardPrefs) -> Unit) = Group(stringResource(R.string.customize_cards)) {
    CardKind.entries.forEach { kind ->
        Switch(stringResource(kind.label), kind in prefs.shown) { on ->
            onChange(prefs.copy(
                shown = if (on) prefs.shown + kind else prefs.shown - kind,
                liveMusic = prefs.liveMusic && (kind != CardKind.Playback || on),
            ))
        }
        if (kind == CardKind.Weather && kind in prefs.shown) {
            Choices(City.entries, prefs.weatherCity, { it.name }, Modifier.padding(bottom = 6.dp)) {
                onChange(prefs.copy(weatherCity = it))
            }
        }
    }
}

@Composable
private fun MusicGroup(
    prefs: CardPrefs, musicAccess: Boolean, onChange: (CardPrefs) -> Unit, onMusicSettings: () -> Unit,
) = Group(stringResource(R.string.card_music)) {
    Switch(stringResource(R.string.live_music), prefs.liveMusic) { on ->
        onChange(prefs.copy(liveMusic = on, shown = if (on) prefs.shown + CardKind.Playback else prefs.shown))
    }
    BasicText(stringResource(R.string.music_privacy), style = Note)
    if (prefs.liveMusic || musicAccess) {
        BasicText(
            stringResource(if (musicAccess) R.string.music_manage else R.string.music_allow),
            Modifier.padding(top = 4.dp).heightIn(min = 48.dp).pressable(null, onClick = onMusicSettings).padding(vertical = 12.dp),
            style = Body.copy(color = Chosen),
        )
    }
}

@Composable
private fun StandbyGroup(prefs: CardPrefs, h24: Boolean, onChange: (CardPrefs) -> Unit) =
    Group(stringResource(R.string.standby)) {
        Switch(stringResource(R.string.customize_24h), h24) { onChange(prefs.copy(clock24 = it)) }
        Switch(stringResource(R.string.customize_alarm), prefs.showAlarm) { onChange(prefs.copy(showAlarm = it)) }
        BasicText(stringResource(R.string.customize_recede), Modifier.padding(top = 12.dp, bottom = 12.dp), style = Body)
        Choices(CardPrefs.RecedeChoices, prefs.recedeAfterS, { s ->
            if (s < 60) pluralStringResource(R.plurals.seconds, s, s) else pluralStringResource(R.plurals.minutes, s / 60, s / 60)
        }) { onChange(prefs.copy(recedeAfterS = it)) }
    }

@Composable
private fun CallsGroup(prefs: CardPrefs, onChange: (CardPrefs) -> Unit) = Group(stringResource(R.string.customize_ring)) {
    Choices(RingAlert.entries, prefs.ringAlert, { alert ->
        stringResource(when (alert) {
            RingAlert.Sound -> R.string.ring_sound
            RingAlert.Vibrate -> R.string.ring_vibrate
            RingAlert.Silent -> R.string.ring_silent
        })
    }, Modifier.padding(top = 4.dp, bottom = 6.dp)) { onChange(prefs.copy(ringAlert = it)) }
    Switch(stringResource(R.string.customize_ring_away), prefs.ringAway) { onChange(prefs.copy(ringAway = it)) }
    BasicText(stringResource(R.string.customize_ring_away_about), style = Note)
}

/** A few related lines under a small, quiet heading. */
@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = GROUP_GAP)) {
        BasicText(title.uppercase(), Modifier.padding(bottom = 6.dp).semantics { heading() }, style = Heading)
        content()
    }
}

/** One of a few, side by side: the chosen one filled, the rest outlined. Stacks when large text would clip 3+ pills. */
@Composable
private fun <T> Choices(
    options: List<T>, chosen: T, label: @Composable (T) -> String, modifier: Modifier = Modifier, onChoose: (T) -> Unit,
) {
    val stack = LocalDensity.current.fontScale > LARGE_TEXT_SCALE && options.size > 2
    val pill: @Composable (T, Modifier) -> Unit = { option, itemModifier ->
        val on = option == chosen
        val fill by animateColorAsState(if (on) Chosen else Color.Black, tween(EASE_MS), label = "fill")
        val edge by animateColorAsState(if (on) Chosen else Border, tween(EASE_MS), label = "edge")
        val ink by animateColorAsState(if (on) ChosenInk else Low, tween(EASE_MS), label = "ink")
        Box(
            itemModifier.heightIn(min = 48.dp)
                .background(fill, PillShape)
                .border(1.dp, edge, PillShape)
                .selectable(on, remember { MutableInteractionSource() }, null, role = Role.RadioButton) { onChoose(option) }
                .then(if (stack) Modifier.padding(horizontal = 8.dp, vertical = 4.dp) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                label(option),
                style = Small.copy(color = ink, textAlign = if (stack) TextAlign.Center else TextAlign.Unspecified),
            )
        }
    }
    if (stack) {
        Column(modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option -> pill(option, Modifier.fillMaxWidth()) }
        }
    } else {
        Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            options.forEach { option -> pill(option, Modifier.weight(1f)) }
        }
    }
}

/** A line of words with a soft switch at its end; the whole line toggles, and the knob glides across. */
@Composable
private fun Switch(label: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val at by animateFloatAsState(if (on) 1f else 0f, tween(EASE_MS), label = "knob")
    val track by animateColorAsState(if (on) Chosen else Track, tween(EASE_MS), label = "track")
    val knob by animateColorAsState(if (on) ChosenInk else Knob, tween(EASE_MS), label = "knobInk")
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp)
            .toggleable(on, remember { MutableInteractionSource() }, null, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, Modifier.weight(1f).padding(end = 16.dp), style = Body)
        Box(Modifier.size(SWITCH_W, SWITCH_H).background(track, RoundedCornerShape(50)), contentAlignment = Alignment.CenterStart) {
            Box(
                Modifier.offset { IntOffset((KNOB_INSET + (SWITCH_W - KNOB - KNOB_INSET * 2) * at).roundToPx(), 0) }.size(KNOB)
                    .background(knob, CircleShape),
            )
        }
    }
}

private val TWO_COLUMNS = 700.dp
private val GROUP_GAP = 26.dp
private val PillShape = RoundedCornerShape(24.dp)
private const val LARGE_TEXT_SCALE = 1.2f
private val SWITCH_W = 46.dp
private val SWITCH_H = 26.dp
private val KNOB = 18.dp
private val KNOB_INSET: Dp = 4.dp
private const val EASE_MS = 180

private val Title = TextStyle(color = Light, fontFamily = InstrumentSans, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.03).em)
private val Heading = TextStyle(color = Gold, fontFamily = InstrumentSans, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.08.em)
private val Body = TextStyle(color = Light, fontFamily = InstrumentSans, fontSize = 18.sp, lineHeight = 24.sp)
private val Small = TextStyle(color = Low, fontFamily = InstrumentSans, fontSize = 15.sp, lineHeight = 20.sp)
private val Note = TextStyle(color = Low, fontFamily = InstrumentSans, fontSize = 15.sp, lineHeight = 22.sp)
// Outlines a choice clearly enough to find at a glance, without glowing on the black.
private val Border = Color(0xFF5E5245)
private val Rule = Color(0xFF332A22)
private val Track = Color(0xFF2A241F)
private val Knob = Color(0xFF8A7D6F)
private val Chosen = Color(0xFFEDBF88)
private val ChosenInk = Color(0xFF1A120A)

internal fun githubUpdatesEnabled(values: Map<String, *>) = values["github"] == true

@Composable
private fun UpdateCard() {
    val context = LocalContext.current
    val settings = remember { context.getSharedPreferences("updates", 0) }
    var enabled by remember { mutableStateOf(githubUpdatesEnabled(settings.all.orEmpty())) }
    Spacer(Modifier.padding(vertical = 18.dp).fillMaxWidth().height(1.dp).background(Rule))
    BasicText(stringResource(R.string.update_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), style = Body)
    Switch(stringResource(R.string.customize_updates), enabled) {
        enabled = it
        settings.edit { putBoolean("github", it) }
    }
    BasicText(stringResource(R.string.customize_updates_about), style = Note)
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
    ReleaseCard(release?.tag, message?.let { stringResource(it) }.orEmpty(), downloading, ready != null) {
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
internal fun ReleaseCard(tag: String?, message: String, downloading: Boolean, ready: Boolean, onTap: () -> Unit) {
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().border(1.dp, Border, RoundedCornerShape(18.dp)).padding(16.dp)) {
        if (tag != null) {
            BasicText(stringResource(R.string.update_available, tag), style = Body)
            if (!downloading) {
                BasicText(
                    stringResource(if (!ready) R.string.update_download else R.string.update_install),
                    Modifier.heightIn(min = 48.dp).pressable(null, onClick = onTap).padding(vertical = 12.dp), style = Body.copy(color = Chosen),
                )
            }
        }
        if (message.isNotEmpty()) BasicText(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Note)
    }
}
