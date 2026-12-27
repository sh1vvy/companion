package com.sh1vvy.companion

import com.sh1vvy.companion.cards.*
import com.sh1vvy.companion.standby.*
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
}
