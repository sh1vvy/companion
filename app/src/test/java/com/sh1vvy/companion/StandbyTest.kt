package com.sh1vvy.companion

import com.sh1vvy.companion.face.blinkAt
import com.sh1vvy.companion.face.eyesMoveSoon
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.standby.Glance
import com.sh1vvy.companion.standby.Moment
import com.sh1vvy.companion.standby.brightnessFor
import com.sh1vvy.companion.standby.SMALLEST
import com.sh1vvy.companion.standby.driftAt
import com.sh1vvy.companion.standby.zoomAt
import com.sh1vvy.companion.standby.glanceFor
import com.sh1vvy.companion.standby.isNight
import com.sh1vvy.companion.standby.lightAngleAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

class StandbyTest {
    private val now = ZonedDateTime.of(2026, 12, 26, 21, 0, 0, 0, ZoneId.of("Asia/Kolkata"))

    @Test fun `shows the date when nothing else matters`() {
        assertEquals(Glance.Date, glanceFor(Moment(now)))
        assertEquals(Glance.Date, glanceFor(Moment(now, nextAlarm = now.plusHours(13))))
        assertEquals(Glance.Date, glanceFor(Moment(now, nextAlarm = now.minusMinutes(1))))
    }

    @Test fun `an alarm within twelve hours beats the date`() {
        val alarm = now.plusHours(8)
        assertEquals(Glance.Alarm(alarm), glanceFor(Moment(now, nextAlarm = alarm)))
    }

    @Test fun `a low battery beats everything, unless it's charging`() {
        val low = Moment(now, nextAlarm = now.plusHours(8), batteryPercent = 12)
        assertEquals(Glance.LowBattery(12), glanceFor(low))
        assertTrue(glanceFor(low.copy(charging = true)) is Glance.Alarm)
    }

    @Test fun `night runs from half past ten to five`() {
        assertFalse(isNight(LocalTime.of(22, 29)))
        assertTrue(isNight(LocalTime.of(22, 30)))
        assertTrue(isNight(LocalTime.MIDNIGHT))
        assertTrue(isNight(LocalTime.of(4, 59)))
        assertFalse(isNight(LocalTime.of(5, 0)))
    }

    @Test fun `drift stays in bounds, moves gently and never settles`() {
        val sizes = (0L until 97).map(::zoomAt)
        assertEquals(1f, sizes.max(), .001f)
        assertEquals(SMALLEST, sizes.min(), .001f)
        // A few pixels a minute at the screen's edge, glided over seconds.
        assertTrue(sizes.zipWithNext().all { (a, b) -> kotlin.math.abs(a - b) < .005f })
        val path = (0L until 47 * 71).map(::driftAt)
        assertTrue(path.all { (x, y) -> abs(x) <= 1f && abs(y) <= 1f })
        path.zipWithNext { a, b ->
            assertTrue(abs(a.first - b.first) < 0.15f && abs(a.second - b.second) < 0.10f)
            assertTrue(a != b)
        }
        // Spread out: no spot on a 10 by 10 grid holds more than a twentieth of the time.
        val busiest = path.groupingBy { (x, y) -> (x * 5).toInt() to (y * 5).toInt() }.eachCount().values.max()
        assertTrue("busiest spot: $busiest of ${path.size}", busiest < path.size / 20)
    }

    @Test fun `the light moves without a jump, midnight included`() {
        val angles = (0 until 1440).map { lightAngleAt(LocalTime.ofSecondOfDay(it * 60L)) }
        (angles + angles.first()).zipWithNext { a, b -> assertTrue(abs(a - b) < 0.01f) }
    }

    @Test fun `brightness follows the room and stays low at night`() {
        val rooms = listOf(0f, 5f, 50f, 300f, 2_000f, 30_000f).map { brightnessFor(it, night = false, awake = false) }
        assertEquals(rooms.sorted(), rooms)
        assertTrue(rooms.first() > 0f && rooms.last() <= 1f)
        assertTrue(brightnessFor(300f, night = true, awake = false) <= 0.06f)
        assertTrue(brightnessFor(5f, night = false, awake = true) > brightnessFor(5f, night = false, awake = false))
    }

    @Test fun `eyes blink but are mostly open, and close to sleep`() {
        val frames = (0 until 60 * 600).map { it / 60.0 }
        val closed = frames.count { blinkAt(it) > 0.5f }.toDouble() / frames.size
        assertTrue("closed $closed of the time", closed in 0.01..0.06)
        assertTrue(frames.all { poseAt(it, wake = 0f, sleep = 1f).eyeOpen == 0f })
        // Woken at night, its eyes are half open between blinks.
        assertEquals(0.45f, frames.maxOf { poseAt(it, wake = 1f, sleep = 1f).eyeOpen }, 0.001f)
    }

    @Test fun `slow frames never miss the start of a blink or a glance`() {
        val step = 1 / 60.0
        val times = (0 until 60 * 600).map { it * step }
        for (t in times) {
            val now = poseAt(t, wake = 0f, sleep = 0f)
            // A slow frame can be this late, so the eyes must hold still until the next one.
            val next = poseAt(t + 0.1, wake = 0f, sleep = 0f)
            if (now.eyeOpen != next.eyeOpen || now.gazeX != next.gazeX || now.gazeY != next.gazeY) {
                assertTrue("missed at $t", eyesMoveSoon(t))
            }
        }
        val busy = times.count(::eyesMoveSoon).toDouble() / times.size
        assertTrue("busy $busy of the time", busy < 0.2)
    }

    @Test fun `glance, night, light, drift and brightness edge boundaries`() {
        // Exact battery boundary: 15% is low, 16% is not, 0% is low, charging overrides.
        assertEquals(Glance.LowBattery(15), glanceFor(Moment(now, batteryPercent = 15)))
        assertEquals(Glance.Date, glanceFor(Moment(now, batteryPercent = 16)))
        assertEquals(Glance.LowBattery(0), glanceFor(Moment(now, batteryPercent = 0)))
        assertEquals(Glance.Date, glanceFor(Moment(now, batteryPercent = 5, charging = true)))
        // Exact alarm boundaries: exact now excluded, exact 12h included, 12h+1s excluded.
        assertEquals(Glance.Date, glanceFor(Moment(now, nextAlarm = now)))
        val twelveHours = now.plusHours(12)
        assertEquals(Glance.Alarm(twelveHours), glanceFor(Moment(now, nextAlarm = twelveHours)))
        assertEquals(Glance.Date, glanceFor(Moment(now, nextAlarm = twelveHours.plusSeconds(1))))

        // Custom bedtimes and second-level boundaries.
        assertFalse(isNight(LocalTime.of(19, 59, 59), LocalTime.of(20, 0)))
        assertTrue(isNight(LocalTime.of(20, 0, 0), LocalTime.of(20, 0)))
        assertFalse(isNight(LocalTime.of(23, 29, 59), LocalTime.of(23, 30)))
        assertTrue(isNight(LocalTime.of(23, 30, 0), LocalTime.of(23, 30)))
        assertTrue(isNight(LocalTime.of(4, 59, 59)))
        assertFalse(isNight(LocalTime.of(5, 0, 0)))

        // Brightness clamps negative and extreme lux, and caps night awake gently.
        assertEquals(brightnessFor(0f, night = false, awake = false), brightnessFor(-50f, night = false, awake = false), 1e-6f)
        assertTrue(brightnessFor(100_000f, night = false, awake = true) <= 1f)
        assertEquals(0.02f, brightnessFor(0f, night = true, awake = false), 1e-6f)
        assertEquals(0.08f, brightnessFor(0f, night = true, awake = true), 1e-6f)
        assertEquals(0.12f, brightnessFor(10_000f, night = true, awake = true), 1e-6f)

        // Light angle swings left at 6am, overhead at noon/midnight, right at 6pm.
        val overhead = (-Math.PI / 2).toFloat()
        assertEquals(overhead, lightAngleAt(LocalTime.MIDNIGHT), 1e-4f)
        assertEquals(overhead, lightAngleAt(LocalTime.NOON), 1e-4f)
        assertTrue(lightAngleAt(LocalTime.of(6, 0)) < overhead)
        assertTrue(lightAngleAt(LocalTime.of(18, 0)) > overhead)

        // Drift repeats cleanly after 47 * 71 minutes.
        assertEquals(driftAt(123L), driftAt(123L + 47L * 71L))
    }
}
