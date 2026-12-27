package com.sh1vvy.companion.cards

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class JournalWriterTest {
    private val deck = DeckState(CoroutineScope(Job()))
    private val day = LocalDate.of(2026, 12, 27)
    private val page = JournalCard(JOURNAL_CARD, day, List(JOURNAL_PER_DAY) { JournalCard.Line(LocalTime.NOON, "a") })

    @Test fun closedWriterIgnoresLateEditsAndCancel() {
        deck.write(true)
        deck.editTitle("a")
        deck.editBody("b")
        deck.stopWriting(clear = false)
        deck.editTitle("c")
        deck.editBody("")
        deck.cancelWriting()
        deck.write(false)
        assertFalse(deck.writingEvening)
        assertTrue(deck.draftTitle == "a" && deck.draftBody == "b")
        deck.cancelWriting()
        deck.editTitle("a")
        assertFalse(deck.writing)
        assertTrue(deck.draftTitle.isEmpty() && deck.draftBody.isEmpty())
    }

    @Test fun saveRequiresValidInputAndRoomToday() {
        deck.write(false)
        for (title in listOf("", "  ", "a\u0000b", "a".repeat(JOURNAL_TITLE_CHARS + 1))) {
            deck.editTitle(title)
            assertFalse(deck.saveDraft(false) { _, _ -> error("Invalid title") })
        }
        deck.editTitle("a".repeat(JOURNAL_TITLE_CHARS))
        for (body in listOf("a\u0000b", "b".repeat(JOURNAL_BODY_CHARS + 1))) {
            deck.editBody(body)
            assertFalse(deck.saveDraft(false) { _, _ -> error("Invalid body") })
        }
        deck.editBody("b".repeat(JOURNAL_BODY_CHARS))
        assertTrue(page.fullOn(day))
        assertFalse(page.copy(id = MUSE_SLOT).fullOn(day))
        assertFalse(page.copy(entries = page.entries.drop(1)).fullOn(day))
        assertFalse(deck.saveDraft(page.fullOn(day)) { _, _ -> error("Full") })
        assertFalse(deck.saveDraft(false) { _, _ -> false })
        assertTrue(deck.writing)
        deck.writingTimedOut()
        assertFalse(deck.saveDraft(false) { _, _ -> error("Closed") })
        deck.write(false)
        assertTrue(deck.saveDraft(page.fullOn(day.plusDays(1))) { title, body ->
            title.length == JOURNAL_TITLE_CHARS && body.length == JOURNAL_BODY_CHARS
        })
        assertFalse(deck.writing)
        assertTrue(deck.draftTitle.isEmpty() && deck.draftBody.isEmpty())
    }
}
