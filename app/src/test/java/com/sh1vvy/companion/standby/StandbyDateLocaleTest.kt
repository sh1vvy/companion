package com.sh1vvy.companion.standby

import android.content.res.Configuration
import android.os.LocaleList
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.Snapshot
import app.cash.paparazzi.SnapshotHandler
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.cards.AlarmCard
import com.sh1vvy.companion.cards.WordScreen
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.cards.ReminderCard
import com.sh1vvy.companion.cards.spokenTime
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.muse.Wake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.LocalTime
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

    private var advanceFrame: (() -> Unit)? = null

    private val discard = object : SnapshotHandler {
        override fun newFrameHandler(snapshot: Snapshot, frameCount: Int, fps: Int): SnapshotHandler.FrameHandler =
            Proxy.newProxyInstance(
                SnapshotHandler.FrameHandler::class.java.classLoader,
                arrayOf(SnapshotHandler.FrameHandler::class.java),
            ) { _, method, _ ->
                if (method.name == "handle") advanceFrame?.invoke()
                null
            } as SnapshotHandler.FrameHandler

        override fun close() {}
    }

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = onePlus7,
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = discard,
    )

    @Test fun rotatingAtMidnightKeepsClockAndDateTogether() = runBlocking {
        // Resize the same composition so remembered formatters and layout state survive each turn.
        paparazzi.unsafeUpdateConfig(onePlus7.copy(screenWidth = 1800, screenHeight = 1800))
        val yearEnd = ZonedDateTime.parse("2027-12-31T23:59:00+05:30[Asia/Kolkata]")
        val leapEve = yearEnd.plusDays(59)
        val moments = listOf(yearEnd, yearEnd.plusMinutes(1), leapEve, leapEve.plusMinutes(1),
            leapEve.plusDays(1), leapEve.plusDays(1).plusMinutes(1), leapEve.plusDays(1).plusMinutes(1))
        val expected = listOf(
            "23:59" to "Friday, December 31",
            "12:00" to "Saturday, January 1",
            "23:59" to "Monday, February 28",
            "12:00" to "Tuesday, February 29",
            "23:59" to "Tuesday, February 29",
            "12:00" to "Wednesday, March 1",
            "00:00" to "Wednesday, March 1",
        )
        val step = mutableIntStateOf(0)
        val seen = mutableListOf<Pair<String, String>>()
        // Drive recomposition directly so the test is independent of other snapshots' Choreographers.
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(Dispatchers.Unconfined + clock)
        val view = ComposeView(paparazzi.context).apply {
            setParentCompositionContext(recomposer)
            setContent {
                val index = step.intValue
                val wide = index % 2 == 1
                val at = moments[index]
                val cfg = Configuration(LocalConfiguration.current).apply { setLocales(LocaleList(Locale.US)) }
                val density = androidx.compose.ui.unit.Density(LocalDensity.current.density, if (index % 3 == 0) 0.5f else 3f)
                CompositionLocalProvider(LocalConfiguration provides cfg, LocalDensity provides density) {
                    val owner = (LocalView.current as RootForTest).semanticsOwner
                    Box {
                        StandbyLayout(
                            time = clockText(at, !wide),
                            line = lineText(Glance.Date, at, !wide),
                            faceLabel = "Face",
                            lightAngle = lightAngleAt(at.toLocalTime()),
                            pose = { FacePose() },
                            drift = { Offset.Zero },
                            ink = { 0.64f },
                            modifier = Modifier.size(if (wide) 640.dp else 360.dp, if (wide) 360.dp else 640.dp)
                                .onGloballyPositioned { layout ->
                                    if (seen.size != index) return@onGloballyPositioned
                                    val viewport = layout.boundsInRoot()
                                    assertEquals(wide, viewport.width > viewport.height)
                                    val nodes = owner.getAllSemanticsNodes(mergingEnabled = false)
                                    val face = nodes.single {
                                        it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("Face")
                                    }.boundsInRoot
                                    val texts = nodes.mapNotNull { node ->
                                        val text = node.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()
                                            ?: return@mapNotNull null
                                        val bounds = node.boundsInRoot
                                        assertTrue("$text at $bounds in $viewport", !bounds.isEmpty &&
                                            viewport.inflate(1f).contains(bounds.topLeft) &&
                                            viewport.inflate(1f).contains(bounds.bottomRight))
                                        if (text.text == expected[index].first) {
                                            assertTrue(if (wide) bounds.left < face.left && bounds.right > face.right else bounds.top >= face.bottom)
                                        }
                                        text.text
                                    }
                                    assertEquals(2, texts.size)
                                    seen += texts[0] to texts[1]
                                },
                        )
                    }
                }
            }
        }
        launch(Dispatchers.Unconfined + clock) { recomposer.runRecomposeAndApplyChanges() }
        advanceFrame = {
            if (seen.size <= expected.lastIndex) step.intValue = seen.size
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            clock.sendFrame(seen.size * 100_000_000L)
        }
        try {
            paparazzi.gif(view, end = 1000L, fps = 10)
        } finally {
            advanceFrame = null
            view.disposeComposition()
            recomposer.cancel()
        }
        assertEquals(expected, seen)
    }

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

    @Test fun crossZoneAlarmAndReminderCardsAndGlanceProjectIntoCurrentZone() {
        val kolkata = ZoneId.of("Asia/Kolkata")
        val london = ZoneId.of("Europe/London")
        val ny = ZoneId.of("America/New_York")
        // 2026-12-28 00:30 IST == 2026-12-27 19:00 GMT == 2026-12-27 14:00 EST (crosses midnight in London & NY).
        val istTarget = ZonedDateTime.of(2026, 12, 28, 0, 30, 0, 0, kolkata)
        val londonNow = ZonedDateTime.of(2026, 12, 27, 12, 0, 0, 0, london)
        val nyNow = ZonedDateTime.of(2026, 12, 27, 7, 0, 0, 0, ny)

        // 2026-12-27 17:30 IST == 2026-12-27 12:00 GMT (exact noon in London).
        val istNoonLondon = ZonedDateTime.of(2026, 12, 27, 17, 30, 0, 0, kolkata)
        // 2026-12-28 05:30 IST == 2026-12-28 00:00 GMT (exact midnight in London).
        val istMidnightLondon = ZonedDateTime.of(2026, 12, 28, 5, 30, 0, 0, kolkata)

        var glanceLondon24 = ""
        var glanceLondon12 = ""
        var glanceNoon12 = ""
        var glanceMidnight12 = ""
        val cardTexts = mutableMapOf<String, List<String>>()

        fun collectCard(label: String, card: com.sh1vvy.companion.cards.Card, now: ZonedDateTime, h24: Boolean) {
            paparazzi.snapshot {
                val uk = Configuration(LocalConfiguration.current).apply { setLocales(LocaleList(Locale.UK)) }
                CompositionLocalProvider(LocalConfiguration provides uk) {
                    val owner = (LocalView.current as RootForTest).semanticsOwner
                    Box(Modifier.onGloballyPositioned {
                        cardTexts[label] = owner.getAllSemanticsNodes(mergingEnabled = false)
                            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("") }
                    }) {
                        WordScreen(card, now, 0L, h24, "", { 1f }, { 1f })
                    }
                }
            }
        }

        paparazzi.snapshot {
            val uk = Configuration(LocalConfiguration.current).apply { setLocales(LocaleList(Locale.UK)) }
            CompositionLocalProvider(LocalConfiguration provides uk) {
                glanceLondon24 = lineText(Glance.Alarm(istTarget), londonNow, h24 = true)
                glanceLondon12 = lineText(Glance.Alarm(istTarget), londonNow, h24 = false)
                glanceNoon12 = lineText(Glance.Alarm(istNoonLondon), londonNow, h24 = false)
                glanceMidnight12 = lineText(Glance.Alarm(istMidnightLondon), londonNow, h24 = false)
            }
        }

        assertEquals("Alarm at 19:00", glanceLondon24)
        assertEquals("alarm at 7:00 pm", glanceLondon12.lowercase(Locale.ROOT))
        assertEquals("alarm at 12:00 pm", glanceNoon12.lowercase(Locale.ROOT))
        assertEquals("alarm at 12:00 am", glanceMidnight12.lowercase(Locale.ROOT))

        collectCard("alarmLondon12", AlarmCard("a1", istTarget), londonNow, h24 = false)
        collectCard("alarmNy24", AlarmCard("a2", istTarget), nyNow, h24 = true)
        collectCard("alarmMidnightLondon12", AlarmCard("a3", istMidnightLondon), londonNow, h24 = false)
        collectCard("reminderLondon12", ReminderCard("r1", "Call", istTarget), londonNow, h24 = false)
        collectCard("reminderNy24", ReminderCard("r2", "Call", istTarget), nyNow, h24 = true)

        // IST Dec 28 00:30 is Today 7:00 pm in London and Today 14:00 in New York (NOT Tomorrow 12:30 am).
        assertTrue("expected 7:00 pm in London: ${cardTexts["alarmLondon12"]}", cardTexts["alarmLondon12"]!!.any { "7:00 pm" in it })
        assertTrue("expected Today in London: ${cardTexts["alarmLondon12"]}", cardTexts["alarmLondon12"]!!.any { "Today" in it })
        assertTrue("expected 14:00 in NY: ${cardTexts["alarmNy24"]}", cardTexts["alarmNy24"]!!.any { "14:00" in it })
        assertTrue("expected Today in NY: ${cardTexts["alarmNy24"]}", cardTexts["alarmNy24"]!!.any { "Today" in it })
        // IST Dec 28 05:30 is Tomorrow 12:00 am in London.
        assertTrue("expected 12:00 am in London: ${cardTexts["alarmMidnightLondon12"]}", cardTexts["alarmMidnightLondon12"]!!.any { "12:00 am" in it })
        assertTrue("expected Tomorrow in London: ${cardTexts["alarmMidnightLondon12"]}", cardTexts["alarmMidnightLondon12"]!!.any { "Tomorrow" in it })
        // ReminderCard projects both day and time into now.zone.
        assertTrue("expected Today at 7 pm in London: ${cardTexts["reminderLondon12"]}", cardTexts["reminderLondon12"]!!.any { "7 pm" in it && "Tomorrow" !in it })
        assertTrue("expected Today at 14:00 in NY: ${cardTexts["reminderNy24"]}", cardTexts["reminderNy24"]!!.any { "14:00" in it && "Tomorrow" !in it })
    }

    @Test fun largeTextClockAndDateStayWithinViewportInPortraitAndLandscapeAcrossLocales() {
        val docked = onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE)
        val compactPortrait = DeviceConfig(
            screenWidth = 1080, screenHeight = 1920, xdpi = 480, ydpi = 480, density = Density.XXHIGH,
            softButtons = false,
        )
        val compactLandscape = compactPortrait.copy(screenWidth = 1920, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE)
        val devices = listOf(
            "onePlus7Portrait" to onePlus7.copy(fontScale = 2f),
            "onePlus7Landscape" to docked.copy(fontScale = 2f),
            "compactPortrait" to compactPortrait.copy(fontScale = 2f),
            "compactLandscape" to compactLandscape.copy(fontScale = 2f),
        )
        val locales = listOf(
            Locale.UK, Locale.US, Locale.GERMANY,
            Locale.forLanguageTag("es-ES"), Locale.forLanguageTag("pt-BR"), Locale.forLanguageTag("ar-SA"),
            Locale.JAPAN,
        )
        val zone = ZoneId.of("Asia/Kolkata")
        val wideDay = ZonedDateTime.of(2026, 9, 30, 20, 8, 0, 0, zone)
        val noon = ZonedDateTime.of(2026, 9, 30, 12, 0, 0, 0, zone)
        val midnight = ZonedDateTime.of(2026, 9, 30, 0, 0, 0, 0, zone)

        val failures = mutableListOf<String>()
        for ((devName, dev) in devices) {
            paparazzi.unsafeUpdateConfig(dev)
            for (locale in locales) {
                for (h24 in listOf(true, false)) {
                    val at = if (h24) wideDay else noon
                    for (drift in listOf(Offset(1f, 1f), Offset(-1f, -1f))) {
                        var nodes: List<Pair<SemanticsConfiguration, Rect>> = emptyList()
                        paparazzi.snapshot {
                            val cfg = Configuration(LocalConfiguration.current).apply { setLocales(LocaleList(locale)) }
                            CompositionLocalProvider(LocalConfiguration provides cfg) {
                                val owner = (LocalView.current as RootForTest).semanticsOwner
                                Box(Modifier.onGloballyPositioned {
                                    nodes = owner.getAllSemanticsNodes(mergingEnabled = false).map { it.config to it.boundsInRoot }
                                }) {
                                    StandbyLayout(
                                        time = clockText(at, h24),
                                        line = lineText(Glance.Date, at, h24),
                                        faceLabel = "Face",
                                        lightAngle = lightAngleAt(at.toLocalTime()),
                                        pose = { FacePose() },
                                        drift = { drift },
                                        ink = { 0.82f },
                                        wakeWord = Wake.Listening,
                                        alarm = spokenTime(LocalTime.of(23, 59), h24),
                                        home = HomeDial("Contai  24°", HomeLine(Glyph.Calendar, "${spokenTime(LocalTime.of(23, 59), h24)}   Walk")),
                                        digitOffset = Offset(3f, 2f),
                                    )
                                }
                            }
                        }
                        for ((cfg, rect) in nodes) {
                            val txt = cfg.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: continue
                            if (rect.left < -1f || rect.top < -1f || rect.right > dev.screenWidth + 1f || rect.bottom > dev.screenHeight + 1f) {
                                failures += "Day/$devName/${locale.toLanguageTag()}/h24=$h24/drift=$drift '$txt' rect=$rect in ${dev.screenWidth}x${dev.screenHeight}"
                            }
                        }
                    }
                }
            }
            // Night Words mode at midnight with wide date and wake switch.
            for (h24 in listOf(true, false)) {
                var nodes: List<Pair<SemanticsConfiguration, Rect>> = emptyList()
                paparazzi.snapshot {
                    val cfg = Configuration(LocalConfiguration.current).apply { setLocales(LocaleList(Locale.UK)) }
                    CompositionLocalProvider(LocalConfiguration provides cfg) {
                        val owner = (LocalView.current as RootForTest).semanticsOwner
                        Box(Modifier.onGloballyPositioned {
                            nodes = owner.getAllSemanticsNodes(mergingEnabled = false).map { it.config to it.boundsInRoot }
                        }) {
                            StandbyLayout(
                                time = clockText(midnight, h24),
                                line = lineText(Glance.Date, midnight, h24),
                                faceLabel = "Face",
                                lightAngle = lightAngleAt(midnight.toLocalTime()),
                                pose = { poseAt(5.2, wake = 0f, sleep = 1f) },
                                drift = { Offset(1f, 1f) },
                                ink = { 0.64f },
                                wakeWord = Wake.Listening,
                                alarm = spokenTime(LocalTime.MIDNIGHT, h24),
                            )
                        }
                    }
                }
                for ((cfg, rect) in nodes) {
                    val txt = cfg.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: continue
                    if (rect.left < -1f || rect.top < -1f || rect.right > dev.screenWidth + 1f || rect.bottom > dev.screenHeight + 1f) {
                        failures += "Night/$devName/h24=$h24 '$txt' rect=$rect in ${dev.screenWidth}x${dev.screenHeight}"
                    }
                }
            }
        }
        assertTrue("large-text viewport clipping:\n${failures.take(20).joinToString("\n")}", failures.isEmpty())
    }
}
