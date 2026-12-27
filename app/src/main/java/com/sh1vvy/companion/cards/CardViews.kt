package com.sh1vvy.companion.cards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.res.pluralStringResource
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
                    is MovieCard -> card.cinema ?: stringResource(card.kind.label)
                    else -> stringResource(card.kind.label)
                },
                Modifier.weight(1f), style = type.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Box(
                Modifier.size(48.dp).pressable(stringResource(R.string.card_close), onClose),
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
            is MovieCard -> MovieBody(card, now, h24, type, unit, reveal)
            is JournalCard -> JournalBody(card, h24, type, unit, reveal, onAction)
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
        CardKind.Movie -> R.string.card_movie
        CardKind.Journal -> R.string.card_journal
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
    if (card.id == MUSE_SLOT || !card.controls.seek || card.lengthS == 0) {
        BasicText(
            stringResource(if (card.playing) R.string.music_playing else R.string.music_paused),
            Modifier.padding(top = unit * 5).rise(reveal, 2), style = type.label,
        )
    } else {
        Seek(at, card.lengthS, unit, Modifier.padding(top = unit * 5).rise(reveal, 2)) { onAction(CardAction.Seek(it)) }
    }
    if (card.lengthS > 0) Row(Modifier.fillMaxWidth().padding(top = unit).rise(reveal, 2)) {
        BasicText(minutesAndSeconds(at), style = type.small)
        Spacer(Modifier.weight(1f))
        BasicText(minutesAndSeconds(card.lengthS), style = type.small)
    }
    if (card.id == MUSE_SLOT) return
    Row(
        Modifier.fillMaxWidth().padding(top = unit * 3).rise(reveal, 3),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (card.controls.previous) Box(Modifier.size(unit * 14).pressable(stringResource(R.string.music_previous)) { onAction(CardAction.Previous) }, contentAlignment = Alignment.Center) {
            Transport(Transport.Previous, unit * 6, Light)
        }
        if (card.controls.toggle) Box(
            Modifier.size(unit * 14).background(Play, CircleShape)
                .pressable(stringResource(if (card.playing) R.string.music_pause else R.string.music_play)) { onAction(CardAction.PlayPause) },
            contentAlignment = Alignment.Center,
        ) { Transport(if (card.playing) Transport.Pause else Transport.Play, unit * 5, Color.Black) }
        if (card.controls.next) Box(Modifier.size(unit * 14).pressable(stringResource(R.string.music_next)) { onAction(CardAction.Next) }, contentAlignment = Alignment.Center) {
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
    if (card.id == MUSE_SLOT) {
        // Muse's card can be kept as a reminder of the phone's own, once, while it's still to come.
        // As tall as the pill it replaces, so nothing moves under the finger.
        if (card.kept) Box(Modifier.padding(top = unit * 7).heightIn(min = 48.dp).padding(vertical = unit * 3.5f).rise(reveal, 3), contentAlignment = Alignment.CenterStart) {
            BasicText(stringResource(R.string.reminder_kept), style = type.body.copy(color = Gold), maxLines = 1)
        }
        else if (card.at.isAfter(now)) Row(Modifier.padding(top = unit * 7).rise(reveal, 3)) {
            Pill(stringResource(R.string.reminder_keep), type, unit) { onAction(CardAction.Keep) }
        }
        return
    }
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

@Composable
private fun MovieBody(card: MovieCard, now: ZonedDateTime, h24: Boolean, type: Type, unit: Dp, reveal: () -> Float) {
    val locale = LocalConfiguration.current.locales[0]
    val timings = card.timings.take(4)
    val hasStub = timings.isNotEmpty() || card.seats != null || card.screen != null
    val density = LocalDensity.current
    val micro = remember(unit, density) {
        with(density) {
            TextStyle(
                color = Low, fontFamily = InstrumentSans,
                fontSize = (unit * 3.1f).toSp(), lineHeight = (unit * 4.2f).toSp(),
                letterSpacing = 0.09.em,
            )
        }
    }
    val titleStyle = remember(unit, density, card.title.length) {
        if (card.title.length <= 24) type.headline
        else with(density) { type.headline.copy(fontSize = (unit * 7.1f).toSp(), lineHeight = (unit * 8.4f).toSp()) }
    }

    Column(Modifier.fillMaxWidth().padding(top = unit * 3).rise(reveal, 1)) {
        Column(
            Modifier.fillMaxWidth().ticketPosterFrame(unit, hasStub)
                .padding(horizontal = unit * 5.5f, vertical = unit * 5f),
        ) {
            if (card.format != null || card.date != null) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = unit * 3f),
                    horizontalArrangement = if (card.format != null) Arrangement.SpaceBetween else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    card.format?.let { fmt ->
                        Box(
                            Modifier.weight(1f, fill = false)
                                .then(if (card.date != null) Modifier.padding(end = unit * 2.5f) else Modifier)
                                .border(1.dp, Ember.copy(alpha = 0.72f), RoundedCornerShape(unit * 1.4f))
                                .padding(horizontal = unit * 2.2f, vertical = unit * 0.7f),
                        ) {
                            BasicText(
                                fmt,
                                style = micro.copy(color = Gold, letterSpacing = 0.06.em),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    card.date?.let { day ->
                        BasicText(
                            shortDate(day, now.toLocalDate(), stringResource(R.string.today), stringResource(R.string.tomorrow), locale),
                            style = type.small, maxLines = 1,
                        )
                    }
                }
            }
            BasicText(card.title, style = titleStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }

        if (hasStub) {
            Column(
                Modifier.fillMaxWidth().ticketStubFrame(unit)
                    .padding(horizontal = unit * 5.5f, vertical = unit * 4.4f),
            ) {
                Column(Modifier.fillMaxWidth().rise(reveal, 2)) {
                    if (timings.size > 1) {
                        BasicText(stringResource(R.string.movie_showtimes).uppercase(locale), style = micro)
                        val tight = timings.size >= 4
                        val chipText = remember(unit, density, tight) {
                            with(density) {
                                type.small.copy(
                                    color = Light,
                                    fontSize = (unit * if (tight) 3.45f else 4.3f).toSp(),
                                    lineHeight = (unit * 4.8f).toSp(),
                                    fontFeatureSettings = "tnum",
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(top = unit * 2.2f),
                            horizontalArrangement = Arrangement.spacedBy(unit * if (tight) 1.4f else 1.8f),
                        ) {
                            timings.forEach { t ->
                                Box(
                                    Modifier.weight(1f)
                                        .border(1.dp, Ash, RoundedCornerShape(unit * 1.8f))
                                        .padding(horizontal = unit * 0.8f, vertical = unit * 1.9f),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(spokenTime(t, h24, tight = tight), style = chipText, maxLines = 1)
                                }
                            }
                        }
                        if (card.screen != null || card.seats != null) {
                            MovieStubRow(null, card.screen, card.seats, h24, micro, type, unit, locale, Modifier.padding(top = unit * 3.4f))
                        }
                    } else {
                        MovieStubRow(timings.firstOrNull(), card.screen, card.seats, h24, micro, type, unit, locale)
                    }
                }
            }
        }
    }
}

@Composable
private fun MovieStubRow(
    show: java.time.LocalTime?,
    screen: String?,
    seats: String?,
    h24: Boolean,
    micro: TextStyle,
    type: Type,
    unit: Dp,
    locale: java.util.Locale,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(unit * 3f),
        verticalAlignment = Alignment.Top,
    ) {
        val count = listOfNotNull(show, screen, seats).size
        show?.let { at ->
            StubCell(
                label = stringResource(R.string.movie_show).uppercase(locale),
                value = spokenTime(at, h24),
                color = Light,
                micro = micro,
                valueStyle = type.event.copy(fontFeatureSettings = "tnum"),
                align = Alignment.Start,
                unit = unit,
                modifier = Modifier.weight(1f),
            )
        }
        screen?.let { hall ->
            val align = when {
                count == 2 && show != null -> Alignment.End
                count == 3 -> Alignment.CenterHorizontally
                else -> Alignment.Start
            }
            StubCell(
                label = stringResource(R.string.movie_screen).uppercase(locale),
                value = hall,
                color = Light,
                micro = micro,
                valueStyle = type.event,
                align = align,
                unit = unit,
                modifier = Modifier.weight(1f),
            )
        }
        seats?.let { seat ->
            StubCell(
                label = stringResource(R.string.movie_seats).uppercase(locale),
                value = seat,
                color = Gold,
                micro = micro,
                valueStyle = type.event,
                align = if (count > 1) Alignment.End else Alignment.Start,
                unit = unit,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StubCell(
    label: String,
    value: String,
    color: Color,
    micro: TextStyle,
    valueStyle: TextStyle,
    align: Alignment.Horizontal,
    unit: Dp,
    modifier: Modifier = Modifier,
) {
    val textAlign = when (align) {
        Alignment.End -> TextAlign.End
        Alignment.CenterHorizontally -> TextAlign.Center
        else -> TextAlign.Start
    }
    Column(modifier, horizontalAlignment = align) {
        BasicText(label, style = micro.copy(textAlign = textAlign), maxLines = 1)
        BasicText(
            value,
            Modifier.padding(top = unit * 1.1f),
            style = valueStyle.copy(color = color, textAlign = textAlign),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Today's page: a notebook margin down the left with each entry's time beside it, faint rules between. The
 * newest few, so the card stays calm however much was written. Muse's copy shows only what it just added.
 */
@Composable
private fun JournalBody(card: JournalCard, h24: Boolean, type: Type, unit: Dp, reveal: () -> Float, onAction: (CardAction) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    BasicText(
        if (card.evening) stringResource(R.string.journal_evening) else cardDate(card.day, locale),
        Modifier.padding(top = unit * 4, bottom = unit).rise(reveal, 1), style = type.headline, maxLines = 3,
    )
    if (card.evening) BasicText(stringResource(R.string.journal_evening_about), Modifier.rise(reveal, 1), style = type.small)
    val shown = card.entries.takeLast(JOURNAL_SHOWN)
    if (shown.isEmpty() && !card.evening) {
        BasicText(stringResource(R.string.journal_empty), Modifier.padding(top = unit * 3).rise(reveal, 2), style = type.small)
    }
    if (shown.isNotEmpty()) Column(
        Modifier.fillMaxWidth().padding(top = unit * 4).rise(reveal, 2)
            // The margin, as ruled in an exercise book.
            .drawBehind { drawRect(Margin, Offset(unit.toPx() * 15, 0f), Size(1.dp.toPx(), size.height)) },
    ) {
        val earlier = card.entries.size - shown.size
        if (earlier > 0) BasicText(
            pluralStringResource(R.plurals.journal_earlier, earlier, earlier),
            Modifier.padding(start = unit * 19, bottom = unit * 2), style = type.small,
        )
        shown.forEachIndexed { i, line ->
            Row(
                Modifier.fillMaxWidth()
                    .drawBehind { if (i < shown.lastIndex) drawRect(Ruled, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }
                    .padding(vertical = unit * 2.6f),
            ) {
                BasicText(
                    spokenTime(line.at, h24, tight = true), Modifier.width(unit * 15).padding(end = unit * 2, top = unit * 0.6f),
                    style = type.small.copy(fontFeatureSettings = "tnum", textAlign = TextAlign.End), maxLines = 1,
                )
                Column(Modifier.padding(start = unit * 4)) {
                    BasicText(line.title, style = type.event, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    line.body?.let { BasicText(it, Modifier.padding(top = unit * 0.6f), style = type.small, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
    if (card.id == MUSE_SLOT) {
        Box(Modifier.padding(top = unit * 5).heightIn(min = 48.dp).padding(vertical = unit * 3.5f).rise(reveal, 3), contentAlignment = Alignment.CenterStart) {
            BasicText(stringResource(R.string.journal_added), style = type.body.copy(color = Gold), maxLines = 1)
        }
        return
    }
    Row(Modifier.padding(top = unit * 6).rise(reveal, 3)) {
        Pill(stringResource(if (card.evening) R.string.journal_write_it else R.string.journal_write), type, unit) { onAction(CardAction.Write) }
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
    // Sinks and settles on a soft spring rather than snapping, so a quick tap still reads as a press.
    val sink = animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.72f, stiffness = 700f), label = "press")
    return this
        .graphicsLayer { val s = sink.value; scaleX = s; scaleY = s }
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
private const val JOURNAL_SHOWN = 3
private val Margin = Color(0xFF6B3F2A)
private val Ruled = Color(0xFF2A2119)

internal val Light = Color(0xFFF4E4CC)
internal val Low = Color(0xFFAD9E8D)
internal val Gold = Color(0xFFFFB35C)
// Readable as a mark (3:1) even when a card is dimmed to 0.6 at night.
internal val Quiet = Color(0xFFA29382)
private val Ember = Color(0xFFCD8947)
internal val Ash = Color(0xFF504337)
private val PillFill = Color(0xFF261C12)
private val PillInk = Color(0xFFFFCC91)
private val Play = Color(0xFFEDBF88)
