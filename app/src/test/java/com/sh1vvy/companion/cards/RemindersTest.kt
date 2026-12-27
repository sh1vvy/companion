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
            CardData(now().toLocalDate(), events, null, null, false, store.sortedBy { it.due })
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
}
