package com.sh1vvy.companion

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.cards.WeatherCard
import com.sh1vvy.companion.clocks.ClockFont
import com.sh1vvy.companion.clocks.LocalClockFont
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.standby.*
import com.sh1vvy.companion.muse.Wake
import org.junit.Rule
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The home clock in every font, both ways up, and dim at bedtime. */
class ClockFontPictures {
    private val upright = DeviceConfig(screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420), softButtons = false)
    @get:Rule val paparazzi = Paparazzi(deviceConfig = upright, theme = "android:Theme.Material.NoActionBar", useDeviceResolution = true)

    private fun draw(name: String, font: ClockFont, at: LocalTime, night: Boolean = false) = paparazzi.hearth(name) {
        CompositionLocalProvider(LocalClockFont provides font) {
            StandbyLayout(
                "%02d:%02d".format(at.hour, at.minute), if (night) "Alarm at 05:00" else "Sunday, 27 December", "", lightAngleAt(at),
                { poseAt(5.2, wake = 0f, sleep = if (night) 1f else 0f) }, { Offset.Zero }, { if (night) .64f else .82f },
                wakeWord = Wake.Listening,
                home = if (night) null else HomeDial("Contai  24°", HomeLine(Glyph.Calendar, "17:30   Walk by the sea", "Walk by the sea", "17:30")),
            )
        }
    }

    @Test fun sideways() {
        paparazzi.unsafeUpdateConfig(upright.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE))
        ClockFont.entries.forEach { draw(it.id, it, LocalTime.of(16, 27)) }
        // The widest and narrowest hours, and bedtime.
        ClockFont.entries.forEach { draw("${it.id}_wide", it, LocalTime.of(20, 48)) }
        draw("ink_night", ClockFont.Ink, LocalTime.of(23, 11), night = true)
    }

    /** Small, in the corner of a card, level with the label across from it. */
    @Test fun corner() {
        paparazzi.unsafeUpdateConfig(upright.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE))
        val at = ZonedDateTime.of(2026, 12, 27, 16, 27, 0, 0, ZoneId.of("Asia/Kolkata"))
        ClockFont.entries.forEach { font ->
            paparazzi.hearth("corner_${font.id}") {
                CompositionLocalProvider(LocalClockFont provides font) {
                    StandbyLayout(
                        "16:27", "", "", 0f, { poseAt(5.2, wake = 0f, sleep = 0f) }, { Offset.Zero }, { .82f },
                        cards = cardStage(WeatherCard("w", "Contai", 23, "Clear", 26, 15), at, h24 = true),
                    )
                }
            }
        }
    }

    @Test fun upright() = ClockFont.entries.forEach { draw(it.id, it, LocalTime.of(16, 27)) }
}
