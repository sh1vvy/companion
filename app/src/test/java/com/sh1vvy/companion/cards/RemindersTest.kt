package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class RemindersTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 27, 9, 10, 37, 0, zone)
    private fun at(h: Int, m: Int = 0, days: Long = 0): ZonedDateTime = now.plusDays(days).withHour(h).withMinute(m).withSecond(0)

    @Test fun museSaysWhenAsATimeOrMinutesFromNow() {
        assertEquals(Reminder("Water the plants", at(16).toInstant()),
            reminderFrom("""{"title":" Water the plants ","at":"16:00"}""", now))
        // A time already gone today means tomorrow, as an alarm would.
        assertEquals(at(8, days = 1).toInstant(), reminderFrom("""{"title":"Walk","at":"08:00"}""", now)?.due)
        assertEquals(at(9, 30).toInstant(), reminderFrom("""{"title":"Stretch","in_min":20}""", now)?.due)
        assertEquals(at(7, days = 3).toInstant(), reminderFrom("""{"title":"Bins","at":"07:00","date":"2026-12-30"}""", now)?.due)
    }

    @Test fun nothingPastOrTooFarOffIsSet() {
        assertNull(reminderFrom("""{"title":"Walk","at":"08:00","date":"2026-12-27"}""", now))
        assertNull(reminderFrom("""{"title":"Walk","at":"08:00","date":"2027-01-03"}""", now))   // seven days: "Sunday" again
        assertNotNull(reminderFrom("""{"title":"Walk","at":"23:59","date":"2027-01-02"}""", now))
        assertNull(reminderFrom("""{"title":"  ","at":"16:00"}""", now))
        assertNull(reminderFrom("""{"title":"${"a".repeat(81)}","at":"16:00"}""", now))
        assertNull(reminderFrom("""{"title":"Walk"}""", now))
        assertNull(reminderFrom("not json", now))
    }

    @Test fun onlyMusesCardStillToComeCanBeKept() {
        val card = ReminderCard(MUSE_SLOT, "Call home", at(18))
        assertEquals(Reminder("Call home", at(18).toInstant()), keptReminder(card, CardAction.Keep, now))
        assertNull(keptReminder(card.copy(kept = true), CardAction.Keep, now))
        assertNull(keptReminder(card.copy(at = at(8)), CardAction.Keep, now))
        assertNull(keptReminder(card.copy(id = "phone-reminder:1|x"), CardAction.Keep, now))
        assertNull(keptReminder(card, CardAction.Done, now))
        assertEquals(card.copy(kept = true), applied(card, CardAction.Keep, 0))
    }

    @Test fun theKeptReminderIsntInTheDeckTwice() {
        val phone = ReminderCard("phone-reminder:x", "Call home", at(18))
        val other = ReminderCard("phone-reminder:y", "Call home", at(19))
        val muse = ReminderCard(MUSE_SLOT, "Call home", at(18).withZoneSameInstant(ZoneId.of("UTC")), kept = true)
        assertEquals(listOf(other, muse), withPush(listOf(phone, other), muse))
        // Until it's kept, it's only something Muse said.
        assertEquals(listOf(phone, other, muse.copy(kept = false)), withPush(listOf(phone, other), muse.copy(kept = false)))
        assertEquals(listOf(phone), withPush(listOf(phone), null))
    }

    private class Phone(vararg items: Reminder) {
        val store = items.toMutableSet()
        fun data(events: List<AgendaItem>? = null) =
            CardData(now().toLocalDate(), events, null, null, store.sortedBy { it.due })
        fun now() = ZonedDateTime.of(2026, 12, 27, 9, 10, 0, 0, ZoneId.of("Asia/Kolkata"))
    }

    private fun feed(phone: Phone) = CardFeed(save = { phone.store += it }, remove = { phone.store -= it }, words = { "" })

    @Test fun aReminderComesForwardOnceAsItComesDue() {
        val item = Reminder("Stretch", at(16).toInstant())
        val phone = Phone(item)
        val feed = feed(phone)
        fun tick(t: Instant) = feed.cards(phone.data(), zone).let { feed.comingDue(phone.data(), t) }
        assertNull(tick(at(15, 59).toInstant()))
        assertEquals(reminderId(item), tick(at(16).toInstant()))
        assertNull(tick(at(16, 1).toInstant()))
        // Snoozed, it comes forward again when it's due again, as the same card.
        val card = feed.cards(phone.data(), zone).single()
        feed.acted(card, CardAction.Later(15))
        assertNull(tick(at(16, 2).toInstant()))
        assertEquals(card.id, tick(at(16, 15).toInstant()))
    }

    @Test fun anOldReminderDoesntJumpOutWhenTheAppOpens() {
        val phone = Phone(Reminder("Stretch", at(8).toInstant()))
        val feed = feed(phone)
        feed.cards(phone.data(), zone)
        assertNull(feed.comingDue(phone.data(), at(9, 10).toInstant()))
        assertEquals(1, feed.cards(phone.data(), zone).size)   // still there to swipe to
    }

    @Test fun theDayComesForwardShortlyBeforeSomethingStarts() {
        val phone = Phone()
        val feed = feed(phone)
        val events = listOf(AgendaItem("Standup", at(10).toInstant(), false), AgendaItem("Holiday", at(0).toInstant(), true))
        fun tick(t: Instant) = feed.cards(phone.data(events), zone).let { feed.comingDue(phone.data(events), t) }
        assertNull(tick(at(9, 49).toInstant()))
        assertEquals(TODAY_CARD, tick(at(9, 50).toInstant()))
        assertNull(tick(at(9, 55).toInstant()))
        assertNull(tick(at(10, 0).toInstant()))
    }

    @Test fun bringingForwardNeedsTheCardOnTheShelf() {
        val shelf = Shelf()
        val card = ReminderCard("phone-reminder:x", "Stretch", at(16))
        shelf.stock(listOf(card))
        assertNull(shelf.arrival.value)
        shelf.bringForward("phone-reminder:gone")
        assertNull(shelf.arrival.value)
        shelf.bringForward(card.id)
        val first = shelf.arrival.value!!
        assertEquals(card.id, first.id)
        shelf.bringForward(card.id)
        assertNotEquals(first, shelf.arrival.value)   // each time is news
    }

    @Test fun reminderParsingAndKeepBoundaries() {
        val exactMinute = ZonedDateTime.of(2026, 12, 27, 9, 10, 0, 0, zone)
        // in_min=1 with seconds > 0 truncates to next minute (still after now); 0 or negative rejected.
        assertEquals(at(9, 11).toInstant(), reminderFrom("""{"title":"Sip","in_min":1}""", now)?.due)
        assertNull(reminderFrom("""{"title":"Sip","in_min":0}""", now))
        assertNull(reminderFrom("""{"title":"Sip","in_min":0}""", exactMinute))
        assertNull(reminderFrom("""{"title":"Sip","in_min":-5}""", now))
        // 6*24*60 minutes lands on day +6 (allowed); crossing onto day +7 is rejected.
        assertNotNull(reminderFrom("""{"title":"Week","in_min":8640}""", exactMinute))
        assertNull(reminderFrom("""{"title":"Too far","in_min":8641}""", ZonedDateTime.of(2026, 12, 27, 23, 59, 0, 0, zone)))
        // Exact now with `at` rolls to tomorrow if no date, rejected if date is today.
        assertEquals(at(9, 10, days = 1).toInstant(), reminderFrom("""{"title":"Daily","at":"09:10"}""", exactMinute)?.due)
        assertNull(reminderFrom("""{"title":"Now","at":"09:10","date":"2026-12-27"}""", exactMinute))
        // Trimmed title up to exact 80 chars succeeds; bad time or impossible date rejected.
        assertNotNull(reminderFrom("""{"title":" ${"a".repeat(80)} ","at":"16:00"}""", now))
        assertNull(reminderFrom("""{"title":"Bad time","at":"9:00"}""", now))
        assertNull(reminderFrom("""{"title":"Bad date","at":"10:00","date":"2026-02-29"}""", now))

        // keptReminder: exact now excluded, whitespace trimmed, non-ReminderCard on MUSE_SLOT ignored.
        assertNull(keptReminder(ReminderCard(MUSE_SLOT, "Now", now), CardAction.Keep, now))
        assertEquals(Reminder("Call", at(18).toInstant()), keptReminder(ReminderCard(MUSE_SLOT, " Call ", at(18)), CardAction.Keep, now))
        assertNull(keptReminder(AlarmCard(MUSE_SLOT, at(18)), CardAction.Keep, now))
        assertNull(keptReminder(ReminderCard(MUSE_SLOT, "Call", at(18)), CardAction.Later(10), now))
    }

    @Test fun comingDueWindowBoundariesDoubleSnoozeAndDoneRules() {
        val item = Reminder("Stretch", at(16).toInstant())
        val phone = Phone(item)
        val feed = feed(phone)
        fun tick(t: Instant, events: List<AgendaItem>? = null) =
            feed.cards(phone.data(events), zone).let { feed.comingDue(phone.data(events), t) }

        // Exact DUE_WINDOW (5 min past due) is excluded; 1 ms inside window is included.
        assertNull(tick(at(16, 5).toInstant()))
        assertEquals(reminderId(item), tick(at(16, 5).toInstant().minusMillis(1)))
        // Once removed from store and re-added, announced retention lets it fire again.
        phone.store.clear()
        assertNull(tick(at(16, 1).toInstant()))
        phone.store += item
        assertEquals(reminderId(item), tick(at(16, 1).toInstant()))

        // Double snooze keeps original card ID; Done on snoozed keeps snoozed=true; Later on done is ignored.
        val original = feed.cards(phone.data(), zone).single() as ReminderCard
        feed.acted(original, CardAction.Later(10))
        val firstMove = feed.cards(phone.data(), zone).single() as ReminderCard
        feed.acted(firstMove, CardAction.Later(15))
        val secondMove = feed.cards(phone.data(), zone).single() as ReminderCard
        assertEquals(original.id, secondMove.id)
        assertEquals(at(16, 25), secondMove.at)
        assertTrue(secondMove.snoozed)
        feed.acted(secondMove, CardAction.Done)
        val doneSnoozed = feed.cards(phone.data(), zone).single() as ReminderCard
        assertTrue(doneSnoozed.done && doneSnoozed.snoozed)
        feed.acted(doneSnoozed, CardAction.Later(30))
        assertTrue(phone.store.isEmpty())

        // Blank event title is ignored by comingDue; event at exact EVENT_AHEAD (10m) fires, exact start does not.
        val events = listOf(AgendaItem("   ", at(10).toInstant(), false), AgendaItem("Sync", at(10).toInstant(), false))
        assertNull(tick(at(9, 50).toInstant().minusMillis(1), events))
        assertEquals(TODAY_CARD, tick(at(9, 50).toInstant(), events))
        val secondEvent = listOf(AgendaItem("Standup", at(11).toInstant(), false))
        assertNull(tick(at(11).toInstant(), secondEvent))
    }

    @Test fun fadingKeepCannotRestoreAnExpiredReminderOrReplaceAnAlarm() {
        val reminder = ReminderCard(MUSE_SLOT, "Walk", now.plusHours(1))
        val alarm = AlarmCard(MUSE_SLOT, now.plusHours(2))
        val saved = mutableListOf<Reminder>()
        fun keep() = Cards.keep(reminder, CardAction.Keep, now, saved::add)
        try {
            Cards.show(reminder)
            Cards.expire(Cards.pushed.value!!)
            keep()
            assertNull(Cards.pushed.value)
            Cards.show(alarm)
            keep()
            assertEquals(alarm, Cards.pushed.value?.card)
            assertTrue(saved.isEmpty())
            Cards.show(reminder)
            repeat(2) { keep() }
            assertEquals(reminder.copy(kept = true), Cards.pushed.value?.card)
            assertEquals(1, saved.size)
        } finally {
            Cards.clear()
        }
    }
}
