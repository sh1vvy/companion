package com.sh1vvy.companion.cards

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as mix
import androidx.compose.ui.util.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sh1vvy.companion.R
import com.sh1vvy.companion.Scheme
import com.sh1vvy.companion.Motion
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What the home screen needs to show cards. Standby lays itself out around it: the face and clock step back
 * as [compact] goes to 1, and [content] opens up beneath them.
 *
 * @param compact 0 for standby, 1 with a card up; read while laying out
 * @param nudge sideways pull in px while a swipe starts from standby, so the screen follows the finger
 * @param fullScreen sideways only: the content takes the whole screen (words, not a card), the clock steps out
 *   and the face settles small into its seat in the bottom-right corner
 * @param content the card and its rail, sized from a hundredth of the card area's width
 */
class CardStage(
    val compact: () -> Float,
    val nudge: () -> Float = { 0f },
    val fullScreen: Boolean = false,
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
    active: Boolean = true,
    slide: () -> Float = { 0f },
    drop: () -> Float = { 0f },
    onAction: (CardAction) -> Unit = {},
    onClose: () -> Unit = {},
    onGo: (Card?) -> Unit = {},
) {
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Announce the destination without speaking private card contents.
    val labels = places.map { stringResource((it as? Brief)?.labelRes ?: it.kind.label) }
    val counts = labels.groupingBy { it }.eachCount()
    val seen = mutableMapOf<String, Int>()
    val destinations = labels.map { label ->
        val total = counts.getValue(label)
        if (total == 1) label else {
            val number = seen.getOrDefault(label, 0) + 1
            seen[label] = number
            stringResource(R.string.card_numbered, label, number, total)
        }
    }
    val destination = destinations.getOrNull(places.indexOfFirst { it.id == card.id })
        ?: stringResource((card as? Brief)?.labelRes ?: card.kind.label)
    // Keep drawing through the recede, but retire the pane and its actions immediately.
    Column(if (!active) modifier.clearAndSetSemantics {} else modifier.semantics {
        paneTitle = destination
        isTraversalGroup = true
        traversalIndex = 1f
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        CardView(
            card, now, nowMs, h24, unit, reveal, ink, onAction, onClose,
            Modifier.then(if (wide) Modifier.weight(1f, fill = false) else Modifier).width(unit * 82).graphicsLayer {
                val x = slide()
                val y = drop()
                translationX = x
                translationY = y
                // Fades as it's pulled away, and comes out of the dark as it arrives.
                val fadeX = if (size.width > 0f) (1f - abs(x) / (size.width * 0.9f)).coerceIn(0f, 1f) else 1f
                val fadeY = if (size.height > 0f) (1f - y / (size.height * 0.8f)).coerceIn(0f, 1f) else 1f
                alpha = fadeX * fadeY
                val scale = lerp(0.91f, 1f, reveal().coerceIn(0f, 1f)) * lerp(0.94f, 1f, fadeX * fadeY)
                scaleX = scale
                scaleY = scale
            },
        )
        Rail(places, destinations, card.id, unit, wide, ink, reveal, onGo)
    }
}

/** A dot for standby and one for each card; the one on show stretches into a dash. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Rail(places: List<Card>, destinations: List<String>, at: String, unit: Dp, wide: Boolean, ink: () -> Float, reveal: () -> Float, onGo: (Card?) -> Unit) {
    val target = if (wide) 48.dp else minOf(48.dp, unit * 82 / (places.size + 1))
    val standby = stringResource(R.string.standby)
    FlowRow(
        Modifier.semantics { isTraversalGroup = true; traversalIndex = 1f }
            .padding(top = unit * if (wide) 2 else 5)
            .rise(reveal, 4).graphicsLayer { alpha = ink() },
        horizontalArrangement = Arrangement.Center,
    ) {
        (listOf<Card?>(null) + places).forEachIndexed { index, place ->
            // A shelf insertion must not transfer focus to a different card at the old index.
            key(place?.id) {
                val on = place?.id == at
                // The dash stretches and warms as its card arrives, instead of jumping between dots.
                val stretch by animateFloatAsState(if (on) 1f else 0f, Motion.fastSpatial(), label = "rail")
                Box(
                    // A finger's height to aim at, however small the dots are drawn.
                    Modifier.size(target, maxOf(unit * 11, 48.dp))
                        .semantics { selected = on }
                        .pressable(if (place == null) standby else destinations[index - 1]) { onGo(place) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(unit * lerp(1.5f, 5f, stretch), unit * 1.5f).drawBehind {
                            drawRoundRect(mix(Scheme.outline, Scheme.primary, stretch.coerceIn(0f, 1f)), Offset.Zero, Size(size.width, size.height), CornerRadius(size.height / 2))
                        },
                    )
                }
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
    if (width > height) minOf(width * 0.4f, height * 0.75f) / 100f
    else minOf(width, height * 0.461f) / 100f

