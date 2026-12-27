package com.sh1vvy.companion.standby

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.sh1vvy.companion.GoogleSansFlexClock
import com.sh1vvy.companion.Scheme
import com.sh1vvy.companion.Shapes
import com.sh1vvy.companion.GoogleSansFlex
import com.sh1vvy.companion.R
import com.sh1vvy.companion.cards.*
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

data class HomeDial(val weather: String?, val line: HomeLine?)
data class HomeLine(val icon: Glyph, val text: String)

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
        lines += HomeLine(Glyph.Calendar, event.at?.let { spokenTime(it, h24) + "   " }.orEmpty() + event.title)
    }
    val track = cards.filterIsInstance<PlaybackCard>().lastOrNull {
        it.playing && it.positionAt(if (it.id == LOCAL_PLAYBACK) elapsedMs() else now.toInstant().toEpochMilli()) < it.lengthS
    }
    if (track != null) {
        val music = HomeLine(Glyph.Music, listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" · "))
        if (track.id == MUSE_SLOT) return music
        lines += music
    } else if (active) lines += HomeLine(Glyph.Music, audio)
    cards.filterIsInstance<DeliveryCard>().lastOrNull()?.let { parcel ->
        val status = parcel.detail?.takeIf { it.isNotBlank() } ?: parcel.steps.lastOrNull { it.done }?.what
        val delivery = HomeLine(Glyph.Parcel, listOfNotNull(parcel.title, status).joinToString(" · "))
        if (parcel.id == MUSE_SLOT) return delivery
        lines += delivery
    }
    return if (lines.isEmpty()) null else lines[Math.floorMod(now.toEpochSecond() / 60, lines.size.toLong()).toInt()]
}

// Ember marks only what the eye should find (the colon, the next alarm); everything else is cream at rest.
private val Apricot = HearthEmber
private val Linen = HearthLine

// Read-only summaries share the clock's dim layer. Leave the date and rotating line on black.
private fun Modifier.summaryChip() = background(Scheme.surfaceContainerLow, Shapes.full)
    .padding(horizontal = 10.dp, vertical = 4.dp)

@Composable
internal fun DayClock(
    time: String, date: String, home: HomeDial, alarm: String?, width: Dp, size: Dp,
    ink: () -> Float, compact: () -> Float, digitOffset: Offset, wide: Boolean, wake: @Composable () -> Unit,
) {
    val type = TextStyle(fontFamily = GoogleSansFlex, color = Linen, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.01.em)
    val fit = fitLine(12, 17)
    val details = Modifier.fold(vertical = false) { 1f - compact() }.fold { 1f - compact() }.graphicsLayer { alpha = ink() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // Like the printed face of a bedside clock: the day, a small lit dot, the weather outside.
        Row(details.widthIn(max = width).padding(bottom = if (wide) 8.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(date, Modifier.weight(1f, fill = false), style = type.copy(fontWeight = FontWeight.Medium), maxLines = 1, autoSize = fit, overflow = TextOverflow.Ellipsis)
            home.weather?.let {
                Canvas(Modifier.padding(horizontal = 12.dp).size(4.dp)) { drawCircle(Apricot.copy(alpha = 0.8f)) }
                BasicText(
                    it, Modifier.widthIn(max = width * .46f).summaryChip(), style = type,
                    autoSize = fitLine(12, 16), maxLines = 1, overflow = TextOverflow.StartEllipsis,
                )
            }
        }
        BasicText(
            buildAnnotatedString {
                append(time.substringBefore(':'))
                withStyle(SpanStyle(color = Apricot)) { append(":") }
                append(time.substringAfter(':'))
            },
            Modifier.widthIn(max = width).shrink { 1f - .58f * compact() }.graphicsLayer {
                alpha = ink()
                translationX = digitOffset.x
                translationY = digitOffset.y
            }
                .drawWithContent {
                    drawContent()
                    val y = this.size.height * .515f
                    drawLine(Color.Black, Offset(0f, y), Offset(this.size.width, y), 1.25.dp.toPx())
                },
            style = dialStyle,
            autoSize = fitClock(size),
            maxLines = 1,
        )
        Column(Modifier.fold(vertical = false) { 1f - compact() }.fold { 1f - compact() }.widthIn(max = width), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.padding(top = if (wide) 8.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                if (alarm != null) {
                    Row(
                        Modifier.widthIn(max = width * .5f).graphicsLayer { alpha = ink() }.summaryChip(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlyphIcon(Glyph.Alarm, 18.dp, Apricot)
                        Spacer(Modifier.width(if (wide) 8.dp else 6.dp))
                        BasicText(alarm, Modifier.widthIn(max = width * .45f).alarmLabel(alarm), style = type.copy(color = Apricot, fontFeatureSettings = "tnum"), autoSize = fitLine(12, 16), maxLines = 1)
                    }
                }
                wake()
            }
            home.line?.let {
                Row(Modifier.padding(top = if (wide) 8.dp else 14.dp).graphicsLayer { alpha = ink() }, verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(it.icon, 17.dp, Linen)
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        it.text, style = type,
                        autoSize = fit, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun Modifier.alarmLabel(time: String): Modifier {
    val label = stringResource(R.string.alarm_at, time)
    return clearAndSetSemantics { contentDescription = label }
}
