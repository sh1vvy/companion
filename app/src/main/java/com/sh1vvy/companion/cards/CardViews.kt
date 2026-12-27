package com.sh1vvy.companion.cards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.lerp
import com.sh1vvy.companion.InstrumentSans
import com.sh1vvy.companion.R
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/**
 * One card, stateless. Sized from [unit], a hundredth of the phone's width, so it reads the same on any
 * screen and from across the room.
 *
 * @param reveal 0 to 1 as the card flows in; its rows rise one after another. Read while drawing.
 * @param nowMs wall clock, ticking each second while a song plays
 * @param ink how strongly everything is lit, 0 to 1; read while drawing
 */
@Composable
fun CardView(
    card: Card,
    now: ZonedDateTime,
    nowMs: Long,
    h24: Boolean,
    unit: Dp,
    reveal: () -> Float,
    ink: () -> Float,
    onAction: (CardAction) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val type = rememberType(unit)
    Column(
        modifier.graphicsLayer { alpha = ink() }.defaultMinSize(minHeight = unit * 97),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.rise(reveal, 0), verticalAlignment = Alignment.CenterVertically) {
            val glyph = if (card is Brief) {
                if (card.evening) Glyph.Moon else Glyph.Sun
            } else card.kind.glyph
            GlyphIcon(glyph, unit * 6, Gold)
            Spacer(Modifier.width(unit * 2))
            BasicText(
                when (card) {
                    is Brief -> card.label
                    is Push -> card.title.ifEmpty { stringResource(card.kind.label) }
                    is WeatherCard -> card.place
                    is PlaybackCard -> card.service
                    else -> stringResource(card.kind.label)
                },
                Modifier.weight(1f), style = type.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Box(
                Modifier.size(44.dp).pressable(stringResource(R.string.card_close), onClose),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.Close, unit * 4.4f, Quiet) }
        }
        when (card) {
            is Brief -> {
                BasicText(if (card.evening) "Rest well" else "Good morning",
                    Modifier.padding(top = unit * 2).rise(reveal, 1), style = type.headline)
                val date = cardDate(card.day, LocalConfiguration.current.locales[0])
                BasicText(date, Modifier.padding(bottom = unit * 3).rise(reveal, 1), style = type.small)
                card.rows.forEachIndexed { index, (icon, words) ->
                    Row(Modifier.padding(vertical = unit * 2).rise(reveal, index + 2),
                        verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(icon, unit * 5, Gold)
                        Spacer(Modifier.width(unit * 3))
                        BasicText(words, style = type.event, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            is Push -> BasicText(
                card.text, Modifier.padding(top = unit * 4).rise(reveal, 1),
                style = if (card.text.length > 60) type.body else type.headline,
                maxLines = 8, overflow = TextOverflow.Ellipsis,
            )
            is WeatherCard -> WeatherBody(card, h24, type, unit, reveal)
            is TodayCard -> TodayBody(card, h24, type, unit, reveal)
            is AlarmCard -> AlarmBody(card, now, h24, type, unit, reveal, onAction)
            is PlaybackCard -> PlaybackBody(card, nowMs, type, unit, reveal, onAction)
            is ReminderCard -> ReminderBody(card, now, h24, type, unit, reveal, onAction)
            is DeliveryCard -> DeliveryBody(card, type, unit, reveal)
        }
    }
}

val CardKind.label: Int
    get() = when (this) {
        CardKind.Weather -> R.string.card_weather
        CardKind.Today -> R.string.card_today
        CardKind.Alarm -> R.string.card_alarm
        CardKind.Playback -> R.string.card_music
        CardKind.Reminder -> R.string.card_reminder
        CardKind.Delivery -> R.string.card_delivery
        CardKind.Generic -> R.string.card_generic
    }

@Composable
private fun WeatherBody(card: WeatherCard, h24: Boolean, type: Type, unit: Dp, reveal: () -> Float) {
    Row(Modifier.fillMaxWidth().padding(top = unit * 2).rise(reveal, 1), verticalAlignment = Alignment.CenterVertically) {
        BasicText("${card.nowC}°", style = type.huge)
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            BasicText(card.summary, style = type.body.copy(textAlign = TextAlign.End), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val range = listOfNotNull(
                card.highC?.let { stringResource(R.string.weather_high, it) },
                card.lowC?.let { stringResource(R.string.weather_low, it) },
            ).joinToString("   ")
            if (range.isNotEmpty()) BasicText(range, style = type.small)
        }
    }
    SunOverHills(Modifier.padding(vertical = unit * 1.5f).rise(reveal, 2))
    if (card.hours.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().rise(reveal, 3), horizontalArrangement = Arrangement.SpaceBetween) {
            card.hours.take(5).forEach { hour ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(spokenTime(hour.at, h24, tight = true), style = type.small)
                    Spacer(Modifier.height(unit * 1.5f))
                    BasicText("${hour.c}°", style = type.body)
                }
            }
        }
    }
}

@Composable
private fun TodayBody(card: TodayCard, h24: Boolean, type: Type, unit: Dp, reveal: () -> Float) {
    val locale = LocalConfiguration.current.locales[0]
    BasicText(cardDate(card.day, locale), Modifier.padding(top = unit * 4, bottom = unit).rise(reveal, 1), style = type.headline)
    if (card.events.isEmpty()) BasicText(stringResource(R.string.today_clear), Modifier.padding(top = unit * 3).rise(reveal, 2), style = type.small)
    card.events.take(3).forEachIndexed { i, event ->
        Marked(event.at?.let { spokenTime(it, h24) }, event.title, Ember, type, unit, Modifier.rise(reveal, 2 + i))
    }
}

@Composable
private fun AlarmBody(card: AlarmCard, now: ZonedDateTime, h24: Boolean, type: Type, unit: Dp, reveal: () -> Float, onAction: (CardAction) -> Unit) {
    val (digits, half) = bigTime(card.at.toLocalTime(), h24)
    BasicText(
        buildAnnotatedString {
            append(digits)
            if (half != null) withStyle(SpanStyle(fontSize = type.small.fontSize, color = Low, letterSpacing = 0.em)) { append(" $half") }
        },
        Modifier.padding(top = unit * 2).rise(reveal, 1), style = type.huge,
    )
    val day = dayWord(card.at.toLocalDate(), now.toLocalDate(), stringResource(R.string.today), stringResource(R.string.tomorrow), LocalConfiguration.current.locales[0])
    val about = when {
        card.skipped -> stringResource(R.string.alarm_skipped, day)
        card.repeats != null -> "$day · ${card.repeats}"
        else -> day
    }
    BasicText(about, Modifier.rise(reveal, 2), style = type.small)
    if (card.canSkip) {
        Pill(
            stringResource(if (card.skipped) R.string.alarm_restore else R.string.alarm_skip), type, unit,
            Modifier.fillMaxWidth().padding(top = unit * 7).rise(reveal, 3),
        ) { onAction(CardAction.Skip) }
    }
}

@Composable
private fun PlaybackBody(card: PlaybackCard, nowMs: Long, type: Type, unit: Dp, reveal: () -> Float, onAction: (CardAction) -> Unit) {
    BasicText(card.title, Modifier.padding(top = unit * 4, bottom = unit).rise(reveal, 1), style = type.headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
    BasicText(card.artist, Modifier.rise(reveal, 1), style = type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    val at = card.positionAt(nowMs)
    if (card.id == MUSE_SLOT) {
        BasicText(
            stringResource(if (card.playing) R.string.music_playing else R.string.music_paused),
            Modifier.padding(top = unit * 5).rise(reveal, 2), style = type.label,
        )
    } else {
        Seek(at, card.lengthS, unit, Modifier.padding(top = unit * 5).rise(reveal, 2)) { onAction(CardAction.Seek(it)) }
    }
    Row(Modifier.fillMaxWidth().padding(top = unit).rise(reveal, 2)) {
        BasicText(minutesAndSeconds(at), style = type.small)
        Spacer(Modifier.weight(1f))
        BasicText(minutesAndSeconds(card.lengthS), style = type.small)
    }
    if (card.id == MUSE_SLOT) return
    Row(
        Modifier.fillMaxWidth().padding(top = unit * 3).rise(reveal, 3),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(unit * 14).pressable(stringResource(R.string.music_previous)) { onAction(CardAction.Previous) }, contentAlignment = Alignment.Center) {
            Transport(Transport.Previous, unit * 6, Light)
        }
        Box(
            Modifier.size(unit * 14).background(Play, CircleShape)
                .pressable(stringResource(if (card.playing) R.string.music_pause else R.string.music_play)) { onAction(CardAction.PlayPause) },
            contentAlignment = Alignment.Center,
        ) { Transport(if (card.playing) Transport.Pause else Transport.Play, unit * 5, Color.Black) }
        Box(Modifier.size(unit * 14).pressable(stringResource(R.string.music_next)) { onAction(CardAction.Next) }, contentAlignment = Alignment.Center) {
            Transport(Transport.Next, unit * 6, Light)
        }
    }
}

@Composable
private fun ReminderBody(card: ReminderCard, now: ZonedDateTime, h24: Boolean, type: Type, unit: Dp, reveal: () -> Float, onAction: (CardAction) -> Unit) {
    BasicText(card.title, Modifier.padding(top = unit * 4, bottom = unit).rise(reveal, 1), style = type.headline, maxLines = 3, overflow = TextOverflow.Ellipsis)
    val day = dayWord(card.at.toLocalDate(), now.toLocalDate(), stringResource(R.string.today), stringResource(R.string.tomorrow), LocalConfiguration.current.locales[0])
    BasicText(
        if (card.done) stringResource(R.string.reminder_done) else stringResource(R.string.day_at, day, spokenTime(card.at.toLocalTime(), h24)),
        Modifier.rise(reveal, 2), style = type.small,
    )
    if (card.id == MUSE_SLOT) return
    Row(Modifier.fillMaxWidth().padding(top = unit * 7).rise(reveal, 3), horizontalArrangement = Arrangement.SpaceBetween) {
        Pill(stringResource(if (card.done) R.string.undo else R.string.done), type, unit) { onAction(CardAction.Done) }
        if (!card.done && !card.snoozed) Pill(stringResource(R.string.reminder_later, SNOOZE_MIN), type, unit) { onAction(CardAction.Later(SNOOZE_MIN)) }
    }
}

@Composable
private fun DeliveryBody(card: DeliveryCard, type: Type, unit: Dp, reveal: () -> Float) {
    BasicText(card.title, Modifier.padding(top = unit * 4, bottom = unit).rise(reveal, 1), style = type.headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
    card.detail?.let { BasicText(it, Modifier.rise(reveal, 1), style = type.small, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    card.steps.take(3).forEachIndexed { i, step ->
        Marked(step.`when`, step.what, if (step.done) Ember else Ash, type, unit, Modifier.rise(reveal, 2 + i))
    }
}

/** A line of the day: its time above, what happens below, a thin mark down the left. */
@Composable
private fun Marked(above: String?, what: String, mark: Color, type: Type, unit: Dp, modifier: Modifier) {
    Column(
        modifier.padding(top = unit * 5)
            .drawBehind { drawRect(mark, size = Size(2.dp.toPx(), size.height)) }
            .padding(start = unit * 4),
    ) {
        above?.let { BasicText(it, Modifier.padding(bottom = unit), style = type.small) }
        BasicText(what, style = type.event, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Pill(text: String, type: Type, unit: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp)
            .background(PillFill, RoundedCornerShape(50))
            .pressable(null, onClick)
            .padding(horizontal = unit * 5, vertical = unit * 3.5f),
        contentAlignment = Alignment.Center,
    ) { BasicText(text, style = type.body.copy(color = PillInk, textAlign = TextAlign.Center), maxLines = 1) }
}

/** The song's place: drag or tap anywhere along it. Drags here never turn into swipes. */
@Composable
private fun Seek(at: Int, length: Int, unit: Dp, modifier: Modifier, onSeek: (Int) -> Unit) {
    var dragging by remember { mutableFloatStateOf(-1f) }
    val seek by rememberUpdatedState(onSeek)
    val label = stringResource(R.string.music_seek)
    Canvas(
        modifier.fillMaxWidth().height(32.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..length.coerceAtLeast(1).toFloat())
                setProgress { seek(it.roundToInt()); true }
            }
            .pointerInput(length) {
                detectTapGestures { seek((it.x / size.width * length).roundToInt().coerceIn(0, length)) }
            }
            .pointerInput(length) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { seek((dragging * length).roundToInt()); dragging = -1f },
                    onDragCancel = { dragging = -1f },
                ) { change, dx ->
                    change.consume()
                    dragging = (dragging + dx / size.width).coerceIn(0f, 1f)
                }
            },
    ) {
        val share = if (dragging >= 0f) dragging else if (length > 0) at.toFloat() / length else 0f
        val y = size.height / 2
        val track = 3.dp.toPx()
        drawRoundRect(Ash, Offset(0f, y - track / 2), Size(size.width, track), CornerRadius(track))
        drawRoundRect(Gold, Offset(0f, y - track / 2), Size(size.width * share, track), CornerRadius(track))
        drawCircle(Gold, (unit * 2f).toPx(), Offset(size.width * share, y))
    }
}

private enum class Transport { Previous, Play, Pause, Next }

@Composable
private fun Transport(kind: Transport, size: Dp, color: Color) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        fun triangle(left: Float, right: Float) = Path().apply {
            // Points the way from left to right; a reversed pair points back.
            moveTo(left, h * 0.18f); lineTo(right, h / 2); lineTo(left, h * 0.82f); close()
        }
        when (kind) {
            Transport.Play -> drawPath(triangle(w * 0.24f, w * 0.88f), color)
            Transport.Pause -> {
                drawRoundRect(color, Offset(w * 0.2f, h * 0.15f), Size(w * 0.2f, h * 0.7f), CornerRadius(w * 0.04f))
                drawRoundRect(color, Offset(w * 0.6f, h * 0.15f), Size(w * 0.2f, h * 0.7f), CornerRadius(w * 0.04f))
            }
            Transport.Next -> { drawPath(triangle(0f, w / 2), color); drawPath(triangle(w / 2, w), color) }
            Transport.Previous -> { drawPath(triangle(w, w / 2), color); drawPath(triangle(w / 2, 0f), color) }
        }
    }
}

/** A quiet press: it sinks a little under the finger, with no ripple lighting up the black. */
@Composable
internal fun Modifier.pressable(label: String?, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    return this
        .graphicsLayer { val s = if (pressed) 0.94f else 1f; scaleX = s; scaleY = s }
        .clickable(source, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
}

/** Rows arrive one after another as the card flows in: up a little and out of the dark. */
internal fun Modifier.rise(reveal: () -> Float, order: Int): Modifier = graphicsLayer {
    val p = ((reveal() - order * RISE_STAGGER) / (1f - 5 * RISE_STAGGER)).coerceIn(0f, 1f)
    val eased = 1f - (1f - p) * (1f - p) * (1f - p)
    alpha = eased
    translationY = lerp(14.dp.toPx(), 0f, eased)
}

internal class Type(
    val label: TextStyle, val headline: TextStyle, val huge: TextStyle,
    val body: TextStyle, val event: TextStyle, val small: TextStyle,
)

@Composable
internal fun rememberType(unit: Dp): Type {
    val density = LocalDensity.current
    return remember(unit, density) {
        fun size(k: Float): TextUnit = with(density) { (unit * k).toSp() }
        val base = TextStyle(color = Light, fontFamily = InstrumentSans, fontSize = size(5f), lineHeight = size(7f))
        Type(
            label = base.copy(color = Gold, fontSize = size(4.8f)),
            headline = base.copy(fontSize = size(8.8f), lineHeight = size(9.9f), letterSpacing = (-0.04).em),
            huge = base.copy(fontSize = size(17f), lineHeight = size(19f), letterSpacing = (-0.06).em, fontFeatureSettings = "tnum"),
            body = base,
            event = base.copy(fontSize = size(5.6f), lineHeight = size(7.4f)),
            small = base.copy(color = Low, fontSize = size(4.4f), lineHeight = size(6f)),
        )
    }
}

private const val RISE_STAGGER = 0.07f
private const val SNOOZE_MIN = 15

internal val Light = Color(0xFFF4E4CC)
internal val Low = Color(0xFFAD9E8D)
internal val Gold = Color(0xFFFFB35C)
internal val Quiet = Color(0xFF938574)
private val Ember = Color(0xFFCD8947)
internal val Ash = Color(0xFF504337)
private val PillFill = Color(0xFF261C12)
private val PillInk = Color(0xFFFFCC91)
private val Play = Color(0xFFEDBF88)
