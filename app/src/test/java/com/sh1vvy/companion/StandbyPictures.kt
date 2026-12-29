package com.sh1vvy.companion

import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import com.sh1vvy.companion.cards.WeatherCard
import com.sh1vvy.companion.standby.CallStrip
import com.sh1vvy.companion.standby.Glance
import com.sh1vvy.companion.standby.clockText
import com.sh1vvy.companion.standby.lineText
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import androidx.compose.ui.semantics.SemanticsProperties as Props
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assert.assertEquals
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.standby.HomeDial
import com.sh1vvy.companion.standby.HomeLine
import com.sh1vvy.companion.muse.Wake
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.face.talking
import com.sh1vvy.companion.standby.Listening
import com.sh1vvy.companion.standby.StandbyLayout
import com.sh1vvy.companion.standby.lightAngleAt
import org.junit.Rule
import org.junit.Test
import java.time.LocalTime

/** Draws the standby screen at the OnePlus 7's size: `./gradlew :app:recordPaparazziDebug`. */
class StandbyPictures {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false,
    )

    @get:Rule val paparazzi = Paparazzi(deviceConfig = onePlus7, theme = "android:Theme.Material.NoActionBar")

    private fun draw(name: String, time: String, line: String, at: LocalTime, pose: FacePose, ink: Float, drift: Offset = Offset.Zero, lineInk: Float = ink, listening: Listening? = null, wakeWord: Wake? = null) {
        val probe = wakeWord?.let { SemanticsProbe() }
        paparazzi.hearth(name) {
            StandbyLayout(time, line, "", lightAngleAt(at), { pose }, { drift }, { ink }, lineInk = { lineInk }, listening = listening, wakeWord = wakeWord, modifier = Modifier.captureSemantics(probe))
        }
        if (probe != null) {
            val toggle = probe.nodes.single { it.config.getOrNull(Props.Role) == Role.Switch }.config
            assertEquals(listOf("Hey Muse"), toggle[Props.ContentDescription])
            assertEquals(if (wakeWord == Wake.Listening) ToggleableState.On else ToggleableState.Off, toggle[Props.ToggleableState])
            assertEquals(null, toggle.getOrNull(Props.Text))
        }
    }

    /**
     * A couple of seconds of someone talking, stopped mid-word with characters in flight. [said] is what the
     * recognizer settles and when, in seconds: the field draws only those words.
     */
    private fun heard(
        width: Float, height: Float, night: Float = 0f, seconds: Float = 1.55f, voice: (Double) -> Float = ListeningTest::speech,
        said: List<Pair<Float, String>> = listOf(0.35f to "put", 0.6f to "the", 0.85f to "kettle", 1.15f to "on"),
    ) =
        Listening().apply {
            on = true
            this.night = night
            dim = 1f - 0.65f * night
            val words = ArrayDeque(said)
            val so = mutableListOf<String>()
            var t = 0f
            while (t < seconds) {
                while (words.isNotEmpty() && words.first().first <= t) {
                so += words.removeFirst().second
                hear(so, done = false)
            }
                this.voice = voice(t.toDouble())
                advance(1f / 60)
                t += 1f / 60
            }
        }

    private fun dial(name: String, line: HomeLine, drift: Offset) = paparazzi.hearth(name) {
        StandbyLayout("16:40", "Sunday, 27 December", "", lightAngleAt(LocalTime.of(16, 40)),
            { FacePose() }, { drift }, { .82f }, wakeWord = Wake.Listening, alarm = "05:00",
            home = HomeDial("Contai  24°", line))
    }

    @Test fun homePortrait() = dial("music", HomeLine(Glyph.Music, "Late afternoon · Small Hours", "Late afternoon", "Small Hours"), Offset(-1f, -1f))

    @Test fun homeLandscape() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE))
        dial("today", HomeLine(Glyph.Calendar, "17:30   Walk by the sea", "Walk by the sea", "17:30"), Offset.Zero)
        dial("delivery", HomeLine(Glyph.Parcel, "Books · Arriving by 6 pm", "Books", "Arriving by 6 pm"), Offset(1f, 1f))
    }

    // Only the awake, unpaired face shows the setup prompt, including after a night tap.
    private fun unpaired(device: DeviceConfig) {
        for (scale in listOf(1f, 2f)) {
            paparazzi.unsafeUpdateConfig(device.copy(fontScale = scale))
            for (night in listOf(false, true)) {
                val at = if (night) LocalTime.of(23, 48) else LocalTime.of(16, 40)
                val pose = poseAt(5.2, wake = 1f, sleep = if (night) 1f else 0f)
                paparazzi.hearth("${if (night) "night" else "day"}_${scale.toInt()}x") {
                    StandbyLayout(
                        at.toString(), androidx.compose.ui.res.stringResource(R.string.hold_to_connect), "",
                        lightAngleAt(at), { pose }, { Offset(1f, 1f) }, { if (night) 0.82f else 1f },
                    )
                }
            }
        }
    }

    @Test fun unpairedPortrait() = unpaired(onePlus7)
    @Test fun unpairedDocked() = unpaired(
        onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE),
    )

    @Test fun afternoon() = draw("afternoon", "16:40", "Alarm at 05:00", LocalTime.of(16, 40), FacePose(), 0.82f, Offset(-1f, -1f))

    @Test fun heyMuse() = draw("heyMuse", "11:48", "Alarm at 5:00 AM", LocalTime.of(23, 48),
        FacePose(eyeOpen = 0f, sleep = 1f), 0.6f, Offset(1f, 1f), wakeWord = Wake.Listening)

    @Test fun heyMuseOff() = draw("heyMuseOff", "7:10", "Sunday, 27 December", LocalTime.of(7, 10),
        FacePose(), 0.82f, Offset(-1f, -1f), wakeWord = Wake.Off)

    @Test fun morning() = draw("morning", "7:10", "Sunday, 27 December", LocalTime.of(7, 10), FacePose(gazeX = 0.4f), 0.82f)

    @Test fun evening() = draw("evening", "8:42", "Alarm at 5:00 AM", LocalTime.of(20, 42), FacePose(), 0.82f)

    @Test fun awake() = draw("awake", "8:42", "Alarm at 5:00 AM", LocalTime.of(20, 42), FacePose(wake = 1f), 1f)

    @Test fun asleep() = draw("asleep", "11:48", "Alarm at 5:00 AM", LocalTime.of(23, 48), FacePose(eyeOpen = 0f, sleep = 1f), 0.64f)

    @Test fun quietAfternoon() = paparazzi.hearth("quiet") {
        StandbyLayout(
            "14:18", "Sunday, 27 December", "", lightAngleAt(LocalTime.of(14, 18)),
            { poseAt(5.2, wake = 0f, sleep = 0f) }, { Offset(1f, -1f) }, { 0.6f },
            digitOffset = com.sh1vvy.companion.standby.digitShift(0),
            displayInk = { com.sh1vvy.companion.standby.displayInk(1_800_000, true, true) },
        )
    }

    @Test fun woken() = draw("woken", "2:16", "Alarm at 5:00 AM", LocalTime.of(2, 16), poseAt(5.2, wake = 1f, sleep = 1f), 0.82f)

    // In a call.
    private fun FacePose.during(listening: Float = 0f, thinking: Float = 0f, speaking: Float = 0f, voice: Float = 0f) =
        talking(1.2, listening, thinking, speaking, voice)

    @Test fun listening() = draw("listening", "8:42", "I’m listening", LocalTime.of(20, 42), FacePose(wake = 1f).during(listening = 1f), 0.6f, lineInk = 0.85f)

    @Test fun firstWords() = draw("firstWords", "8:42", "I’m listening. Tap my face to end", LocalTime.of(20, 42), FacePose(wake = 1f).during(listening = 1f, voice = 0.7f), 0.6f, lineInk = 0.85f)

    @Test fun thinking() = draw("thinking", "8:42", "Thinking", LocalTime.of(20, 42), FacePose(wake = 1f).during(thinking = 1f), 0.6f, lineInk = 0.85f)

    @Test fun speaking() = draw("speaking", "8:42", "Speaking", LocalTime.of(20, 42), FacePose(wake = 1f).during(speaking = 1f, voice = 0.8f), 0.6f, lineInk = 0.85f)

    @Test fun speakingSoftly() = draw("speakingSoftly", "8:42", "Speaking", LocalTime.of(20, 42), FacePose(wake = 1f).during(speaking = 1f, voice = 0.2f), 0.6f, lineInk = 0.85f)

    @Test fun speakingAtNight() = draw("speakingAtNight", "2:16", "Speaking", LocalTime.of(2, 16), poseAt(5.2, wake = 1f, sleep = 1f).during(speaking = 1f, voice = 0.4f), 0.6f, lineInk = 0.85f)

    @Test fun listeningAtNight() = draw("listeningAtNight", "2:16", "I’m listening", LocalTime.of(2, 16), poseAt(5.2, wake = 1f, sleep = 1f).during(listening = 1f), 0.6f, lineInk = 0.85f)

    @Test fun hearing() = draw(
        "hearing", "8:42", "I’m listening", LocalTime.of(20, 42), FacePose(wake = 1f).during(listening = 1f), 0.6f,
        lineInk = 0.85f, listening = heard(1080f, 2340f),
    )

    @Test fun hearingQuiet() = draw(
        "hearingQuiet", "8:42", "I’m listening. Tap my face to end", LocalTime.of(20, 42), FacePose(wake = 1f).during(listening = 1f), 0.6f,
        lineInk = 0.85f, listening = heard(1080f, 2340f, seconds = 1.5f, voice = { 0f }, said = emptyList()),
    )

    @Test fun hearingAtNight() = draw(
        "hearingAtNight", "2:16", "I’m listening", LocalTime.of(2, 16), poseAt(5.2, wake = 1f, sleep = 1f).during(listening = 1f), 0.6f,
        lineInk = 0.85f, listening = heard(1080f, 2340f, night = 1f),
    )

    // The furthest the drift goes: the dots slide, the hill stays on the edge.
    @Test fun hearingCorner() = draw(
        "hearingCorner", "8:42", "I’m listening", LocalTime.of(20, 42), FacePose(wake = 1f).during(listening = 1f), 0.6f,
        Offset(1f, 1f), lineInk = 0.85f, listening = heard(1080f, 2340f),
    )

    @Test fun dockedHearing() {
        paparazzi.unsafeUpdateConfig(
            onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE),
        )
        draw(
            "dockedHearing", "4:05", "I’m listening", LocalTime.of(16, 5), FacePose(wake = 1f).during(listening = 1f), 0.6f,
            lineInk = 0.85f, listening = heard(2340f, 1080f),
        )
    }

    @Test fun dockedCallCard() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE))
        val field = heard(2340f, 1080f)
        val card = WeatherCard("w", "Contai", 23, "Partly cloudy")
        val probe = SemanticsProbe()
        paparazzi.hearth("dockedCallCard") {
            StandbyLayout(
                "20:08", "I’m listening", "Listening face", 0f, { FacePose(wake = 1f).during(listening = 1f) },
                { Offset(1f, 1f) }, { 0.6f }, listening = field, keepLine = true,
                modifier = Modifier.captureSemantics(probe),
                call = CallStrip("1:07:23") {},
                cards = cardStage(card, ZonedDateTime.parse("2026-12-27T20:08:00+05:30"), h24 = true),
            )
        }
        val nodes = probe.nodes.map { it.config }
        val face = nodes.single { it.getOrNull(Props.ContentDescription) == listOf("Listening face") }
        assertEquals(-1f, face[Props.TraversalIndex])
        val pane = nodes.single { it.getOrNull(Props.PaneTitle) == "Weather" }
        assertEquals(true, pane[Props.IsTraversalGroup])
        assertEquals(1f, pane[Props.TraversalIndex])
        val status = nodes.single { Props.LiveRegion in it }
        assertEquals(LiveRegionMode.Polite, status[Props.LiveRegion])
        assertEquals("I’m listening", status[Props.Text].single().text)
    }

    @Test fun blocked() = draw("blocked", "20:08", "Allow microphone access in App info", LocalTime.of(20, 8), FacePose(wake = 1f), 1f)

    // The longest thing the line ever says.
    @Test fun longest() = draw("longest", "20:08", "I can’t start a call with Muse right now", LocalTime.of(20, 8), FacePose(wake = 1f), 1f, Offset(1f, 1f))

    @Test fun docked() {
        paparazzi.unsafeUpdateConfig(
            onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE),
        )
        draw("docked", "4:05", "Saturday, 26 December", LocalTime.of(16, 5), FacePose(), 0.82f)
    }

    // The furthest the drift goes, with the widest clock and date: nothing may leave the screen.
    @Test fun corner() = draw("corner", "20:08", "Wednesday, 30 September", LocalTime.of(20, 8), FacePose(), 0.6f, Offset(1f, 1f))

    @Test fun dockedCorner() {
        paparazzi.unsafeUpdateConfig(
            onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE),
        )
        draw("dockedCorner", "20:08", "Wednesday, 30 September", LocalTime.of(20, 8), FacePose(), 0.6f, Offset(1f, -1f))
    }

    @Test fun largeText() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        dial("day", HomeLine(Glyph.Calendar, "17:30   Walk by the sea", "Walk by the sea", "17:30"), Offset(1f, 1f))
        draw("night", "23:48", "Alarm at 5:00 AM", LocalTime.of(23, 48),
            FacePose(eyeOpen = 0f, sleep = 1f), 0.6f, Offset(-1f, -1f), wakeWord = Wake.Listening)
    }

    @Test fun heyMuseHearing() {
        val home = HomeDial("Contai  24°", HomeLine(Glyph.Calendar, "17:30   Walk by the sea", "Walk by the sea", "17:30"))
        for (docked in listOf(true, false)) {
            paparazzi.unsafeUpdateConfig(if (docked) onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE) else onePlus7)
            for ((name, state, room) in listOf(Triple("quiet", Wake.Listening, 0), Triple("loud", Wake.Listening, 4), Triple("nomic", Wake.Waiting, 0))) {
                paparazzi.hearth("${if (docked) "docked" else "upright"}$name") {
                    StandbyLayout(
                        "16:40", "Sunday, 27 December", "", lightAngleAt(LocalTime.of(16, 40)),
                        { FacePose() }, { Offset.Zero }, { 0.82f }, wakeWord = state, room = { room }, alarm = "05:00", home = home,
                    )
                }
            }
        }
    }

    @Test fun largeTextDocked() {
        val docked = onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE, fontScale = 2f)
        paparazzi.unsafeUpdateConfig(docked)
        paparazzi.hearth("day12h") {
            StandbyLayout(
                "12:59", "Wednesday, 30 September", "", lightAngleAt(LocalTime.of(12, 59)),
                { FacePose() }, { Offset(1f, 1f) }, { 0.82f }, wakeWord = Wake.Listening, alarm = "11:59 pm",
                home = HomeDial("Contai  24°", HomeLine(Glyph.Calendar, "11:59 pm   Walk by the sea", "Walk by the sea", "11:59 pm")),
            )
        }
        draw("night24h", "23:59", "Wednesday, 30 September", LocalTime.of(23, 59),
            FacePose(eyeOpen = 0f, sleep = 1f), 0.64f, Offset(-1f, -1f), wakeWord = Wake.Listening)
    }

    @Test fun longWeatherAtFullDrift() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        paparazzi.snapshot("day") {
            StandbyLayout(
                "20:08", "Wednesday, 30 September", "", lightAngleAt(LocalTime.of(20, 8)),
                { FacePose() }, { Offset(1f, 1f) }, { 0.82f }, wakeWord = Wake.Off, alarm = "11:59 pm",
                home = HomeDial("Santiago de Compostela  −12°", HomeLine(Glyph.Calendar, "21:00   Dinner")),
            )
        }
    }

    @Test fun largeTextCompact() {
        val compact = DeviceConfig(
            screenWidth = 1080, screenHeight = 1920, xdpi = 480, ydpi = 480, density = Density.XXHIGH,
            softButtons = false, fontScale = 2f,
        )
        paparazzi.unsafeUpdateConfig(compact)
        paparazzi.hearth("day12h") {
            StandbyLayout(
                "12:00", "Wednesday, 30 September", "", lightAngleAt(LocalTime.NOON),
                { FacePose() }, { Offset(1f, 1f) }, { 0.82f }, wakeWord = Wake.Listening, alarm = "12 am",
                home = HomeDial("Contai  24°", HomeLine(Glyph.Calendar, "12 pm   Lunch")),
            )
        }
    }

    @Test fun largeTextLocale() {
        val zone = ZoneId.of("Asia/Kolkata")
        val at = ZonedDateTime.of(2026, 9, 30, 20, 8, 0, 0, zone)
        val es = Locale.forLanguageTag("es-ES")
        fun snap(name: String, device: DeviceConfig) {
            paparazzi.unsafeUpdateConfig(device.copy(fontScale = 2f))
            paparazzi.hearth(name) {
                val cfg = Configuration(LocalConfiguration.current).apply { setLocales(LocaleList(es)) }
                CompositionLocalProvider(LocalConfiguration provides cfg) {
                    StandbyLayout(
                        clockText(at, h24 = true), lineText(Glance.Date, at, h24 = true), "", lightAngleAt(at.toLocalTime()),
                        { FacePose() }, { Offset(1f, 1f) }, { 0.82f }, wakeWord = Wake.Listening, alarm = "00:00",
                        home = HomeDial("Contai  24°", HomeLine(Glyph.Calendar, "00:00   Midnight")),
                    )
                }
            }
        }
        snap("portrait", onePlus7)
        snap("landscape", onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE))
    }

    @Test fun emptyDeck() {
        // With no cards, daytime still uses the home dial, without a card stage.
        val home = HomeDial(weather = null, line = null)
        fun snapshot(name: String) = paparazzi.hearth(name) {
            StandbyLayout(
                "16:40", "Sunday, 27 December", "", lightAngleAt(LocalTime.of(16, 40)),
                { FacePose() }, { Offset(1f, 1f) }, { 0.82f }, wakeWord = Wake.Off, home = home,
            )
        }
        snapshot("portrait")
        paparazzi.unsafeUpdateConfig(onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE))
        snapshot("landscape")
    }
}
