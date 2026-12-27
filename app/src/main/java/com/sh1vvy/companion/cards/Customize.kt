package com.sh1vvy.companion.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.sh1vvy.companion.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.core.content.edit
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sh1vvy.companion.InstrumentSans
import com.sh1vvy.companion.R

/**
 * What appears when swiping, and how the clock reads. Plain words on black, a quiet switch per line. Stateless.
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
) {
    Box(
        modifier.fillMaxSize().background(Color.Black)
            // Swallows touches meant for the screen underneath.
            .pointerInput(Unit) { detectTapGestures(onPress = { onTouch() }) },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 40.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(stringResource(R.string.customize), Modifier.weight(1f), style = Title)
                Box(
                    Modifier.heightIn(min = 48.dp).border(1.dp, Border, RoundedCornerShape(50))
                        .pressable(null, onDone).padding(horizontal = 20.dp, vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) { BasicText(stringResource(R.string.done), style = Body.copy(fontSize = 15.sp)) }
            }
            BasicText(stringResource(R.string.customize_about), Modifier.padding(top = 14.dp, bottom = 10.dp), style = Note)
            CardKind.entries.forEach { kind ->
                Switch(stringResource(kind.label), kind in prefs.shown) { on ->
                    onChange(prefs.copy(
                        shown = if (on) prefs.shown + kind else prefs.shown - kind,
                        liveMusic = prefs.liveMusic && (kind != CardKind.Playback || on),
                    ))
                }
                if (kind == CardKind.Weather && kind in prefs.shown) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        City.entries.forEach { city ->
                            val selected = city == prefs.weatherCity
                            Box(
                                Modifier.weight(1f).heightIn(min = 48.dp)
                                    .background(if (selected) Chosen else Color.Black, RoundedCornerShape(50))
                                    .border(1.dp, if (selected) Chosen else Border, RoundedCornerShape(50))
                                    .selectable(selected, role = Role.RadioButton) { onChange(prefs.copy(weatherCity = city)) },
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(city.name, style = Body.copy(fontSize = 15.sp, color = if (selected) ChosenInk else Low))
                            }
                        }
                    }
                }
            }
            Switch(stringResource(R.string.live_music), prefs.liveMusic) { on ->
                onChange(prefs.copy(liveMusic = on, shown = if (on) prefs.shown + CardKind.Playback else prefs.shown))
            }
            BasicText(stringResource(R.string.music_privacy), style = Note)
            if (prefs.liveMusic || musicAccess) {
                BasicText(
                    stringResource(if (musicAccess) R.string.music_manage else R.string.music_allow),
                    Modifier.pressable(null, onMusicSettings).padding(vertical = 15.dp), style = Body,
                )
            }
            Spacer(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(1.dp).background(Rule))
            Switch(stringResource(R.string.customize_24h), h24) { onChange(prefs.copy(clock24 = it)) }
            Switch(stringResource(R.string.customize_alarm), prefs.showAlarm) { onChange(prefs.copy(showAlarm = it)) }
            BasicText(stringResource(R.string.customize_recede), Modifier.padding(top = 18.dp, bottom = 12.dp), style = Body)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CardPrefs.RecedeChoices.forEach { s ->
                    val on = prefs.recedeAfterS == s
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .background(if (on) Chosen else Color.Black, RoundedCornerShape(50))
                            .border(1.dp, if (on) Chosen else Border, RoundedCornerShape(50))
                            .selectable(on, role = Role.RadioButton) { onChange(prefs.copy(recedeAfterS = s)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            if (s < 60) pluralStringResource(R.plurals.seconds, s, s) else pluralStringResource(R.plurals.minutes, s / 60, s / 60),
                            style = Body.copy(fontSize = 15.sp, color = if (on) ChosenInk else Low),
                        )
                    }
                }
            }
            BasicText(stringResource(R.string.customize_ring), Modifier.padding(top = 18.dp, bottom = 12.dp), style = Body)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RingAlert.entries.forEach { alert ->
                    val on = prefs.ringAlert == alert
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp)
                            .background(if (on) Chosen else Color.Black, RoundedCornerShape(50))
                            .border(1.dp, if (on) Chosen else Border, RoundedCornerShape(50))
                            .selectable(on, role = Role.RadioButton) { onChange(prefs.copy(ringAlert = alert)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            stringResource(when (alert) {
                                RingAlert.Sound -> R.string.ring_sound
                                RingAlert.Vibrate -> R.string.ring_vibrate
                                RingAlert.Silent -> R.string.ring_silent
                            }),
                            style = Body.copy(fontSize = 15.sp, color = if (on) ChosenInk else Low),
                        )
                    }
                }
            }
            Switch(stringResource(R.string.customize_ring_away), prefs.ringAway, Modifier.padding(top = 10.dp)) {
                onChange(prefs.copy(ringAway = it))
            }
            BasicText(stringResource(R.string.customize_ring_away_about), style = Note)
            UpdateCard()
            BasicText(stringResource(R.string.customize_night), Modifier.padding(top = 26.dp), style = Note)
        }
    }
}

/** A line of words with a soft switch at its end; the whole line toggles. */
@Composable
private fun Switch(label: String, on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, Modifier.weight(1f), style = Body)
        Box(
            Modifier.size(46.dp, 26.dp).background(if (on) Chosen else Track, RoundedCornerShape(50)),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.padding(horizontal = 4.dp).size(18.dp).background(if (on) ChosenInk else Knob, CircleShape))
        }
    }
}

private val Title = TextStyle(color = Light, fontFamily = InstrumentSans, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.03).em)
private val Body = TextStyle(color = Light, fontFamily = InstrumentSans, fontSize = 18.sp, lineHeight = 24.sp)
private val Note = TextStyle(color = Low, fontFamily = InstrumentSans, fontSize = 15.sp, lineHeight = 22.sp)
private val Border = Color(0xFF413930)
private val Rule = Color(0xFF332A22)
private val Track = Color(0xFF2A241F)
private val Knob = Color(0xFF8A7D6F)
private val Chosen = Color(0xFFEDBF88)
private val ChosenInk = Color(0xFF1A120A)

@Composable
private fun UpdateCard() {
    val context = LocalContext.current
    val settings = remember { context.getSharedPreferences("updates", 0) }
    var enabled by remember { mutableStateOf(settings.getBoolean("github", false)) }
    Spacer(Modifier.padding(vertical = 18.dp).fillMaxWidth().height(1.dp).background(Rule))
    BasicText("Companion ${BuildConfig.VERSION_NAME} · Build ${BuildConfig.VERSION_CODE}", style = Body)
    Switch("Check GitHub for updates", enabled) {
        enabled = it
        settings.edit { putBoolean("github", it) }
    }
    BasicText("Checks when you open Customize. Downloads only when you tap.", style = Note)
    if (!enabled) return

    var release by remember { mutableStateOf<Update?>(null) }
    var apk by remember { mutableStateOf<File?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Checking for updates…") }
    val installHint = "If Android asks, allow installs from Companion, then return and tap Install again."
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
                    found == null -> "No newer release available."
                    cached != null -> installHint
                    else -> ""
                }
            } else if (downloading) {
                apk = withContext(Dispatchers.IO) { download(context, update) }
                message = installHint
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = if (downloading) "Couldn’t download or verify the update." else "Couldn’t check. Reopen Customize to retry."
        } finally {
            downloading = false
        }
    }
    val ready = apk
    ReleaseCard(release?.tag, message, downloading, ready != null) {
        if (ready == null) {
            message = "Downloading… Keep Customize open."
            downloading = true
        } else {
            try {
                openInstaller(context, ready)
            } catch (_: Exception) {
                apk = null
                message = "Couldn’t open the installer. Try downloading again."
            }
        }
    }
}

@Composable
internal fun ReleaseCard(tag: String?, message: String, downloading: Boolean, ready: Boolean, onTap: () -> Unit) {
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().border(1.dp, Border, RoundedCornerShape(18.dp)).padding(16.dp)) {
        if (tag != null) {
            BasicText("Companion $tag is available", style = Body)
            if (!downloading) {
                BasicText(
                    if (!ready) "Download update" else "Install update",
                    Modifier.heightIn(min = 48.dp).pressable(null, onTap).padding(vertical = 12.dp), style = Body.copy(color = Chosen),
                )
            }
        }
        if (message.isNotEmpty()) BasicText(message, style = Note)
    }
}
