package com.sh1vvy.companion.cards

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

private val CLOCK_TIME = Regex("""(?:[01][0-9]|2[0-3]):[0-5][0-9]""")

/**
 * A reminder Muse asked to set, as `reminders.add` sends it (already checked in Python): a title and either a
 * local time, with an optional date, or minutes from now. Null for one that's already past or more than six days
 * off, which the card couldn't name without being mistaken for today.
 */
internal fun reminderFrom(json: String, now: ZonedDateTime): Reminder? = runCatching {
    with(JSONObject(json)) {
        val title = (opt("title") as? String)?.trim() ?: return@runCatching null
        val hasInMin = has("in_min")
        val hasAt = has("at")
        val hasDate = has("date")
        if (hasInMin == hasAt || (hasDate && !hasAt)) return@runCatching null
        val due = if (hasInMin) {
            val raw = opt("in_min")
            val mins = (raw as? Int) ?: (raw as? Long)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
                ?: return@runCatching null
            now.plusMinutes(mins.toLong()).truncatedTo(ChronoUnit.MINUTES)
        } else {
            val rawTime = opt("at") as? String ?: return@runCatching null
            if (!CLOCK_TIME.matches(rawTime)) return@runCatching null
            val time = LocalTime.parse(rawTime)
            if (hasDate) {
                val rawDate = opt("date") as? String ?: return@runCatching null
                if (rawDate.length != 10) return@runCatching null
                LocalDate.parse(rawDate).atTime(time).atZone(now.zone).let {
                    if (it.isAfter(now)) it else it.withLaterOffsetAtOverlap()
                }
            } else {
                nextOccurrence(time, now)
            }
        }
        Reminder(title, due.toInstant()).takeIf {
            title.isNotEmpty() && title.length <= REMINDER_CHARS && due.isAfter(now) &&
                !due.toLocalDate().isAfter(now.toLocalDate().plusDays(REMINDER_DAYS))
        }
    }
}.getOrNull()

/**
 * Next occurrence of [time] in [now]'s zone. Resolves fall-back overlaps to the upcoming offset,
 * and avoids carrying a DST spring-forward shift onto tomorrow's wall time once today's gap has passed.
 */
internal fun nextOccurrence(time: LocalTime, now: ZonedDateTime): ZonedDateTime {
    val today = now.toLocalDate()
    val local = today.atTime(time)
    val candidate = local.atZone(now.zone)
        .let { if (it.isAfter(now)) it else it.withLaterOffsetAtOverlap() }
    val gapPassed = candidate.toLocalDateTime() != local && !now.toLocalTime().isBefore(time)
    return if (candidate.isAfter(now) && !gapPassed) candidate
    else today.plusDays(1).atTime(time).atZone(now.zone)
}

/** What a tap on Keep asks the phone to remember, if anything: only Muse's reminder card, not yet kept or past. */
internal fun keptReminder(card: Card, action: CardAction, now: ZonedDateTime): Reminder? =
    (card as? ReminderCard)?.takeIf {
        action == CardAction.Keep && it.id == MUSE_SLOT && !it.kept && it.at.isAfter(now) && it.title.isNotBlank()
    }?.let { Reminder(it.title.trim(), it.at.toInstant()) }

/**
 * Sets the reminder Muse asked for, and shows it, kept, in Muse's card so shivvy sees it went in. Even during a
 * call, since that's usually when they asked.
 */
fun Context.museReminder(json: String, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
    val item = reminderFrom(json, now) ?: return false
    if (!addReminder(item)) return false
    Cards.show(ReminderCard(MUSE_SLOT, item.text, item.due.atZone(now.zone), kept = true))
    return true
}

/** Keeps Muse's reminder card as one of the phone's own, and shows it kept. */
internal fun Context.keep(card: Card, action: CardAction, now: ZonedDateTime = ZonedDateTime.now()): Boolean =
    Cards.keep(card, action, now, ::addReminder)

internal const val REMINDER_CHARS = 80
internal const val REMINDER_DAYS = 6L
/** Enough for a life, not enough for anyone to fill the phone with them. */
internal const val MAX_REMINDERS = 64
