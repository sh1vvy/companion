package com.sh1vvy.companion.muse

import com.sh1vvy.companion.standby.labelStyle
import com.sh1vvy.companion.Scheme
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import android.Manifest
import androidx.compose.material3.Button
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.Avatar
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.standby.Pace
import com.sh1vvy.companion.standby.RingCallColors
import com.sh1vvy.companion.standby.RingCallMotion
import com.sh1vvy.companion.standby.RingCallType
import com.sh1vvy.companion.standby.rememberDrift
import com.sh1vvy.companion.standby.rememberFaceClock
import com.sh1vvy.companion.standby.rememberMoment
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
        if (grantedNearby(Nearby, answers)) muse.pair() else muse.fail(Pairing.Why.NoPermission)
    }
    fun pair() {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            Nearby.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (allowed) muse.pair() else askNearby.launch(Nearby)
    }
    fun leave() {
        muse.leavePairing()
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
            scope.launch { back.animateTo(0f, RingCallMotion.defaultSpatial()) }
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
    val moment by rememberMoment(context)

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
@OptIn(ExperimentalLayoutApi::class)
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
    val face = @Composable { size: Dp -> Avatar(pose, lightAngle = (-PI * 0.62).toFloat(), Modifier.size(size)) }
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black).displayCutoutPadding(), Alignment.Center) {
        val wide = maxWidth > maxHeight
        val faceSize = if (wide) min(maxHeight * 0.64f, maxWidth * 0.32f) else 188.dp
        val wordsWidth = min(maxWidth * 0.58f, 520.dp)
        val drifting = Modifier.graphicsLayer {
            translationX = drift().x * 14.dp.toPx()
            translationY = drift().y * (if (wide) 10.dp else 28.dp).toPx()
        }
        val step = @Composable { StepCard(pairing, connected, wide, onOpenKeys, onAppInfo, onPaste, onPair, onStop, onDone) }
        if (wide) {
            Row(
                drifting.padding(horizontal = 30.dp, vertical = 10.dp),
                Arrangement.spacedBy(24.dp),
                Alignment.CenterVertically,
            ) {
                face(faceSize)
                Box(Modifier.width(wordsWidth).verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                    step()
                }
            }
        } else {
            Column(
                drifting
                    .verticalScroll(rememberScrollState())
                    .widthIn(max = 460.dp)
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                face(faceSize)
                Spacer(Modifier.height(14.dp))
                step()
            }
        }
    }
}

@Composable
private fun StepCard(
    pairing: Pairing,
    connected: Boolean,
    wide: Boolean,
    onOpenKeys: () -> Unit,
    onAppInfo: () -> Unit,
    onPaste: () -> Unit,
    onPair: () -> Unit,
    onStop: () -> Unit,
    onDone: () -> Unit,
) {
    AnimatedContent(
        targetState = pairing to connected,
        transitionSpec = {
            (fadeIn(tween(240)) + scaleIn(RingCallMotion.defaultSpatial(), initialScale = 0.96f))
                .togetherWith(fadeOut(tween(180)))
        },
        label = "step",
    ) { (at, online) ->
        val tone = stepTone(at)
        // Straight on the black, everything from one left edge.
        Column(Modifier.fillMaxWidth()) {
            StepHeader(tone)
            Spacer(Modifier.height(if (wide) 12.dp else 18.dp))
            when (at) {
                Pairing.NeedsKey, Pairing.WrongKey -> {
                    val wrong = at == Pairing.WrongKey
                    Words(
                        stringResource(if (wrong) R.string.key_wrong_title else R.string.key_title),
                        stringResource(if (wrong) R.string.key_wrong_body else R.string.key_body),
                        wide,
                    )
                    ActionRow {
                        WordButton(R.string.key_open, ButtonTone.Tonal, onOpenKeys)
                        WordButton(R.string.key_paste, ButtonTone.Filled, onPaste)
                    }
                }
                Pairing.Ready -> {
                    Words(stringResource(R.string.ready_title), stringResource(R.string.ready_body), wide)
                    ActionRow {
                        WordButton(R.string.ready_start, ButtonTone.Filled, onPair)
                    }
                }
                Pairing.Opening -> {
                    Words(stringResource(R.string.opening_title), stringResource(R.string.opening_body), wide)
                    ActionRow {
                        WordButton(R.string.stop, ButtonTone.Tonal, onStop)
                    }
                }
                is Pairing.Waiting -> {
                    Words(at.name, stringResource(R.string.waiting_body), wide)
                    ActionRow {
                        WordButton(R.string.stop, ButtonTone.Tonal, onStop)
                    }
                }
                Pairing.Paired -> {
                    Words(
                        stringResource(if (online) R.string.paired_title else R.string.connecting_title),
                        stringResource(if (online) R.string.paired_body else R.string.connecting_body),
                        wide,
                    )
                    ActionRow {
                        WordButton(R.string.done, if (online) ButtonTone.Filled else ButtonTone.Tonal,
                            onDone,
                        )
                    }
                }
                is Pairing.Failed -> {
                    val why = when (at.why) {
                        Pairing.Why.Offline -> stringResource(R.string.failed_offline)
                        Pairing.Why.BluetoothOff -> stringResource(R.string.failed_bluetooth)
                        Pairing.Why.NoPermission -> stringResource(R.string.failed_permission)
                        Pairing.Why.TimedOut -> stringResource(R.string.failed_timeout)
                        Pairing.Why.Other -> stringResource(R.string.failed_other)
                    }
                    Words(stringResource(R.string.failed_title), why, wide)
                    ActionRow {
                        if (at.why == Pairing.Why.Offline) {
                            WordButton(R.string.app_info, ButtonTone.Tonal, onAppInfo)
                        }
                        WordButton(R.string.again, ButtonTone.Filled, onPair)
                    }
                }
            }
        }
    }
}

private enum class ButtonTone { Filled, Tonal }

private class StepTone(val step: Int, val working: Boolean = false)

private fun stepTone(pairing: Pairing): StepTone = when (pairing) {
    Pairing.NeedsKey, Pairing.WrongKey -> StepTone(1)
    Pairing.Opening, is Pairing.Waiting -> StepTone(2, working = true)
    Pairing.Paired -> StepTone(3)
    else -> StepTone(2)
}

/** "==#--- 2/3": how far along, drawn like the rest of the small print. While it waits, the red mark wanders. */
@Composable
private fun StepHeader(tone: StepTone) {
    val moving = remember { ValueAnimator.areAnimatorsEnabled() }
    var wander by remember { mutableIntStateOf(0) }
    if (tone.working && moving) LaunchedEffect(Unit) { while (true) { delay(240); wander++ } }
    val mark = when {
        tone.working && moving -> STEP_BAR / 3 + wander % (STEP_BAR / 3)
        else -> tone.step * STEP_BAR / 3 - 1
    }
    BasicText(
        buildAnnotatedString {
            append("=".repeat(mark))
            withStyle(SpanStyle(color = Scheme.error)) { append("#") }
            append("-".repeat(STEP_BAR - 1 - mark) + "  ${tone.step}/3")
        },
        Modifier.clearAndSetSemantics {}, style = labelStyle, maxLines = 1,
    )
}

private const val STEP_BAR = 15

@Composable
private fun Words(title: String, body: String, wide: Boolean) {
    BasicText(
        title,
        Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
        style = RingCallType.HeadlineMedium.copy(fontSize = 44.sp, lineHeight = 46.sp),
        autoSize = TextAutoSize.StepBased(26.sp, 44.sp, 1.sp),
        maxLines = if (' ' in title) 3 else 1,   // a device name shrinks before it breaks
    )
    Spacer(Modifier.height(if (wide) 8.dp else 12.dp))
    BasicText(
        body,
        style = RingCallType.BodyLarge,
    )
    Spacer(Modifier.height(if (wide) 20.dp else 28.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionRow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(30.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        content()
    }
}

/** A word to press. The one that moves things along is in full ink. */
@Composable
private fun WordButton(@StringRes label: Int, tone: ButtonTone, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier.heightIn(min = 56.dp).widthIn(min = 56.dp).clickable(source, null, role = Role.Button, onClick = onClick),
        Alignment.CenterStart,
    ) {
        BasicText(
            stringResource(label), Modifier.graphicsLayer { alpha = if (pressed) .5f else 1f },
            style = RingCallType.HeadlineMedium.copy(
                color = if (tone == ButtonTone.Filled) RingCallColors.OnSurface else RingCallColors.OnSurfaceVariant,
                fontSize = 24.sp, lineHeight = 30.sp,
            ),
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
