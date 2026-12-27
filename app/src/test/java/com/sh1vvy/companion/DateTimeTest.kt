package com.sh1vvy.companion

import com.sh1vvy.companion.cards.*
import com.sh1vvy.companion.standby.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.util.Locale

/** Clock edges: DST in a zone that has it, midnight, today/tomorrow, the wind-down window and brief timing. */
class DateTimeTest {
    private val london = ZoneId.of("Europe/London")
    private val kolkata = ZoneId.of("Asia/Kolkata")
    // Clocks go forward 01:00 -> 02:00 on 28 Mar 2027 and back 02:00 -> 01:00 on 25 Oct 2026.
    private val springEve = ZonedDateTime.of(2027, 3, 27, 22, 0, 0, 0, london)
    private val autumnEve = ZonedDateTime.of(2026, 10, 24, 22, 0, 0, 0, london)

    @Test fun `night follows wind down and the chosen bedtime, the same everywhere it's asked`() {
        val prefs = CardPrefs()
        assertTrue(isNight(LocalTime.of(2, 0), prefs))
        assertFalse(isNight(LocalTime.of(22, 29, 59), prefs))
        assertTrue(isNight(LocalTime.of(22, 30), prefs))
        assertFalse(isNight(LocalTime.of(5, 0), prefs))
        // Off-screen ringing used to ignore both of these.
        assertTrue(isNight(LocalTime.of(21, 0), prefs.copy(bedtime = LocalTime.of(20, 0))))
        assertFalse(isNight(LocalTime.of(2, 0), prefs.copy(windDown = false)))
        assertFalse(isNight(LocalTime.of(23, 0), prefs.copy(windDown = false)))
    }

    @Test fun `alarm glance and card count real hours across a clock change`() {
        // Spring forward: 11h on the wall is 10h really, 12h30 on the wall is 11h30.
        val nine = ZonedDateTime.of(2027, 3, 28, 9, 0, 0, 0, london)
        assertEquals(Glance.Alarm(nine), glanceFor(Moment(springEve, nextAlarm = nine)))
        assertEquals(Glance.Alarm(nine.plusMinutes(90)), glanceFor(Moment(springEve, nextAlarm = nine.plusMinutes(90))))
        // Fall back: 11h30 on the wall is 12h30 really, so not soon yet.
        val halfNine = ZonedDateTime.of(2026, 10, 25, 9, 30, 0, 0, london)
        assertEquals(Glance.Date, glanceFor(Moment(autumnEve, nextAlarm = halfNine)))
        // The card's 24 hours are real hours too: 23h on the wall after the fall back is exactly 24.
        val wall23 = autumnEve.plusDays(1).minusHours(1)
        assertEquals(Duration.ofHours(24), Duration.between(autumnEve, wall23))
        assertTrue(withPhoneAlarm(emptyList(), wall23, autumnEve).any { it is AlarmCard })
        assertTrue(withPhoneAlarm(emptyList(), wall23.plusSeconds(1), autumnEve).isEmpty())
    }

    @Test fun `reminders land on the right moment over midnight and a clock change`() {
        val lateNight = ZonedDateTime.of(2026, 12, 27, 23, 59, 30, 0, kolkata)
        val midnight = reminderFrom("""{"title":"Sleep","at":"00:00"}""", lateNight)!!
        assertEquals(LocalDate.of(2026, 12, 28).atStartOfDay(kolkata).toInstant(), midnight.due)
        // Six days ahead by date is fine, seven isn't, also across the year's end.
        assertNotNull(reminderFrom("""{"title":"A","at":"09:00","date":"2027-01-02"}""", lateNight))
        assertNull(reminderFrom("""{"title":"A","at":"09:00","date":"2027-01-03"}""", lateNight))

        val early = ZonedDateTime.of(2027, 3, 28, 0, 30, 0, 0, london)
        // Minutes from now are real minutes: 60 of them is 02:30 on the wall that night.
        val inAnHour = reminderFrom("""{"title":"B","in_min":60}""", early)!!
        assertEquals(early.toInstant().plusSeconds(3600), inAnHour.due)
        assertEquals(LocalTime.of(2, 30), inAnHour.due.atZone(london).toLocalTime())
        // A time that doesn't exist that night moves on with the clocks instead of being lost.
        val gap = reminderFrom("""{"title":"C","at":"01:30"}""", early)!!
        assertEquals(ZonedDateTime.of(2027, 3, 28, 2, 30, 0, 0, london).toInstant(), gap.due)
        // An earlier time already gone tonight means tomorrow night.
        val passed = reminderFrom("""{"title":"D","at":"00:15"}""", early)!!
        assertEquals(LocalDate.of(2027, 3, 29), passed.due.atZone(london).toLocalDate())
    }

    @Test fun `today's reminders stop at the next midnight, however long the day`() {
        val now = ZonedDateTime.of(2026, 10, 25, 12, 0, 0, 0, london)
        val nextMidnight = LocalDate.of(2026, 10, 26).atStartOfDay(london).toInstant()
        val keys = setOf("${nextMidnight.toEpochMilli() - 1}|Last", "${nextMidnight.toEpochMilli()}|Tomorrow")
        assertEquals(listOf("Last"), todayReminders(keys, now).map { it.text })
        // The 25-hour day really is 25 hours long here.
        assertEquals(Duration.ofHours(25), Duration.between(LocalDate.of(2026, 10, 25).atStartOfDay(london).toInstant(), nextMidnight))
    }

    @Test fun `a ticked reminder is forgotten when the day turns over`() {
        val item = Reminder("Water plants", ZonedDateTime.of(2026, 12, 27, 9, 0, 0, 0, kolkata).toInstant())
        val store = mutableSetOf(item)
        val feed = CardFeed(save = { store += it }, remove = { store -= it }, words = { "" })
        fun data(day: LocalDate) = CardData(day, null, null, null, store.sortedBy { it.due })
        val today = LocalDate.of(2026, 12, 27)
        val card = feed.cards(data(today), kolkata).single() as ReminderCard
        feed.acted(card, CardAction.Done)
        assertTrue((feed.cards(data(today), kolkata).single() as ReminderCard).done)
        assertTrue(feed.cards(data(today.plusDays(1)), kolkata).isEmpty())
    }

    @Test fun `an event running over midnight has no time of its own today`() {
        val day = LocalDate.of(2026, 12, 28)
        val party = AgendaItem("Party", ZonedDateTime.of(2026, 12, 27, 23, 0, 0, 0, kolkata).toInstant(), false)
        val breakfast = AgendaItem("Breakfast", day.atTime(8, 0).atZone(kolkata).toInstant(), false)
        val card = todayCard(day, listOf(breakfast, party), kolkata)
        assertEquals(listOf(TodayCard.Event(null, "Party"), TodayCard.Event(LocalTime.of(8, 0), "Breakfast")), card.events)
    }

    @Test fun `today and tomorrow across the year's end`() {
        val eve = LocalDate.of(2026, 12, 31)
        assertEquals("tomorrow", dayWord(LocalDate.of(2027, 1, 1), eve, "today", "tomorrow", Locale.UK))
        assertEquals("tomorrow", shortDate(LocalDate.of(2027, 1, 1), eve, "today", "tomorrow", Locale.UK))
        assertEquals("Saturday", dayWord(LocalDate.of(2027, 1, 2), eve, "today", "tomorrow", Locale.UK))
        assertEquals("12 am", spokenTime(LocalTime.MIDNIGHT, h24 = false))
        assertEquals("12 pm", spokenTime(LocalTime.NOON, h24 = false))
        assertEquals("00:00", spokenTime(LocalTime.MIDNIGHT, h24 = true))
    }

    @Test fun `the evening brief keeps one day and one id from bedtime to dawn`() {
        val prefs = CardPrefs()
        val words = BriefWords({ "Alarm at $it" }, "All day", { p, t -> "$p $t" }, "Overdue")
        val bed = ZonedDateTime.of(2026, 12, 27, 22, 30, 0, 0, kolkata)
        val alarm = ZonedDateTime.of(2026, 12, 28, 6, 0, 0, 0, kolkata)
        val atBed = briefFor(bed, prefs, emptyList(), alarm, true, words)!!
        val beforeMidnight = briefFor(bed.withHour(23).withMinute(59).withSecond(59), prefs, emptyList(), alarm, true, words)!!
        val afterMidnight = briefFor(alarm.toLocalDate().atStartOfDay(kolkata), prefs, emptyList(), alarm, true, words)!!
        assertEquals(LocalDate.of(2026, 12, 28), atBed.day)
        assertEquals(atBed.id, beforeMidnight.id)
        assertEquals(atBed.id, afterMidnight.id)
        assertEquals("Alarm at 06:00", afterMidnight.line)
        // An alarm for later tonight isn't tomorrow's wake-up.
        assertNull(briefFor(bed, prefs, emptyList(), bed.plusMinutes(30), true, words)!!.line)
        // Dawn starts the morning brief; it's gone by six and back only at bedtime.
        val dawnAt = alarm.withHour(5)
        assertFalse(briefFor(dawnAt, prefs, emptyList(), null, true, words)!!.evening)
        assertTrue(briefFor(dawnAt.minusSeconds(1), prefs, emptyList(), null, true, words)!!.evening)
        assertNotNull(briefFor(dawnAt.plusMinutes(59), prefs, emptyList(), null, true, words))
        assertNull(briefFor(dawnAt.plusHours(1), prefs, emptyList(), null, true, words))
        assertNull(briefFor(bed.minusSeconds(1), prefs, emptyList(), null, true, words))
        // A brief is only scheduled on the minute itself.
        assertTrue(scheduled(LocalTime.of(5, 0, 59), prefs))
        assertFalse(scheduled(LocalTime.of(4, 59, 59), prefs))
    }

    @Test fun `the evening question waits for a new day`() {
        val prefs = CardPrefs(eveningPrompt = true)
        val ten = ZonedDateTime.of(2026, 12, 27, 22, 0, 0, 0, kolkata)
        assertTrue(eveningPromptDue(ten, prefs, ten.toLocalDate().minusDays(1), engaged = false))
        assertFalse(eveningPromptDue(ten, prefs, ten.toLocalDate(), engaged = false))
        assertFalse(eveningPromptDue(ten.minusSeconds(1), prefs, null, engaged = false))
        assertTrue(eveningPromptDue(ten.plusMinutes(29), prefs, null, engaged = false))
        assertFalse(eveningPromptDue(ten.plusMinutes(30), prefs, null, engaged = false))
    }

    @Test fun `spring-forward gaps resolve cleanly before, right after, and later on the gap day`() {
        // Europe/London: 2027-03-28 jumps 01:00 GMT -> 02:00 BST.
        val beforeGap = ZonedDateTime.of(2027, 3, 28, 0, 30, 0, 0, london)
        val rightAfterGap = ZonedDateTime.of(2027, 3, 28, 2, 15, 0, 0, london)
        val middayGapDay = ZonedDateTime.of(2027, 3, 28, 9, 0, 0, 0, london)
        val dayBefore = ZonedDateTime.of(2027, 3, 27, 9, 0, 0, 0, london)

        // Before the gap: today's missing 01:30 moves forward with the clocks to 02:30 BST.
        assertEquals(ZonedDateTime.of(2027, 3, 28, 2, 30, 0, 0, london), nextOccurrence(LocalTime.of(1, 30), beforeGap))
        assertEquals(
            ZonedDateTime.of(2027, 3, 28, 2, 30, 0, 0, london).toInstant(),
            reminderFrom("""{"title":"Gap","at":"01:30"}""", beforeGap)!!.due,
        )
        assertEquals(
            ZonedDateTime.of(2027, 3, 28, 2, 30, 0, 0, london),
            (museCard("""{"component":"alarm","at":"01:30"}""", beforeGap, "Playback") as AlarmCard).at,
        )

        // Right after the gap (02:15 BST): wall-clock 01:30 already passed -> tomorrow at 01:30 BST, NOT 02:30 today.
        val tomorrow0130 = ZonedDateTime.of(2027, 3, 29, 1, 30, 0, 0, london)
        assertEquals(tomorrow0130, nextOccurrence(LocalTime.of(1, 30), rightAfterGap))
        assertEquals(tomorrow0130.toInstant(), reminderFrom("""{"title":"Gap","at":"01:30"}""", rightAfterGap)!!.due)
        assertEquals(tomorrow0130, (museCard("""{"component":"alarm","at":"01:30"}""", rightAfterGap, "Playback") as AlarmCard).at)

        // Later on spring-forward day (09:00 BST): rolls to tomorrow at 01:30 BST, NOT shifted to 02:30 tomorrow.
        assertEquals(tomorrow0130, nextOccurrence(LocalTime.of(1, 30), middayGapDay))
        assertEquals(tomorrow0130.toInstant(), reminderFrom("""{"title":"Gap","at":"01:30"}""", middayGapDay)!!.due)
        assertEquals(tomorrow0130, (museCard("""{"component":"alarm","at":"01:30"}""", middayGapDay, "Playback") as AlarmCard).at)
        // Gap start 01:00 when now is exact 02:00 BST rolls to 01:00 tomorrow.
        assertEquals(
            ZonedDateTime.of(2027, 3, 29, 1, 0, 0, 0, london),
            nextOccurrence(LocalTime.of(1, 0), ZonedDateTime.of(2027, 3, 28, 2, 0, 0, 0, london)),
        )
        // Day before spring-forward: past 01:30 rolls to tomorrow's gap-adjusted 02:30 BST.
        assertEquals(ZonedDateTime.of(2027, 3, 28, 2, 30, 0, 0, london), nextOccurrence(LocalTime.of(1, 30), dayBefore))
        // in_min across gap boundary advances by real elapsed minutes.
        val justBeforeJump = ZonedDateTime.of(2027, 3, 28, 0, 59, 30, 0, london)
        assertEquals(
            ZonedDateTime.of(2027, 3, 28, 2, 0, 0, 0, london).toInstant(),
            reminderFrom("""{"title":"Jump","in_min":1}""", justBeforeJump)!!.due,
        )

        // America/New_York: 2026-03-08 jumps 02:00 EST -> 03:00 EDT.
        val ny = ZoneId.of("America/New_York")
        assertEquals(
            ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, ny),
            nextOccurrence(LocalTime.of(2, 30), ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, ny)),
        )
        assertEquals(
            ZonedDateTime.of(2026, 3, 9, 2, 30, 0, 0, ny),
            nextOccurrence(LocalTime.of(2, 30), ZonedDateTime.of(2026, 3, 8, 3, 15, 0, 0, ny)),
        )
        assertEquals(
            ZonedDateTime.of(2026, 3, 9, 2, 30, 0, 0, ny),
            nextOccurrence(LocalTime.of(2, 30), ZonedDateTime.of(2026, 3, 8, 12, 0, 0, 0, ny)),
        )

        // Australia/Lord_Howe: 30-minute spring-forward gap 02:00 +10:30 -> 02:30 +11:00 on 2026-10-04.
        val lh = ZoneId.of("Australia/Lord_Howe")
        assertEquals(
            ZonedDateTime.of(2026, 10, 4, 2, 45, 0, 0, lh),
            nextOccurrence(LocalTime.of(2, 15), ZonedDateTime.of(2026, 10, 4, 1, 45, 0, 0, lh)),
        )
        assertEquals(
            ZonedDateTime.of(2026, 10, 5, 2, 15, 0, 0, lh),
            nextOccurrence(LocalTime.of(2, 15), ZonedDateTime.of(2026, 10, 4, 2, 35, 0, 0, lh)),
        )

        // America/Havana: midnight spring-forward gap 00:00 -> 01:00 on 2026-03-08.
        val havana = ZoneId.of("America/Havana")
        val havanaDay = LocalDate.of(2026, 3, 8)
        assertEquals(LocalTime.of(1, 0), havanaDay.atStartOfDay(havana).toLocalTime())
        assertEquals(
            ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, havana),
            nextOccurrence(LocalTime.of(0, 30), ZonedDateTime.of(2026, 3, 7, 23, 30, 0, 0, havana)),
        )
        assertEquals(
            ZonedDateTime.of(2026, 3, 9, 0, 30, 0, 0, havana),
            nextOccurrence(LocalTime.of(0, 30), ZonedDateTime.of(2026, 3, 8, 1, 15, 0, 0, havana)),
        )
        assertEquals(
            ZonedDateTime.of(2026, 3, 9, 0, 30, 0, 0, havana),
            nextOccurrence(LocalTime.of(0, 30), ZonedDateTime.of(2026, 3, 8, 12, 0, 0, 0, havana)),
        )
        // AgendaWindow and todayCard handle midnight-gap start-of-day (01:00) cleanly.
        val havanaStart = havanaDay.atStartOfDay(havana).toInstant().toEpochMilli()
        val havanaWindow = AgendaWindow(ZonedDateTime.of(2026, 3, 8, 12, 0, 0, 0, havana))
        val firstEvent = havanaWindow.item("Start", havanaStart, havanaStart + 1_800_000, 0)!!
        assertEquals(LocalTime.of(1, 0), todayCard(havanaDay, listOf(firstEvent), havana).events.single().at)
    }

    @Test fun `fall-back overlap and reminder snooze handle repeated hours accurately`() {
        // Europe/London 2026-10-25: 01:00..01:59 occurs first in BST (+01:00), then in GMT (+00:00).
        val first0130 = ZonedDateTime.of(2026, 10, 25, 1, 30, 0, 0, london).withEarlierOffsetAtOverlap()
        val second0130 = first0130.withLaterOffsetAtOverlap()
        val first0145 = ZonedDateTime.of(2026, 10, 25, 1, 45, 0, 0, london).withEarlierOffsetAtOverlap()
        val second0115 = ZonedDateTime.of(2026, 10, 25, 1, 15, 0, 0, london).withLaterOffsetAtOverlap()

        // During the first overlap hour, equal or earlier wall time resolves to the upcoming second offset.
        assertEquals(second0130, nextOccurrence(LocalTime.of(1, 30), first0130))
        assertEquals(second0115, nextOccurrence(LocalTime.of(1, 15), first0145))
        assertEquals(second0130, (museCard("""{"component":"alarm","at":"01:30","date":"2026-10-25"}""", first0130, "Playback") as AlarmCard).at)
        assertEquals(second0115, (museCard("""{"component":"reminder","title":"Check","at":"01:15"}""", first0145, "Playback") as ReminderCard).at)
        // Once in the second overlap hour, an earlier wall time rolls to tomorrow.
        assertEquals(ZonedDateTime.of(2026, 10, 26, 1, 15, 0, 0, london), nextOccurrence(LocalTime.of(1, 15), second0130))

        // Snoozing across spring-forward and fall-back advances by exact elapsed minutes.
        val preSpring = ReminderCard("r1", "Check", ZonedDateTime.of(2027, 3, 28, 0, 50, 0, 0, london))
        assertEquals(
            ZonedDateTime.of(2027, 3, 28, 2, 5, 0, 0, london),
            (applied(preSpring, CardAction.Later(15), 0L) as ReminderCard).at,
        )
        val preFall = ReminderCard("r2", "Check", ZonedDateTime.of(2026, 10, 25, 1, 50, 0, 0, london).withEarlierOffsetAtOverlap())
        assertEquals(
            ZonedDateTime.of(2026, 10, 25, 1, 5, 0, 0, london).withLaterOffsetAtOverlap(),
            (applied(preFall, CardAction.Later(15), 0L) as ReminderCard).at,
        )
    }

    @Test fun `timezone changes update cards, streams, and reuseOnce immediately`() = runBlocking {
        val instant = Instant.parse("2026-12-27T12:30:00Z") // 18:00 IST, 12:30 GMT, 07:30 EST
        val ny = ZoneId.of("America/New_York")
        val colombo = ZoneId.of("Asia/Colombo") // same +05:30 offset as Asia/Kolkata, distinct zone ID

        // reuseOnce never skips when timezone changes, even across zones with the same UTC offset.
        val istNow = instant.atZone(kolkata)
        assertFalse(reuseOnce(Moment(istNow), readAtMs = 1_000L, nowMs = { 1_010L }, now = { instant.atZone(london) })())
        assertFalse(reuseOnce(Moment(istNow), readAtMs = 1_000L, nowMs = { 1_010L }, now = { instant.atZone(colombo) })())

        // CardData includes zone so combinePhoneCardData never collapses a same-minute, same-day zone switch.
        val day = LocalDate.of(2026, 12, 27)
        val rem = Reminder("Call", instant)
        val base = CardData(day, emptyList(), null, null, listOf(rem), minute = instant, zone = kolkata)
        val moved = base.copy(zone = london)
        val emitted = combinePhoneCardData(flowOf(base, moved), flowOf(null)).toList()
        assertEquals(listOf(kolkata, london), emitted.map { it.zone })

        // CardFeed re-projects Today, Reminder, and Journal cards into the active timezone.
        val event = AgendaItem("Sync", instant, allDay = false)
        val entry = JournalEntry(instant, "Note")
        val feed = CardFeed({}, {}, { "" })
        val istCards = feed.cards(base.copy(events = listOf(event), journal = listOf(entry)), kolkata)
        val nyCards = feed.cards(base.copy(events = listOf(event), journal = listOf(entry), zone = ny), ny)
        assertEquals(LocalTime.of(18, 0), (istCards.filterIsInstance<TodayCard>().single().events.single()).at)
        assertEquals(LocalTime.of(7, 30), (nyCards.filterIsInstance<TodayCard>().single().events.single()).at)
        assertEquals(LocalTime.of(18, 0), istCards.filterIsInstance<ReminderCard>().single().at.toLocalTime())
        assertEquals(LocalTime.of(7, 30), nyCards.filterIsInstance<ReminderCard>().single().at.toLocalTime())
        assertEquals(LocalTime.of(18, 0), istCards.filterIsInstance<JournalCard>().single().entries.single().at)
        assertEquals(LocalTime.of(7, 30), nyCards.filterIsInstance<JournalCard>().single().entries.single().at)

        // Cross-zone alarm projects into now.zone in withPhoneAlarm and briefFor.
        val utcAlarm = ZonedDateTime.of(2026, 12, 28, 0, 30, 0, 0, ZoneOffset.UTC) // 06:00 IST
        val bedIst = ZonedDateTime.of(2026, 12, 27, 22, 30, 0, 0, kolkata)
        val alarmCard = withPhoneAlarm(emptyList(), utcAlarm, bedIst).single() as AlarmCard
        assertEquals(kolkata, alarmCard.at.zone)
        assertEquals(LocalTime.of(6, 0), alarmCard.at.toLocalTime())
        val words = BriefWords({ "Alarm at $it" }, "All day", { p, t -> "$p $t" }, "Overdue")
        assertEquals("Alarm at 6 am", briefFor(bedIst, CardPrefs(), emptyList(), utcAlarm, h24 = false, words)!!.line)
        assertEquals("Alarm at 06:00", briefFor(bedIst, CardPrefs(), emptyList(), utcAlarm, h24 = true, words)!!.line)
    }

    @Test fun `12h and 24h formatting stay consistent across every hour of the day`() {
        val expected12 = listOf(
            "12 am", "1 am", "2 am", "3 am", "4 am", "5 am",
            "6 am", "7 am", "8 am", "9 am", "10 am", "11 am",
            "12 pm", "1 pm", "2 pm", "3 pm", "4 pm", "5 pm",
            "6 pm", "7 pm", "8 pm", "9 pm", "10 pm", "11 pm",
        )
        for (hour in 0..23) {
            val onHour = LocalTime.of(hour, 0)
            val halfPast = LocalTime.of(hour, 30)
            assertEquals(String.format(Locale.ROOT, "%02d:00", hour), spokenTime(onHour, h24 = true))
            assertEquals(String.format(Locale.ROOT, "%02d:30", hour), spokenTime(halfPast, h24 = true))
            assertEquals(expected12[hour], spokenTime(onHour, h24 = false))
            assertEquals(expected12[hour].replace(" ", ""), spokenTime(onHour, h24 = false, tight = true))
            val (h12, half) = expected12[hour].split(" ")
            assertEquals("$h12:30 $half", spokenTime(halfPast, h24 = false))
            assertEquals("$h12:00" to half, bigTime(onHour, h24 = false))
            assertEquals("$h12:30" to half, bigTime(halfPast, h24 = false))
            assertEquals(String.format(Locale.ROOT, "%02d:00", hour) to null, bigTime(onHour, h24 = true))
        }
    }
}
