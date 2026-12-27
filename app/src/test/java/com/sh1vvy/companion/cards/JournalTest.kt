package com.sh1vvy.companion.cards

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class JournalTest {
    @get:Rule val folder = TemporaryFolder()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 27, 16, 40, 12, 0, zone)
    private fun at(h: Int, m: Int = 0) = now.withHour(h).withMinute(m).withSecond(0)

    @Test fun entriesAreTidiedAndKeptWithinLimits() {
        assertEquals(JournalEntry(now.toInstant(), "Bus was late again", "Missed it.\n\nWaited."),
            journalEntry("  Bus   was late\tagain ", " Missed  it.\n\n\n\nWaited. ", now.toInstant()))
        assertNull(journalEntry("   ", "body", now.toInstant()))
        assertNull(journalEntry("a".repeat(JOURNAL_TITLE_CHARS + 1), null, now.toInstant()))
        assertNotNull(journalEntry("a".repeat(JOURNAL_TITLE_CHARS), "b".repeat(JOURNAL_BODY_CHARS), now.toInstant()))
        assertNull(journalEntry("ok", "b".repeat(JOURNAL_BODY_CHARS + 1), now.toInstant()))
        assertNull(journalEntry("ok", "a\u0000b", now.toInstant()))
        // A blank body is no body.
        assertNull(journalEntry("ok", "  \n ", now.toInstant())?.body)
    }

    @Test fun aDayRoundTripsAndATornLineIsSkipped() {
        val a = JournalEntry(at(7, 15).toInstant(), "Up early")
        val b = JournalEntry(at(11, 2).toInstant(), "Bus \"late\"", "Line one\nline two", byMuse = true)
        val text = b.line() + "\n" + "{\"at\":12" + "\n" + a.line() + "\n"
        assertEquals(listOf(a, b), entriesOf(text))
        assertEquals(emptyList<JournalEntry>(), entriesOf(""))
    }

    @Test fun theBookKeepsEachLocalDayApartAndFillsUp() {
        val book = JournalBook(folder.root.resolve("journal"))
        assertEquals(emptyList<JournalEntry>(), book.day(now.toLocalDate()))
        val late = JournalEntry(now.withHour(23).withMinute(50).toInstant(), "Late thought")
        val next = JournalEntry(now.plusDays(1).withHour(0).withMinute(10).toInstant(), "After midnight")
        assertTrue(book.add(late, zone))
        assertTrue(book.add(next, zone))
        assertEquals(listOf(late), book.day(now.toLocalDate()))
        assertEquals(listOf(next), book.day(now.toLocalDate().plusDays(1)))
        repeat(JOURNAL_PER_DAY - 1) { assertTrue(book.add(JournalEntry(at(9, it % 60).toInstant(), "n$it"), zone)) }
        assertFalse(book.add(JournalEntry(at(10).toInstant(), "one too many"), zone))
        assertEquals(JOURNAL_PER_DAY, book.day(now.toLocalDate()).size)
    }

    @Test fun museCanOnlyAddWhenAllowedAndOnlyTitleAndBodyCount() {
        val json = """{"title":"Printer jammed","body":"Before the interview"}"""
        assertNull(museEntry(json, allowed = false, now))
        assertEquals(JournalEntry(now.toInstant(), "Printer jammed", "Before the interview", byMuse = true), museEntry(json, allowed = true, now))
        assertEquals(JournalEntry(now.toInstant(), "Just this", byMuse = true), museEntry("""{"title":"Just this"}""", true, now))
        assertNull(museEntry("""{"body":"no title"}""", true, now))
        assertNull(museEntry("not json", true, now))
        assertNull(museEntry("""{"title":"${"a".repeat(81)}"}""", true, now))
    }

    @Test fun thePhonesCardShowsTodayOnly() {
        val card = journalCard(now.toLocalDate(), listOf(JournalEntry(at(11, 2).toInstant(), "Bus", "late")), zone)
        assertEquals(JournalCard(JOURNAL_CARD, now.toLocalDate(), listOf(JournalCard.Line(LocalTime.of(11, 2), "Bus", "late"))), card)
        assertEquals(CardKind.Journal, card.kind)
    }

    @Test fun theFeedOffersTheJournalOnlyWhereItWasRead() {
        val feed = CardFeed(save = {}, remove = {}, words = { "" })
        val day = now.toLocalDate()
        assertTrue(feed.cards(CardData(day, null, null, null, emptyList()), zone).none { it is JournalCard })
        val cards = feed.cards(CardData(day, null, null, null, emptyList(), journal = emptyList()), zone)
        assertEquals(listOf(JournalCard(JOURNAL_CARD, day, emptyList())), cards)
        assertTrue(JOURNAL_CARD.startsWith(PHONE_CARD))   // restocked with the phone's own cards
    }

    @Test fun theEveningQuestionIsOffUntilChosenAndAskedOnce() {
        val off = CardPrefs()
        val on = CardPrefs(eveningPrompt = true)
        assertFalse(off.eveningPrompt)
        assertFalse(off.museJournal)
        val ten = at(22, 0)
        assertFalse(eveningPromptDue(ten, off, null, engaged = false))
        assertTrue(eveningPromptDue(ten, on, null, engaged = false))
        assertTrue(eveningPromptDue(at(22, 29), on, ten.toLocalDate().minusDays(1), engaged = false))
        assertFalse(eveningPromptDue(ten, on, ten.toLocalDate(), engaged = false))     // already asked tonight
        assertFalse(eveningPromptDue(ten, on, null, engaged = true))                   // never into a call
        assertFalse(eveningPromptDue(at(21, 59), on, null, engaged = false))
        assertFalse(eveningPromptDue(at(22, 30), on, null, engaged = false))           // night has begun
        assertFalse(eveningPromptDue(ten, on.copy(shown = CardKind.entries.toSet() - CardKind.Journal), null, false))
    }

    @Test fun onlyThePhonesJournalAsksInTheEvening() {
        val page = JournalCard(JOURNAL_CARD, now.toLocalDate(), emptyList())
        val muse = JournalCard(MUSE_SLOT, now.toLocalDate(), emptyList())
        val on = CardPrefs(eveningPrompt = true)
        assertEquals(listOf(page.copy(evening = true), muse), withEvening(listOf(page, muse), on, at(22, 10)))
        assertEquals(listOf(page), withEvening(listOf(page), on, at(18)))
        assertEquals(listOf(page), withEvening(listOf(page), CardPrefs(), at(22, 10)))
    }

    @Test fun theJournalJoinsTheDeckForEveryoneButMuseOnlyShowsItsOwnInACall() {
        // Saved before the journal existed: it appears, like any new kind.
        assertTrue(CardKind.Journal in resolveShown(hidden = setOf("Movie"), legacyShown = null))
        assertTrue(CardKind.Journal in resolveShown(hidden = null, legacyShown = setOf("Weather")))
        val page = JournalCard(JOURNAL_CARD, now.toLocalDate(), emptyList())
        val added = JournalCard(MUSE_SLOT, now.toLocalDate(), emptyList())
        assertFalse(arrivalShows(page, CardPrefs(), engaged = true))
        assertTrue(arrivalShows(added, CardPrefs(), engaged = true))
        assertFalse(arrivalShows(added, CardPrefs(shown = CardKind.entries.toSet() - CardKind.Journal), engaged = true))
        assertSame(page, applied(page, CardAction.Write, 0L))
    }

    @Test fun eveningRunsFromTenUntilNight() {
        assertEquals(LocalTime.of(22, 0), EVENING_FROM)
        assertTrue(inEvening(ZonedDateTime.of(LocalDate.of(2026, 12, 27), LocalTime.of(22, 15), zone)))
        assertFalse(inEvening(ZonedDateTime.of(LocalDate.of(2026, 12, 27), LocalTime.of(5, 0), zone)))
        assertFalse(inEvening(ZonedDateTime.of(LocalDate.of(2026, 12, 27), LocalTime.of(21, 59, 59), zone)))
        assertTrue(inEvening(ZonedDateTime.of(LocalDate.of(2026, 12, 27), LocalTime.of(22, 0, 0), zone)))
        assertTrue(inEvening(ZonedDateTime.of(LocalDate.of(2026, 12, 27), LocalTime.of(22, 29, 59), zone)))
        assertFalse(inEvening(ZonedDateTime.of(LocalDate.of(2026, 12, 27), LocalTime.of(22, 30, 0), zone)))
    }

    @Test fun sanitizationControlCharsJsonNullsAndStorageEdgeCases() {
        // Control chars in title rejected; newline/tab in title collapse to spaces; trimmed to limit passes.
        assertNull(journalEntry("bad\u0000title", null, now.toInstant()))
        assertNull(journalEntry("bad\u001btitle", null, now.toInstant()))
        assertEquals("two lines", journalEntry("two\nlines", null, now.toInstant())?.title)
        assertNotNull(journalEntry("  ${"a".repeat(JOURNAL_TITLE_CHARS)}  ", null, now.toInstant()))
        // Body rejects \r (ISO control) while preserving double newlines and collapsing 3+ newlines / tabs.
        assertNull(journalEntry("ok", "line1\r\nline2", now.toInstant()))
        assertEquals("a b\n\nc", journalEntry("ok", "a\t\tb\n\n\nc", now.toInstant())?.body)

        // entriesOf ignores blank lines, empty body, missing required fields, and sorts chronologically.
        val e1 = JournalEntry(at(8, 0).toInstant(), "First")
        val e2 = JournalEntry(at(12, 0).toInstant(), "Second", "Detail")
        val mixed = "\n   \n${e2.line()}\n{\"at\":1}\n{\"title\":\"no-at\"}\n{\"at\":${e1.at.toEpochMilli()},\"title\":\"First\",\"body\":\"\"}\n"
        assertEquals(listOf(e1, e2), entriesOf(mixed))

        // museEntry ignores unknown extra keys and handles explicit JSON null body cleanly.
        val extra = museEntry("""{"title":"Walked","body":null,"delete":true,"id":7}""", allowed = true, now)
        assertEquals(JournalEntry(now.toInstant(), "Walked", null, byMuse = true), extra)

        // JournalBook buckets by local zone date across UTC midnight and handles unwritable directory safely.
        val utcEvening = ZonedDateTime.parse("2026-12-27T19:00:00Z").toInstant() // 2026-12-28 00:30 IST
        val zonedBook = JournalBook(folder.root.resolve("zoned"))
        val entry = JournalEntry(utcEvening, "Midnight IST")
        assertTrue(zonedBook.add(entry, zone))
        assertEquals(emptyList<JournalEntry>(), zonedBook.day(LocalDate.of(2026, 12, 27)))
        assertEquals(listOf(entry), zonedBook.day(LocalDate.of(2026, 12, 28)))

        val blocked = folder.newFile("not-a-dir")
        val unwritable = JournalBook(blocked)
        assertFalse(unwritable.add(entry, zone))
        assertEquals(emptyList<JournalEntry>(), unwritable.day(LocalDate.of(2026, 12, 28)))
    }

    @Test fun appendAfterTornTailKeepsTheNextEntry() {
        val book = JournalBook(folder.root)
        val day = now.toLocalDate()
        val file = folder.root.resolve("$day.jsonl")
        val torn = """{"at":12"""
        file.writeText(torn)
        val entry = JournalEntry(now.toInstant(), "A")
        assertTrue(book.add(entry, zone))
        assertTrue(file.readText().startsWith(torn))
        assertTrue(book.day(day) == listOf(entry))
    }

    @Test fun completeUnterminatedRecordAndIdenticalAddsSurviveReopening() {
        val day = now.toLocalDate()
        val entry = JournalEntry(now.toInstant(), "A")
        folder.root.resolve("$day.jsonl").writeText(entry.line())
        assertTrue(JournalBook(folder.root).add(entry, zone))
        assertTrue(JournalBook(folder.root).day(day) == listOf(entry, entry))
    }

    @Test fun corruptAndOversizedRowsCannotCrowdOutAValidSave() {
        val day = now.toLocalDate()
        val entry = JournalEntry(now.toInstant(), "A")
        val file = folder.root.resolve("$day.jsonl")
        file.bufferedWriter().use { out ->
            out.appendLine(entry.line())
            repeat(JOURNAL_PER_DAY - 3) { out.appendLine(entry.copy(title = " ").line()) }
            out.appendLine(entry.copy(title = "a".repeat(JOURNAL_TITLE_CHARS + 1)).line())
            out.appendLine(entry.copy(body = "b".repeat(JOURNAL_BODY_CHARS + 1)).line())
            out.appendLine(entry.copy(body = "c".repeat(100_000)).line())
        }
        val book = JournalBook(folder.root)
        val next = entry.copy(at = entry.at.plusSeconds(1))
        assertTrue(book.add(next, zone))
        assertTrue(book.day(day) == listOf(entry, next))
    }

    @Test fun fullYearEndPageDoesNotBlockLocalMidnight() {
        val book = JournalBook(folder.root)
        val midnight = LocalDate.of(2027, 1, 1).atStartOfDay(zone)
        val first = JournalEntry(midnight.toInstant(), "A")
        val last = first.copy(at = first.at.minusMillis(1))
        repeat(JOURNAL_PER_DAY) { assertTrue(book.add(last, zone)) }
        assertFalse(book.add(last, zone))
        assertTrue(book.add(first, zone))
        assertTrue(book.day(midnight.toLocalDate()) == listOf(first))
        assertEquals(JOURNAL_PER_DAY, book.day(midnight.toLocalDate().minusDays(1)).size)
    }

    @Test fun neverAcknowledgeAnOversizedEntryThatCannotBeReadBack() {
        val book = JournalBook(folder.root)
        val invalid = JournalEntry(now.toInstant(), "A", "b".repeat(JOURNAL_BODY_CHARS + 1))
        assertFalse(book.add(invalid, zone))
        assertTrue(book.day(now.toLocalDate()).isEmpty())
    }

    @Test fun duplicateRowsDoNotHideAnExistingRecordBeyondTheQuota() {
        val day = now.toLocalDate()
        val entry = JournalEntry(now.toInstant(), "A")
        val last = entry.copy(at = entry.at.plusSeconds(1))
        folder.root.resolve("$day.jsonl").writeText((entry.line() + "\n").repeat(JOURNAL_PER_DAY) + last.line())
        val book = JournalBook(folder.root)
        assertTrue(book.day(day).last() == last)
        assertFalse(book.add(entry, zone))
    }

    @Test fun trailingJunkCannotFillThePageOrBlockTheLastSave() {
        val day = now.toLocalDate()
        val entry = JournalEntry(now.toInstant(), "A")
        val row = entry.line()
        folder.root.resolve("$day.jsonl").bufferedWriter().use { out ->
            repeat(JOURNAL_PER_DAY - 1) { out.append("$row \t\r\n") }
            out.appendLine(row + row)
            out.appendLine(row + "\u0000")
            out.appendLine(row + "{")
            out.append("x".repeat(100_000))
        }
        val book = JournalBook(folder.root)
        val page = journalCard(day, book.day(day), zone)
        assertEquals(JOURNAL_PER_DAY - 1, page.entries.size)
        assertFalse(page.fullOn(day))
        assertTrue(book.add(entry, zone))
        val full = journalCard(day, book.day(day), zone)
        assertEquals(JOURNAL_PER_DAY, full.entries.size)
        assertTrue(full.fullOn(day))
        assertFalse(full.fullOn(day.plusDays(1)))
    }

    @Test fun shortLocalDayKeepsBothEdgesAndOrdersTheFullPage() {
        val local = ZoneId.of("America/New_York")
        val day = LocalDate.of(2026, 3, 8)
        val start = day.atStartOfDay(local).toInstant()
        val end = day.plusDays(1).atStartOfDay(local).toInstant()
        val book = JournalBook(folder.root)
        val first = JournalEntry(start, "A")
        val last = first.copy(at = end.minusMillis(1))
        assertTrue(book.add(last, local))
        repeat(JOURNAL_PER_DAY - 1) { assertTrue(book.add(first, local)) }
        assertTrue(book.add(first.copy(at = start.minusMillis(1)), local))
        assertTrue(book.add(first.copy(at = end), local))
        val page = journalCard(day, book.day(day), local)
        assertTrue(page.fullOn(day))
        assertEquals(JOURNAL_PER_DAY, page.entries.size)
        assertEquals(LocalTime.MIDNIGHT, page.entries.first().at)
        assertEquals(LocalTime.of(23, 59, 59, 999_000_000), page.entries.last().at)
        assertEquals(1, book.day(day.minusDays(1)).size)
        assertEquals(1, book.day(day.plusDays(1)).size)
    }
}
