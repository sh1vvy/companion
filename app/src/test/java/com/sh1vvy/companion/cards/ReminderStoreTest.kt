package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class ReminderStoreTest {
    private val now = ZonedDateTime.parse("2026-12-27T10:00:00+05:30")
    private val item = Reminder("a|b", now.toInstant())
    private val key = "${item.due.toEpochMilli()}|${item.text}"
    private val store = PrefsStoreTest.MemoryPrefs()

    @Test fun malformedAliasesCannotDuplicateOrResurrectAnId() {
        store.values.putAll(mapOf(key to true, "0$key" to true, "+$key" to true))
        assertEquals(listOf(item), store.todayReminders(now))
        store.removeReminder(item)
        assertTrue(store.todayReminders(now).isEmpty())
    }

    @Test fun onlyTrueMarksASavedReminderAndAddingRepairsTheMarker() {
        for (value in listOf(false, "true", 1, 1L, 1f, setOf("true"), null)) {
            store.values[key] = value
            assertTrue(store.todayReminders(now).isEmpty())
            assertTrue(store.addReminder(item))
            assertEquals(true, store.values[key])
            assertEquals(listOf(item), store.todayReminders(now))
        }
    }

    @Test fun damagedRowsDoNotUseSlotsButFutureRemindersDo() {
        repeat(MAX_REMINDERS) { store.values["unknown$it"] = true }
        store.values["123|"] = true
        store.values["123|partial"] = "bad"
        repeat(MAX_REMINDERS - 1) {
            assertTrue(store.addReminder(Reminder("future$it", now.plusDays(1).toInstant())))
        }
        assertTrue(store.addReminder(item))
        assertTrue(store.addReminder(item))
        assertFalse(store.addReminder(item.copy(text = "extra")))
        assertEquals(listOf(item), store.todayReminders(now))
        assertEquals(true, store.values["unknown0"])
    }

    @Test fun snoozeNeverCommitsBothTimesEvenIfReloadedAfterTheFirstWrite() {
        store.addReminder(item)
        store.commits.clear()
        val feed = CardFeed({ store.saveReminder(it) }, store::removeReminder, { "" },
            move = { old, later -> store.saveReminder(later, replacing = old) })
        val data = CardData(now.toLocalDate(), null, null, null, store.todayReminders(now))
        feed.acted(feed.cards(data, now.zone).single(), CardAction.Later(10))
        val reload = PrefsStoreTest.MemoryPrefs()
        reload.values.putAll(store.commits.first())
        assertEquals(listOf(item.copy(due = item.due.plusSeconds(600))), reload.todayReminders(now))
        assertEquals(1, store.commits.size)
    }

    private fun reload() = PrefsStoreTest.MemoryPrefs().also { it.values.putAll(store.all) }

    @Test fun partialRowsAndAliasesStayInertAfterSnoozeAndDone() {
        val millis = item.due.toEpochMilli()
        val damaged = mapOf(
            "unknown" to true, "$millis" to true, "$millis|" to true, "|a" to true,
            "9223372036854775808|overflow" to true, "$millis|${"x".repeat(161)}" to true,
            "0$key" to true, "+$key" to true, "$millis|other" to "true",
        )
        store.values.putAll(damaged)
        store.addReminder(item)
        val later = item.copy(due = item.due.plusSeconds(900))
        store.values["${later.due.toEpochMilli()}|${later.text}"] = 1
        assertEquals(listOf(item), reload().todayReminders(now))
        assertTrue(store.saveReminder(later, replacing = item))
        val reopened = reload()
        assertEquals(listOf(later), reopened.todayReminders(now))
        assertTrue(reopened.removeReminder(later))
        assertEquals(damaged, reopened.all)
    }

    @Test fun snoozeOntoAnExistingIdKeepsOneRowAndItsNeighbour() {
        val later = item.copy(due = item.due.plusSeconds(900))
        val neighbour = later.copy(text = "a")
        listOf(item, later, neighbour).forEach { assertTrue(store.addReminder(it)) }
        assertTrue(store.saveReminder(later, replacing = item))
        val reopened = reload()
        val rows = reopened.todayReminders(now)
        assertEquals(2, rows.size)
        assertEquals(setOf(later, neighbour), rows.toSet())
        assertTrue(reopened.removeReminder(later))
        assertEquals(listOf(neighbour), reopened.todayReminders(now))
    }

    @Test fun midnightSnoozeSurvivesRestartAndDoneRemovesTheNewTime() {
        val late = now.withHour(23).withMinute(55)
        val original = item.copy(due = late.toInstant())
        val tomorrow = late.plusMinutes(15)
        fun feed(file: PrefsStoreTest.MemoryPrefs) = CardFeed(
            { file.saveReminder(it) }, file::removeReminder, { "" },
            move = { old, later -> file.saveReminder(later, replacing = old) },
        )
        fun data(file: PrefsStoreTest.MemoryPrefs, at: ZonedDateTime) =
            CardData(at.toLocalDate(), null, null, null, file.todayReminders(at))

        assertTrue(store.addReminder(original))
        val before = feed(store)
        before.acted(before.cards(data(store, late), late.zone).single(), CardAction.Later(15))
        val reopened = reload()
        assertTrue(reopened.todayReminders(late).isEmpty())
        val after = feed(reopened)
        val card = after.cards(data(reopened, tomorrow), tomorrow.zone).single() as ReminderCard
        assertEquals(tomorrow, card.at)
        after.acted(card, CardAction.Done)
        assertTrue(reopened.all.isEmpty())
    }
}
