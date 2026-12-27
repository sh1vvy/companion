package com.sh1vvy.companion.cards

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.CalendarContract.Instances
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*

// Identity matters even when Muse repeats exactly the same card.
class Presentation(val card: Card)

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
            delay(30_000)
            expire(update)
        }
    }

    // A late timer must not dismiss the next presentation, even if its content is identical.
    internal fun expire(update: Presentation) {
        current.compareAndSet(update, null)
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
)

private val changes = MutableStateFlow(0L)
/** Reads everything again now, say once the calendar is allowed. */
internal fun cardsChanged() = changes.update { it + 1 }
private val Context.store get() = getSharedPreferences("reminders", Context.MODE_PRIVATE)
private val Reminder.key get() = "${due.toEpochMilli()}|$text"

// The commit() result is the answer here; KTX edit(commit = true) returns Unit, so it would lose it.
@SuppressLint("UseKtx")
fun Context.saveReminder(item: Reminder): Boolean {
    require(item.text.isNotBlank() && item.text.length <= 160)
    return store.edit().putBoolean(item.key, true).commit().also { changes.update { it + 1 } }
}

/** Saves a new reminder, unless there are already [MAX_REMINDERS]. One already there counts as saved. */
fun Context.addReminder(item: Reminder): Boolean {
    if (item.text.isBlank() || item.text.length > 160) return false
    val keys = store.all.keys
    if (item.key in keys) return true
    return keys.size < MAX_REMINDERS && saveReminder(item)
}

@SuppressLint("UseKtx") // needs the commit() result, as saveReminder
fun Context.removeReminder(item: Reminder): Boolean =
    store.edit().remove(item.key).commit().also { changes.update { it + 1 } }

internal fun todayReminders(keys: Set<String>, now: ZonedDateTime) = keys.mapNotNull { key ->
    val sep = key.indexOf('|')
    if (sep < 0) return@mapNotNull null
    val due = key.substring(0, sep).toLongOrNull()?.let(Instant::ofEpochMilli) ?: return@mapNotNull null
    val text = key.substring(sep + 1)
    if (text.isBlank()) return@mapNotNull null
    if (due < now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant()) {
        if (text.length > 160) return@mapNotNull null
        Reminder(text, due)
    } else null
}.sortedBy { it.due }

internal fun Context.agenda(now: ZonedDateTime): List<AgendaItem>? {
    if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
    val day = now.toLocalDate()
    val start = day.atStartOfDay(now.zone).toInstant()
    val end = day.plusDays(1).atStartOfDay(now.zone).toInstant()
    // Calendar stores all-day boundaries at UTC midnight.
    val utc = day.atStartOfDay(ZoneOffset.UTC).toInstant()
    val tomorrow = utc.plusSeconds(86400)
    return runCatching {
        Instances.query(contentResolver, arrayOf(Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY),
            minOf(start, utc).toEpochMilli(), maxOf(end, tomorrow).toEpochMilli())?.use { rows ->
            buildList {
                while (rows.moveToNext() && size < 32) {
                    val begin = Instant.ofEpochMilli(rows.getLong(1))
                    val finish = Instant.ofEpochMilli(rows.getLong(2))
                    val allDay = rows.getInt(3) != 0
                    val from = if (allDay) utc else start
                    val until = if (allDay) tomorrow else end
                    if (begin < until && (begin >= from || finish > from)) {
                        add(AgendaItem(rows.getString(0).orEmpty(), begin, allDay))
                    }
                }
            }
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
        todayReminders(store.all.keys, now),
        minute = now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES).toInstant(),
        journal = journal.day(now.toLocalDate()))
}

// The cache keeps a good forecast for 15 minutes but retries a failed one after a minute.
private fun forecastData(city: City): Flow<Weather?> =
    ticks(60_000).map { weather(city) }.onStart { emit(null) }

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
