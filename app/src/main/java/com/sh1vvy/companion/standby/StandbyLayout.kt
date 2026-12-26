package com.sh1vvy.companion.standby

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.sh1vvy.companion.Palette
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
        val faceSize = if (wide) min(maxHeight * 0.86f, maxWidth * 0.42f) else min(maxWidth * 0.80f, maxHeight * 0.42f)
        val clockSize = if (wide) min(maxWidth * 0.155f, 150.dp) else min(maxWidth * 0.27f, 150.dp)
        val gap = maxWidth * 0.03f
        val lineWidth = if (wide) maxWidth * 0.46f else maxWidth - (DRIFT_X + 8.dp) * 2
        val face = @Composable {
            Face(
                pose, lightAngle,
                Modifier.size(faceSize).onGloballyPositioned { spot.face = it; onFace(it) }.semantics { contentDescription = faceLabel },
            )
        }
        val words = @Composable { Words(time, line, clockSize, lineWidth, ink, lineInk) }

        if (wide) {
            Row(drifting, Arrangement.Center, Alignment.CenterVertically) {
                face()
                Spacer(Modifier.width(gap))
                words()
            }
        } else {
            Column(drifting, Arrangement.Center, Alignment.CenterHorizontally) {
                face()
                Spacer(Modifier.height(20.dp))
                words()
                // Lifts the group a little above centre, where the eye expects it.
                Box(Modifier.height(48.dp))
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
private fun Words(time: String, line: String, clockSize: Dp, lineWidth: Dp, ink: () -> Float, lineInk: () -> Float) {
    // The clock fits the screen, not the font setting. The line under it does follow the setting.
    val clock = with(LocalDensity.current) { clockSize.toSp() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(
            time,
            Modifier.graphicsLayer { alpha = ink() },
            style = TextStyle(
                color = Palette.Time, fontFamily = ClockFont, fontSize = clock, lineHeight = clock,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
        )
        Spacer(Modifier.height(10.dp))
        BasicText(
            line,
            // Anything longer than a date wraps, rather than drifting off the edge.
            Modifier.widthIn(max = lineWidth).graphicsLayer { alpha = lineInk() },
            style = TextStyle(
                color = Palette.Line, fontFamily = LineFont, fontSize = 18.sp, lineHeight = 26.sp,
                textAlign = TextAlign.Center, lineBreak = LineBreak.Heading,
            ),
        )
    }
}

/** Google Sans Flex with its rounded axis all the way up, so the numerals are as soft as the face. */
@OptIn(ExperimentalTextApi::class)
private fun rounded(weight: Int, opticalSize: Float) = FontFamily(
    Font(
        R.font.google_sans_flex,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.Setting("ROND", 100f),
            FontVariation.Setting("opsz", opticalSize),
        ),
    ),
)

private val ClockFont = rounded(weight = 300, opticalSize = 144f)
internal val LineFont = rounded(weight = 400, opticalSize = 18f)

// As far as the widest clock can go without leaving the screen: the further it travels, the less any one
// pixel is lit.
private val DRIFT_X = 32.dp
private val DRIFT_Y = 96.dp
private val DRIFT_Y_WIDE = 20.dp
/** How far down the stack may drift while listening, as a share of [DRIFT_Y]. */
private const val LISTENING_LOWEST = 0.2f
