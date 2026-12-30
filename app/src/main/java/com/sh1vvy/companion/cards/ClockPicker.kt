package com.sh1vvy.companion.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sh1vvy.companion.R
import com.sh1vvy.companion.clocks.*
import com.sh1vvy.companion.face.Avatar
import com.sh1vvy.companion.face.Expression
import com.sh1vvy.companion.standby.HearthDigits
import androidx.compose.ui.geometry.Offset
import java.time.LocalTime
import androidx.compose.runtime.CompositionLocalProvider

// One sample for comparison, with no access to the user's events and no running clock.
@Composable
internal fun ClockPicker(chosen: ClockFace?, h24: Boolean, onChoose: (ClockFace?) -> Unit) {
    val sample = remember(h24) {
        ClockMoment(LocalTime.of(18, 24), h24, "Sun", "8 Jun", "24°", "clear")
    }
    val hearth = stringResource(R.string.clock_hearth)
    Previews(
        stringResource(R.string.customize_clock_face), stringResource(R.string.customize_clock_face_about),
        remember { listOf(null) + ClockGallery }, chosen, { it?.label ?: hearth }, FRAME_W / FRAME_H, onChoose,
    ) { face -> if (face == null) HearthSample(sample) else ClockScreen(face, sample) }
}

/** The same time in each font, and nothing else, so the shapes are all there is to compare. */
@Composable
internal fun FontPicker(chosen: ClockFont, h24: Boolean, onChoose: (ClockFont) -> Unit) {
    val time = if (h24) "18:24" else "6:24"
    Previews(
        stringResource(R.string.customize_clock_font), stringResource(R.string.customize_clock_font_about),
        ClockFont.entries, chosen, { it.label }, 2f, onChoose,
    ) { font ->
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val width = maxWidth
            CompositionLocalProvider(LocalClockFont provides font) {
                HearthDigits(time, width * .84f, width * .38f, { 1f }, Offset.Zero)
            }
        }
    }
}

/** A titled grid of pictures, one of them chosen. */
@Composable
private fun <T> Previews(
    title: String, note: String, options: List<T>, chosen: T, label: (T) -> String, shape: Float, onChoose: (T) -> Unit,
    picture: @Composable (T) -> Unit,
) {
    BasicText(title,
        Modifier.padding(start = 20.dp, top = 8.dp, bottom = 8.dp).semantics { heading() },
        style = M3Type.LabelEmphasized)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 10.dp
        val columns = when {
            maxWidth >= 620.dp -> 4
            maxWidth >= 300.dp -> 2
            else -> 1
        }
        val width = (maxWidth - gap * (columns - 1)) / columns
        val inlineNote = columns > 1 && !largeText() && options.size % columns == columns - 1
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(gap),
            horizontalAlignment = Alignment.CenterHorizontally) {
            for (row in options.chunked(columns)) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                    for (option in row) {
                        val selected = option == chosen
                        val corners = RoundedCornerShape(Shapes.Medium)
                        Column(
                            Modifier.width(width).clip(corners).background(Color.Black)
                                .border(if (selected) 2.dp else 1.dp, if (selected) Roles.Primary else Roles.OutlineVariant, corners)
                                .selectable(selected, role = Role.RadioButton) { onChoose(option) },
                        ) {
                            Box(Modifier.fillMaxWidth().aspectRatio(shape).clearAndSetSemantics {}) { picture(option) }
                            Row(
                                Modifier.fillMaxWidth().background(if (selected) Roles.SecondaryContainer else Roles.Surface)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(label(option), Modifier.weight(1f),
                                    style = M3Type.Label.copy(color = if (selected) Roles.Primary else Roles.OnSurfaceVariant))
                                if (selected) CheckMark(Roles.Primary, Modifier.size(16.dp))
                            }
                        }
                    }
                    if (inlineNote && row.size < columns) {
                        BasicText(note, Modifier.width(width).padding(horizontal = 12.dp), style = M3Type.Supporting)
                    }
                }
            }
            if (!inlineNote) BasicText(note, Modifier.padding(horizontal = 12.dp), style = M3Type.Supporting)
        }
    }
}

@Composable
private fun HearthSample(sample: ClockMoment) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val width = maxWidth
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(Expression.Idle, Modifier.size(width * .42f), seconds = { 0.0 })
            HearthDigits(sample.digits, width * .5f, width * .18f, { 1f }, Offset.Zero)
        }
    }
}
