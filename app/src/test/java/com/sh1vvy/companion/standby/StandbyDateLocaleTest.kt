package com.sh1vvy.companion.standby

import android.content.res.Configuration
import android.os.LocaleList
import android.text.format.DateFormat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.Snapshot
import app.cash.paparazzi.SnapshotHandler
import com.android.resources.Density
import com.sh1vvy.companion.face.FacePose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Layoutlib-backed verification of standby clock/date formatting and layout rendering across
 * midnight, noon, year-end, leap day, and every available Android locale.
 */
class StandbyDateLocaleTest {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false,
    )

    private val discard = object : SnapshotHandler {
        override fun newFrameHandler(snapshot: Snapshot, frameCount: Int, fps: Int): SnapshotHandler.FrameHandler =
            Proxy.newProxyInstance(
                SnapshotHandler.FrameHandler::class.java.classLoader,
                arrayOf(SnapshotHandler.FrameHandler::class.java),
            ) { _, _, _ -> null } as SnapshotHandler.FrameHandler

        override fun close() {}
    }

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = onePlus7,
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discard,
    )

    @Test fun clockTextAndLineTextFormatMidnightNoonYearEndAndLeapDay() {
        val kolkata = ZoneId.of("Asia/Kolkata")
        val cases = listOf(
            // timestamp, 24h clock, 12h clock, expected UK date
            Triple(ZonedDateTime.of(2026, 12, 31, 23, 59, 0, 0, kolkata), "23:59" to "11:59", "Thursday 31 December"),
            Triple(ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, kolkata), "00:00" to "12:00", "Friday 1 January"),
            Triple(ZonedDateTime.of(2027, 1, 1, 0, 5, 0, 0, kolkata), "00:05" to "12:05", "Friday 1 January"),
            Triple(ZonedDateTime.of(2027, 1, 1, 12, 0, 0, 0, kolkata), "12:00" to "12:00", "Friday 1 January"),
            Triple(ZonedDateTime.of(2027, 1, 1, 13, 5, 0, 0, kolkata), "13:05" to "1:05", "Friday 1 January"),
            Triple(ZonedDateTime.of(2028, 2, 28, 23, 59, 0, 0, kolkata), "23:59" to "11:59", "Monday 28 February"),
            Triple(ZonedDateTime.of(2028, 2, 29, 0, 0, 0, 0, kolkata), "00:00" to "12:00", "Tuesday 29 February"),
            Triple(ZonedDateTime.of(2028, 2, 29, 12, 0, 0, 0, kolkata), "12:00" to "12:00", "Tuesday 29 February"),
            Triple(ZonedDateTime.of(2028, 3, 1, 0, 0, 0, 0, kolkata), "00:00" to "12:00", "Wednesday 1 March"),
            Triple(ZonedDateTime.of(2026, 3, 1, 0, 0, 0, 0, kolkata), "00:00" to "12:00", "Sunday 1 March"),
        )
        val observed = mutableListOf<Triple<String, String, String>>()
        var usLeapDate = ""
        var midnightAlarm24 = ""
        var midnightAlarm12 = ""
        var noonAlarm12 = ""
        paparazzi.snapshot {
            val ukConfig = Configuration(LocalConfiguration.current).apply {
                setLocales(LocaleList(Locale.UK))
            }
            CompositionLocalProvider(LocalConfiguration provides ukConfig) {
                for ((at, _, _) in cases) {
                    val t24 = clockText(at, h24 = true)
                    val t12 = clockText(at, h24 = false)
                    val date = lineText(Glance.Date, at, h24 = true)
                    observed += Triple(t24, t12, date)
                }
                val midnight = ZonedDateTime.of(2028, 2, 29, 0, 0, 0, 0, kolkata)
                val noon = ZonedDateTime.of(2028, 2, 29, 12, 0, 0, 0, kolkata)
                midnightAlarm24 = lineText(Glance.Alarm(midnight), midnight.minusHours(1), h24 = true)
                midnightAlarm12 = lineText(Glance.Alarm(midnight), midnight.minusHours(1), h24 = false)
                noonAlarm12 = lineText(Glance.Alarm(noon), noon.minusHours(1), h24 = false)
            }
            val usConfig = Configuration(LocalConfiguration.current).apply {
                setLocales(LocaleList(Locale.US))
            }
            CompositionLocalProvider(LocalConfiguration provides usConfig) {
                usLeapDate = lineText(Glance.Date, ZonedDateTime.of(2028, 2, 29, 12, 0, 0, 0, kolkata), h24 = false)
            }
        }

        for (i in cases.indices) {
            val (at, expectedClock, expectedDate) = cases[i]
            val (t24, t12, date) = observed[i]
            assertEquals("24h clock at $at", expectedClock.first, t24)
            assertEquals("12h clock at $at", expectedClock.second, t12)
            assertEquals("date line at $at", expectedDate, date)
            assertTrue("24h clock must contain ':' for DayClock", ':' in t24)
            assertTrue("12h clock must contain ':' for DayClock", ':' in t12)
        }
        assertEquals("Tuesday, February 29", usLeapDate)
        assertEquals("Alarm at 00:00", midnightAlarm24)
        assertEquals("alarm at 12:00 am", midnightAlarm12.lowercase(Locale.ROOT))
        assertEquals("alarm at 12:00 pm", noonAlarm12.lowercase(Locale.ROOT))
    }

    @Test fun standbyLayoutRendersMidnightNoonYearEndAndLeapDayInBothClockModes() {
        val kolkata = ZoneId.of("Asia/Kolkata")
        val moments = listOf(
            ZonedDateTime.of(2026, 12, 31, 23, 59, 0, 0, kolkata),
            ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, kolkata),
            ZonedDateTime.of(2028, 2, 29, 12, 0, 0, 0, kolkata),
        )
        for (at in moments) {
            for (h24 in listOf(true, false)) {
                paparazzi.snapshot {
                    val time = clockText(at, h24)
                    val date = lineText(Glance.Date, at, h24)
                    StandbyLayout(
                        time = time,
                        line = date,
                        faceLabel = "Face",
                        lightAngle = lightAngleAt(at.toLocalTime()),
                        pose = { FacePose() },
                        drift = { driftAt(at.toEpochSecond() / 60).let { (x, y) -> Offset(x, y) } },
                        ink = { 0.82f },
                        home = HomeDial("Contai  24°", null),
                        digitOffset = digitShift(at.toEpochSecond() / 60),
                    )
                }
            }
        }
    }

    @Test fun bestDateTimePatternFormatsLeapDayAndYearEndAcrossAllLocales() {
        val kolkata = ZoneId.of("Asia/Kolkata")
        val dates = listOf(
            ZonedDateTime.of(2026, 12, 31, 23, 59, 0, 0, kolkata),
            ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, kolkata),
            ZonedDateTime.of(2028, 2, 29, 12, 0, 0, 0, kolkata),
            ZonedDateTime.of(2028, 3, 1, 0, 0, 0, 0, kolkata),
            ZonedDateTime.of(2026, 2, 28, 23, 59, 0, 0, kolkata),
            ZonedDateTime.of(2026, 3, 1, 0, 0, 0, 0, kolkata),
        )
        val failures = mutableListOf<String>()
        var checked = 0
        paparazzi.snapshot {
            for (locale in Locale.getAvailableLocales()) {
                if (locale.language.isEmpty()) continue
                checked++
                val pattern = DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
                val result = runCatching {
                    val fmt = DateTimeFormatter.ofPattern(pattern, locale)
                    dates.forEach { d ->
                        val text = d.format(fmt)
                        check(text.isNotBlank()) { "blank date" }
                    }
                    // Clock formatters keep ASCII digits and ':' across all locales.
                    for (h24 in listOf(true, false)) {
                        val clock = dates.first().format(DateTimeFormatter.ofPattern(if (h24) "HH:mm" else "h:mm", locale))
                        check(':' in clock && clock.all { it == ':' || it in '0'..'9' }) { "unexpected clock '$clock'" }
                    }
                }
                result.exceptionOrNull()?.let { err ->
                    failures += "${locale.toLanguageTag()} pattern='$pattern' -> ${err.javaClass.simpleName}: ${err.message}"
                }
            }
        }
        assertTrue("expected available locales to be checked", checked > 50)
        assertTrue("locale pattern failures (${failures.size}):\n${failures.take(20).joinToString("\n")}", failures.isEmpty())
    }
}
