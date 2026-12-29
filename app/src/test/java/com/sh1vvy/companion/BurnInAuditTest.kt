package com.sh1vvy.companion

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.util.lerp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.Snapshot
import app.cash.paparazzi.SnapshotHandler
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.cards.JOURNAL_CARD
import com.sh1vvy.companion.cards.JournalCard
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.face.talking
import com.sh1vvy.companion.muse.Wake
import com.sh1vvy.companion.standby.CARD_NIGHT_INK
import com.sh1vvy.companion.standby.CallStrip
import com.sh1vvy.companion.standby.HomeDial
import com.sh1vvy.companion.standby.HomeLine
import com.sh1vvy.companion.standby.Listening
import com.sh1vvy.companion.standby.Pace
import com.sh1vvy.companion.standby.StandbyLayout
import com.sh1vvy.companion.standby.digitShift
import com.sh1vvy.companion.standby.SMALLEST
import com.sh1vvy.companion.standby.displayInk
import com.sh1vvy.companion.standby.lightAngleAt
import com.sh1vvy.companion.standby.rememberFaceClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * Rendered-pixel burn-in coverage checks across every standby element: face, DayClock, Words,
 * wake switch, alarm, weather, call strip, listening field, cards, evening journal prompt, and rails.
 */
class BurnInAuditTest {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false,
    )
    private val docked = onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE)

    private val capture = CaptureHandler()

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = onePlus7,
        theme = "android:Theme.Material.NoActionBar",
        snapshotHandler = capture,
        useDeviceResolution = true,
    )

    private class CapturedImage(raw: Any) {
        val width: Int = raw.javaClass.getMethod("getWidth").invoke(raw) as Int
        val height: Int = raw.javaClass.getMethod("getHeight").invoke(raw) as Int
        val pixels: IntArray = IntArray(width * height).also { out ->
            raw.javaClass.getMethod(
                "getRGB",
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                IntArray::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            ).invoke(raw, 0, 0, width, height, out, 0, width)
        }

        fun pixel(x: Int, y: Int): Int = pixels[y * width + x]
    }

    private class CaptureHandler : SnapshotHandler {
        var image: CapturedImage? = null

        override fun newFrameHandler(snapshot: Snapshot, frameCount: Int, fps: Int): SnapshotHandler.FrameHandler =
            Proxy.newProxyInstance(
                SnapshotHandler.FrameHandler::class.java.classLoader,
                arrayOf(SnapshotHandler.FrameHandler::class.java),
            ) { _, method, args ->
                if (method.name == "handle" && args != null && args.isNotEmpty() && args[0] != null) {
                    image = CapturedImage(args[0])
                }
                null
            } as SnapshotHandler.FrameHandler

        override fun close() {}
    }

    private data class NodeInfo(val config: SemanticsConfiguration, val bounds: Rect)
    private data class Rendered(val image: CapturedImage, val nodes: List<NodeInfo>)

    private fun render(content: @androidx.compose.runtime.Composable () -> Unit): Rendered {
        var nodes: List<NodeInfo> = emptyList()
        paparazzi.snapshot {
            val owner = (LocalView.current as RootForTest).semanticsOwner
            Box(Modifier.onGloballyPositioned {
                nodes = owner.getAllSemanticsNodes(mergingEnabled = false).map { NodeInfo(it.config, it.boundsInRoot) }
            }) {
                content()
            }
        }
        return Rendered(requireNotNull(capture.image), nodes)
    }

    private fun List<NodeInfo>.boundsOfText(text: String): Rect =
        first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }.bounds

    private fun List<NodeInfo>.boundsOfDescription(desc: String): Rect =
        first { node -> node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == desc } == true }.bounds

    private fun List<NodeInfo>.boundsOfSwitch(): Rect =
        first { node -> node.config.getOrNull(SemanticsProperties.Role) == Role.Switch }.bounds

    private fun luminance(img: CapturedImage, rect: Rect, pad: Int = 0): Double {
        val x0 = (rect.left.toInt() - pad).coerceIn(0, img.width - 1)
        val y0 = (rect.top.toInt() - pad).coerceIn(0, img.height - 1)
        val x1 = (rect.right.toInt() + pad).coerceIn(x0 + 1, img.width)
        val y1 = (rect.bottom.toInt() + pad).coerceIn(y0 + 1, img.height)
        var sum = 0.0
        for (y in y0 until y1) {
            val row = y * img.width
            for (x in x0 until x1) {
                val rgb = img.pixels[row + x]
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                sum += 0.2126 * r + 0.7152 * g + 0.0722 * b
            }
        }
        return sum
    }

    private fun centroid(img: CapturedImage, rect: Rect, pad: Int = 8): Pair<Double, Double> {
        val x0 = (rect.left.toInt() - pad).coerceIn(0, img.width - 1)
        val y0 = (rect.top.toInt() - pad).coerceIn(0, img.height - 1)
        val x1 = (rect.right.toInt() + pad).coerceIn(x0 + 1, img.width)
        val y1 = (rect.bottom.toInt() + pad).coerceIn(y0 + 1, img.height)
        var wx = 0.0
        var wy = 0.0
        var total = 0.0
        for (y in y0 until y1) {
            val row = y * img.width
            for (x in x0 until x1) {
                val rgb = img.pixels[row + x]
                val l = 0.2126 * ((rgb shr 16) and 0xFF) + 0.7152 * ((rgb shr 8) and 0xFF) + 0.0722 * (rgb and 0xFF)
                wx += x * l
                wy += y * l
                total += l
            }
        }
        assertTrue("expected lit pixels in $rect", total > 0.0)
        return (wx / total) to (wy / total)
    }

    private fun assertDims(name: String, full: CapturedImage, dimmed: CapturedImage, rect: Rect, expectedRatio: Float) {
        val a = luminance(full, rect)
        val b = luminance(dimmed, rect)
        val total = luminance(full, Rect(0f, 0f, full.width.toFloat(), full.height.toFloat()))
        assertTrue("$name must have lit pixels (was $a; img=${full.width}x${full.height}, total=$total, rect=$rect)", a > 100.0)
        val ratio = b / a
        assertTrue(
            "$name must dim toward $expectedRatio (actual ratio=${"%.3f".format(ratio)}, full=$a, dimmed=$b)",
            ratio < 0.97 && abs(ratio - expectedRatio) < 0.12,
        )
    }

    private fun assertDrifts(name: String, a: Rect, b: Rect) {
        assertTrue("$name must drift horizontally (${a.left} vs ${b.left})", abs(b.left - a.left) > 20f)
        assertTrue("$name must drift vertically (${a.top} vs ${b.top})", abs(b.top - a.top) > 10f)
    }

    private fun assertTrueBlackCorners(img: CapturedImage) {
        val corners = listOf(0 to 0, img.width - 1 to 0, 0 to img.height - 1, img.width - 1 to img.height - 1)
        for ((x, y) in corners) {
            assertEquals("corner ($x,$y) must be true black", 0xFF000000.toInt(), img.pixel(x, y))
        }
    }

    private fun assertImagesIdentical(a: CapturedImage, b: CapturedImage) {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        for (i in a.pixels.indices) {
            if (a.pixels[i] != b.pixels[i]) {
                val x = i % a.width
                val y = i / a.width
                throw AssertionError("pixel ($x,$y) differed: ${Integer.toHexString(a.pixels[i])} vs ${Integer.toHexString(b.pixels[i])}")
            }
        }
    }

    @Test
    fun dayClockObeysDigitShiftMicroDimIdleDimAndDrift() {
        val at = LocalTime.of(16, 40)
        val home = HomeDial("Contai  24°", HomeLine(Glyph.Calendar, "17:30   Walk by the sea"))
        fun draw(drift: Offset = Offset.Zero, shift: Offset = Offset.Zero, care: Float = 1f) = render {
            StandbyLayout(
                time = "16:40", line = "Sunday, 27 December", faceLabel = "Face",
                lightAngle = lightAngleAt(at), pose = { FacePose() }, drift = { drift }, ink = { 0.82f },
                wakeWord = Wake.Listening, alarm = "05:00", home = home,
                digitOffset = shift, displayInk = { care },
            )
        }

        val base = draw()
        val micro = draw(care = displayInk(300_000, idleDim = false, microDim = true))
        val deepDip = draw(care = displayInk(1_800_000, idleDim = true, microDim = true))
        val shifted = draw(shift = Offset(3f, -2f))
        val cornerA = draw(drift = Offset(-1f, -1f))
        val cornerB = draw(drift = Offset(1f, 1f))

        assertTrueBlackCorners(base.image)

        val regions = mapOf(
            "face" to base.nodes.boundsOfDescription("Face"),
            "date" to base.nodes.boundsOfText("Sunday, 27 December"),
            "weather" to base.nodes.boundsOfText("Contai  24°"),
            "clock" to base.nodes.boundsOfText("16:40"),
            "alarm" to base.nodes.boundsOfDescription("Alarm at 05:00"),
            "wakeSwitch" to base.nodes.boundsOfSwitch(),
            "homeLine" to base.nodes.boundsOfText("17:30   Walk by the sea"),
        )
        for ((name, rect) in regions) {
            assertDims("$name micro-dim", base.image, micro.image, rect, 0.93f)
            assertDims("$name deep-idle+dip", base.image, deepDip.image, rect, 0.84f * 0.93f)
        }

        // Clock digits must translate by exact digitOffset; other rows must stay put.
        val clockRect = regions.getValue("clock")
        val (cx0, cy0) = centroid(base.image, clockRect, pad = 10)
        val (cx1, cy1) = centroid(shifted.image, clockRect, pad = 10)
        assertEquals("DayClock digitOffset X", 3.0, cx1 - cx0, 0.25)
        assertEquals("DayClock digitOffset Y", -2.0, cy1 - cy0, 0.25)

        val (dx0, dy0) = centroid(base.image, regions.getValue("date"), pad = 6)
        val (dx1, dy1) = centroid(shifted.image, regions.getValue("date"), pad = 6)
        assertEquals(0.0, dx1 - dx0, 0.05)
        assertEquals(0.0, dy1 - dy0, 0.05)

        // Whole stack drifts on both axes.
        assertDrifts("face", cornerA.nodes.boundsOfDescription("Face"), cornerB.nodes.boundsOfDescription("Face"))
        assertDrifts("clock", cornerA.nodes.boundsOfText("16:40"), cornerB.nodes.boundsOfText("16:40"))
        assertDrifts("wakeSwitch", cornerA.nodes.boundsOfSwitch(), cornerB.nodes.boundsOfSwitch())
        assertDrifts("homeLine", cornerA.nodes.boundsOfText("17:30   Walk by the sea"), cornerB.nodes.boundsOfText("17:30   Walk by the sea"))
    }

    /** The digits' strokes are wider than the drift, so sideways everything at home also breathes in size, and stays centred. */
    @Test
    fun sidewaysHomeBreathesAboutTheMiddle() {
        paparazzi.unsafeUpdateConfig(docked)
        fun draw(zoom: Float, talking: Boolean = false) = render {
            StandbyLayout(
                time = "16:40", line = "Sunday, 27 December", faceLabel = "Face", lightAngle = 0f,
                pose = { FacePose() }, drift = { Offset.Zero }, ink = { 0.82f }, wakeWord = if (talking) null else Wake.Listening,
                listening = if (talking) Listening() else null, alarm = if (talking) null else "05:00", zoom = { zoom },
            )
        }
        fun ends(img: CapturedImage): Pair<Int, Int> {
            val rows = img.height * 3 / 10..img.height * 6 / 10
            val lit = (0 until img.width).filter { x -> rows.any { y -> img.pixel(x, y) and 0xff > 60 } }
            return lit.first() to img.width - 1 - lit.last()
        }
        val large = draw(1f)
        val small = draw(SMALLEST)
        val (left, right) = ends(large.image)
        val (smallLeft, smallRight) = ends(small.image)
        assertEquals("equal ends at full size", left.toDouble(), right.toDouble(), 6.0)
        assertEquals("equal ends at its smallest", smallLeft.toDouble(), smallRight.toDouble(), 6.0)
        // A stroke is about 85 px wide: with the 42 px drift, its edge now travels further than that.
        assertTrue("moved only ${smallLeft - left} px", smallLeft - left > 85)
        assertTrueBlackCorners(small.image)
        // Even at its smallest, the switch is a full touch target.
        assertTrue(small.nodes.boundsOfSwitch().height >= 48 * 420 / 160f - 1)
        // In a call the big digits are gone, and it stays put.
        assertImagesIdentical(draw(1f, talking = true).image, draw(SMALLEST, talking = true).image)
    }

    @Test
    fun wordsModeObeysDigitShiftMicroDimIdleDimAndDrift() {
        val at = LocalTime.of(14, 18)
        // Variant A: weather + date + alarm (home = null).
        fun drawWeather(drift: Offset = Offset.Zero, shift: Offset = Offset.Zero, care: Float = 1f) = render {
            StandbyLayout(
                time = "14:18", line = "Sunday, 27 December", faceLabel = "Face",
                lightAngle = lightAngleAt(at), pose = { FacePose() }, drift = { drift }, ink = { 0.82f },
                weather = "23°", alarm = "5:00 am", digitOffset = shift, displayInk = { care },
            )
        }

        val baseW = drawWeather()
        val dimW = drawWeather(care = displayInk(1_800_000, idleDim = true, microDim = true))
        val shiftW = drawWeather(shift = digitShift(0)) // Offset(-3f, -2f)

        assertDims("words face", baseW.image, dimW.image, baseW.nodes.boundsOfDescription("Face"), 0.84f * 0.93f)
        assertDims("words clock", baseW.image, dimW.image, baseW.nodes.boundsOfText("14:18"), 0.84f * 0.93f)
        assertDims("words weather prefix", baseW.image, dimW.image, baseW.nodes.boundsOfText("23°  ·  "), 0.84f * 0.93f)
        assertDims("words date caption", baseW.image, dimW.image, baseW.nodes.boundsOfText("Sunday, 27 December"), 0.84f * 0.93f)
        assertDims("words alarm", baseW.image, dimW.image, baseW.nodes.boundsOfDescription("Alarm at 5:00 am"), 0.84f * 0.93f)

        val clockRect = baseW.nodes.boundsOfText("14:18")
        val (cx0, cy0) = centroid(baseW.image, clockRect, pad = 10)
        val (cx1, cy1) = centroid(shiftW.image, clockRect, pad = 10)
        assertEquals(digitShift(0).x.toDouble(), cx1 - cx0, 0.25)
        assertEquals(digitShift(0).y.toDouble(), cy1 - cy0, 0.25)

        // Variant B: wake switch + caption + alarm (home = null).
        fun drawWake(care: Float = 1f) = render {
            StandbyLayout(
                time = "14:18", line = "12% left, plug me in", faceLabel = "Face",
                lightAngle = lightAngleAt(at), pose = { FacePose() }, drift = { Offset.Zero }, ink = { 0.82f },
                wakeWord = Wake.Listening, alarm = "5:00 am", displayInk = { care },
            )
        }

        val baseWake = drawWake(1f)
        val dimWake = drawWake(displayInk(1_800_000, idleDim = true, microDim = true))
        assertDims("words low-battery caption", baseWake.image, dimWake.image, baseWake.nodes.boundsOfText("12% left, plug me in"), 0.84f * 0.93f)
        assertDims("words wakeSwitch", baseWake.image, dimWake.image, baseWake.nodes.boundsOfSwitch(), 0.84f * 0.93f)
    }

    @Test
    fun inCallControlsAndListeningFieldObeyDisplayInkAndDrift() {
        val at = LocalTime.of(14, 18)
        fun activeField() = Listening().apply {
            on = true
            var t = 0f
            while (t < 1.2f) {
                voice = 0.8f
                advance(1f / 60)
                t += 1f / 60f
            }
        }
        fun draw(drift: Offset = Offset.Zero, care: Float = 1f) = render {
            StandbyLayout(
                time = "14:18", line = "I’m listening", faceLabel = "Face",
                lightAngle = lightAngleAt(at),
                pose = { FacePose(wake = 1f).talking(1.2, listening = 1f, thinking = 0f, speaking = 0f, voice = 0.5f) },
                drift = { drift }, ink = { 0.6f }, lineInk = { 0.85f },
                listening = activeField(), call = CallStrip("1:07:23") {}, displayInk = { care },
            )
        }

        val base = draw()
        val dimmed = draw(care = displayInk(1_800_000, idleDim = true, microDim = true))
        val cornerA = draw(drift = Offset(-1f, -1f))
        val cornerB = draw(drift = Offset(1f, 1f))

        assertDims("call status line", base.image, dimmed.image, base.nodes.boundsOfText("I’m listening"), 0.84f * 0.93f)
        assertDims("call elapsed timer", base.image, dimmed.image, base.nodes.boundsOfText("1:07:23"), 0.84f * 0.93f)
        assertDims("call end button", base.image, dimmed.image, base.nodes.boundsOfDescription("End the call"), 0.84f * 0.93f)

        val hillBand = Rect(0f, base.image.height * 0.84f, base.image.width.toFloat(), base.image.height.toFloat())
        assertDims("listening ember field", base.image, dimmed.image, hillBand, 0.84f * 0.93f)

        assertDrifts("call end button", cornerA.nodes.boundsOfDescription("End the call"), cornerB.nodes.boundsOfDescription("End the call"))
        val (hxA, _) = centroid(cornerA.image, hillBand, pad = 0)
        val (hxB, _) = centroid(cornerB.image, hillBand, pad = 0)
        assertTrue("listening field must shift horizontally with drift ($hxA vs $hxB)", abs(hxB - hxA) > 30.0)   // 16 dp from side to side, less what the edges cut off
    }

    @Test
    fun eveningJournalPromptObeysDisplayInkAndDrift() {
        val zone = ZoneId.of("Asia/Kolkata")
        val day = LocalDate.of(2026, 12, 27)
        // 22:04 is before the 22:30 bedtime, so night == false when the evening journal prompt appears.
        val evening = ZonedDateTime.of(day, LocalTime.of(22, 4), zone)
        val prompt = JournalCard(JOURNAL_CARD, day, emptyList(), evening = true)

        val asked = "Journal  Sunday, 27 Dec. What got in the way today?. One line is enough. Small things count."

        fun checkOrientation(label: String) {
            fun draw(drift: Offset = Offset.Zero, care: Float = 1f) = render {
                StandbyLayout(
                    time = "22:04", line = "Sunday, 27 December", faceLabel = "Face",
                    lightAngle = lightAngleAt(evening.toLocalTime()), pose = { FacePose() },
                    drift = { drift }, ink = { 0.82f }, displayInk = { care },
                    cards = cardStage(prompt, evening, h24 = true),
                )
            }

            val base = draw()
            val micro = draw(care = displayInk(300_000, idleDim = false, microDim = true))
            val idle = draw(care = displayInk(1_800_000, idleDim = true, microDim = false))
            val both = draw(care = displayInk(1_800_000, idleDim = true, microDim = true))
            val cornerA = draw(drift = Offset(-1f, -1f))
            val cornerB = draw(drift = Offset(1f, 1f))

            val words = base.nodes.boundsOfDescription(asked)
            val write = base.nodes.boundsOfDescription("Write it down")

            for ((name, rect) in listOf("journal prompt" to words, "journal write" to write)) {
                assertDims("$label $name micro-dim", base.image, micro.image, rect, 0.93f)
                assertDims("$label $name idle-dim", base.image, idle.image, rect, 0.84f)
                assertDims("$label $name idle+dip", base.image, both.image, rect, 0.84f * 0.93f)
            }
            assertDrifts("$label journal prompt", cornerA.nodes.boundsOfDescription(asked), cornerB.nodes.boundsOfDescription(asked))
            assertDrifts("$label journal write", cornerA.nodes.boundsOfDescription("Write it down"), cornerB.nodes.boundsOfDescription("Write it down"))
        }

        checkOrientation("portrait")
        paparazzi.unsafeUpdateConfig(docked)
        checkOrientation("landscape")
    }

    @Test
    fun stillFaceDimsByDayAndKeepsTheNightLook() {
        fun draw(sleep: Float, care: Float) = render {
            val clock = rememberFaceClock(Pace.Still)
            StandbyLayout(
                time = "16:40", line = "", faceLabel = "Face", lightAngle = 0f,
                pose = { poseAt(clock.doubleValue, wake = 1f, sleep).talking(clock.doubleValue, 1f, 0f, 0f, 0f) },
                drift = { Offset.Zero }, ink = { 0.6f }, displayInk = { lerp(care, 1f, sleep) },
            )
        }

        val day = draw(0f, 1f)
        val face = day.nodes.boundsOfDescription("Face")
        for (care in listOf(
            displayInk(300_000, idleDim = false, microDim = true),
            displayInk(1_800_000, idleDim = true, microDim = false),
            displayInk(1_800_000, idleDim = true, microDim = true),
        )) {
            val dimmed = draw(0f, care)
            assertTrueBlackCorners(dimmed.image)
            assertDims("still face", day.image, dimmed.image, face, care)
        }
        assertImagesIdentical(draw(1f, 1f).image, draw(1f, 0.84f * 0.93f).image)
    }

    @Test
    fun nightLookIsUnchangedByDaytimeCare() {
        val zone = ZoneId.of("Asia/Kolkata")
        val nightAt = ZonedDateTime.of(2026, 12, 27, 23, 18, 0, 0, zone)
        val prompt = JournalCard(JOURNAL_CARD, nightAt.toLocalDate(), emptyList())

        // At night (sleep == 1f), StandbyScreen passes lerp(care, 1f, 1f) == 1f and Offset.Zero.
        fun drawNightStandby(care: Float) = render {
            StandbyLayout(
                time = "23:18", line = "Sunday, 27 December", faceLabel = "Face",
                lightAngle = lightAngleAt(nightAt.toLocalTime()),
                pose = { poseAt(5.2, wake = 0f, sleep = 1f) },
                drift = { Offset.Zero }, ink = { 0.64f },
                wakeWord = Wake.Listening, alarm = "05:00",
                digitOffset = Offset.Zero,
                displayInk = { lerp(care, 1f, 1f) },
            )
        }
        val nightBase = drawNightStandby(1f)
        val nightIdle = drawNightStandby(displayInk(1_800_000, idleDim = true, microDim = true))
        assertTrueBlackCorners(nightBase.image)
        assertImagesIdentical(nightBase.image, nightIdle.image)

        fun drawNightCard(care: Float) = render {
            StandbyLayout(
                time = "23:18", line = "Sunday, 27 December", faceLabel = "Face",
                lightAngle = lightAngleAt(nightAt.toLocalTime()),
                pose = { poseAt(5.2, wake = 1f, sleep = 1f) },
                drift = { Offset.Zero }, ink = { 0.64f },
                digitOffset = Offset.Zero,
                displayInk = { lerp(care, 1f, 1f) },
                cards = cardStage(prompt, nightAt, h24 = true, ink = CARD_NIGHT_INK),
            )
        }
        assertImagesIdentical(drawNightCard(1f).image, drawNightCard(0.84f * 0.93f).image)
    }
}
