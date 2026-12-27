package com.sh1vvy.companion.cards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sh1vvy.companion.R
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the home screen needs to show cards. Standby lays itself out around it: the face and clock step back
 * as [compact] goes to 1, and [content] opens up beneath them.
 *
 * @param compact 0 for standby, 1 with a card up; read while laying out
 * @param nudge sideways pull in px while a swipe starts from standby, so the screen follows the finger
 * @param content the card and its rail, sized from a hundredth of the card area's width
 */
class CardStage(
    val compact: () -> Float,
    val nudge: () -> Float = { 0f },
    val content: @Composable (unit: Dp) -> Unit,
)

/**
 * The card on show and the rail of places beneath it. Stateless.
 *
 * @param places every card that can be swiped to; standby is the first dot
 * @param slide sideways offset in px while dragged or arriving; read while drawing
 * @param drop downward offset in px while pulled toward standby; read while drawing
 */
@Composable
fun CardDeckView(
    places: List<Card>,
    card: Card,
    now: ZonedDateTime,
    nowMs: Long,
    h24: Boolean,
    unit: Dp,
    reveal: () -> Float,
    ink: () -> Float,
    modifier: Modifier = Modifier,
    slide: () -> Float = { 0f },
    drop: () -> Float = { 0f },
    onAction: (CardAction) -> Unit = {},
    onClose: () -> Unit = {},
    onGo: (Card?) -> Unit = {},
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        CardView(
            card, now, nowMs, h24, unit, reveal, ink, onAction, onClose,
            Modifier.width(unit * 82).graphicsLayer {
                val x = slide()
                val y = drop()
                translationX = x
                translationY = y
                // Fades as it's pulled away, and comes out of the dark as it arrives.
                alpha = (1f - abs(x) / (size.width * 0.9f)).coerceIn(0f, 1f) * (1f - y / (size.height * 0.8f)).coerceIn(0f, 1f)
            },
        )
        Rail(places, card.id, unit, ink, reveal, onGo)
    }
}

/** A dot for standby and one for each card; the one on show stretches into a dash. */
@Composable
private fun Rail(places: List<Card>, at: String, unit: Dp, ink: () -> Float, reveal: () -> Float, onGo: (Card?) -> Unit) {
    val standby = stringResource(R.string.standby)
    Row(Modifier.padding(top = unit * 5).rise(reveal, 4).graphicsLayer { alpha = ink() }) {
        (listOf<Card?>(null) + places).forEach { place ->
            val on = place?.id == at
            Box(
                Modifier.size(unit * 8, unit * 11).pressable((place as? Brief)?.label ?: place?.kind?.label?.let { stringResource(it) } ?: standby) { onGo(place) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(if (on) unit * 5 else unit * 1.5f, unit * 1.5f).drawBehind {
                        drawRoundRect(if (on) Gold else Ash, Offset.Zero, Size(size.width, size.height), CornerRadius(size.height / 2))
                    },
                )
            }
        }
    }
}

/** Lays the content out smaller, as if it were: it takes the room it seems to take. Read while laying out. */
fun Modifier.shrink(scale: () -> Float): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val s = scale()
    val w = (p.width * s).roundToInt()
    val h = (p.height * s).roundToInt()
    layout(w, h) {
        p.placeWithLayer((w - p.width) / 2, (h - p.height) / 2) {
            scaleX = s
            scaleY = s
        }
    }
}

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

/** The card area's unit for a screen this size: a hundredth of the phone's width, upright. */
fun cardUnit(width: Dp, height: Dp): Dp =
    if (width > height) minOf(width * 0.4f, height * 0.9f) / 100f
    else minOf(width, height * 0.461f) / 100f

