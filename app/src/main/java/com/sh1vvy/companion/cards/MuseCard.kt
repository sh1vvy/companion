package com.sh1vvy.companion.cards

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

// One transient slot, separate from local cards and their actions.
internal const val MUSE_SLOT = "muse-push"

data class Push(val title: String, val text: String) : Card {
    override val id get() = MUSE_SLOT
    override val kind get() = CardKind.Generic
}

/** The Python registry validates the wire format before it crosses the bridge. */
internal fun museCard(json: String, now: ZonedDateTime = ZonedDateTime.now()): Card = with(JSONObject(json)) {
    fun date() = if (has("date")) LocalDate.parse(getString("date")) else now.toLocalDate()
    fun at() = date().atTime(LocalTime.parse(getString("at"))).atZone(now.zone)
    fun <T> rows(key: String, read: JSONObject.() -> T): List<T> {
        val items = optJSONArray(key) ?: return emptyList()
        return List(items.length()) { items.getJSONObject(it).read() }
    }
    when (getString("component")) {
        "weather" -> WeatherCard(
            MUSE_SLOT, getString("city"), getInt("now_c"), getString("summary"),
            opt("high_c") as? Int, opt("low_c") as? Int,
            rows("hours") { WeatherCard.Hour(LocalTime.parse(getString("at")), getInt("c")) },
        )
        "today" -> TodayCard(MUSE_SLOT, date(), rows("events") {
            TodayCard.Event(if (has("at")) LocalTime.parse(getString("at")) else null, getString("title"))
        })
        "alarm" -> AlarmCard(MUSE_SLOT, at().let {
            if (!has("date") && !it.isAfter(now)) it.plusDays(1) else it
        }, opt("repeats") as? String)
        "playback" -> PlaybackCard(
            MUSE_SLOT, getString("title"), getString("artist"), getInt("length_s"), getInt("position_s"),
            now.toInstant().toEpochMilli(), getBoolean("playing"), optString("service", "Playback"),
        )
        "reminder" -> ReminderCard(MUSE_SLOT, getString("title"), at())
        "delivery" -> DeliveryCard(MUSE_SLOT, getString("title"), opt("detail") as? String, rows("steps") {
            DeliveryCard.Step(getString("when"), getString("what"), optBoolean("done", true))
        })
        "movie" -> MovieCard(
            MUSE_SLOT,
            getString("title"),
            opt("cinema") as? String,
            (opt("date") as? String)?.let(LocalDate::parse),
            optJSONArray("timings")?.let { items -> List(items.length()) { LocalTime.parse(items.getString(it)) } }
                ?: emptyList(),
            opt("format") as? String,
            opt("seats") as? String,
            opt("screen") as? String,
        )
        "generic" -> Push(optString("title"), getString("text"))
        else -> error("Unknown card component")
    }
}
