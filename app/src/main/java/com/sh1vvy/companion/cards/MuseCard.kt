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

/**
 * Decodes a Muse card payload into a display-only [Card].
 * The Python bridge validates security boundaries before JSON crosses over; this decoder also caps
 * oversized text/lists and falls back gracefully to [Push] for unknown components or partial payloads.
 */
internal fun museCard(json: String, now: ZonedDateTime = ZonedDateTime.now(), defaultPlayback: String): Card = with(JSONObject(json)) {
    val component = optText("component", TITLE_LIMIT)?.lowercase() ?: "generic"
    val decoded: Card? = when (component) {
        "weather" -> decodeWeather()
        "today" -> decodeToday(now)
        "alarm" -> decodeAlarm(now)
        "playback" -> decodePlayback(now, defaultPlayback)
        "reminder" -> decodeReminder(now)
        "delivery" -> decodeDelivery()
        "movie" -> decodeMovie()
        "generic" -> optText("text", TEXT_LIMIT)?.let { Push(optText("title", TITLE_LIMIT).orEmpty(), it) }
        else -> null
    }
    decoded ?: fallbackPush(component) ?: error("Unrenderable card payload")
}

private fun JSONObject.decodeWeather(): WeatherCard? {
    val city = optText("city", TITLE_LIMIT) ?: return null
    val nowC = optIntStrict("now_c")?.takeIf { it in TEMP_RANGE } ?: return null
    val summary = optText("summary", TITLE_LIMIT) ?: return null
    val hours = optObjectRows("hours", MAX_WEATHER_HOURS) {
        val at = optTime("at") ?: return@optObjectRows null
        val c = optIntStrict("c")?.takeIf { it in TEMP_RANGE } ?: return@optObjectRows null
        WeatherCard.Hour(at, c)
    }
    return WeatherCard(
        MUSE_SLOT, city, nowC, summary,
        optIntStrict("high_c")?.takeIf { it in TEMP_RANGE },
        optIntStrict("low_c")?.takeIf { it in TEMP_RANGE },
        hours,
    )
}

private fun JSONObject.decodeToday(now: ZonedDateTime): TodayCard? {
    val raw = optJSONArray("events") ?: return null
    val events = buildList {
        for (i in 0 until raw.length()) {
            if (size >= MAX_TODAY_EVENTS) break
            val row = raw.optJSONObject(i) ?: continue
            val title = row.optText("title", TITLE_LIMIT) ?: continue
            add(TodayCard.Event(row.optTime("at"), title))
        }
    }
    return TodayCard(MUSE_SLOT, optDate("date") ?: now.toLocalDate(), events)
}

private fun JSONObject.decodeAlarm(now: ZonedDateTime): AlarmCard? {
    val time = optTime("at") ?: return null
    val explicitDate = optDate("date")
    val zoned = (explicitDate ?: now.toLocalDate()).atTime(time).atZone(now.zone).let {
        if (explicitDate == null && !it.isAfter(now)) it.plusDays(1) else it
    }
    return AlarmCard(MUSE_SLOT, zoned, optText("repeats", TITLE_LIMIT))
}

private fun JSONObject.decodePlayback(now: ZonedDateTime, defaultService: String): PlaybackCard? {
    val title = optText("title", TITLE_LIMIT) ?: return null
    val artist = optText("artist", TITLE_LIMIT) ?: return null
    val length = optIntStrict("length_s")?.takeIf { it in 1..MAX_PLAYBACK_S } ?: return null
    val position = optIntStrict("position_s")?.coerceIn(0, length) ?: return null
    val playing = optBoolStrict("playing") ?: return null
    return PlaybackCard(
        MUSE_SLOT, title, artist, length, position,
        now.toInstant().toEpochMilli(), playing, optText("service", TITLE_LIMIT) ?: defaultService,
    )
}

private fun JSONObject.decodeReminder(now: ZonedDateTime): ReminderCard? {
    val title = optText("title", TITLE_LIMIT) ?: return null
    val time = optTime("at") ?: return null
    val date = optDate("date") ?: now.toLocalDate()
    return ReminderCard(MUSE_SLOT, title, date.atTime(time).atZone(now.zone))
}

private fun JSONObject.decodeDelivery(): DeliveryCard? {
    val title = optText("title", TITLE_LIMIT) ?: return null
    val steps = optObjectRows("steps", MAX_DELIVERY_STEPS) {
        val `when` = optText("when", TITLE_LIMIT) ?: return@optObjectRows null
        val what = optText("what", TITLE_LIMIT) ?: return@optObjectRows null
        DeliveryCard.Step(`when`, what, optBoolStrict("done") ?: true)
    }
    return DeliveryCard(MUSE_SLOT, title, optText("detail", DETAIL_LIMIT), steps)
}

private fun JSONObject.decodeMovie(): MovieCard? {
    val title = optText("title", TITLE_LIMIT) ?: return null
    val timings = optJSONArray("timings")?.let { items ->
        buildList {
            for (i in 0 until items.length()) {
                if (size >= MAX_MOVIE_TIMINGS) break
                val value = if (items.isNull(i)) null else items.opt(i) as? String
                value?.trim()?.let { runCatching { LocalTime.parse(it) }.getOrNull() }?.let(::add)
            }
        }
    } ?: emptyList()
    return MovieCard(
        MUSE_SLOT,
        title,
        optText("cinema", TITLE_LIMIT),
        optDate("date"),
        timings,
        optText("format", TITLE_LIMIT),
        optText("seats", TITLE_LIMIT),
        optText("screen", TITLE_LIMIT),
    )
}

private fun JSONObject.fallbackPush(component: String): Push? {
    val rawTitle = listOf("title", "heading", "name").firstNotNullOfOrNull { optText(it, TITLE_LIMIT) }
    val rawBody = listOf("text", "detail", "summary", "message", "body", "subtitle")
        .firstNotNullOfOrNull { optText(it, TEXT_LIMIT) }
    val label = component.takeIf { it != "generic" }
        ?.replace('_', ' ')?.replace('-', ' ')?.trim()
        ?.replaceFirstChar { it.uppercaseChar() }
        ?.let { clipText(it, TITLE_LIMIT) }
    val body = rawBody ?: rawTitle ?: return null
    val title = when {
        rawBody != null && rawTitle != null -> rawTitle
        label != null && !label.equals(body, ignoreCase = true) -> label
        else -> ""
    }
    return Push(title, body)
}

private fun JSONObject.optText(key: String, limit: Int): String? {
    if (!has(key) || isNull(key)) return null
    val raw = opt(key) as? String ?: return null
    val sanitized = raw.replace(Regex("[\\r\\n\\t]+"), " ").trim()
    if (sanitized.isEmpty()) return null
    return clipText(if (raw == sanitized) raw else sanitized, limit)
}

private fun JSONObject.optIntStrict(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    val value = opt(key)
    return if (value is Number) value.toInt().takeIf { value.toDouble() == it.toDouble() } else null
}

private fun JSONObject.optBoolStrict(key: String): Boolean? {
    if (!has(key) || isNull(key)) return null
    return opt(key) as? Boolean
}

private fun JSONObject.optDate(key: String): LocalDate? =
    optText(key, 10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

private fun JSONObject.optTime(key: String): LocalTime? =
    optText(key, 5)?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

private fun <T> JSONObject.optObjectRows(key: String, limit: Int, read: JSONObject.() -> T?): List<T> {
    val items = optJSONArray(key) ?: return emptyList()
    return buildList {
        for (i in 0 until items.length()) {
            if (size >= limit) break
            items.optJSONObject(i)?.read()?.let(::add)
        }
    }
}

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

private const val TITLE_LIMIT = 40
private const val DETAIL_LIMIT = 80
private const val TEXT_LIMIT = 160
private const val MAX_WEATHER_HOURS = 5
private const val MAX_TODAY_EVENTS = 3
private const val MAX_DELIVERY_STEPS = 3
private const val MAX_MOVIE_TIMINGS = 4
private const val MAX_PLAYBACK_S = 86400
private val TEMP_RANGE = -100..70
