package com.sh1vvy.companion.cards

import com.sh1vvy.companion.face.Form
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
        "answer" -> decodeAnswer()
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
            add(TodayCard.Event(row.optTime("at"), title, row.optTime("was")))
        }
    }
    return TodayCard(MUSE_SLOT, optDate("date") ?: now.toLocalDate(), events)
}

private fun JSONObject.decodeAlarm(now: ZonedDateTime): AlarmCard? {
    val time = optTime("at") ?: return null
    val explicitDate = optDate("date")
    val zoned = if (explicitDate != null) {
        explicitDate.atTime(time).atZone(now.zone).let {
            if (it.isAfter(now)) it else it.withLaterOffsetAtOverlap()
        }
    } else {
        nextOccurrence(time, now)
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
    val zoned = date.atTime(time).atZone(now.zone).let {
        if (it.isAfter(now)) it else it.withLaterOffsetAtOverlap()
    }
    return ReminderCard(MUSE_SLOT, title, zoned)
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
    val timings = optTimes("timings", MAX_MOVIE_TIMINGS)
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

private fun JSONObject.decodeAnswer(): AnswerCard? {
    val title = optText("title", TITLE_LIMIT) ?: return null
    fun JSONObject.whenAt(key: String) = optTime(key)?.let(AnswerCard.When::At) ?: optText(key, TITLE_LIMIT)?.let(AnswerCard.When::Words)
    return AnswerCard(
        MUSE_SLOT, title, optText("topic", TITLE_LIMIT), optText("note", DETAIL_LIMIT),
        optObjectRows("rows", MAX_ROWS) {
            val text = optText("text", TITLE_LIMIT) ?: return@optObjectRows null
            AnswerCard.Row(
                text, whenAt("at") ?: whenAt("label"), optTimes("times", MAX_ROW_TIMES), optText("note", TITLE_LIMIT),
                whenAt("was"), optBoolStrict("pick") ?: false,
            )
        },
        optObjectRows("facts", MAX_FACTS) {
            AnswerCard.Fact(optText("label", TITLE_LIMIT) ?: return@optObjectRows null, optText("value", TITLE_LIMIT) ?: return@optObjectRows null)
        },
        optText("look", TITLE_LIMIT)?.let { look -> Form.entries.firstOrNull { it.name.equals(look, ignoreCase = true) } },
    )
}

private fun JSONObject.optTimes(key: String, limit: Int): List<LocalTime> {
    val items = optJSONArray(key) ?: return emptyList()
    return buildList {
        for (i in 0 until items.length()) {
            if (size >= limit) break
            val value = if (items.isNull(i)) null else items.opt(i) as? String
            value?.trim()?.let { runCatching { LocalTime.parse(it) }.getOrNull() }?.let(::add)
        }
    }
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
    return cardText(raw, limit).ifEmpty { null }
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

private const val TITLE_LIMIT = 40
private const val DETAIL_LIMIT = 80
private const val TEXT_LIMIT = 160
private const val MAX_WEATHER_HOURS = 5
private const val MAX_TODAY_EVENTS = 16
private const val MAX_ROWS = 24
private const val MAX_ROW_TIMES = 12
private const val MAX_FACTS = 4
private const val MAX_DELIVERY_STEPS = 3
private const val MAX_MOVIE_TIMINGS = 12
private const val MAX_PLAYBACK_S = 86400
private val TEMP_RANGE = -100..70
