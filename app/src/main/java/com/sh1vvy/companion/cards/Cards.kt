package com.sh1vvy.companion.cards

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.provider.AlarmClock
import android.provider.CalendarContract.Instances
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*

// Identity matters even when Muse repeats exactly the same card.
class Presentation(val card: Card)

/** How long a page of a long list stays up before it turns. */
const val PAGE_MS = 7_000L

/** Time enough for every page of [card] at its longest, three lines to a page, and a look back at the first. */
internal fun readingMs(card: Card): Long {
    val lines = when (card) {
        is AnswerCard -> card.rows.sumOf { (it.times.size + 3).coerceAtLeast(4) / 4 }
        is TodayCard -> card.events.size
        is MovieCard -> (card.timings.size + 3) / 4 * 3
        else -> 0
    }
    // Two events to a page, in a day.
    val pages = if (card is TodayCard) (lines + 1) / 2 else (lines + 2) / 3
    return (pages + 1) * PAGE_MS
}

object Cards {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val current = MutableStateFlow<Presentation?>(null)
    val pushed = current.asStateFlow()
    private var expiry: Job? = null

    @Synchronized fun show(card: Card) {
        expiry?.cancel()
        val update = Presentation(card)
        current.value = update
        expiry = scope.launch {
            delay(maxOf(30_000L, readingMs(card)))
            expire(update)
        }
    }

    // A late timer must not dismiss the next presentation, even if its content is identical.
    @Synchronized internal fun expire(update: Presentation) {
        current.compareAndSet(update, null)
    }

    // The old Keep button can still be tapped during the fade or before a replacement redraws.
    @Synchronized internal fun keep(
        card: Card, action: CardAction, now: ZonedDateTime, save: (Reminder) -> Boolean,
    ): Boolean {
        val item = keptReminder(card, action, now) ?: return false
        if (current.value?.card == card && save(item)) show((card as ReminderCard).copy(kept = true))
        return true
    }

    @Synchronized fun clear() {
        expiry?.cancel()
        current.value = null
    }
}

data class AgendaItem(val title: String, val start: Instant, val allDay: Boolean)
data class Reminder(val text: String, val due: Instant)
data class CardData(
    val today: LocalDate,
    val events: List<AgendaItem>?,
    val weather: Weather?,
    val nextAlarm: ZonedDateTime?,
    val reminders: List<Reminder>,
    val pushed: Card? = null,
    /** The minute this was read, so time passing is news too: a reminder comes due. */
    val minute: Instant = Instant.EPOCH,
    /** Today's journal, read only for this phone's own card. Null where it isn't read at all. */
    val journal: List<JournalEntry>? = null,
    /** Zone used to project [today], [events], [reminders], and [journal], so zone changes never collapse. */
    val zone: ZoneId? = null,
)

private val changes = MutableStateFlow(0L)
/** Reads everything again now, say once the calendar is allowed. */
internal fun cardsChanged() = changes.update { it + 1 }
private val Context.store get() = getSharedPreferences("reminders", Context.MODE_PRIVATE)
private val Reminder.key get() = "${due.toEpochMilli()}|$text"

fun Context.saveReminder(item: Reminder): Boolean = store.saveReminder(item)

internal fun Context.moveReminder(old: Reminder, later: Reminder) = store.saveReminder(later, replacing = old)

// One commit so a reload midway through snoozing can't find both times.
@SuppressLint("UseKtx") // KTX edit discards the commit result.
internal fun SharedPreferences.saveReminder(item: Reminder, replacing: Reminder? = null): Boolean {
    require(item.text.isNotBlank() && item.text.length <= 160)
    val editor = edit()
    if (replacing != null) editor.remove(replacing.key)
    return editor.putBoolean(item.key, true).commit().also { cardsChanged() }
}

/** Saves a new reminder, unless there are already [MAX_REMINDERS]. One already there counts as saved. */
fun Context.addReminder(item: Reminder): Boolean = store.addReminder(item)

internal fun SharedPreferences.addReminder(item: Reminder): Boolean {
    if (item.text.isBlank() || item.text.length > 160) return false
    val rows = all
    if (rows[item.key] == true) return true
    return rows.count { (key, value) -> value == true && storedReminder(key) != null } < MAX_REMINDERS &&
        saveReminder(item)
}

fun Context.removeReminder(item: Reminder): Boolean = store.removeReminder(item)

@SuppressLint("UseKtx") // needs the commit() result, as saveReminder
internal fun SharedPreferences.removeReminder(item: Reminder): Boolean =
    edit().remove(item.key).commit().also { cardsChanged() }

private fun storedReminder(key: String?): Reminder? {
    if (key == null) return null
    val sep = key.indexOf('|')
    if (sep < 0 || key.length - sep - 1 > 160) return null
    val millis = key.substring(0, sep).toLongOrNull() ?: return null
    val text = key.substring(sep + 1)
    if (text.isBlank()) return null
    // Only accept keys that Done can remove, excluding aliases like 01|x for 1|x.
    return Reminder(text, Instant.ofEpochMilli(millis)).takeIf { it.key == key }
}

internal fun SharedPreferences.todayReminders(now: ZonedDateTime) = todayReminders(all.filterValues { it == true }.keys, now)

internal fun todayReminders(keys: Set<String>, now: ZonedDateTime): List<Reminder> {
    val end = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant()
    return keys.mapNotNull(::storedReminder).filter { it.due < end }.sortedBy { it.due }
}

internal class AgendaWindow(now: ZonedDateTime) {
    private val day = now.toLocalDate()
    private val start = day.atStartOfDay(now.zone).toInstant()
    private val end = day.plusDays(1).atStartOfDay(now.zone).toInstant()
    // Calendar stores all-day boundaries at UTC midnight.
    private val utc = day.atStartOfDay(ZoneOffset.UTC).toInstant()
    private val tomorrow = utc.plusSeconds(86400)
    val queryStart = minOf(start, utc).toEpochMilli()
    val queryEnd = maxOf(end, tomorrow).toEpochMilli()

    fun item(title: String?, beginMs: Long?, endMs: Long?, flag: Long?): AgendaItem? {
        val allDay = when (flag) {
            0L -> false
            1L -> true
            else -> return null
        }
        if (beginMs == null || endMs == null || endMs < beginMs) return null
        val begin = Instant.ofEpochMilli(beginMs)
        val finish = Instant.ofEpochMilli(endMs)
        val from = if (allDay) utc else start
        val until = if (allDay) tomorrow else end
        // A zero-duration event starting today still belongs to today.
        if (begin >= until || (begin < from && finish <= from)) return null
        if (title == null || cardText(title).isEmpty()) return null
        return AgendaItem(title, begin, allDay)
    }
}

// Cursor numeric getters can silently turn missing or malformed values into zero.
private fun Cursor.number(column: Int): Long? = when (getType(column)) {
    Cursor.FIELD_TYPE_INTEGER -> getLong(column)
    Cursor.FIELD_TYPE_STRING -> getString(column)?.toLongOrNull()
    else -> null
}

internal fun AgendaWindow.items(rows: Cursor): List<AgendaItem> = buildList {
    // Event IDs repeat across occurrences. Titles can match even for different events.
    val seen = mutableSetOf<Pair<Long, Instant>>()
    while (size < 32 && rows.moveToNext()) {
        if (rows.number(4) == Instances.STATUS_CANCELED.toLong()) continue
        if (rows.getType(0) != Cursor.FIELD_TYPE_STRING) continue
        val item = item(rows.getString(0), rows.number(1), rows.number(2), rows.number(3)) ?: continue
        val id = rows.number(5)
        if (id == null || seen.add(id to item.start)) add(item)
    }
}

internal fun Context.agenda(now: ZonedDateTime): List<AgendaItem>? {
    if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
    val window = AgendaWindow(now)
    return runCatching {
        Instances.query(contentResolver, arrayOf(Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY,
            Instances.STATUS, Instances.EVENT_ID),
            window.queryStart, window.queryEnd)?.use { rows ->
            window.items(rows)
        }
    }.getOrNull()
}

private fun Context.clock(intent: Intent) = runCatching {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

fun Context.listAlarms() = clock(Intent(AlarmClock.ACTION_SHOW_ALARMS))

fun Context.setAlarm(time: LocalTime) = clock(Intent(AlarmClock.ACTION_SET_ALARM)
    .putExtra(AlarmClock.EXTRA_HOUR, time.hour)
    .putExtra(AlarmClock.EXTRA_MINUTES, time.minute))

private fun ticks(interval: Long) = flow {
    while (true) {
        emit(Unit)
        // On the boundary, so a reminder for 4 pm shows at 4 pm, not up to a minute after.
        delay(interval - System.currentTimeMillis() % interval + 50)
    }
}

private fun Context.localCardData(): Flow<CardData> = combine(ticks(60_000), changes) { _, _ ->
    val now = ZonedDateTime.now()
    val alarm = getSystemService(AlarmManager::class.java)?.nextAlarmClock
    CardData(now.toLocalDate(), agenda(now), null,
        alarm?.let { Instant.ofEpochMilli(it.triggerTime).atZone(now.zone) },
        store.todayReminders(now),
        minute = now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES).toInstant(),
        journal = journal.day(now.toLocalDate()),
        zone = now.zone)
}

// The cache keeps a good forecast for 15 minutes but retries a failed one after a minute.
private fun forecastData(city: City): Flow<Weather?> =
    weatherCache.forecasts(city)

internal fun combinePhoneCardData(
    local: Flow<CardData>,
    forecast: Flow<Weather?>,
): Flow<CardData> = combine(local, forecast) { data, current ->
    data.copy(weather = current)
}.distinctUntilChanged()

internal fun combineCardData(
    local: Flow<CardData>,
    forecast: Flow<Weather?>,
    pushed: Flow<Presentation?>,
): Flow<CardData> = combine(local, forecast, pushed) { data, current, push ->
    data.copy(weather = current, pushed = push?.card)
}.distinctUntilChanged()

/** Phone-local card inputs for [KeepCardsFresh], which never reads [CardData.pushed]. */
internal fun Context.phoneCardData(city: City): Flow<CardData> =
    combinePhoneCardData(localCardData(), forecastData(city)).flowOn(Dispatchers.IO)

fun Context.cardData(city: City): Flow<CardData> =
    combineCardData(localCardData(), forecastData(city), Cards.pushed).flowOn(Dispatchers.IO)
