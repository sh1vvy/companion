package com.sh1vvy.companion.cards

import androidx.compose.animation.core.EaseOutBack
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.sh1vvy.companion.R
import com.sh1vvy.companion.Scheme
import java.time.LocalDate

// The same barely-lit charcoal as every other card, so the weather never lights a slab on standby.
private val Surface = Scheme.surfaceContainer
private val Container = Scheme.surfaceContainerHigh
private val OnSurface = Scheme.onSurface
private val Secondary = Scheme.onSurfaceVariant

@Composable
internal fun WeatherBody(
    card: WeatherCard, today: LocalDate, h24: Boolean, type: Type, unit: Dp, reveal: () -> Float,
) {
    val density = LocalDensity.current
    fun size(scale: Float) = with(density) { (unit * scale).toSp() }
    val label = type.small.copy(color = Secondary, fontFeatureSettings = "tnum")
    val value = type.body.copy(color = OnSurface, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    val radius = unit * 8
    Column(
        Modifier.fillMaxWidth().padding(top = unit * 2).rise(reveal, 1)
            .background(Surface, RoundedCornerShape(radius)).padding(unit * 4),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = unit, end = unit)) {
                BasicText(
                    "${card.nowC}°", maxLines = 1,
                    style = type.huge.copy(color = OnSurface, fontWeight = FontWeight.Bold, lineHeight = size(24f)),
                    autoSize = TextAutoSize.StepBased(size(10f), size(23f), 0.5.sp),
                )
                if (card.summary.isNotBlank()) {
                    BasicText(card.summary, style = value, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val range = listOfNotNull(
                    card.highC?.let { stringResource(R.string.weather_high, it) },
                    card.lowC?.let { stringResource(R.string.weather_low, it) },
                ).joinToString("  ")
                if (range.isNotEmpty()) {
                    BasicText(range, style = label, maxLines = 1,
                        autoSize = TextAutoSize.StepBased(size(3f), label.fontSize, 0.5.sp))
                }
            }
            WeatherSymbol(card.summary, Modifier.size(unit * 26).rise(reveal, 2).graphicsLayer {
                // Use the deck's reveal clock so the symbol settles without an idle animation.
                val progress = EaseOutBack.transform(reveal().coerceIn(0f, 1f))
                scaleX = 0.75f + 0.25f * progress
                scaleY = scaleX
            })
        }
        if (card.hours.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = unit * 4).rise(reveal, 3),
                horizontalArrangement = Arrangement.spacedBy(unit)) {
                card.hours.take(5).forEach { hour ->
                    Column(
                        Modifier.weight(1f).background(Container, RoundedCornerShape(unit * 6))
                            .padding(vertical = unit * 3),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BasicText(spokenTime(hour.at, h24, tight = true), style = label, maxLines = 1,
                            autoSize = TextAutoSize.StepBased(size(2.6f), size(4f), 0.5.sp))
                        BasicText("${hour.c}°", style = value, maxLines = 1,
                            autoSize = TextAutoSize.StepBased(size(3f), value.fontSize, 0.5.sp))
                    }
                }
            }
        }
        val days = listOf(today, today.plusDays(1)).filter { it in card.dailyHighs }
        if (days.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = unit * 4).rise(reveal, 3),
                horizontalArrangement = Arrangement.spacedBy(unit)) {
                days.forEach { day ->
                    Column(
                        Modifier.weight(1f).background(Container, RoundedCornerShape(unit * 5))
                            .padding(horizontal = unit * 3, vertical = unit * 2),
                    ) {
                        BasicText(stringResource(if (day == today) R.string.today else R.string.tomorrow),
                            style = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(stringResource(R.string.weather_high, card.dailyHighs.getValue(day)), style = value)
                    }
                }
            }
        }
    }
}
