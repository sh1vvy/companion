package com.sh1vvy.companion.clocks

import java.time.LocalTime

/**
 * Everything a clock face shows, already in words: faces only arrange it. Nothing here is read back or stored.
 *
 * @param day the short weekday ("Sat"), shown in full ink
 * @param date the rest of the date ("27 Dec"), shown quieter
 * @param temp the temperature now ("24°"), or null when weather is hidden
 * @param sky a word or two about it ("clear"), read-only
 * @param next the next thing today ("12:30  Lunch with Ana"), or null
 * @param alarm the next alarm's time, shown only on the night face
 */
data class ClockMoment(
    val time: LocalTime,
    val h24: Boolean,
    val day: String,
    val date: String,
    val temp: String? = null,
    val sky: String? = null,
    val next: String? = null,
    val alarm: String? = null,
) {
    val hour: String get() = if (h24) time.hour.toString().padStart(2, '0') else twelve(time.hour).toString()
    val minute: String get() = time.minute.toString().padStart(2, '0')
    /** "AM" or "PM", or null on a 24-hour clock. */
    val meridiem: String? get() = if (h24) null else if (time.hour < 12) "AM" else "PM"
    val digits: String get() = "$hour:$minute"
}

internal fun twelve(hour: Int): Int = (hour % 12).let { if (it == 0) 12 else it }

/**
 * The time spelled for the word face, in two lines: the hour ("eleven") and the minutes ("fourteen", "oh five",
 * "o'clock"). On a 24-hour clock the hour is still said the way people say it aloud, on the twelve-hour dial.
 */
fun spelled(time: LocalTime): Pair<String, String> {
    val hour = number(twelve(time.hour))
    val m = time.minute
    val minutes = when {
        m == 0 -> "o’clock"
        m < 10 -> "oh " + number(m)
        else -> number(m)
    }
    return hour to minutes
}

private val ONES = listOf(
    "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
    "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
)
private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty")

internal fun number(n: Int): String {
    require(n in 0..59)
    if (n < 20) return ONES[n]
    val ones = n % 10
    return TENS[n / 10] + if (ones == 0) "" else "-" + ONES[ones]
}

/**
 * Standby rotation: the chosen clock fills the screen, then gives way to a few words with the same clock small in
 * the corner, then comes back. The clock is never off the screen.
 */
enum class Rotation { Clock, Words }

/** How long each part of the rotation lasts. Words are short; the clock is the resting state. */
const val ROTATION_CLOCK_S = 240
const val ROTATION_WORDS_S = 30

/**
 * Where the rotation is at [epochSecond], tied to the wall clock so it needs no timer state of its own, and the
 * seconds until it changes. With nothing to say, it stays on the clock.
 */
fun rotationAt(epochSecond: Long, hasWords: Boolean): Pair<Rotation, Int> {
    if (!hasWords) return Rotation.Clock to ROTATION_CLOCK_S
    val into = Math.floorMod(epochSecond, (ROTATION_CLOCK_S + ROTATION_WORDS_S).toLong()).toInt()
    return if (into < ROTATION_CLOCK_S) Rotation.Clock to ROTATION_CLOCK_S - into
    else Rotation.Words to ROTATION_CLOCK_S + ROTATION_WORDS_S - into
}
