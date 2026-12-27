package com.sh1vvy.companion.cards

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

internal data class Brief(
    val evening: Boolean,
    val day: LocalDate,
    val rows: List<Pair<Glyph, String>>,
) : Card {
    override val id = "brief-$evening-$day"
    override val kind = CardKind.Generic
    val label get() = if (evening) "Wind down" else "Morning brief"
    val line get() = rows.firstOrNull()?.second
}

internal val dawn: LocalTime = LocalTime.of(5, 0)

internal fun scheduled(now: LocalTime, prefs: CardPrefs): Boolean =
    prefs.windDown && now.withSecond(0).withNano(0) in listOf(prefs.bedtime, dawn)

/** Before dawn the upcoming day is already today. Never carry yesterday's agenda across midnight. */
internal fun briefFor(
    now: ZonedDateTime, prefs: CardPrefs, cards: List<Card>, alarm: ZonedDateTime?, h24: Boolean,
): Brief? {
    val time = now.toLocalTime()
    if (!prefs.windDown || (time >= dawn.plusHours(1) && time < prefs.bedtime)) return null
    val evening = time < dawn || time >= prefs.bedtime
    val day = if (time >= prefs.bedtime) now.toLocalDate().plusDays(1) else now.toLocalDate()
    val visible = deckOf(cards, prefs)
    val weather = visible.filterIsInstance<WeatherCard>().firstOrNull { it.id == WEATHER_CARD }
    val event = visible.filterIsInstance<TodayCard>().firstOrNull { it.day == day && prefs.privateBriefs }
        ?.events?.firstOrNull { it.at == null || day > now.toLocalDate() || it.at >= time }
    val reminder = visible.filterIsInstance<ReminderCard>().filter {
        prefs.privateBriefs && !it.done && it.at.withZoneSameInstant(now.zone).toLocalDate() <= day
    }.minByOrNull { it.at }
    val wake = alarm?.withZoneSameInstant(now.zone)?.takeIf {
        prefs.showAlarm && CardKind.Alarm in prefs.shown && it > now && it.toLocalDate() == day
    }
    val rows = buildList {
        if (evening && wake != null) add(Glyph.Alarm to "Alarm at ${spokenTime(wake.toLocalTime(), h24)}")
        if (!evening && weather != null) {
            add(Glyph.Sun to listOf(weather.place, "${weather.nowC}°", weather.summary).filter { it.isNotBlank() }.joinToString(" · "))
        }
        if (event != null) {
            val whenText = event.at?.let { spokenTime(it, h24) } ?: "All day"
            add(Glyph.Calendar to "$whenText · ${event.title}")
        }
        if (evening && weather != null) weather.dailyHighs[day]?.let {
            add(Glyph.Sun to "${weather.place} · High of $it°")
        }
        if (!evening && reminder != null) {
            val due = reminder.at.withZoneSameInstant(now.zone)
            val whenText = if (due < now) "Overdue" else spokenTime(due.toLocalTime(), h24)
            add(Glyph.Bell to "$whenText · ${reminder.title}")
        }
    }
    return Brief(evening, day, rows)
}
