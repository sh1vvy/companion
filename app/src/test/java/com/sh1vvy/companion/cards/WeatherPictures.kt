package com.sh1vvy.companion.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.sh1vvy.companion.hearth
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class WeatherPictures {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 1000),
        theme = "android:Theme.Material.NoActionBar",
    )

    @Test fun dailyAndSymbols() {
        val today = LocalDate.of(2026, 12, 31)
        val card = WeatherCard("w", "Contai", 22, "Thunderstorms",
            dailyHighs = mapOf(today to 26, today.plusDays(1) to 24))
        val summaries = listOf("Clear", "Partly cloudy", "Cloudy", "Foggy", "Drizzle", "Rain", "Snow", "Thunderstorms", "")
        assertEquals(Sky.entries, summaries.map(::skyFor))
        paparazzi.hearth("daily") {
            Column(Modifier.fillMaxSize().background(Color.Black).padding(16.dp)) {
                WeatherBody(card, today, true, rememberType(4.dp), 4.dp) { 1f }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    summaries.forEach { WeatherSymbol(it, Modifier.weight(1f).aspectRatio(1f)) }
                }
            }
        }
    }
}
