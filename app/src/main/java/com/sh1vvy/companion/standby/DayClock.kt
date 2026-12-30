package com.sh1vvy.companion.standby

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.text.style.TextAlign
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.sh1vvy.companion.R
import com.sh1vvy.companion.cards.*
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import com.sh1vvy.companion.clocks.LocalClockFont

data class HomeDial(val weather: String?, val line: HomeLine?)
data class HomeLine(
    val icon: Glyph, val text: String,
    val headline: String = text, val detail: String? = null,
)

// Use the existing minute tick and the already filtered deck. No additional idle timer.
internal fun homeLine(
    cards: List<Card>, now: ZonedDateTime, h24: Boolean, active: Boolean, audio: String,
    elapsedMs: () -> Long = SystemClock::elapsedRealtime,
): HomeLine? {
    val lines = mutableListOf<HomeLine>()
    val events = cards.filterIsInstance<TodayCard>().filter { it.day == now.toLocalDate() }
        .flatMap { it.events }.filter { it.title.isNotBlank() }
    val minute = now.toLocalTime().truncatedTo(ChronoUnit.MINUTES)
    val next = events.filter { it.at?.let { time -> time >= minute } == true }.minByOrNull { it.at!! }
        ?: events.firstOrNull { it.at == null }
    next?.let { event ->
        val at = event.at?.let { spokenTime(it, h24) }
        lines += HomeLine(Glyph.Calendar, at?.let { "$it   " }.orEmpty() + event.title, event.title, at)
    }
    val track = cards.filterIsInstance<PlaybackCard>().lastOrNull {
        it.playing && it.positionAt(if (it.id == LOCAL_PLAYBACK) elapsedMs() else now.toInstant().toEpochMilli()) < it.lengthS
    }
    if (track != null) {
        val parts = listOf(track.title, track.artist).filter { it.isNotBlank() }
        val music = HomeLine(Glyph.Music, parts.joinToString(" · "), parts.firstOrNull().orEmpty(), parts.getOrNull(1))
        if (track.id == MUSE_SLOT) return music
        lines += music
    } else if (active) lines += HomeLine(Glyph.Music, audio)
    cards.filterIsInstance<DeliveryCard>().lastOrNull()?.let { parcel ->
        val status = parcel.detail?.takeIf { it.isNotBlank() } ?: parcel.steps.lastOrNull { it.done }?.what
        val delivery = HomeLine(Glyph.Parcel, listOfNotNull(parcel.title, status).joinToString(" · "), parcel.title, status)
        if (parcel.id == MUSE_SLOT) return delivery
        lines += delivery
    }
    return if (lines.isEmpty()) null else lines[Math.floorMod(now.toEpochSecond() / 60, lines.size.toLong()).toInt()]
}

/** The home words with the phone upright. */
@Composable
internal fun DayClock(
    time: String, date: String, home: HomeDial, alarm: String?, width: Dp, size: Dp,
    ink: () -> Float, digitOffset: Offset, wake: @Composable () -> Unit,
) {
    val fit = fitLine(11, 15)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HearthDigits(time, width, size, ink, digitOffset)
        Column(Modifier.widthIn(max = width).graphicsLayer { alpha = ink() }, horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.width(width).padding(top = 14.dp), Arrangement.SpaceBetween) {
                BasicText(date, Modifier.weight(1f, fill = false), style = labelStyle, maxLines = 1, autoSize = fit, overflow = TextOverflow.Ellipsis)
                home.weather?.let {
                    Spacer(Modifier.width(12.dp))
                    BasicText(it, Modifier.widthIn(max = width * .46f), style = labelStyle, autoSize = fit, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                }
            }
            home.line?.let { Box(Modifier.width(width).padding(top = 8.dp)) { HomeWords(it, { 1f }, TextAlign.Start, 17) } }
            Row(Modifier.width(width).padding(top = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (alarm != null) AlarmLine(alarm, { 1f }, Modifier.weight(1f, fill = false))
                wake()
            }
        }
    }
}

@Composable
internal fun AlarmLine(alarm: String, ink: () -> Float, modifier: Modifier) {
    BasicText(
        stringResource(R.string.alarm_at, alarm), modifier.graphicsLayer { alpha = ink() }.alarmLabel(alarm),
        style = labelStyle, autoSize = fitLine(11, 15), maxLines = 1,
    )
}

@Composable
internal fun Modifier.alarmLabel(time: String): Modifier {
    val label = stringResource(R.string.alarm_at, time)
    return clearAndSetSemantics { contentDescription = label }
}

@Composable
internal fun HearthDigits(
    time: String, width: Dp, size: Dp, ink: () -> Float, digitOffset: Offset,
) {
    BasicText(
        time,
        Modifier.widthIn(max = width).graphicsLayer {
            alpha = ink()
            translationX = digitOffset.x
            translationY = digitOffset.y
        },
        style = LocalClockFont.current.style(dialStyle),
        autoSize = fitClock(size * LocalClockFont.current.scale),
        maxLines = 1,
    )
}
