package com.sh1vvy.companion.cards

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A time as said aloud: "10 am", "5:30 pm", or "17:30". [tight] drops the space, for narrow columns ("9am").
 */
fun spokenTime(t: LocalTime, h24: Boolean, tight: Boolean = false): String {
    if (h24) return String.format(Locale.ROOT, "%02d:%02d", t.hour, t.minute)
    val hour = (t.hour + 11) % 12 + 1
    val half = if (t.hour < 12) "am" else "pm"
    val clock = if (t.minute == 0) "$hour" else String.format(Locale.ROOT, "%d:%02d", hour, t.minute)
    return if (tight) clock + half else "$clock $half"
}

/** The digits of a big clock and the half of the day to set beside them: "5:00" and "am", or "05:00" and null. */
fun bigTime(t: LocalTime, h24: Boolean): Pair<String, String?> =
    if (h24) spokenTime(t, true) to null
    else String.format(Locale.ROOT, "%d:%02d", (t.hour + 11) % 12 + 1, t.minute) to (if (t.hour < 12) "am" else "pm")

/** "Today", "Tomorrow" or the weekday, for anything in the coming week. */
fun dayWord(day: LocalDate, today: LocalDate, todayWord: String, tomorrowWord: String, locale: Locale): String = when (day) {
    today -> todayWord
    today.plusDays(1) -> tomorrowWord
    else -> day.format(DateTimeFormatter.ofPattern("EEEE", locale))
}

/** "Sunday, 27 Dec" */
fun cardDate(day: LocalDate, locale: Locale): String = day.format(DateTimeFormatter.ofPattern("EEEE, d MMM", locale))

/** "Today", "Tomorrow", or "Tue, 29 Dec" for compact ticket headers. */
fun shortDate(day: LocalDate, today: LocalDate, todayWord: String, tomorrowWord: String, locale: Locale): String = when (day) {
    today -> todayWord
    today.plusDays(1) -> tomorrowWord
    else -> day.format(DateTimeFormatter.ofPattern("EEE, d MMM", locale))
}

// Keep joiners and variation selectors used by emoji and scripts. Drop directional overrides
// and isolates so a field cannot reorder the time or another field on a shared line.
private val directionControls = Regex("[\u202A-\u202E\u2066-\u2069]")
private val breaks = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]+")

internal fun cardText(raw: String, limit: Int = 200): String =
    clipText(raw.replace(directionControls, "").replace(breaks, " ").trim(), limit)

internal fun clipText(text: String, limit: Int): String {
    if (text.length <= limit) return text
    val trimmed = text.trim()
    if (trimmed.length <= limit) return trimmed
    val end = limit - 1
    val cut = trimmed.substring(0, if (end > 0 && trimmed[end - 1].isHighSurrogate()) end - 1 else end)
    val space = cut.lastIndexOf(' ')
    val chosen = if (space >= limit * 3 / 5) cut.substring(0, space) else cut
    val clean = chosen.trimEnd(' ', ',', ';', ':', '-').ifEmpty { cut }
    return "$clean…"
}
