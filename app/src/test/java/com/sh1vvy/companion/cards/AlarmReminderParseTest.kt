package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Alarm and reminder time parsing hardening: DST-less timezone edges, midnight/noon,
 * malformed pushed times, and snooze/done state transitions.
 */
class AlarmReminderParseTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private val kathmandu = ZoneId.of("Asia/Kathmandu")
    private val kiritimati = ZoneId.of("Pacific/Kiritimati")
    private val baker = ZoneId.of("Etc/GMT+12")
    private val london = ZoneId.of("Europe/London")

    @Test fun dstLessTimezonesKeepLocalDateAndMidnightBoundaries() {
        val zones = listOf(
            kolkata,
            kathmandu,
            kiritimati,
            baker,
            ZoneOffset.UTC,
            ZoneOffset.ofHoursMinutes(5, 30),
        )
        for (zone in zones) {
            // 23:55 local: +10 min crosses local midnight even when UTC is still on the previous/next day.
            val late = ZonedDateTime.of(2026, 12, 27, 23, 55, 30, 0, zone)
            val inTen = reminderFrom("""{"title":"Meds","in_min":10}""", late)!!
            assertEquals(ZonedDateTime.of(2026, 12, 28, 0, 5, 0, 0, zone).toInstant(), inTen.due)
            assertEquals(LocalDate.of(2026, 12, 28), inTen.due.atZone(zone).toLocalDate())

            // Early morning (00:30 local, where +05:30/+05:45/+14:00 are on a different calendar date than UTC).
            val early = ZonedDateTime.of(2026, 12, 27, 0, 30, 0, 0, zone)
            val atNoon = reminderFrom("""{"title":"Lunch","at":"12:00"}""", early)!!
            assertEquals(ZonedDateTime.of(2026, 12, 27, 12, 0, 0, 0, zone).toInstant(), atNoon.due)

            // Muse alarm card without date uses now.zone's local date, never UTC.
            val alarm = museCard("""{"component":"alarm","at":"06:00"}""", early, "Playback") as AlarmCard
            assertEquals(ZonedDateTime.of(2026, 12, 27, 6, 0, 0, 0, zone), alarm.at)
            assertEquals(zone, alarm.at.zone)

            // todayReminders stops strictly at next local midnight in zone.
            val nextMidnight = LocalDate.of(2026, 12, 28).atStartOfDay(zone).toInstant()
            val keys = setOf(
                "${nextMidnight.toEpochMilli() - 1}|BeforeMidnight",
                "${nextMidnight.toEpochMilli()}|AtMidnight",
                "${inTen.due.toEpochMilli()}|AfterMidnight",
            )
            assertEquals(listOf("BeforeMidnight"), todayReminders(keys, late).map { it.text })
            assertEquals(
                listOf("BeforeMidnight", "AtMidnight", "AfterMidnight"),
                todayReminders(keys, ZonedDateTime.of(2026, 12, 28, 0, 0, 0, 0, zone)).map { it.text },
            )
        }
    }

    @Test fun withPhoneAlarmNormalizesCrossZoneAlarmIntoLocalZone() {
        // 2026-12-28T00:30:00Z is 06:00 in Asia/Kolkata (+05:30), 06:15 in Asia/Kathmandu (+05:45),
        // and 14:30 in Pacific/Kiritimati (+14:00).
        val utcAlarm = ZonedDateTime.parse("2026-12-28T00:30:00Z")

        val istNow = ZonedDateTime.of(2026, 12, 27, 23, 0, 0, 0, kolkata)
        val istCard = withPhoneAlarm(emptyList(), utcAlarm, istNow).single() as AlarmCard
        assertEquals(kolkata, istCard.at.zone)
        assertEquals(LocalDate.of(2026, 12, 28), istCard.at.toLocalDate())
        assertEquals(LocalTime.of(6, 0), istCard.at.toLocalTime())

        val nptNow = ZonedDateTime.of(2026, 12, 27, 23, 0, 0, 0, kathmandu)
        val nptCard = withPhoneAlarm(emptyList(), utcAlarm, nptNow).single() as AlarmCard
        assertEquals(kathmandu, nptCard.at.zone)
        assertEquals(LocalTime.of(6, 15), nptCard.at.toLocalTime())

        val kiritimatiNow = ZonedDateTime.of(2026, 12, 28, 10, 0, 0, 0, kiritimati)
        val kiritimatiCard = withPhoneAlarm(emptyList(), utcAlarm, kiritimatiNow).single() as AlarmCard
        assertEquals(kiritimati, kiritimatiCard.at.zone)
        assertEquals(LocalTime.of(14, 30), kiritimatiCard.at.toLocalTime())
    }

    @Test fun fallBackOverlapResolvesToUpcomingOccurrenceInsteadOfNextDay() {
        // Europe/London falls back 02:00 BST (+01:00) -> 01:00 GMT (+00:00) on 2026-10-25.
        val secondOneFifteen = ZonedDateTime.of(2026, 10, 25, 1, 15, 0, 0, london).withLaterOffsetAtOverlap()
        assertEquals(ZoneOffset.UTC, secondOneFifteen.offset)

        // Reminder at 01:30 without date must land 15 min later (01:30 GMT), not tomorrow.
        val remImplicit = reminderFrom("""{"title":"Tea","at":"01:30"}""", secondOneFifteen)!!
        assertEquals(secondOneFifteen.plusMinutes(15).toInstant(), remImplicit.due)

        // Reminder at 01:30 with today's explicit date must also succeed at 01:30 GMT.
        val remExplicit = reminderFrom("""{"title":"Tea","at":"01:30","date":"2026-10-25"}""", secondOneFifteen)!!
        assertEquals(secondOneFifteen.plusMinutes(15).toInstant(), remExplicit.due)

        // Muse alarm at 01:30 without date must land 15 min later (01:30 GMT), not tomorrow.
        val alarmImplicit = museCard("""{"component":"alarm","at":"01:30"}""", secondOneFifteen, "Playback") as AlarmCard
        assertEquals(secondOneFifteen.plusMinutes(15), alarmImplicit.at)

        // Once both 01:30 occurrences are past (01:45 GMT), implicit rolls to tomorrow and explicit date is rejected.
        val secondOneFortyFive = ZonedDateTime.of(2026, 10, 25, 1, 45, 0, 0, london).withLaterOffsetAtOverlap()
        assertEquals(
            ZonedDateTime.of(2026, 10, 26, 1, 30, 0, 0, london).toInstant(),
            reminderFrom("""{"title":"Tea","at":"01:30"}""", secondOneFortyFive)?.due,
        )
        assertNull(reminderFrom("""{"title":"Tea","at":"01:30","date":"2026-10-25"}""", secondOneFortyFive))
        val alarmNextDay = museCard("""{"component":"alarm","at":"01:30"}""", secondOneFortyFive, "Playback") as AlarmCard
        assertEquals(ZonedDateTime.of(2026, 10, 26, 1, 30, 0, 0, london), alarmNextDay.at)

        // Explicit past-dated alarm card behaviour remains untouched (waiting on shivvy).
        val pastAlarm = museCard(
            """{"component":"alarm","at":"06:00","date":"2026-10-24"}""",
            secondOneFortyFive,
            "Playback",
        ) as AlarmCard
        assertEquals(LocalDate.of(2026, 10, 24), pastAlarm.at.toLocalDate())
        assertEquals(LocalTime.of(6, 0), pastAlarm.at.toLocalTime())
    }

    @Test fun midnightNoonYearEndAndLeapDayEdges() {
        val midnight = ZonedDateTime.of(2026, 12, 27, 0, 0, 0, 0, kolkata)
        val noon = ZonedDateTime.of(2026, 12, 27, 12, 0, 0, 0, kolkata)
        val almostMidnight = ZonedDateTime.of(2026, 12, 27, 23, 59, 59, 0, kolkata)

        // Exact midnight: at="00:00" rolls to tomorrow; explicit today rejected; 00:01 & 12:00 stay today.
        assertEquals(midnight.plusDays(1).toInstant(), reminderFrom("""{"title":"A","at":"00:00"}""", midnight)?.due)
        assertNull(reminderFrom("""{"title":"A","at":"00:00","date":"2026-12-27"}""", midnight))
        assertEquals(midnight.plusMinutes(1).toInstant(), reminderFrom("""{"title":"A","at":"00:01"}""", midnight)?.due)
        assertEquals(noon.toInstant(), reminderFrom("""{"title":"A","at":"12:00"}""", midnight)?.due)

        // Exact noon: at="12:00" rolls to tomorrow; explicit today rejected; 12:01 stays today; 00:00 rolls to tomorrow.
        assertEquals(noon.plusDays(1).toInstant(), reminderFrom("""{"title":"A","at":"12:00"}""", noon)?.due)
        assertNull(reminderFrom("""{"title":"A","at":"12:00","date":"2026-12-27"}""", noon))
        assertEquals(noon.plusMinutes(1).toInstant(), reminderFrom("""{"title":"A","at":"12:01"}""", noon)?.due)
        assertEquals(midnight.plusDays(1).toInstant(), reminderFrom("""{"title":"A","at":"00:00"}""", noon)?.due)

        // 23:59:59: in_min=1 truncates to tomorrow 00:00:00 (still after now); at="00:00" lands tomorrow 00:00:00.
        assertEquals(midnight.plusDays(1).toInstant(), reminderFrom("""{"title":"A","in_min":1}""", almostMidnight)?.due)
        assertEquals(midnight.plusDays(1).toInstant(), reminderFrom("""{"title":"A","at":"00:00"}""", almostMidnight)?.due)

        // Year-end and leap-day rollovers for reminders and alarm cards.
        val yearEnd = ZonedDateTime.of(2026, 12, 31, 23, 59, 0, 0, kolkata)
        assertEquals(
            ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, kolkata),
            (museCard("""{"component":"alarm","at":"00:00"}""", yearEnd, "Playback") as AlarmCard).at,
        )
        assertEquals(
            ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, kolkata).toInstant(),
            reminderFrom("""{"title":"New year","at":"00:00"}""", yearEnd)?.due,
        )
        val leapEve = ZonedDateTime.of(2028, 2, 28, 23, 59, 0, 0, kolkata)
        assertEquals(
            ZonedDateTime.of(2028, 2, 29, 0, 0, 0, 0, kolkata),
            (museCard("""{"component":"alarm","at":"00:00"}""", leapEve, "Playback") as AlarmCard).at,
        )
        assertEquals(
            ZonedDateTime.of(2028, 2, 29, 12, 0, 0, 0, kolkata).toInstant(),
            reminderFrom("""{"title":"Leap noon","at":"12:00","date":"2028-02-29"}""", leapEve)?.due,
        )

        // Spoken & big clock formatting around midnight and noon.
        assertEquals("12 am", spokenTime(LocalTime.of(0, 0), h24 = false))
        assertEquals("12:01 am", spokenTime(LocalTime.of(0, 1), h24 = false))
        assertEquals("11:59 am", spokenTime(LocalTime.of(11, 59), h24 = false))
        assertEquals("12 pm", spokenTime(LocalTime.of(12, 0), h24 = false))
        assertEquals("12:01 pm", spokenTime(LocalTime.of(12, 1), h24 = false))
        assertEquals("11:59 pm", spokenTime(LocalTime.of(23, 59), h24 = false))
        assertEquals("00:00" to null, bigTime(LocalTime.of(0, 0), h24 = true))
        assertEquals("12:00" to null, bigTime(LocalTime.of(12, 0), h24 = true))
        assertEquals("12:00" to "am", bigTime(LocalTime.of(0, 0), h24 = false))
        assertEquals("12:00" to "pm", bigTime(LocalTime.of(12, 0), h24 = false))
    }

    @Test fun malformedPushedTimesAreRejectedWithoutCrashing() {
        val now = ZonedDateTime.of(2026, 12, 27, 9, 10, 0, 0, kolkata)

        val badReminders = listOf(
            // Bad clock formats
            """{"title":"Walk","at":"24:00"}""",
            """{"title":"Walk","at":"23:60"}""",
            """{"title":"Walk","at":"09:60"}""",
            """{"title":"Walk","at":"-1:00"}""",
            """{"title":"Walk","at":"9:00"}""",
            """{"title":"Walk","at":"09:0"}""",
            """{"title":"Walk","at":"16:00:00"}""",
            """{"title":"Walk","at":"16:00:30"}""",
            """{"title":"Walk","at":"16:00Z"}""",
            """{"title":"Walk","at":"4:00 pm"}""",
            """{"title":"Walk","at":"noon"}""",
            """{"title":"Walk","at":""}""",
            """{"title":"Walk","at":"   "}""",
            """{"title":"Walk","at":" 16:00 "}""",
            """{"title":"Walk","at":"١٦:٠٠"}""",
            // Wrong JSON types
            """{"title":null,"at":"16:00"}""",
            """{"title":123,"at":"16:00"}""",
            """{"title":true,"at":"16:00"}""",
            """{"title":["Walk"],"at":"16:00"}""",
            """{"title":"Walk","at":1600}""",
            """{"title":"Walk","at":null}""",
            """{"title":"Walk","in_min":20.5}""",
            """{"title":"Walk","in_min":20.0}""",
            """{"title":"Walk","in_min":"20"}""",
            """{"title":"Walk","in_min":true}""",
            """{"title":"Walk","in_min":null}""",
            """{"title":"Walk","in_min":999999999999}""",
            // Conflicting or incomplete scheduling fields
            """{"title":"Walk","in_min":10,"at":"16:00"}""",
            """{"title":"Walk","in_min":10,"date":"2026-12-28"}""",
            """{"title":"Walk","date":"2026-12-28"}""",
            // Malformed dates
            """{"title":"Walk","at":"16:00","date":"2026-02-29"}""",
            """{"title":"Walk","at":"16:00","date":"2026-13-01"}""",
            """{"title":"Walk","at":"16:00","date":"2026-12-32"}""",
            """{"title":"Walk","at":"16:00","date":"2026-1-1"}""",
            """{"title":"Walk","at":"16:00","date":"+10000-01-01"}""",
            """{"title":"Walk","at":"16:00","date":"2026-12-28T16:00"}""",
            """{"title":"Walk","at":"16:00","date":null}""",
            """{"title":"Walk","at":"16:00","date":20261228}""",
        )
        for (payload in badReminders) {
            assertNull("Expected null for $payload", reminderFrom(payload, now))
        }

        // Blank title on a Muse reminder card cannot be kept.
        assertNull(keptReminder(ReminderCard(MUSE_SLOT, "   ", now.plusHours(1)), CardAction.Keep, now))

        // Malformed pushed alarm/reminder/today/weather times in museCard never crash with wrong times.
        for (badAt in listOf("\"24:00\"", "\"23:60\"", "\"9:00\"", "\"16:00:30\"", "\"16:00Z\"", "\"١٦:٠٠\"", "1600", "true", "null", "{}")) {
            assertTrue(
                "Alarm with at=$badAt should fail cleanly when no fallback text exists",
                runCatching { museCard("""{"component":"alarm","at":$badAt}""", now, "Playback") }.isFailure,
            )
            assertEquals(
                "Reminder with at=$badAt should fall back to generic Push",
                Push("Reminder", "Walk"),
                museCard("""{"component":"reminder","title":"Walk","at":$badAt}""", now, "Playback"),
            )
            val today = museCard("""{"component":"today","events":[{"title":"Sync","at":$badAt}]}""", now, "Playback") as TodayCard
            assertNull("Today event with at=$badAt should drop time", today.events.single().at)
            val weather = museCard(
                """{"component":"weather","city":"Contai","now_c":24,"summary":"Clear","hours":[{"at":$badAt,"c":22}]}""",
                now,
                "Playback",
            ) as WeatherCard
            assertTrue("Weather hour with at=$badAt should be skipped", weather.hours.isEmpty())
        }

        // todayReminders handles extreme epoch millis and corrupt keys without crashing.
        val validMs = now.plusHours(1).toInstant().toEpochMilli()
        val parsed = todayReminders(
            setOf(
                "${Long.MIN_VALUE}|ancient",
                "${Long.MAX_VALUE}|far-future",
                "not-a-number|bad",
                "$validMs|pipe|inside",
                "$validMs|",
                "$validMs|   ",
                "no-pipe",
            ),
            now,
        )
        assertEquals(listOf("ancient", "pipe|inside"), parsed.map { it.text })
    }

    @Test fun snoozeAndDoneRapidTransitionsNeverLeaveOrphanedOrDeletedReminders() {
        val base = ZonedDateTime.of(2026, 12, 27, 16, 0, 0, 0, kolkata)
        val day = base.toLocalDate()
        val item = Reminder("Stretch", base.toInstant())
        val store = mutableSetOf(item)
        fun data(d: LocalDate = day) = CardData(d, null, null, null, store.sortedBy { it.due })
        val feed = CardFeed(save = { store += it }, remove = { store -= it }, words = { "" })

        // 1. Rapid Later(15) followed immediately by Done before cards() refreshes:
        //    must delete the snoozed item (16:15) from storage and mark it done+snoozed.
        val initial = feed.cards(data(), kolkata).single() as ReminderCard
        val optimisticSnoozed = applied(initial, CardAction.Later(15), 0) as ReminderCard
        feed.acted(initial, CardAction.Later(15))
        assertEquals(setOf(Reminder("Stretch", base.plusMinutes(15).toInstant())), store)
        feed.acted(optimisticSnoozed, CardAction.Done)
        assertTrue("Snoozed reminder must be removed from store on immediate Done", store.isEmpty())
        val doneAfterRapid = feed.cards(data(), kolkata).single() as ReminderCard
        assertEquals(initial.id, doneAfterRapid.id)
        assertEquals(base.plusMinutes(15), doneAfterRapid.at)
        assertTrue(doneAfterRapid.done && doneAfterRapid.snoozed)

        // Undo restores the snoozed 16:15 reminder, and comingDue fires at 16:15.
        feed.acted(doneAfterRapid, CardAction.Done)
        assertEquals(setOf(Reminder("Stretch", base.plusMinutes(15).toInstant())), store)
        val undone = feed.cards(data(), kolkata).single() as ReminderCard
        assertFalse(undone.done)
        assertTrue(undone.snoozed)
        assertEquals(initial.id, feed.comingDue(data(), base.plusMinutes(15).toInstant()))

        // 2. Rapid Later(10) -> Later(15) before cards() refreshes advances cumulatively by 25 min.
        val firstTap = applied(undone, CardAction.Later(10), 0) as ReminderCard
        feed.acted(undone, CardAction.Later(10))
        feed.acted(firstTap, CardAction.Later(15))
        assertEquals(setOf(Reminder("Stretch", base.plusMinutes(40).toInstant())), store)
        val doubleRapid = feed.cards(data(), kolkata).single() as ReminderCard
        assertEquals(initial.id, doubleRapid.id)
        assertEquals(base.plusMinutes(40), doubleRapid.at)
        assertTrue(doubleRapid.snoozed)
    }

    @Test fun nonPositiveSnoozeIsIgnoredAndTransientDuplicatePrefersSnoozedItem() {
        val base = ZonedDateTime.of(2026, 12, 27, 9, 0, 0, 0, kolkata)
        val day = base.toLocalDate()
        val early = Reminder("Early", base.minusMinutes(30).toInstant())
        val item = Reminder("Call home", base.toInstant())
        val store = mutableSetOf(early, item)
        fun data() = CardData(day, null, null, null, store.sortedBy { it.due })
        val feed = CardFeed(save = { store += it }, remove = { store -= it }, words = { "" })

        val card = feed.cards(data(), kolkata).filterIsInstance<ReminderCard>().last()

        // Later(0) and Later(-15) must neither delete the reminder nor move it backwards.
        assertSame(card, applied(card, CardAction.Later(0), 0))
        assertSame(card, applied(card, CardAction.Later(-15), 0))
        feed.acted(card, CardAction.Later(0))
        feed.acted(card, CardAction.Later(-15))
        assertEquals(setOf(early, item), store)

        // Between save(later) and remove(item), both exist in store:
        // cards() must show the snoozed time (09:15) with snoozed=true, keep Early first, and track later in shown.
        feed.acted(card, CardAction.Later(15))
        store += item // simulate transient pre-remove state
        val duringSave = feed.cards(data(), kolkata).filterIsInstance<ReminderCard>()
        assertEquals(2, duringSave.size)
        assertEquals("Early", duringSave[0].title)
        assertEquals(card.id, duringSave[1].id)
        assertEquals(base.plusMinutes(15), duringSave[1].at)
        assertTrue(duringSave[1].snoozed)
    }

    @Test fun snoozeAcrossMidnightRollsToNextDayAndSupportsImmediateDone() {
        val late = ZonedDateTime.of(2026, 12, 27, 23, 55, 0, 0, kolkata)
        val item = Reminder("Meds", late.toInstant())
        val store = mutableSetOf(item)
        fun todayStore(now: ZonedDateTime): CardData {
            val keys = store.map { "${it.due.toEpochMilli()}|${it.text}" }.toSet()
            return CardData(now.toLocalDate(), null, null, null, todayReminders(keys, now))
        }
        val feed = CardFeed(save = { store += it }, remove = { store -= it }, words = { "" })

        // Snooze 23:55 by 15 min -> 00:10 next day.
        val card = feed.cards(todayStore(late), kolkata).single() as ReminderCard
        feed.acted(card, CardAction.Later(15))
        val tomorrowAtTen = ZonedDateTime.of(2026, 12, 28, 0, 10, 0, 0, kolkata)
        assertEquals(setOf(Reminder("Meds", tomorrowAtTen.toInstant())), store)
        // Leaves today's list, reappears after midnight with fresh id, and fires comingDue at 00:10.
        assertTrue(feed.cards(todayStore(late), kolkata).isEmpty())
        val nextDayMidnight = ZonedDateTime.of(2026, 12, 28, 0, 0, 0, 0, kolkata)
        val tomorrowCard = feed.cards(todayStore(nextDayMidnight), kolkata).single() as ReminderCard
        assertEquals(tomorrowAtTen, tomorrowCard.at)
        assertFalse(tomorrowCard.snoozed)
        assertEquals(tomorrowCard.id, feed.comingDue(todayStore(tomorrowAtTen), tomorrowAtTen.toInstant()))

        // Rapid snooze past midnight followed immediately by Done before cards() refreshes removes the next-day item.
        val store2 = mutableSetOf(item)
        val feed2 = CardFeed(save = { store2 += it }, remove = { store2 -= it }, words = { "" })
        val keys2 = store2.map { "${it.due.toEpochMilli()}|${it.text}" }.toSet()
        val card2 = feed2.cards(CardData(late.toLocalDate(), null, null, null, todayReminders(keys2, late)), kolkata).single() as ReminderCard
        val snoozed2 = applied(card2, CardAction.Later(15), 0) as ReminderCard
        feed2.acted(card2, CardAction.Later(15))
        feed2.acted(snoozed2, CardAction.Done)
        assertTrue("Immediate Done after midnight-crossing snooze must clear store", store2.isEmpty())
    }
}
