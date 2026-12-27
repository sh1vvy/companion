package com.sh1vvy.companion.muse

import android.Manifest
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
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
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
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
import com.sh1vvy.companion.standby.CallSymbol
import com.sh1vvy.companion.standby.CallSymbolIcon
import com.sh1vvy.companion.standby.Pace
import com.sh1vvy.companion.standby.RingCallColors
import com.sh1vvy.companion.standby.RingCallMotion
import com.sh1vvy.companion.standby.RingCallShapes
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
        val tone = stepTone(at, online)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RingCallShapes.ExtraLarge)
                .background(RingCallColors.SurfaceContainerLow)
                .border(1.dp, RingCallColors.OutlineVariant.copy(alpha = 0.45f), RingCallShapes.ExtraLarge)
                .padding(horizontal = 24.dp, vertical = if (wide) 18.dp else 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StepHeader(tone, wide)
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
                        ExpressiveActionButton(R.string.key_open, CallSymbol.OpenInNew, ButtonTone.Tonal, onOpenKeys)
                        ExpressiveActionButton(R.string.key_paste, CallSymbol.ContentPaste, ButtonTone.Filled, onPaste)
                    }
                }
                Pairing.Ready -> {
                    Words(stringResource(R.string.ready_title), stringResource(R.string.ready_body), wide)
                    ActionRow {
                        ExpressiveActionButton(R.string.ready_start, CallSymbol.Bluetooth, ButtonTone.Filled, onPair)
                    }
                }
                Pairing.Opening -> {
                    Words(stringResource(R.string.opening_title), stringResource(R.string.opening_body), wide)
                    ActionRow {
                        ExpressiveActionButton(R.string.stop, CallSymbol.Close, ButtonTone.Tonal, onStop)
                    }
                }
                is Pairing.Waiting -> {
                    Words(at.name, stringResource(R.string.waiting_body), wide)
                    ActionRow {
                        ExpressiveActionButton(R.string.stop, CallSymbol.Close, ButtonTone.Tonal, onStop)
                    }
                }
                Pairing.Paired -> {
                    Words(
                        stringResource(if (online) R.string.paired_title else R.string.connecting_title),
                        stringResource(if (online) R.string.paired_body else R.string.connecting_body),
                        wide,
                    )
                    ActionRow {
                        ExpressiveActionButton(
                            R.string.done,
                            if (online) CallSymbol.CheckCircle else null,
                            if (online) ButtonTone.Filled else ButtonTone.Tonal,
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
                            ExpressiveActionButton(R.string.app_info, CallSymbol.Settings, ButtonTone.Tonal, onAppInfo)
                        }
                        ExpressiveActionButton(R.string.again, CallSymbol.Refresh, ButtonTone.Filled, onPair)
                    }
                }
            }
        }
    }
}

private enum class ButtonTone { Filled, Tonal }

private data class StepTone(
    val stepIndex: Int,
    val symbol: CallSymbol,
    val container: Color,
    val iconColor: Color,
    /** Waiting on the glasses: the badge becomes the Expressive loading indicator. */
    val working: Boolean = false,
)

private fun stepTone(pairing: Pairing, connected: Boolean): StepTone = when (pairing) {
    Pairing.NeedsKey -> StepTone(0, CallSymbol.Key, RingCallColors.PrimaryContainer, RingCallColors.OnPrimaryContainer)
    Pairing.WrongKey -> StepTone(0, CallSymbol.Error, RingCallColors.ErrorContainer, RingCallColors.OnErrorContainer)
    Pairing.Ready -> StepTone(1, CallSymbol.Bluetooth, RingCallColors.PrimaryContainer, RingCallColors.OnPrimaryContainer)
    Pairing.Opening, is Pairing.Waiting ->
        StepTone(1, CallSymbol.Bluetooth, RingCallColors.SecondaryContainer, RingCallColors.Primary, working = true)
    Pairing.Paired -> if (connected) {
        StepTone(2, CallSymbol.CheckCircle, RingCallColors.TertiaryContainer, RingCallColors.OnTertiaryContainer)
    } else {
        StepTone(2, CallSymbol.Bluetooth, RingCallColors.SecondaryContainer, RingCallColors.Primary)
    }
    is Pairing.Failed -> StepTone(
        stepIndex = 1,
        symbol = if (pairing.why == Pairing.Why.Offline) CallSymbol.WifiOff else CallSymbol.Error,
        container = RingCallColors.ErrorContainer,
        iconColor = RingCallColors.OnErrorContainer,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StepHeader(tone: StepTone, wide: Boolean) {
    val moving = remember { ValueAnimator.areAnimatorsEnabled() }
    val badgeSize = if (wide) 42.dp else 52.dp
    val badge = @Composable {
        if (tone.working && moving) {
            // The real Material 3 Expressive loading indicator, in the badge's own tones and corners.
            ContainedLoadingIndicator(
                Modifier.size(badgeSize).clearAndSetSemantics {},
                containerColor = tone.container, indicatorColor = tone.iconColor, containerShape = RingCallShapes.Medium,
            )
        } else Box(
            Modifier
                .size(badgeSize)
                .clip(RingCallShapes.Medium)
                .background(tone.container),
            contentAlignment = Alignment.Center,
        ) {
            CallSymbolIcon(tone.symbol, if (wide) 22.dp else 26.dp, tone.iconColor)
        }
    }
    val dots = @Composable {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in 0..2) {
                val active = i == tone.stepIndex
                val done = i < tone.stepIndex
                val dotColor = when {
                    active -> RingCallColors.Primary
                    done -> RingCallColors.Primary.copy(alpha = 0.50f)
                    else -> RingCallColors.OutlineVariant
                }
                Box(
                    Modifier
                        .size(width = if (active) 22.dp else 7.dp, height = 7.dp)
                        .clip(RingCallShapes.Pill)
                        .background(dotColor),
                )
            }
        }
    }
    if (wide) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            badge()
            dots()
        }
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            badge()
            Spacer(Modifier.height(14.dp))
            dots()
        }
    }
}

@Composable
private fun Words(title: String, body: String, wide: Boolean) {
    BasicText(
        title,
        Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
        style = RingCallType.HeadlineMedium,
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
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        content()
    }
}

/** The real Material 3 Expressive button: round at rest, squarer while pressed, in the ring-and-call tones. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpressiveActionButton(
    @StringRes label: Int,
    symbol: CallSymbol?,
    tone: ButtonTone,
    onClick: () -> Unit,
) {
    val filled = tone == ButtonTone.Filled
    val colors = ButtonDefaults.buttonColors(
        containerColor = if (filled) RingCallColors.Primary else RingCallColors.SurfaceContainerHigh,
        contentColor = if (filled) RingCallColors.OnPrimary else RingCallColors.OnSurface,
    )
    val content: @Composable RowScope.() -> Unit = {
        if (symbol != null) {
            CallSymbolIcon(symbol, 20.dp, LocalContentColor.current)
            Spacer(Modifier.width(9.dp))
        }
        Text(stringResource(label), style = RingCallType.LabelLarge.copy(color = LocalContentColor.current))
    }
    val padding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
    val sized = Modifier.heightIn(min = 56.dp)
    if (filled) {
        Button(onClick, ButtonDefaults.shapes(), sized, colors = colors, contentPadding = padding, content = content)
    } else {
        FilledTonalButton(
            onClick, ButtonDefaults.shapes(), sized, colors = colors,
            border = BorderStroke(1.dp, RingCallColors.OutlineVariant.copy(alpha = 0.7f)), contentPadding = padding, content = content,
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
