package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class CardBoundsTest {
    private val now = ZonedDateTime.parse("2026-12-27T09:00:00+05:30")

    @Test fun calendarBoundsBeforeStandbyAndKeepsTheSource() {
        val prefix = "a".repeat(198)
        val event = AgendaItem(prefix + "🌙" + "x".repeat(50000), now.toInstant(), false)
        val events = todayCard(now.toLocalDate(), listOf(event, event.copy(title = "\u0000\n")), now.zone).events
        assertEquals("$prefix…", events.single().title)
        assertEquals(50200, event.title.length)
    }

    @Test fun localMetadataKeepsExactFitAndJoinedEmoji() {
        val title = "a".repeat(198) + "🌙"
        assertEquals(title, cardText(title))
        assertEquals("A 👩‍🚀 B", cardText(" A\r\n\t👩‍🚀\u2028\u2029B "))
    }

    @Test fun pushedRowsCannotStartParagraphsOrReorderOtherFields() {
        val card = museCard(
            """{"component":"delivery","title":"A\u0085B","steps":[{"when":"Now","what":"\u202eA\u0000B\u2069"}]}""",
            now, "Playback",
        ) as DeliveryCard
        assertEquals("A B", card.title)
        assertEquals("A B", card.steps.single().what)
    }

    @Test fun journalPreviewDoesNotPullInTheNextLine() {
        val entry = JournalEntry(now.toInstant(), "x".repeat(500), "First\nSecond")
        val line = entry.cardLine(now.zone)
        assertEquals(80, line.title.length)
        assertEquals("First", line.body)
        assertEquals("First", entry.copy(body = "First\u2028Second").cardLine(now.zone).body)
        assertEquals("First\nSecond", entry.body)
    }

    @Test fun reminderActionsStillUseOriginalText() {
        val item = Reminder("One\nTwo", now.toInstant())
        val removed = mutableListOf<Reminder>()
        val feed = CardFeed({}, { removed += it }, { "" })
        val card = feed.cards(CardData(now.toLocalDate(), null, null, null, listOf(item)), now.zone).single() as ReminderCard
        assertEquals("One Two", card.title)
        feed.acted(card, CardAction.Done)
        assertEquals(listOf(item), removed)
    }
}
