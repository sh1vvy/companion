package com.sh1vvy.companion.cards

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import com.sh1vvy.companion.Scheme

// Cream cloud, candle sun, rain a cooler cream so it still reads as water against the warm sky.
private val Cloud = Scheme.secondary
private val Sun = Scheme.tertiary
private val Water = Color(0xFFB9C3C4)
private fun path(data: String) = PathParser().parsePathString(data).toPath()

@Composable
internal fun WeatherLocation(size: Dp) {
    val pin = remember { path("M12 22Q4 14 4 10a8 8 0 1 1 16 0Q20 14 12 22Z") }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            drawPath(pin, Gold)
            drawCircle(Color.Black, 3f, Offset(12f, 10f))
        }
    }
}

internal enum class Sky { Clear, Partly, Overcast, Fog, Drizzle, Rain, Snow, Storm, Unknown }

// Both the phone feed and Muse supply display text. Keep unrecognised forecasts neutral.
internal fun skyFor(summary: String): Sky {
    val words = summary.lowercase()
    return when {
        "thunder" in words || "storm" in words -> Sky.Storm
        "snow" in words || "sleet" in words -> Sky.Snow
        "drizzle" in words -> Sky.Drizzle
        "rain" in words || "shower" in words -> Sky.Rain
        "fog" in words || "mist" in words || "haze" in words -> Sky.Fog
        "partly" in words || "mostly sunny" in words -> Sky.Partly
        "cloud" in words || "overcast" in words -> Sky.Overcast
        "clear" in words || "sunny" in words -> Sky.Clear
        else -> Sky.Unknown
    }
}

@Composable
internal fun WeatherSymbol(summary: String, modifier: Modifier) {
    val sky = remember(summary) { skyFor(summary) }
    val cloud = remember { path("M6 15a5 5 0 0 1 -.6-9.96A7 7 0 0 1 18.5 6a4.5 4.5 0 0 1 0 9Z") }
    val bolt = remember { path("M12 13h4l-3 5h3l-7 6 2-5H8Z") }
    val rays = remember { path("M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.4 1.4M17.6 17.6L19 19M5 19l1.4-1.4M17.6 6.4L19 5") }
    Canvas(modifier) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            when (sky) {
                Sky.Clear -> {
                    drawCircle(Sun, 5.5f, Offset(12f, 12f))
                    drawPath(rays, Sun, style = Stroke(2f, cap = StrokeCap.Round))
                }
                Sky.Partly -> {
                    drawCircle(Sun, 6f, Offset(16.5f, 7.5f))
                    translate(0f, 7f) { scale(.9f, pivot = Offset.Zero) { drawPath(cloud, Cloud) } }
                }
                Sky.Overcast -> translate(0f, 4f) { drawPath(cloud, Cloud) }
                Sky.Unknown -> {
                    drawLine(Cloud, Offset(12f, 5f), Offset(12f, 17f), 6f, StrokeCap.Round)
                    drawCircle(Cloud, 5f, Offset(12f, 17f))
                    drawLine(Water, Offset(12f, 9f), Offset(12f, 17f), 2f, StrokeCap.Round)
                    drawCircle(Water, 3f, Offset(12f, 17f))
                }
                else -> drawPath(cloud, Cloud)
            }
            when (sky) {
                Sky.Fog -> {
                    drawLine(Cloud, Offset(3f, 18f), Offset(21f, 18f), 1.6f, StrokeCap.Round)
                    drawLine(Cloud, Offset(6f, 21f), Offset(18f, 21f), 1.6f, StrokeCap.Round)
                }
                Sky.Storm -> drawPath(bolt, Sun)
                Sky.Rain, Sky.Drizzle, Sky.Snow -> repeat(3) { index ->
                    val x = 7f + index * 5
                    val y = if (index == 1) 19f else 18f
                    when (sky) {
                        Sky.Rain -> drawLine(Water, Offset(x, y), Offset(x - 1.5f, y + 3), 2f, StrokeCap.Round)
                        Sky.Snow -> drawCircle(Color.White, 1.6f, Offset(x, y + index % 2))
                        else -> drawCircle(Water, .9f, Offset(x, y))
                    }
                }
                else -> Unit
            }
        }
    }
}
