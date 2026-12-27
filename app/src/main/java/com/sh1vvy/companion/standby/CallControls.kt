package com.sh1vvy.companion.standby

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.GoogleSansFlex
import com.sh1vvy.companion.Scheme
import com.sh1vvy.companion.Palette
import com.sh1vvy.companion.R
import com.sh1vvy.companion.cards.fold
import com.sh1vvy.companion.cards.shrink
import com.sh1vvy.companion.muse.CallCamera.State

/**
 * Material 3 Expressive tonal roles for the ring, active-call, and connect surfaces, tuned to warm
 * lamplight on true-black AMOLED so standby burn-in discipline stays intact.
 */
internal object RingCallColors {
    val SurfaceContainerLow = Scheme.surfaceContainerLow
    val SurfaceContainer = Scheme.surfaceContainer
    val SurfaceContainerHigh = Scheme.surfaceContainerHigh
    val OutlineVariant = Scheme.outlineVariant

    val OnSurface = Scheme.onSurface
    val OnSurfaceVariant = Scheme.onSurfaceVariant

    val Primary = Scheme.primary
    val OnPrimary = Scheme.onPrimary
    val PrimaryContainer = Scheme.primaryContainer
    val OnPrimaryContainer = Scheme.onPrimaryContainer

    val SecondaryContainer = Scheme.secondaryContainer
    val OnSecondaryContainer = Scheme.onSecondaryContainer

    /** Answer: the ember action, filled, so it reads as "yes" against the dark decline. */
    val TertiaryContainer = Scheme.primary
    val OnTertiaryContainer = Scheme.onPrimary
    val TertiaryOutline = Scheme.primary

    val Error = Color(0xFFC24436)
    val OnError = Color(0xFFFFF3EF)
    val ErrorContainer = Scheme.errorContainer
    val OnErrorContainer = Scheme.onErrorContainer
    val ErrorOutline = Color(0xFF9C4335)
}

/** M3 Expressive spring physics: quick tactile response with gentle overshoot and clean settle. */
internal object RingCallMotion {
    fun <T> fastSpatial() = spring<T>(dampingRatio = 0.65f, stiffness = 800f)
    fun <T> defaultSpatial() = spring<T>(dampingRatio = 0.72f, stiffness = 500f)
    fun <T> slowSpatial() = spring<T>(dampingRatio = 0.82f, stiffness = 320f)
}

/** Expressive shape radii for ring, call, and connect surfaces. */
internal object RingCallShapes {
    val ExtraLarge = RoundedCornerShape(32.dp)
    val Large = RoundedCornerShape(24.dp)
    val Medium = RoundedCornerShape(16.dp)
    val Pill = RoundedCornerShape(50)
}

/**
 * Emphasized Material 3 Expressive typography scale for ring, call, and connect surfaces.
 * Wired through a single [Family] reference so the theme slice can swap in Google Sans Flex cleanly.
 */
internal object RingCallType {
    val Family: FontFamily = GoogleSansFlex

    fun displayCaller(size: TextUnit) = TextStyle(
        color = RingCallColors.OnSurface,
        fontFamily = Family,
        fontWeight = FontWeight.SemiBold,
        fontSize = size,
        lineHeight = size * 1.06f,
        letterSpacing = (-0.035).em,
        textAlign = TextAlign.Center,
    )

    val HeadlineMedium = TextStyle(
        color = RingCallColors.OnSurface,
        fontFamily = Family,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.025).em,
        textAlign = TextAlign.Center,
    )

    val BodyLarge = TextStyle(
        color = RingCallColors.OnSurfaceVariant,
        fontFamily = Family,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        textAlign = TextAlign.Center,
    )

    val LabelLarge = TextStyle(
        color = RingCallColors.OnSurface,
        fontFamily = Family,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.005.em,
    )

    val LabelMedium = TextStyle(
        color = RingCallColors.OnSurfaceVariant,
        fontFamily = Family,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    )

    val StatusLabel = TextStyle(
        color = RingCallColors.OnSecondaryContainer,
        fontFamily = Family,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        textAlign = TextAlign.Center,
    )

    val Timer = TextStyle(
        color = RingCallColors.OnSecondaryContainer,
        fontFamily = Family,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = "tnum",
    )
}

/** Filled Material Symbols–style icons on a 24×24 grid for ring, call, and connect surfaces. */
internal enum class CallSymbol(val d: String) {
    Call("M6.62 10.79c1.44 2.83 3.76 5.14 6.59 6.59l2.2-2.2c.27-.27.67-.36 1.02-.24 1.12.37 2.33.57 3.57.57.55 0 1 .45 1 1V20c0 .55-.45 1-1 1-9.39 0-17-7.61-17-17 0-.55.45-1 1-1h3.5c.55 0 1 .45 1 1 0 1.25.2 2.45.57 3.57.11.35.03.74-.25 1.02l-2.2 2.2z"),
    CallEnd("M12 9c-1.6 0-3.15.25-4.6.72v3.1c0 .39-.23.74-.56.9-.98.49-1.87 1.12-2.66 1.85-.18.18-.43.28-.7.28-.28 0-.53-.11-.71-.29L.29 13.08c-.18-.17-.29-.42-.29-.7 0-.28.11-.53.29-.71C3.34 8.78 7.46 7 12 7s8.66 1.78 11.71 4.67c.18.18.29.43.29.71 0 .28-.11.53-.29.71l-2.48 2.48c-.18.18-.43.29-.71.29-.27 0-.52-.11-.7-.28-.79-.74-1.69-1.36-2.67-1.85-.33-.16-.56-.5-.56-.9v-3.1C15.15 9.25 13.6 9 12 9z"),
    Videocam("M17 10.5V7c0-.55-.45-1-1-1H4c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h12c.55 0 1-.45 1-1v-3.5l4 4v-11l-4 4z"),
    VideocamOff("M21 6.5l-4 4V7c0-.55-.45-1-1-1H9.82L21 17.18V6.5zM3.27 2L2 3.27 4.73 6H4c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h12c.21 0 .39-.08.54-.18L19.73 21 21 19.73 3.27 2z"),
    Key("M12.65 10C11.83 7.67 9.61 6 7 6c-3.31 0-6 2.69-6 6s2.69 6 6 6c2.61 0 4.83-1.67 5.65-4H17v4h4v-4h2v-4H12.65zM7 14c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z"),
    Bluetooth("M17.71 7.71L12 2h-1v7.59L6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 11 14.41V22h1l5.71-5.71-4.3-4.29 4.3-4.29zM13 5.83l1.88 1.88L13 9.59V5.83zm1.88 10.46L13 18.17v-3.76l1.88 1.88z"),
    CheckCircle("M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15l-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z"),
    WifiOff("M22.99 9C19.15 5.16 13.8 3.76 8.84 4.78l2.52 2.52c3.47-.17 6.99 1.05 9.63 3.7l2-2zm-4 4c-1.29-1.29-2.84-2.13-4.49-2.56l3.53 3.53.96-.97zM2 3.05L5.07 6.1C3.6 6.82 2.22 7.78 1 9l1.99 2c1.24-1.24 2.67-2.16 4.2-2.77l2.24 2.24C7.81 10.89 6.27 11.73 5 13v.01L6.99 15c1.36-1.36 3.14-2.04 4.92-2.06L18.98 20l1.27-1.26L3.29 1.79 2 3.05zM9 17l3 3 3-3c-1.65-1.66-4.34-1.66-6 0z"),
    Error("M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z"),
    OpenInNew("M19 19H5V5h7V3H5c-1.11 0-2 .9-2 2v14c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z"),
    ContentPaste("M19 2h-4.18C14.4.84 13.3 0 12 0c-1.3 0-2.4.84-2.82 2H5c-1.1 0-2 .9-2 2v16c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-7 0c.55 0 1 .45 1 1s-.45 1-1 1-1-.45-1-1 .45-1 1-1zm7 18H5V4h2v3h10V4h2v16z"),
    Settings("M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z"),
    Refresh("M17.65 6.35C16.2 4.9 14.21 4 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08c-.82 2.33-3.04 4-5.65 4-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z"),
    Close("M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"),
}

@Composable
internal fun CallSymbolIcon(symbol: CallSymbol, size: Dp, color: Color, modifier: Modifier = Modifier) {
    val path = remember(symbol) { PathParser().parsePathString(symbol.d).toPath() }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        scale(k, k, Offset.Zero) {
            drawPath(path, color, style = Fill)
        }
    }
}

/**
 * Pure corner-radius morph calculation for expressive press states: a full stadium/pill softens
 * toward a chunky squircle on press.
 */
internal fun morphedRadius(pressed: Boolean, restingDp: Dp, pressedDp: Dp): Dp =
    if (pressed) pressedDp else restingDp

/**
 * M3 Expressive in-call words, timer, and controls: clock digits, a tonal live-status pill,
 * tabular elapsed-time chip, optional camera toggle chip, and a large unmissable tonal-error End
 * button. Everything dims cleanly with [ink] / [lineInk] and drifts with the standby stack.
 */
@Composable
internal fun CallWords(
    time: String,
    line: String,
    call: CallStrip,
    clockSize: Dp,
    lineWidth: Dp,
    ink: () -> Float,
    lineInk: () -> Float,
    compact: () -> Float,
    keepLine: Boolean,
    digitOffset: Offset,
    wide: Boolean,
) {
    val clock = with(LocalDensity.current) { clockSize.toSp() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            time,
            Modifier.shrink { lerp(1f, CALL_CLOCK_COMPACT, compact()) }.graphicsLayer {
                alpha = ink()
                translationX = digitOffset.x
                translationY = digitOffset.y
            },
            style = TextStyle(
                color = RingCallColors.OnSurface,
                fontFamily = RingCallType.Family,
                fontWeight = FontWeight.Medium,
                fontSize = clock,
                lineHeight = clock,
                textAlign = TextAlign.Center,
                letterSpacing = (-0.045).em,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
        Column(
            Modifier.fold { if (keepLine) 1f else 1f - compact() },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(10.dp))
            CallStatusPill(line, call.elapsed != null, lineWidth, lineInk, keepLine, wide)
        }
        CallRow(call, lineInk, lineWidth, wide)
    }
}

@Composable
private fun CallStatusPill(
    line: String,
    connected: Boolean,
    lineWidth: Dp,
    lineInk: () -> Float,
    keepLine: Boolean,
    wide: Boolean,
) {
    val dotColor = if (connected) Scheme.primary else RingCallColors.OnSurfaceVariant
    Row(
        Modifier
            .widthIn(max = lineWidth)
            .graphicsLayer { alpha = lineInk() }
            .clip(RingCallShapes.Pill)
            .background(RingCallColors.SurfaceContainer)
            .border(1.dp, RingCallColors.OutlineVariant.copy(alpha = 0.55f), RingCallShapes.Pill)
            .padding(horizontal = if (wide) 18.dp else 16.dp, vertical = if (wide) 8.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(8.dp)) { drawCircle(dotColor) }
        Spacer(Modifier.width(9.dp))
        BasicText(
            line,
            Modifier.weight(1f, fill = false).semantics {
                if (keepLine) liveRegion = LiveRegionMode.Polite
            },
            style = RingCallType.StatusLabel,
            autoSize = fitLine(12, 16),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CallRow(call: CallStrip, lineInk: () -> Float, lineWidth: Dp, wide: Boolean) {
    val camera = call.camera
    Column(
        Modifier
            .widthIn(max = lineWidth)
            .padding(top = if (wide) 14.dp else 20.dp)
            .graphicsLayer { alpha = lineInk() * CALL_ROW_INK },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (call.elapsed != null) {
                Box(
                    Modifier
                        .weight(1f, fill = false)
                        .heightIn(min = 52.dp)
                        .clip(RingCallShapes.Pill)
                        .background(RingCallColors.SurfaceContainerLow)
                        .border(1.dp, RingCallColors.OutlineVariant.copy(alpha = 0.5f), RingCallShapes.Pill)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        call.elapsed,
                        style = RingCallType.Timer,
                        autoSize = fitLine(13, 17),
                        maxLines = 1,
                    )
                }
            }
            ExpressiveEndButton(call.onEnd)
        }
        if (camera != null && call.elapsed != null) {
            Spacer(Modifier.height(if (wide) 12.dp else 10.dp))
            ExpressiveCameraChip(camera)
        }
    }
}

@Composable
private fun ExpressiveEndButton(onEnd: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, RingCallMotion.fastSpatial(), label = "endScale")
    val radius by animateDpAsState(morphedRadius(pressed, 28.dp, 18.dp), RingCallMotion.fastSpatial(), label = "endCorner")
    val shape = RoundedCornerShape(radius)
    val endDescription = stringResource(R.string.hang_up)
    Row(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .heightIn(min = 56.dp)
            .widthIn(min = 124.dp)
            .clip(shape)
            .background(RingCallColors.ErrorContainer)
            .border(1.dp, RingCallColors.ErrorOutline.copy(alpha = 0.65f), shape)
            .clickable(source, indication = null, role = Role.Button, onClick = onEnd)
            .semantics { contentDescription = endDescription }
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CallSymbolIcon(CallSymbol.CallEnd, 22.dp, RingCallColors.OnErrorContainer)
        Spacer(Modifier.width(10.dp))
        BasicText(
            stringResource(R.string.call_end),
            style = RingCallType.LabelLarge.copy(color = RingCallColors.OnErrorContainer),
            autoSize = fitLine(14, 17),
            maxLines = 1,
        )
    }
}

@Composable
private fun ExpressiveCameraChip(camera: CameraSwitch) {
    val on = camera.state == State.Live || camera.state == State.Opening
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, RingCallMotion.fastSpatial(), label = "camScale")
    val radius by animateDpAsState(morphedRadius(pressed, 24.dp, 14.dp), RingCallMotion.fastSpatial(), label = "camCorner")
    val shape = RoundedCornerShape(radius)
    val container = if (on) RingCallColors.TertiaryContainer else RingCallColors.SurfaceContainerHigh
    val ink = if (on) RingCallColors.OnTertiaryContainer else RingCallColors.OnSurfaceVariant
    val rim = if (on) RingCallColors.TertiaryOutline.copy(alpha = 0.75f) else RingCallColors.OutlineVariant.copy(alpha = 0.6f)
    Row(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(container)
            .border(1.dp, rim, shape)
            .toggleable(on, source, indication = null, role = Role.Switch, onValueChange = camera.change)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CallSymbolIcon(if (on) CallSymbol.Videocam else CallSymbol.VideocamOff, 18.dp, ink)
        Spacer(Modifier.width(8.dp))
        BasicText(
            stringResource(
                when (camera.state) {
                    State.Live -> R.string.camera_live
                    State.Opening -> R.string.camera_opening
                    else -> R.string.camera_off
                },
            ),
            style = RingCallType.LabelMedium.copy(color = ink),
            autoSize = fitLine(12, 15),
            maxLines = 1,
        )
    }
}

private const val CALL_CLOCK_COMPACT = 0.5f
private const val CALL_ROW_INK = 0.88f
