package com.sh1vvy.companion.cards

import android.content.Context
import androidx.annotation.StringRes
import com.sh1vvy.companion.R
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
    @get:StringRes val labelRes get() = if (evening) R.string.brief_evening_label else R.string.brief_morning_label
    @get:StringRes val titleRes get() = if (evening) R.string.brief_evening_title else R.string.brief_morning_title
    val line get() = rows.firstOrNull()?.second
}

internal class BriefWords(
    val alarmAt: (String) -> String,
    val allDay: String,
    val highOf: (String, Int) -> String,
    val overdue: String,
)

internal fun Context.briefWords() = BriefWords(
    alarmAt = { getString(R.string.brief_alarm, it) },
    allDay = getString(R.string.today_all_day),
    highOf = { place, temp -> getString(R.string.brief_high, place, temp) },
    overdue = getString(R.string.brief_overdue),
)

internal val dawn: LocalTime = LocalTime.of(5, 0)

internal fun scheduled(now: LocalTime, prefs: CardPrefs): Boolean =
    prefs.windDown && now.withSecond(0).withNano(0) in listOf(prefs.bedtime, dawn)

/** Before dawn the upcoming day is already today. Never carry yesterday's agenda across midnight. */
internal fun briefFor(
    now: ZonedDateTime, prefs: CardPrefs, cards: List<Card>, alarm: ZonedDateTime?, h24: Boolean, words: BriefWords,
): Brief? {
    val time = now.toLocalTime()
    if (!prefs.windDown || (time >= dawn.plusHours(1) && time < prefs.bedtime)) return null
    val evening = time < dawn || time >= prefs.bedtime
    val day = if (time >= prefs.bedtime) now.toLocalDate().plusDays(1) else now.toLocalDate()
    val dayStart = day.atStartOfDay(now.zone)
    val dayEnd = day.plusDays(1).atStartOfDay(now.zone)
    val visible = deckOf(cards, prefs)
    val weather = visible.filterIsInstance<WeatherCard>().firstOrNull { it.id == WEATHER_CARD }
    val event = visible.filterIsInstance<TodayCard>().firstOrNull { it.day == day && prefs.privateBriefs }
        ?.events?.firstOrNull { it.at == null || day > now.toLocalDate() || it.at >= time }
    val reminder = visible.filterIsInstance<ReminderCard>().filter {
        prefs.privateBriefs && !it.done && it.at.isBefore(dayEnd)
    }.minByOrNull { it.at }
    val wake = alarm?.takeIf {
        prefs.showAlarm && CardKind.Alarm in prefs.shown && it.isAfter(now) && !it.isBefore(dayStart) && it.isBefore(dayEnd)
    }?.withZoneSameInstant(now.zone)
    val rows = buildList {
        if (evening && wake != null) add(Glyph.Alarm to words.alarmAt(spokenTime(wake.toLocalTime(), h24)))
        if (!evening && weather != null) {
            add(Glyph.Sun to listOf(weather.place, "${weather.nowC}°", weather.summary).filter { it.isNotBlank() }.joinToString(" · "))
        }
        if (event != null) {
            val whenText = event.at?.let { spokenTime(it, h24) } ?: words.allDay
            add(Glyph.Calendar to "$whenText · ${event.title}")
        }
        if (evening && weather != null) weather.dailyHighs[day]?.let {
            add(Glyph.Sun to words.highOf(weather.place, it))
        }
        if (!evening && reminder != null) {
            val whenText = if (reminder.at.isBefore(now)) words.overdue
            else spokenTime(reminder.at.withZoneSameInstant(now.zone).toLocalTime(), h24)
            add(Glyph.Bell to "$whenText · ${reminder.title}")
        }
    }
    return Brief(evening, day, rows)
}
