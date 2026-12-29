package com.sh1vvy.companion.standby

import com.sh1vvy.companion.cards.CardPrefs
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

/** What the phone knows right now. Nothing here is made up: a missing alarm stays missing. */
data class Moment(
    val now: ZonedDateTime,
    val nextAlarm: ZonedDateTime? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean = false,
)

/** The single line under the clock. */
sealed interface Glance {
    data class LowBattery(val percent: Int) : Glance
    data class Alarm(val at: ZonedDateTime) : Glance
    data object Date : Glance
}

/** One thing at a time: a dying battery, then an alarm that's close, then the date. */
fun glanceFor(moment: Moment): Glance {
    val battery = moment.batteryPercent
    if (battery != null && battery <= LOW_BATTERY && !moment.charging) return Glance.LowBattery(battery)
    val alarm = moment.nextAlarm
    if (alarm != null && alarm.isAfter(moment.now) && Duration.between(moment.now, alarm) <= ALARM_SOON) {
        return Glance.Alarm(alarm)
    }
    return Glance.Date
}

/** What a tap means just now. */
enum class Tap { Wake, Talk, HangUp }

/**
 * The face is what you talk to: a tap on it starts a conversation, and another ends it. The rest of the
 * screen only wakes, so brushing past never cuts a call off. At night it has to be awake already, so a hand
 * reaching for the time in the dark doesn't start one.
 *
 * @param again right after a tap that started or ended a call, so a double tap doesn't undo itself
 */
fun tapMeans(inCall: Boolean, paired: Boolean, onFace: Boolean, night: Boolean, wasAwake: Boolean, again: Boolean, ringing: Boolean = false): Tap = when {
    again -> Tap.Wake
    // Declining has its own button. A hand brushing past must never turn Muse away.
    ringing -> if (onFace) Tap.Talk else Tap.Wake
    inCall -> if (onFace) Tap.HangUp else Tap.Wake
    paired && onFace && (!night || wasAwake) -> Tap.Talk
    else -> Tap.Wake
}

/** What a long press on standby means just now. */
enum class Hold { None, Decline, Customize, Connect, HangUp, Miss }

/**
 * Long-pressing a card (or off-face when the deck is empty) opens Customize; otherwise it opens pairing.
 * During a call, only holding the face ends it; overlays swallow holds so nothing fires underneath.
 */
fun holdMeans(
    inCall: Boolean,
    onFace: Boolean,
    cardShowing: Boolean,
    deckEmpty: Boolean,
    ringing: Boolean = false,
    overlayOpen: Boolean = false,
    again: Boolean = false,
): Hold = when {
    overlayOpen -> Hold.None
    ringing -> if (!onFace && !again) Hold.Decline else Hold.None
    inCall -> if (onFace) { if (again) Hold.None else Hold.HangUp } else Hold.Miss
    cardShowing || (deckEmpty && !onFace) -> Hold.Customize
    else -> Hold.Connect
}

internal const val DOUBLE_TAP_MS = 600L

/** Keeps rapid repeat taps or holds from undoing a call transition that just happened. */
internal class GestureCooldown(private val windowMs: Long = DOUBLE_TAP_MS) {
    private var lastTurnAt = -windowMs

    fun cooling(nowMs: Long): Boolean {
        val elapsed = nowMs - lastTurnAt
        return elapsed in 0 until windowMs
    }

    fun mark(nowMs: Long) {
        lastTurnAt = nowMs
    }
}

private val SleepFrom: LocalTime = LocalTime.of(22, 30)
private val SleepUntil: LocalTime = LocalTime.of(5, 0)

/** Wind-down at 10:30pm, up at 5am. */
fun isNight(time: LocalTime, from: LocalTime = SleepFrom): Boolean = time >= from || time < SleepUntil

/** Night as Customize has it: from the chosen bedtime until five, and never with wind down off. */
fun isNight(time: LocalTime, prefs: CardPrefs): Boolean = prefs.windDown && isNight(time, prefs.bedtime)

/**
 * Where everything sits this minute, -1 to 1 on each axis. The two periods share no common factor,
 * so the path takes about 55 hours to repeat and no edge rests in one place.
 */
fun driftAt(epochMinute: Long): Pair<Float, Float> = Pair(
    sin(2 * PI * (epochMinute % 47) / 47).toFloat(),
    sin(2 * PI * (epochMinute % 71) / 71).toFloat(),
)

/**
 * How big the sideways home is this minute, 1 down to [SMALLEST]. The digits' strokes are wider than the drift, and
 * drifting further would push the clock off centre, so it breathes in and out about its middle instead. A third
 * period, prime like the other two.
 */
fun zoomAt(epochMinute: Long): Float =
    1f - (1f - SMALLEST) * (.5f + .5f * sin(2 * PI * (epochMinute % 97) / 97).toFloat())

internal const val SMALLEST = .88f

/** The light comes from the left at 6am, above at noon and the right at 6pm, then swings back overnight. */
fun lightAngleAt(time: LocalTime): Float {
    val day = time.toSecondOfDay() / 86_400.0
    return (-PI / 2 - Math.toRadians(58.0) * sin(2 * PI * day)).toFloat()
}

/** Screen brightness (0 to 1) for a room this bright. Eyes and light sensors are both logarithmic. */
fun brightnessFor(lux: Float, night: Boolean, awake: Boolean): Float {
    val room = (log10(lux.coerceAtLeast(0f) + 1f) / 4f).coerceIn(0f, 1f)
    val base = 0.02f + 0.68f * room * room
    val resting = if (night) base.coerceAtMost(0.06f) else base
    return if (awake) (resting + if (night) 0.06f else 0.18f).coerceAtMost(1f) else resting
}

private const val LOW_BATTERY = 15
private val ALARM_SOON: Duration = Duration.ofHours(12)
