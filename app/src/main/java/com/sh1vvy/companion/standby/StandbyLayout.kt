package com.sh1vvy.companion.standby

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.sh1vvy.companion.muse.Wake
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.sh1vvy.companion.R
import com.sh1vvy.companion.face.Face
import com.sh1vvy.companion.face.FacePose

/**
 * The home screen: a face, the time and one line, on black. Stateless, so tests can draw it.
 *
 * @param drift -1 to 1 on each axis; read while drawing
 * @param onFace gets the face's place on screen, to tell a tap on it from one beside it
 * @param ink how strongly the clock is lit, 0 to 1; read while drawing
 * @param lineInk the same for the line under it
 * @param listening the voice glowing on the bottom edge, while the call is listening
 */
@Composable
fun StandbyLayout(
    time: String,
    line: String,
    faceLabel: String,
    lightAngle: Float,
    pose: () -> FacePose,
    drift: () -> Offset,
    ink: () -> Float,
    modifier: Modifier = Modifier,
    lineInk: () -> Float = ink,
    onFace: (LayoutCoordinates) -> Unit = {},
    listening: Listening? = null,
    wakeWord: Wake? = null,
    onWakeWord: (Boolean) -> Unit = {},
) {
    val spot = remember { Spot() }
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        val wide = maxWidth > maxHeight
        val drifting = Modifier.graphicsLayer {
            val at = drift()
            // While the voice glows on the bottom edge, the stack keeps out of its way, gliding with the field.
            val lowest = listening?.let { field ->
                field.clock.longValue   // follow the field's frames
                1f - (1f - LISTENING_LOWEST) * field.presence
            } ?: 1f
            translationX = at.x * DRIFT_X.toPx()
            translationY = minOf(at.y, lowest) * (if (wide) DRIFT_Y_WIDE else DRIFT_Y).toPx()
        }
        val faceSize = if (wide) min(maxHeight * 0.86f, maxWidth * 0.42f) else min(maxWidth * 0.72f, maxHeight * 0.42f)
        val clockSize = if (wide) min(maxWidth * 0.155f, 150.dp) else min(maxWidth * 0.224f, 150.dp)
        val gap = maxWidth * 0.03f
        val lineWidth = if (wide) maxWidth * 0.46f else maxWidth - (DRIFT_X + 8.dp) * 2
        val face = @Composable {
            Face(
                pose, lightAngle,
                Modifier.size(faceSize).onGloballyPositioned { spot.face = it; onFace(it) }.semantics { contentDescription = faceLabel },
            )
        }
        val words = @Composable { Words(time, line, clockSize, lineWidth, ink, lineInk, wakeWord, onWakeWord) }

        if (wide) {
            Row(drifting, Arrangement.Center, Alignment.CenterVertically) {
                face()
                Spacer(Modifier.width(gap))
                words()
            }
        } else {
            val lift = min(120.dp, maxHeight * 0.135f)
            Column(drifting, Arrangement.Center, Alignment.CenterHorizontally) {
                face()
                words()
                // Lifts the group a little above centre, where the eye expects it.
                Spacer(Modifier.height(lift))
            }
        }
        // Over everything and pinned to the bottom edge in both orientations. Only its dots slide with the drift.
        if (listening != null) {
            Canvas(Modifier.fillMaxSize().onGloballyPositioned { spot.screen = it }) {
                listening.clock.longValue   // a new frame redraws this, and only this
                val at = drift()
                listening.draw(this, spot.ear(pose()) ?: Offset(size.width * 0.66f, size.height * 0.4f), at.x * DRIFT_X.toPx(), at.y)
            }
        }
    }
}

/** Where the face is on screen, read while drawing because it drifts. */
private class Spot {
    var screen: LayoutCoordinates? = null
    var face: LayoutCoordinates? = null

    fun ear(pose: FacePose): Offset? {
        val s = screen?.takeIf { it.isAttached } ?: return null
        val f = face?.takeIf { it.isAttached } ?: return null
        val box = s.localBoundingBoxOf(f, clipBounds = false)
        return Listening.earOf(box.center, box.minDimension, pose.wake, pose.attend)
    }
}

@Composable
private fun Words(
    time: String, line: String, clockSize: Dp, lineWidth: Dp, ink: () -> Float, lineInk: () -> Float,
    wakeWord: Wake?, onWakeWord: (Boolean) -> Unit,
) {
    // The clock fits the screen, not the font setting. The line under it does follow the setting.
    val clock = with(LocalDensity.current) { clockSize.toSp() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            time,
            Modifier.graphicsLayer { alpha = ink() },
            style = TextStyle(
                color = HearthInk, fontFamily = ClockFont, fontSize = clock, lineHeight = clock,
                textAlign = TextAlign.Center, letterSpacing = (-0.035).em, fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
        // Keep the same baseline and clock position as the single line without a switch.
        Spacer(Modifier.height(10.dp))
        val caption = @Composable { modifier: Modifier ->
            BasicText(
                line,
                modifier.graphicsLayer { alpha = lineInk() },
                style = TextStyle(
                    color = HearthLine, fontFamily = StandbyLineFont, fontSize = 17.sp, lineHeight = 24.sp,
                    textAlign = TextAlign.Center,
                ),
                autoSize = TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = 17.sp, stepSize = 0.5.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (wakeWord == null) {
            caption(Modifier.widthIn(max = lineWidth))
        } else {
            Row(Modifier.widthIn(max = lineWidth), verticalAlignment = Alignment.CenterVertically) {
                caption(Modifier.weight(1f, fill = false))
                val on = wakeWord == Wake.Listening || wakeWord == Wake.Starting
                Box(
                    Modifier.graphicsLayer { alpha = ink() }
                        .toggleable(on, role = Role.Switch, onValueChange = onWakeWord)
                        .padding(start = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        stringResource(when (wakeWord) {
                            Wake.Off -> R.string.wake_off
                            Wake.Starting -> R.string.wake_starting
                            Wake.Listening -> R.string.wake_listening
                            Wake.Unavailable -> R.string.wake_unavailable
                        }),
                        style = TextStyle(color = if (on) HearthInk else HearthLine, fontFamily = StandbyLineFont,
                            fontSize = 14.sp, lineHeight = 24.sp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Google Sans Flex uses full roundness for the clock and a lighter touch for small type. */
@OptIn(ExperimentalTextApi::class)
private fun rounded(weight: Int, opticalSize: Float, roundness: Float = 100f) = FontFamily(
    Font(
        R.font.google_sans_flex,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.Setting("ROND", roundness),
            FontVariation.Setting("opsz", opticalSize),
        ),
    ),
)

private val HearthInk = Color(0xFFF4E4CC)
// At daytime brightness the clock and supporting line land at 82% and 62% of the same ink.
private val HearthLine = HearthInk.copy(alpha = 0.62f / 0.82f)
private val StandbyLineFont = rounded(weight = 400, opticalSize = 17f, roundness = 70f)
private val ClockFont = rounded(weight = 300, opticalSize = 144f)
internal val LineFont = rounded(weight = 400, opticalSize = 18f)

// As far as the widest clock can go without leaving the screen: the further it travels, the less any one
// pixel is lit.
private val DRIFT_X = 32.dp
private val DRIFT_Y = 96.dp
private val DRIFT_Y_WIDE = 20.dp
/** How far down the stack may drift while listening, as a share of [DRIFT_Y]. */
private const val LISTENING_LOWEST = 0.2f
