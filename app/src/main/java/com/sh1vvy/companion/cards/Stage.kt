package com.sh1vvy.companion.cards

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt

/**
 * What the home screen needs to show a card: the clock steps back as [compact] goes to 1, Muse travels to [muse]'s
 * seat and turns into its shape, and [content] takes the screen.
 *
 * @param compact 0 for standby, 1 with a card up; read while drawing
 * @param nudge sideways pull in px while a swipe starts from standby, so the screen follows the finger
 */
class CardStage(
    val compact: () -> Float,
    val nudge: () -> Float = { 0f },
    val muse: MuseSpot,
    val content: @Composable () -> Unit,
)

/**
 * Takes only [share] of the content's room along one side, fading it to match, so neighbours glide closed as
 * it goes. Read while laying out.
 */
fun Modifier.fold(vertical: Boolean = true, share: () -> Float): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val s = share().coerceIn(0f, 1f)
    val w = if (vertical) p.width else (p.width * s).roundToInt()
    val h = if (vertical) (p.height * s).roundToInt() else p.height
    layout(w, h) {
        if (s > 0f) p.placeWithLayer(0, 0) { alpha = s }
    }
}
