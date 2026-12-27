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
}
