package com.sh1vvy.companion.cards

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.sh1vvy.companion.R
import com.sh1vvy.companion.Scheme

val CardKind.label: Int
    get() = when (this) {
        CardKind.Weather -> R.string.card_weather
        CardKind.Today -> R.string.card_today
        CardKind.Alarm -> R.string.card_alarm
        CardKind.Playback -> R.string.card_music
        CardKind.Reminder -> R.string.card_reminder
        CardKind.Delivery -> R.string.card_delivery
        CardKind.Movie -> R.string.card_movie
        CardKind.Journal -> R.string.card_journal
        CardKind.Generic -> R.string.card_generic
    }

/** A quiet press: it sinks a little under the finger, with no ripple lighting up the black. */
@Composable
internal fun Modifier.pressable(
    label: String?,
    enabled: Boolean = true,
    source: MutableInteractionSource = remember { MutableInteractionSource() },
    onClick: () -> Unit,
): Modifier {
    val pressed by source.collectIsPressedAsState()
    // Sinks and settles on a soft spring rather than snapping, so a quick tap still reads as a press.
    val sink = animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.72f, stiffness = 700f), label = "press")
    return this
        .graphicsLayer { val s = sink.value; scaleX = s; scaleY = s }
        .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
}

// Shared with Customize and the journal's page.
internal val Light = Scheme.onSurface
internal val Low = Scheme.onSurfaceVariant
internal val Gold = Scheme.primary
internal val Ash = Scheme.outlineVariant
