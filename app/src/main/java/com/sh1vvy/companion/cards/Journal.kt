package com.sh1vvy.companion.cards

import android.content.Context
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.Reader
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * One thing written down. Kept only on this phone, in the app's private no-backup storage, a file per day.
 * Never logged, never sent anywhere, and nothing here can read entries back to Muse.
 */
data class JournalEntry(val at: Instant, val title: String, val body: String? = null, val byMuse: Boolean = false)

/**
 * Today's page of the journal. [evening] asks the problem-journal question (chosen in Customize). On Muse's slot
 * it holds only the entry just added, to show it went in.
 */
data class JournalCard(
    override val id: String,
    val day: LocalDate,
    val entries: List<Line>,
    val evening: Boolean = false,
) : Card {
    override val kind get() = CardKind.Journal
    data class Line(val at: LocalTime, val title: String, val body: String? = null)
}

/** Tidies what was typed or said: trimmed, inner blank runs kept short, within the limits. Null if nothing's left. */
internal fun journalEntry(title: String, body: String?, at: Instant, byMuse: Boolean = false): JournalEntry? {
    val t = title.trim().replace(Regex("\\s+"), " ")
    val b = body?.trim()?.replace(Regex("[ \\t]+"), " ")?.replace(Regex("\\n{3,}"), "\n\n")?.takeIf { it.isNotEmpty() }
    if (t.isEmpty() || t.length > JOURNAL_TITLE_CHARS || (b != null && b.length > JOURNAL_BODY_CHARS)) return null
    if (!t.all { !it.isISOControl() } || b?.all { it == '\n' || !it.isISOControl() } == false) return null
    return JournalEntry(at, t, b, byMuse)
}

internal fun JournalEntry.line(): String = JSONObject()
    .put("at", at.toEpochMilli()).put("title", title).apply { body?.let { put("body", it) } }
    .apply { if (byMuse) put("muse", true) }.toString()

private fun storedEntry(raw: String): JournalEntry? = runCatching {
    // JSONObject alone accepts a valid prefix, letting a corrupt row consume a slot.
    if ('\u0000' in raw) return null // Some tokenizers treat NUL as end of input.
    val tokens = JSONTokener(raw.trimEnd(' ', '\t'))
    val json = JSONObject(tokens)
    if (tokens.more()) return null
    val millis = json.opt("at")
    if (millis !is Long && millis !is Int) return null
    val title = json.opt("title") as? String ?: return null
    val body = if (json.isNull("body")) null else json.opt("body") as? String ?: return null
    journalEntry(title, body, Instant.ofEpochMilli(json.getLong("at")), json.optBoolean("muse"))
}.getOrNull()

private data class Page(val entries: List<JournalEntry>, val needsNewline: Boolean)

/** Drain oversized rows without buffering their tails. Keep even a torn last row separate from the next save. */
private fun Reader.readPage(): Page {
    val entries = mutableListOf<JournalEntry>()
    val line = StringBuilder()
    while (true) {
        val c = read()
        if (c == -1 || c == '\n'.code || c == '\r'.code) {
            if (line.length in 1..MAX_LINE_CHARS) storedEntry(line.toString())?.let(entries::add)
            if (c == -1) break
            line.clear()
        } else if (line.length <= MAX_LINE_CHARS) {
            line.append(c.toChar())
        }
    }
    return Page(entries.sortedBy { it.at }, line.isNotEmpty())
}

internal fun entriesOf(text: String): List<JournalEntry> = text.reader().readPage().entries

/**
 * The journal on disk: one JSON line per entry, one file per local day. Add-only from everywhere, including the
 * screen; reading back is for this phone's own card only.
 */
class JournalBook(private val dir: File) {
    private fun file(day: LocalDate) = File(dir, "$day.jsonl")

    private fun File.page() = if (exists()) bufferedReader().use { it.readPage() } else Page(emptyList(), false)

    @Synchronized fun day(day: LocalDate): List<JournalEntry> =
        runCatching { file(day).page().entries }.getOrNull().orEmpty()

    /** Saves [entry] on its own day, unless that day is full. True once it's on disk. */
    @Synchronized fun add(entry: JournalEntry, zone: ZoneId): Boolean {
        val valid = journalEntry(entry.title, entry.body, entry.at, entry.byMuse) ?: return false
        val date = entry.at.atZone(zone).toLocalDate()
        return runCatching {
            if (!dir.isDirectory && !dir.mkdirs()) return false
            val file = file(date)
            val page = file.page()
            if (page.entries.size >= JOURNAL_PER_DAY) return false
            val separator = if (page.needsNewline) "\n" else ""
            file.appendText(separator + valid.line() + "\n")
            true
        }.getOrDefault(false)
    }
}

internal val Context.journal get() = JournalBook(File(noBackupFilesDir, "journal"))

/** Saves an entry written on the screen, and refreshes the card. */
fun Context.writeJournal(title: String, body: String?, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
    val entry = journalEntry(title, body, now.toInstant()) ?: return false
    return journal.add(entry, now.zone).also { if (it) cardsChanged() }
}

/**
 * Adds the entry Muse was asked to add (`journal.add`, already checked in Python), only while shivvy allows it in
 * Customize. Nothing is returned but whether it went in; it shows, alone, in Muse's card so they see it did.
 */
fun Context.museJournal(json: String, allowed: Boolean, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
    val entry = museEntry(json, allowed, now) ?: return false
    if (!journal.add(entry, now.zone)) return false
    cardsChanged()
    Cards.show(JournalCard(MUSE_SLOT, now.toLocalDate(), listOf(entry.cardLine(now.zone))))
    return true
}

/** The entry `journal.add` asks for, or null if Muse isn't allowed or it doesn't read. Only title and body count. */
internal fun museEntry(json: String, allowed: Boolean, now: ZonedDateTime): JournalEntry? {
    if (!allowed) return null
    return runCatching {
        with(JSONObject(json)) { journalEntry(getString("title"), optString("body").takeIf { has("body") }, now.toInstant(), byMuse = true) }
    }.getOrNull()
}

internal fun JournalEntry.cardLine(zone: ZoneId) = JournalCard.Line(
    at.atZone(zone).toLocalTime(), cardText(title, JOURNAL_TITLE_CHARS),
    // Only the first line belongs in the preview. Leave the saved entry intact.
    body?.takeWhile { it !in "\r\n\u0085\u2028\u2029" }?.let { cardText(it, JOURNAL_BODY_CHARS) }?.ifEmpty { null },
)

internal fun journalCard(day: LocalDate, entries: List<JournalEntry>, zone: ZoneId) =
    JournalCard(JOURNAL_CARD, day, entries.map { it.cardLine(zone) })

/** The evening question is asked from [EVENING_FROM] until night begins, only if chosen. */
fun inEvening(now: ZonedDateTime): Boolean = now.toLocalTime().let { it >= EVENING_FROM && it < EVENING_UNTIL }

/** The phone's journal card, asking its evening question when that's on and it's that time. */
fun withEvening(cards: List<Card>, prefs: CardPrefs, now: ZonedDateTime): List<Card> {
    if (!prefs.eveningPrompt || !inEvening(now)) return cards
    return cards.map { if (it is JournalCard && it.id == JOURNAL_CARD) it.copy(evening = true) else it }
}

/** Whether the journal should come forward by itself now: once an evening, only if chosen, never mid-call. */
fun eveningPromptDue(now: ZonedDateTime, prefs: CardPrefs, askedOn: LocalDate?, engaged: Boolean): Boolean =
    prefs.eveningPrompt && !engaged && inEvening(now) && askedOn != now.toLocalDate() && CardKind.Journal in prefs.shown

const val JOURNAL_CARD = "phone-journal"
internal const val JOURNAL_TITLE_CHARS = 80
internal const val JOURNAL_BODY_CHARS = 1000
/** Plenty for a day; enough that nobody can fill the phone with them. */
internal const val JOURNAL_PER_DAY = 40
val EVENING_FROM: LocalTime = LocalTime.of(22, 0)
/** Night, when the screen settles to its dim face. */
val EVENING_UNTIL: LocalTime = LocalTime.of(22, 30)

// Even escaping every UTF-16 unit as \uXXXX leaves room for the fields and timestamp.
private const val MAX_LINE_CHARS = 6 * (JOURNAL_TITLE_CHARS + JOURNAL_BODY_CHARS) + 128
