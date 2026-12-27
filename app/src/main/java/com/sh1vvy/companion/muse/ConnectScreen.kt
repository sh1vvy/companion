package com.sh1vvy.companion.muse

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.sh1vvy.companion.Palette
import com.sh1vvy.companion.InstrumentSans
import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.Face
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.standby.Pace
import com.sh1vvy.companion.standby.moments
import com.sh1vvy.companion.standby.readMoment
import com.sh1vvy.companion.standby.rememberDrift
import com.sh1vvy.companion.standby.rememberFaceClock
import kotlin.math.PI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Android 12+ only: [pair] checks `SDK_INT >= S` before reading these, so older phones never see them. */
@SuppressLint("InlinedApi")
private val Nearby = arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
private const val IDLE_MS = 3 * 60_000L
private const val KEYS_PAGE = "https://gadgets.muse.ai/settings/sdk-tokens"

/** Introduces the companion to Muse, one step at a time. */
@Composable
fun ConnectScreen(muse: Muse, onClose: () -> Unit) {
    val context = LocalContext.current
    val pairing by muse.pairing.collectAsStateWithLifecycle()
    val link by muse.link.collectAsStateWithLifecycle()
    val busy = pairing == Pairing.Opening || pairing is Pairing.Waiting

    val askNearby = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        if (answers.values.all { it }) muse.pair() else muse.fail(Pairing.Why.NoPermission)
    }
    fun pair() {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            Nearby.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (allowed) muse.pair() else askNearby.launch(Nearby)
    }
    fun leave() {
        if (busy) muse.cancelPairing() else muse.reset()
        onClose()
    }
    val close by rememberUpdatedState(::leave)
    val moving = remember { ValueAnimator.areAnimatorsEnabled() }
    val clock = rememberFaceClock(if (moving) Pace.Resting else Pace.Still)

    // A cancelled swipe must leave Bluetooth pairing alone, even if its state changed mid-gesture.
    val back = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    PredictiveBackHandler { events ->
        try {
            events.collect { if (moving) back.snapTo(it.progress) }
            close()
        } catch (cancelled: CancellationException) {
            scope.launch { back.animateTo(0f, spring(0.85f, 500f)) }
            throw cancelled
        }
    }

    // Pairing closes itself after ten minutes. Any other step goes back to the clock if nobody's there.
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(pairing, lifecycle) {
        if (!busy) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(IDLE_MS)
            close()
        }
    }
    val moment by remember { context.moments() }.collectAsStateWithLifecycle(remember { context.readMoment() })

    ConnectLayout(
        modifier = Modifier.graphicsLayer {
            scaleX = 1f - 0.08f * back.value
            scaleY = scaleX
            alpha = 1f - 0.5f * back.value
        },
        drift = rememberDrift(moment.now, clock, moving),
        pairing = pairing,
        connected = link == Link.Connected,
        pose = { poseAt(clock.doubleValue, wake = 0.8f, sleep = 0f) },
        onOpenKeys = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, KEYS_PAGE.toUri())) } },
        onAppInfo = {
            val page = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
            runCatching { context.startActivity(page) }
        },
        onPaste = { if (muse.saveKey(context.clipboardText())) context.clearClipboard() },
        onPair = ::pair,
        onStop = { muse.cancelPairing() },
        onDone = ::leave,
    )
}

/** Stateless, so tests can draw every step. */
@Composable
fun ConnectLayout(
    pairing: Pairing,
    connected: Boolean,
    pose: () -> FacePose,
    modifier: Modifier = Modifier,
    drift: () -> Offset = { Offset.Zero },
    onOpenKeys: () -> Unit = {},
    onAppInfo: () -> Unit = {},
    onPaste: () -> Unit = {},
    onPair: () -> Unit = {},
    onStop: () -> Unit = {},
    onDone: () -> Unit = {},
) {
    val face = @Composable { size: Dp -> Face(pose, lightAngle = (-PI * 0.62).toFloat(), Modifier.size(size)) }
    val step = @Composable {
        Crossfade(pairing to connected, animationSpec = tween(350), label = "step") { (at, online) ->
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                when (at) {
                    Pairing.NeedsKey, Pairing.WrongKey -> {
                        val wrong = at == Pairing.WrongKey
                        Words(
                            stringResource(if (wrong) R.string.key_wrong_title else R.string.key_title),
                            stringResource(if (wrong) R.string.key_wrong_body else R.string.key_body),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Pill(R.string.key_open, quiet = true, onOpenKeys)
                            Pill(R.string.key_paste, onClick = onPaste)
                        }
                    }
                    Pairing.Ready -> {
                        Words(stringResource(R.string.ready_title), stringResource(R.string.ready_body))
                        Pill(R.string.ready_start, onClick = onPair)
                    }
                    Pairing.Opening -> {
                        Words(stringResource(R.string.opening_title), stringResource(R.string.opening_body))
                        Pill(R.string.stop, quiet = true, onStop)
                    }
                    is Pairing.Waiting -> {
                        Words(at.name, stringResource(R.string.waiting_body))
                        Pill(R.string.stop, quiet = true, onStop)
                    }
                    Pairing.Paired -> {
                        Words(
                            stringResource(if (online) R.string.paired_title else R.string.connecting_title),
                            stringResource(if (online) R.string.paired_body else R.string.connecting_body),
                        )
                        Pill(R.string.done, quiet = !online, onDone)
                    }
                    is Pairing.Failed -> {
                        val why = when (at.why) {
                            Pairing.Why.Offline -> stringResource(R.string.failed_offline)
                            Pairing.Why.BluetoothOff -> stringResource(R.string.failed_bluetooth)
                            Pairing.Why.NoPermission -> stringResource(R.string.failed_permission)
                            Pairing.Why.TimedOut -> stringResource(R.string.failed_timeout)
                            Pairing.Why.Other -> stringResource(R.string.failed_other, at.detail)
                        }
                        Words(stringResource(R.string.failed_title), why)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (at.why == Pairing.Why.Offline) Pill(R.string.app_info, quiet = true, onAppInfo)
                            Pill(R.string.again, onClick = onPair)
                        }
                    }
                }
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black).displayCutoutPadding(), Alignment.Center) {
        val wide = maxWidth > maxHeight
        val faceSize = if (wide) min(maxHeight * 0.7f, maxWidth * 0.36f) else 200.dp
        val wordsWidth = min(maxWidth * 0.46f, 420.dp)
        val drifting = Modifier.graphicsLayer {
            translationX = drift().x * 14.dp.toPx()
            translationY = drift().y * (if (wide) 10.dp else 28.dp).toPx()
        }
        if (wide) {
            Row(drifting, Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
                face(faceSize)
                Box(Modifier.width(wordsWidth).verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) { step() }
            }
        } else {
            Column(
                drifting.verticalScroll(rememberScrollState()).widthIn(max = 420.dp).padding(horizontal = 36.dp, vertical = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                face(faceSize)
                Spacer(Modifier.height(12.dp))
                step()
            }
        }
    }
}

@Composable
private fun Words(title: String, body: String) {
    BasicText(
        title,
        Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
        style = TextStyle(Palette.Time, 28.sp, fontFamily = InstrumentSans, lineHeight = 34.sp, textAlign = TextAlign.Center),
    )
    Spacer(Modifier.height(14.dp))
    BasicText(
        body,
        style = TextStyle(Palette.Line, 17.sp, fontFamily = InstrumentSans, lineHeight = 25.sp, textAlign = TextAlign.Center),
    )
    Spacer(Modifier.height(36.dp))
}

@Composable
private fun Pill(@StringRes label: Int, quiet: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) 0.96f else 1f, spring(0.72f, 700f), label = "pill")
    Box(
        Modifier
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .heightIn(min = 52.dp)
            .clip(CircleShape)
            .then(if (quiet) Modifier.border(1.dp, Palette.Line.copy(alpha = 0.4f), CircleShape) else Modifier.background(Palette.Glow))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 26.dp, vertical = 14.dp),
        Alignment.Center,
    ) {
        BasicText(
            stringResource(label),
            style = TextStyle(if (quiet) Palette.Time else Color.Black, 17.sp, fontFamily = InstrumentSans),
        )
    }
}

private fun Context.clipboardText(): String =
    getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()

/** So the next app to look doesn't find the key there. */
private fun Context.clearClipboard() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) getSystemService(ClipboardManager::class.java)?.clearPrimaryClip()
}
