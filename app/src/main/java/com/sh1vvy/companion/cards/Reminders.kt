package com.sh1vvy.companion.cards

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * A reminder Muse asked to set, as `reminders.add` sends it (already checked in Python): a title and either a
 * local time, with an optional date, or minutes from now. Null for one that's already past or more than six days
 * off, which the card couldn't name without being mistaken for today.
 */
internal fun reminderFrom(json: String, now: ZonedDateTime): Reminder? = runCatching {
    with(JSONObject(json)) {
        val title = getString("title").trim()
        val due = if (has("in_min")) {
            now.plusMinutes(getInt("in_min").toLong()).truncatedTo(ChronoUnit.MINUTES)
        } else {
            val time = LocalTime.parse(getString("at"))
            if (has("date")) LocalDate.parse(getString("date")).atTime(time).atZone(now.zone)
            else now.toLocalDate().atTime(time).atZone(now.zone).let { if (it.isAfter(now)) it else it.plusDays(1) }
        }
        Reminder(title, due.toInstant()).takeIf {
            title.isNotEmpty() && title.length <= REMINDER_CHARS && due.isAfter(now) &&
                !due.toLocalDate().isAfter(now.toLocalDate().plusDays(REMINDER_DAYS))
        }
    }
}.getOrNull()

/** What a tap on Keep asks the phone to remember, if anything: only Muse's reminder card, not yet kept or past. */
internal fun keptReminder(card: Card, action: CardAction, now: ZonedDateTime): Reminder? =
    (card as? ReminderCard)?.takeIf { action == CardAction.Keep && it.id == MUSE_SLOT && !it.kept && it.at.isAfter(now) }
        ?.let { Reminder(it.title.trim(), it.at.toInstant()) }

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
internal fun Context.keep(card: Card, action: CardAction, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
    val item = keptReminder(card, action, now) ?: return false
    if (addReminder(item)) Cards.show((card as ReminderCard).copy(kept = true))
    return true
}

internal const val REMINDER_CHARS = 80
internal const val REMINDER_DAYS = 6L
/** Enough for a life, not enough for anyone to fill the phone with them. */
internal const val MAX_REMINDERS = 64
