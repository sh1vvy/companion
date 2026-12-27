package com.sh1vvy.companion.standby

import androidx.compose.ui.geometry.Offset
import com.sh1vvy.companion.cards.BriefWords
import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.DeliveryCard
import com.sh1vvy.companion.cards.Glyph
import com.sh1vvy.companion.cards.TodayCard
import com.sh1vvy.companion.cards.bigTime
import com.sh1vvy.companion.cards.briefFor
import com.sh1vvy.companion.cards.cardDate
import com.sh1vvy.companion.cards.dayWord
import com.sh1vvy.companion.cards.scheduled
import com.sh1vvy.companion.cards.shortDate
import com.sh1vvy.companion.cards.spokenTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs

/**
 * Standby clock/date boundary hardening: midnight/noon/year-end/leap-day transitions,
 * minute rollover semantics, and burn-in drift/digit-shift/display-care timing.
 */
class StandbyTimeTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private val london = ZoneId.of("Europe/London")
    private val words = BriefWords({ "Alarm at $it" }, "All day", { p, t -> "$p $t" }, "Overdue")

    @Test fun spokenAndBigTimeHandleMidnightNoonAndMinuteEdges() {
        val cases = listOf(
            // time, 24h, 12h, 12h tight, big12 digits, big12 half
            listOf(LocalTime.of(0, 0), "00:00", "12 am", "12am", "12:00", "am"),
            listOf(LocalTime.of(0, 1), "00:01", "12:01 am", "12:01am", "12:01", "am"),
            listOf(LocalTime.of(0, 59), "00:59", "12:59 am", "12:59am", "12:59", "am"),
            listOf(LocalTime.of(1, 0), "01:00", "1 am", "1am", "1:00", "am"),
            listOf(LocalTime.of(11, 59), "11:59", "11:59 am", "11:59am", "11:59", "am"),
            listOf(LocalTime.of(12, 0), "12:00", "12 pm", "12pm", "12:00", "pm"),
            listOf(LocalTime.of(12, 1), "12:01", "12:01 pm", "12:01pm", "12:01", "pm"),
            listOf(LocalTime.of(12, 59), "12:59", "12:59 pm", "12:59pm", "12:59", "pm"),
            listOf(LocalTime.of(13, 0), "13:00", "1 pm", "1pm", "1:00", "pm"),
            listOf(LocalTime.of(23, 59), "23:59", "11:59 pm", "11:59pm", "11:59", "pm"),
        )
        for (row in cases) {
            val t = row[0] as LocalTime
            assertEquals(row[1], spokenTime(t, h24 = true))
            assertEquals(row[1], spokenTime(t, h24 = true, tight = true))
            assertEquals(row[2], spokenTime(t, h24 = false))
            assertEquals(row[3], spokenTime(t, h24 = false, tight = true))
            assertEquals(row[1] to null, bigTime(t, h24 = true))
            assertEquals(row[4] to row[5], bigTime(t, h24 = false))
        }
    }

    @Test fun datesAcrossYearEndLeapYearNonLeapAndCenturyBoundaries() {
        // Leap year 2028: Feb 28 -> Feb 29 -> Mar 1 -> Mar 2.
        val leapEve = LocalDate.of(2028, 2, 28)
        val leapDay = LocalDate.of(2028, 2, 29)
        val mar1Leap = LocalDate.of(2028, 3, 1)
        assertEquals("Today", dayWord(leapEve, leapEve, "Today", "Tomorrow", Locale.UK))
        assertEquals("Tomorrow", dayWord(leapDay, leapEve, "Today", "Tomorrow", Locale.UK))
        assertEquals("Tomorrow", shortDate(leapDay, leapEve, "Today", "Tomorrow", Locale.UK))
        assertEquals("Wednesday", dayWord(mar1Leap, leapEve, "Today", "Tomorrow", Locale.UK))
        assertEquals("Today", dayWord(leapDay, leapDay, "Today", "Tomorrow", Locale.UK))
        assertEquals("Tomorrow", dayWord(mar1Leap, leapDay, "Today", "Tomorrow", Locale.UK))
        assertEquals("Tuesday, 29 Feb", cardDate(leapDay, Locale.UK))
        assertEquals("Tue, 29 Feb", shortDate(leapDay, LocalDate.of(2028, 2, 27), "Today", "Tomorrow", Locale.UK))

        // Non-leap year 2026: Feb 28 -> Mar 1.
        val feb28 = LocalDate.of(2026, 2, 28)
        val mar1 = LocalDate.of(2026, 3, 1)
        assertEquals("Tomorrow", dayWord(mar1, feb28, "Today", "Tomorrow", Locale.UK))
        assertEquals("Sunday, 1 Mar", cardDate(mar1, Locale.UK))

        // 400-year leap (2000) vs 100-year non-leap (2100).
        assertEquals("Tomorrow", dayWord(LocalDate.of(2000, 2, 29), LocalDate.of(2000, 2, 28), "Today", "Tomorrow", Locale.UK))
        assertEquals("Tomorrow", dayWord(LocalDate.of(2100, 3, 1), LocalDate.of(2100, 2, 28), "Today", "Tomorrow", Locale.UK))

        // Year-end 2026-12-31 -> 2027-01-01.
        val nye = LocalDate.of(2026, 12, 31)
        val nyd = LocalDate.of(2027, 1, 1)
        assertEquals("Tomorrow", dayWord(nyd, nye, "Today", "Tomorrow", Locale.UK))
        assertEquals("Thursday, 31 Dec", cardDate(nye, Locale.UK))
        assertEquals("Friday, 1 Jan", cardDate(nyd, Locale.UK))
    }

    @Test fun isNightAndLightAngleAtMidnightNoonAndAllBedtimes() {
        for (bedtime in CardPrefs.Bedtimes) {
            val prefs = CardPrefs(windDown = true, bedtime = bedtime)
            assertFalse("1ns before $bedtime", isNight(bedtime.minusNanos(1), prefs))
            assertTrue("at $bedtime", isNight(bedtime, prefs))
            assertTrue("23:59:59.999999999 for $bedtime", isNight(LocalTime.MAX, prefs))
            assertTrue("midnight for $bedtime", isNight(LocalTime.MIDNIGHT, prefs))
            assertTrue("04:59:59.999999999 for $bedtime", isNight(LocalTime.of(5, 0).minusNanos(1), prefs))
            assertFalse("05:00 for $bedtime", isNight(LocalTime.of(5, 0), prefs))
            assertFalse("noon for $bedtime", isNight(LocalTime.NOON, prefs))

            val off = prefs.copy(windDown = false)
            assertFalse(isNight(bedtime, off))
            assertFalse(isNight(LocalTime.MIDNIGHT, off))
            assertFalse(isNight(LocalTime.of(4, 59, 59), off))
        }

        val overhead = (-PI / 2).toFloat()
        assertEquals(overhead, lightAngleAt(LocalTime.MIDNIGHT), 1e-5f)
        assertEquals(overhead, lightAngleAt(LocalTime.NOON), 1e-5f)
        assertTrue(lightAngleAt(LocalTime.MAX).isFinite())
        assertTrue(abs(lightAngleAt(LocalTime.MAX) - lightAngleAt(LocalTime.MIDNIGHT)) < 0.001f)
    }

    @Test fun glanceAndBriefBoundariesAcrossYearEndAndLeapDay() {
        val transitions = listOf(
            // Year-end
            ZonedDateTime.of(2026, 12, 31, 23, 59, 59, 0, kolkata),
            // Leap eve -> leap day
            ZonedDateTime.of(2028, 2, 28, 23, 59, 59, 0, kolkata),
            // Leap day -> Mar 1
            ZonedDateTime.of(2028, 2, 29, 23, 59, 59, 0, kolkata),
            // Non-leap Feb 28 -> Mar 1
            ZonedDateTime.of(2026, 2, 28, 23, 59, 59, 0, kolkata),
        )
        val prefs = CardPrefs()
        for (beforeMidnight in transitions) {
            val midnight = beforeMidnight.plusSeconds(1)
            val morningAlarm = midnight.withHour(6).withMinute(0)
            // Exact 12h glance boundary across the date rollover.
            assertEquals(Glance.Alarm(beforeMidnight.plusHours(12)), glanceFor(Moment(beforeMidnight, nextAlarm = beforeMidnight.plusHours(12))))
            assertEquals(Glance.Date, glanceFor(Moment(beforeMidnight, nextAlarm = beforeMidnight.plusHours(12).plusNanos(1))))
            assertEquals(Glance.Date, glanceFor(Moment(midnight, nextAlarm = midnight)))
            assertEquals(Glance.Alarm(midnight.plusNanos(1)), glanceFor(Moment(midnight, nextAlarm = midnight.plusNanos(1))))

            // Evening brief keeps the same target day and id across 23:59:59 -> 00:00:00 -> 04:59:59, then flips to morning at 05:00.
            val eveBrief = briefFor(beforeMidnight, prefs, emptyList(), morningAlarm, true, words)!!
            val afterBrief = briefFor(midnight, prefs, emptyList(), morningAlarm, true, words)!!
            val dawnBrief = briefFor(midnight.withHour(5), prefs, emptyList(), morningAlarm, true, words)!!
            assertTrue(eveBrief.evening)
            assertTrue(afterBrief.evening)
            assertFalse(dawnBrief.evening)
            assertEquals(midnight.toLocalDate(), eveBrief.day)
            assertEquals(eveBrief.day, afterBrief.day)
            assertEquals(eveBrief.id, afterBrief.id)
            assertEquals("Alarm at 06:00", eveBrief.line)
            assertEquals("Alarm at 06:00", afterBrief.line)
            assertEquals(midnight.toLocalDate(), dawnBrief.day)
            assertNotEquals(eveBrief.id, dawnBrief.id)
            assertTrue(scheduled(LocalTime.of(5, 0), prefs))
            assertTrue(scheduled(prefs.bedtime, prefs))
        }
    }

    @Test fun homeLineHandlesMidnightNoonYearEndLeapDayAndMinuteRotation() {
        // Midnight and noon exact minute inclusion/exclusion.
        val day = LocalDate.of(2028, 2, 29)
        val leapCard = TodayCard("leap", day, listOf(
            TodayCard.Event(LocalTime.MIDNIGHT, "New day"),
            TodayCard.Event(LocalTime.NOON, "Lunch"),
            TodayCard.Event(null, "Leap day"),
        ))
        val midnight = ZonedDateTime.of(day, LocalTime.MIDNIGHT, kolkata)
        assertEquals("12 am   New day", homeLine(listOf(leapCard), midnight, h24 = false, active = false, audio = "")?.text)
        assertEquals("00:00   New day", homeLine(listOf(leapCard), midnight.withSecond(59), h24 = true, active = false, audio = "")?.text)
        assertEquals("12 pm   Lunch", homeLine(listOf(leapCard), midnight.plusMinutes(1), h24 = false, active = false, audio = "")?.text)

        val noon = ZonedDateTime.of(day, LocalTime.NOON, kolkata)
        assertEquals("12 pm   Lunch", homeLine(listOf(leapCard), noon, h24 = false, active = false, audio = "")?.text)
        assertEquals("12:00   Lunch", homeLine(listOf(leapCard), noon.withSecond(59), h24 = true, active = false, audio = "")?.text)
        assertEquals("Leap day", homeLine(listOf(leapCard), noon.plusMinutes(1), h24 = false, active = false, audio = "")?.text)

        // Year-end and leap-day card handoff at 23:59:59 -> 00:00:00.
        val dec31 = TodayCard("a", LocalDate.of(2026, 12, 31), listOf(TodayCard.Event(null, "Eve")))
        val jan1 = TodayCard("b", LocalDate.of(2027, 1, 1), listOf(TodayCard.Event(null, "New Year")))
        val nye = ZonedDateTime.of(2026, 12, 31, 23, 59, 59, 0, kolkata)
        assertEquals("Eve", homeLine(listOf(dec31, jan1), nye, true, false, "")?.text)
        assertEquals("New Year", homeLine(listOf(dec31, jan1), nye.plusSeconds(1), true, false, "")?.text)

        val feb28 = TodayCard("f28", LocalDate.of(2028, 2, 28), listOf(TodayCard.Event(null, "Feb 28")))
        val mar1 = TodayCard("m1", LocalDate.of(2028, 3, 1), listOf(TodayCard.Event(null, "Mar 1")))
        assertEquals("Feb 28", homeLine(listOf(feb28, leapCard, mar1), midnight.minusSeconds(1), true, false, "")?.text)
        assertEquals("00:00   New day", homeLine(listOf(feb28, leapCard, mar1), midnight, true, false, "")?.text)
        assertEquals("Mar 1", homeLine(listOf(feb28, leapCard, mar1), midnight.plusDays(1), true, false, "")?.text)

        // Rotation advances by 1 every real minute across midnight, leap day, and DST fall-back.
        val parcel = DeliveryCard("local", "Books")
        val twoItemCards = listOf(leapCard, parcel)
        val firstIcon = homeLine(twoItemCards, noon, true, false, "")!!.icon
        val nextIcon = homeLine(twoItemCards, noon.plusMinutes(1), true, false, "")!!.icon
        assertNotEquals(firstIcon, nextIcon)

        val fallBack = ZonedDateTime.of(2026, 10, 25, 1, 59, 0, 0, london) // BST (+01:00)
        val afterFallBack = fallBack.plusMinutes(1) // 01:00 GMT (+00:00)
        assertEquals(ZoneOffset.ofHours(1), fallBack.offset)
        assertEquals(ZoneOffset.UTC, afterFallBack.offset)
        val dstCards = listOf(TodayCard("t", fallBack.toLocalDate(), listOf(TodayCard.Event(null, "All day"))), parcel)
        assertNotEquals(
            homeLine(dstCards, fallBack, true, false, "")!!.icon,
            homeLine(dstCards, afterFallBack, true, false, "")!!.icon,
        )
    }

    @Test fun reuseOnceAndMomentStreamRollOverAtEveryBoundary() = runBlocking {
        // Minute boundaries: midnight, noon, year-end, leap eve -> leap day, leap day -> Mar 1, non-leap Feb 28 -> Mar 1.
        val boundaries = listOf(
            ZonedDateTime.of(2026, 12, 27, 23, 59, 59, 900_000_000, kolkata),
            ZonedDateTime.of(2026, 12, 27, 11, 59, 59, 900_000_000, kolkata),
            ZonedDateTime.of(2026, 12, 31, 23, 59, 59, 900_000_000, kolkata),
            ZonedDateTime.of(2028, 2, 28, 23, 59, 59, 900_000_000, kolkata),
            ZonedDateTime.of(2028, 2, 29, 23, 59, 59, 900_000_000, kolkata),
            ZonedDateTime.of(2026, 2, 28, 23, 59, 59, 900_000_000, kolkata),
            // DST spring forward: 00:59:59.900 GMT -> 02:00:00.100 BST.
            ZonedDateTime.of(2027, 3, 28, 0, 59, 59, 900_000_000, london),
        )
        for (before in boundaries) {
            val after = before.plusNanos(200_000_000)
            val skip = reuseOnce(Moment(before), readAtMs = 5_000L, nowMs = { 5_020L }, now = { after })
            assertFalse("must refresh across boundary $before -> $after", skip())
        }

        // DST fall-back repeated wall-clock minute (01:30 BST +01:00 vs 01:30 GMT +00:00): offset differs, must not skip.
        val first0130 = ZonedDateTime.of(2026, 10, 25, 1, 30, 0, 0, london).withEarlierOffsetAtOverlap()
        val second0130 = first0130.withLaterOffsetAtOverlap()
        assertFalse(reuseOnce(Moment(first0130), readAtMs = 1_000L, nowMs = { 1_005L }, now = { second0130 })())

        // Negative elapsed time (clock anomaly) must not skip.
        val same = ZonedDateTime.of(2026, 12, 27, 12, 0, 10, 0, kolkata)
        assertFalse(reuseOnce(Moment(same), readAtMs = 1_000L, nowMs = { 999L }, now = { same })())

        // momentStream emits every consecutive minute rollover across leap eve -> leap day.
        var clock = ZonedDateTime.of(2028, 2, 28, 23, 58, 0, 0, kolkata)
        var fire: (() -> Unit)? = null
        val flow = momentStream(
            read = { Moment(clock) },
            subscribe = { cb -> fire = cb; { fire = null } },
        )
        val seen = mutableListOf<ZonedDateTime>()
        val job = launch(Dispatchers.Unconfined) { flow.collect { seen += it.now } }
        yield()
        repeat(3) {
            clock = clock.plusMinutes(1)
            fire!!.invoke()
            yield()
        }
        job.cancel()
        job.join()
        assertEquals(
            listOf(
                ZonedDateTime.of(2028, 2, 28, 23, 58, 0, 0, kolkata),
                ZonedDateTime.of(2028, 2, 28, 23, 59, 0, 0, kolkata),
                ZonedDateTime.of(2028, 2, 29, 0, 0, 0, 0, kolkata),
                ZonedDateTime.of(2028, 2, 29, 0, 1, 0, 0, kolkata),
            ),
            seen,
        )
    }

    @Test fun burnInDriftAndDigitShiftAdvanceSmoothlyAcrossAllTimeBoundaries() {
        val boundaryStarts = listOf(
            ZonedDateTime.of(2026, 12, 27, 23, 58, 0, 0, kolkata), // midnight
            ZonedDateTime.of(2026, 12, 27, 11, 58, 0, 0, kolkata), // noon
            ZonedDateTime.of(2026, 12, 31, 23, 58, 0, 0, kolkata), // year-end
            ZonedDateTime.of(2028, 2, 28, 23, 58, 0, 0, kolkata),  // leap eve -> leap day
            ZonedDateTime.of(2028, 2, 29, 23, 58, 0, 0, kolkata),  // leap day -> Mar 1
            ZonedDateTime.of(2027, 3, 28, 0, 58, 0, 0, london),    // DST spring forward
            ZonedDateTime.of(2026, 10, 25, 1, 58, 0, 0, london),   // DST fall back
        )
        for (start in boundaryStarts) {
            val minutes = (0L..5L).map { start.plusMinutes(it).toEpochSecond() / 60 }
            // Every real minute advances epochMinute by exactly 1.
            minutes.zipWithNext { a, b -> assertEquals(a + 1, b) }
            // Drift and digitShift move on every single minute rollover without jumping or repeating.
            minutes.zipWithNext { a, b ->
                val d0 = driftAt(a)
                val d1 = driftAt(b)
                assertNotEquals(d0, d1)
                assertTrue(abs(d1.first - d0.first) < 0.15f && abs(d1.second - d0.second) < 0.10f)
                val s0 = digitShift(a)
                val s1 = digitShift(b)
                assertNotEquals(s0.x, s1.x)
                assertNotEquals(s0.y, s1.y)
            }
        }

        // Intra-minute seconds share the exact same epoch minute (no spurious mid-minute shifts).
        val base = ZonedDateTime.of(2028, 2, 29, 0, 0, 0, 0, kolkata)
        assertEquals(base.toEpochSecond() / 60, base.withSecond(59).toEpochSecond() / 60)

        // Extreme epoch minutes never overflow or produce NaN/out-of-bounds values.
        for (m in listOf(Long.MIN_VALUE, -3337L, -1L, 0L, 1L, 3337L, Long.MAX_VALUE)) {
            val (dx, dy) = driftAt(m)
            assertTrue("driftAt($m) finite and in bounds", dx.isFinite() && dy.isFinite() && abs(dx) <= 1f && abs(dy) <= 1f)
            val s = digitShift(m)
            assertTrue("digitShift($m) in grid", s.x in -3f..3f && s.y in -2f..2f)
        }
    }

    @Test fun driftGlideTimingEasesAcrossSixSecondsAndClampsCleanly() {
        val from = driftAt(100L).let { (x, y) -> Offset(x, y) }
        val to = driftAt(101L).let { (x, y) -> Offset(x, y) }
        val glide = Glide(from, to, since = 60.0)

        // Before start clamps to from; at start is from; at start + DRIFT_S and beyond clamps to to.
        assertEquals(from, glide.at(59.0))
        assertEquals(from, glide.at(60.0))
        assertEquals(to, glide.at(60.0 + DRIFT_S))
        assertEquals(to, glide.at(60.0 + DRIFT_S + 100.0))

        // Mid-glide is strictly between from and to on both axes.
        val mid = glide.at(60.0 + DRIFT_S / 2.0)
        assertTrue(mid.x > minOf(from.x, to.x) && mid.x < maxOf(from.x, to.x))
        assertTrue(mid.y > minOf(from.y, to.y) && mid.y < maxOf(from.y, to.y))

        // Interrupted glide continues smoothly from the mid-glide offset without snapping back.
        val next = driftAt(102L).let { (x, y) -> Offset(x, y) }
        val chained = Glide(mid, next, since = 63.0)
        assertEquals(mid, chained.at(63.0))
        assertEquals(next, chained.at(63.0 + DRIFT_S))
    }

    @Test fun displayCareScheduleHitsEveryMicroDipAndDeepIdleTransitionOverTwoHours() {
        assertEquals("DEEP_IDLE_MS must align with DIM_PERIOD_MS", 0L, DEEP_IDLE_MS % DIM_PERIOD_MS)

        // Walk a full 2-hour idle session (0 -> 7,200,000 ms) using the exact production scheduler.
        var idle = 0L
        val events = mutableListOf<Pair<Long, Float>>()
        while (idle <= 7_200_000L) {
            events += idle to displayInk(idle, idleDim = true, microDim = true)
            val wait = nextDisplayCareDelayMs(idle, idleDim = true, microDim = true)!!
            assertTrue("wait must be strictly positive at $idle", wait > 0L)
            idle += wait
        }

        // First transition is 5 min (300,000 ms) micro-dim dip, ending 12s later (312,000 ms).
        assertEquals(0L to 1f, events[0])
        assertEquals(300_000L to 0.93f, events[1])
        assertEquals(312_000L to 1f, events[2])
        assertEquals(600_000L to 0.93f, events[3])
        assertEquals(612_000L to 1f, events[4])

        // At 30 min (1,800,000 ms), deep idle (0.84) and micro-dim dip (0.93) combine, then settle to 0.84 at 1,812,000 ms.
        assertTrue(events.contains(1_800_000L to 0.84f * 0.93f))
        assertTrue(events.contains(1_812_000L to 0.84f))
        assertTrue(events.contains(2_100_000L to 0.84f * 0.93f))
        assertTrue(events.contains(2_112_000L to 0.84f))
        // Every 5-minute mark up to 2 hours is visited cleanly.
        for (k in 1L..24L) {
            val mark = k * DIM_PERIOD_MS
            val base = if (mark >= DEEP_IDLE_MS) 0.84f else 1f
            assertTrue("missing dip start at $mark", events.contains(mark to base * 0.93f))
            if (mark + DIP_MS <= 7_200_000L) {
                assertTrue("missing dip end at ${mark + DIP_MS}", events.contains((mark + DIP_MS) to base))
            }
        }

        // idleDim only: one wait to DEEP_IDLE_MS, then null (stops waking).
        assertEquals(DEEP_IDLE_MS, nextDisplayCareDelayMs(0L, idleDim = true, microDim = false))
        assertEquals(1L, nextDisplayCareDelayMs(DEEP_IDLE_MS - 1, idleDim = true, microDim = false))
        assertNull(nextDisplayCareDelayMs(DEEP_IDLE_MS, idleDim = true, microDim = false))

        // Neither enabled: stops immediately.
        assertNull(nextDisplayCareDelayMs(0L, idleDim = false, microDim = false))

        // Mid-dip resume and 1-ms-early wakeup compute exact remaining delay.
        assertEquals(7_000L, nextDisplayCareDelayMs(1_805_000L, idleDim = true, microDim = true))
        assertEquals(1L, nextDisplayCareDelayMs(299_999L, idleDim = true, microDim = true))
        assertEquals(1L, nextDisplayCareDelayMs(311_999L, idleDim = true, microDim = true))

        // Multi-day uptime and extreme Long bounds do not overflow.
        val sevenDaysMs = 7L * 24 * 60 * 60 * 1_000
        assertEquals(0.84f * 0.93f, displayInk(sevenDaysMs, idleDim = true, microDim = true), 1e-6f)
        assertEquals(DIP_MS, nextDisplayCareDelayMs(sevenDaysMs, idleDim = true, microDim = true))
        assertEquals(0.84f, displayInk(Long.MAX_VALUE, idleDim = true, microDim = true), 1e-6f)
        assertEquals(1f, displayInk(Long.MIN_VALUE, idleDim = true, microDim = true), 1e-6f)
    }

    @Test fun elapsedTextCoversMinuteAndHourRollovers() {
        assertEquals("0:00", elapsedText(0))
        assertEquals("0:59", elapsedText(59))
        assertEquals("1:00", elapsedText(60))
        assertEquals("59:59", elapsedText(3_599))
        assertEquals("1:00:00", elapsedText(3_600))
        assertEquals("1:02:07", elapsedText(3_727))
        assertEquals("6:00:00", elapsedText(21_600))
    }
}
