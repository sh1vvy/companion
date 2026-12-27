package com.sh1vvy.companion.cards

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sh1vvy.companion.R
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Turns what the phone knows ([CardData]) into cards. Only what's really there becomes a card: no weather until a
 * forecast arrives, no Today without calendar access. The phone's alarm joins later, in [withPhoneAlarm].
 *
 * Reminders ticked off stay on their card, ticked, for the rest of the day, so a tap can be undone; a snoozed
 * reminder keeps its card.
 *
 * Some moments are worth coming forward for, once each, in [comingDue]: a reminder as it comes due (a snoozed
 * one again when it's due again), and the day's card shortly before something on the calendar starts.
 */
class CardFeed(
    private val save: (Reminder) -> Unit,
    private val remove: (Reminder) -> Unit,
    private val words: (Int) -> String,
    private val move: (Reminder, Reminder) -> Unit = { old, later -> save(later); remove(old) },
) {
    private val done = mutableSetOf<Reminder>()
    /** A reminder moved by Later keeps the card it had. */
    private val moved = mutableMapOf<Reminder, String>()
    private var shown = mapOf<String, Reminder>()
    private var day: LocalDate? = null
    private val announced = mutableSetOf<Any>()

    @Synchronized fun cards(data: CardData, zone: ZoneId): List<Card> {
        if (day != data.today) {
            day = data.today
            done.clear()
            moved.clear()
        }
        val cards = mutableListOf<Card>()
        data.weather?.let { cards += weatherCard(it, words) }
        data.events?.let { cards += todayCard(data.today, it, zone) }
        val reminders = data.reminders.map { it to false } + done.filter { it !in data.reminders }.map { it to true }
        val byId = LinkedHashMap<String, Pair<Reminder, Boolean>>()
        for (entry in reminders.sortedBy { it.first.due }) {
            val id = moved[entry.first] ?: reminderId(entry.first)
            val existing = byId[id]
            if (existing == null || (!entry.second && (existing.second || entry.first in moved))) byId[id] = entry
        }
        val ids = mutableMapOf<String, Reminder>()
        for ((id, entry) in byId.entries.sortedBy { it.value.first.due }) {
            val (item, ticked) = entry
            ids[id] = item
            cards += ReminderCard(id, cardText(item.text, 160), item.due.atZone(zone), done = ticked, snoozed = item in moved)
        }
        shown = ids
        data.journal?.let { cards += journalCard(data.today, it, zone) }
        return cards
    }

    /**
     * The card to bring forward now, if any, after [cards] has read the same [data]. A reminder only within
     * [DUE_WINDOW] of coming due, so opening the app doesn't replay the morning's.
     */
    @Synchronized fun comingDue(data: CardData, now: Instant): String? {
        val events = data.events.orEmpty().filter { !it.allDay && it.title.isNotBlank() }
        announced.retainAll((data.reminders + events).toSet())
        val due = data.reminders.filter { it.due <= now && it.due > now - DUE_WINDOW && announced.add(it) }
        val soon = events.filter { it.start > now && it.start <= now + EVENT_AHEAD && announced.add(it) }
        val reminder = due.firstNotNullOfOrNull { item -> shown.entries.firstOrNull { it.value == item }?.key }
        return reminder ?: TODAY_CARD.takeIf { soon.isNotEmpty() && data.events != null }
    }

    /** Makes a card's action real. [card] is as it was before the tap. */
    @Synchronized fun acted(card: Card, action: CardAction) {
        if (card !is ReminderCard) return
        val item = shown[card.id] ?: return
        when {
            // Each change keeps the card on the shelf the whole way through, so it never blinks out.
            action == CardAction.Done && !card.done -> { done += item; remove(item) }
            action == CardAction.Done -> { save(item); done -= item }
            action is CardAction.Later && !card.done && action.minutes > 0 -> {
                val nextDue = runCatching {
                    item.due.plusSeconds(action.minutes * 60L).also { it.toEpochMilli() }
                }.getOrNull() ?: return
                val later = item.copy(due = nextDue)
                moved.remove(item)
                moved[later] = card.id
                shown = shown + (card.id to later)
                move(item, later)
            }
        }
    }
}

/** Cards the phone keeps on the shelf start with this; anyone else's (Muse's) are left alone. */
const val PHONE_CARD = "phone-"
const val WEATHER_CARD = "phone-weather"
const val TODAY_CARD = "phone-today"
internal val DUE_WINDOW: Duration = Duration.ofMinutes(5)
internal val EVENT_AHEAD: Duration = Duration.ofMinutes(10)
internal fun reminderId(item: Reminder) = "phone-reminder:${item.due.toEpochMilli()}|${item.text}"

internal fun weatherCard(weather: Weather, words: (Int) -> String) =
    WeatherCard(WEATHER_CARD, weather.city.name, weather.celsius.roundToInt(), weatherWords(weather.wmoCode)?.let(words).orEmpty(),
        dailyHighs = weather.highs)

internal fun todayCard(day: LocalDate, events: List<AgendaItem>, zone: ZoneId): TodayCard {
    val start = day.atStartOfDay(zone).toInstant()
    val items = events.filter { it.title.isNotBlank() }
        // All-day, and already going when the day began, have no time of their own today.
        .map { it to (if (it.allDay || it.start < start) null else it.start.atZone(zone).toLocalTime()) }
        // During a fall-back hour a later instant can have an earlier wall time.
        .sortedBy { (event, at) -> if (at == null) null else event.start }
        .mapNotNull { (event, at) ->
            val title = cardText(event.title)
            if (title.isEmpty()) null else TodayCard.Event(at, title)
        }
    return TodayCard(TODAY_CARD, day, items)
}

/** WMO weather codes, as Open-Meteo sends them, in a few plain words. */
/** Null for a code we don't know: better no words than wrong ones. */
@StringRes internal fun weatherWords(code: Int): Int? = when (code) {
    0 -> R.string.sky_clear
    1, 2 -> R.string.sky_partly
    3 -> R.string.sky_cloudy
    45, 48 -> R.string.sky_fog
    51, 53, 55, 56, 57 -> R.string.sky_drizzle
    61, 63, 65, 66, 67, 80, 81, 82 -> R.string.sky_rain
    71, 73, 75, 77, 85, 86 -> R.string.sky_snow
    95, 96, 99 -> R.string.sky_storm
    else -> null
}

/** Puts the phone's cards on [this], replacing the last lot. Quiet: the phone's own news never pops up by itself. */
fun Shelf.stock(cards: List<Card>) = restock({ it.id.startsWith(PHONE_CARD) }, cards)

/**
 * Keeps the phone's cards on [shelf] while the screen is up, and asks once for the calendar, so Today has
 * something true to say.
 */
@Composable
fun KeepCardsFresh(shelf: Shelf = Shelf.Main, city: City) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cardsChanged() }
    LaunchedEffect(Unit) {
        val asked = context.getSharedPreferences("cards", Context.MODE_PRIVATE)
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED &&
            asked.all[ASKED_CALENDAR] != true) {
            asked.edit { putBoolean(ASKED_CALENDAR, true) }
            askCalendar.launch(Manifest.permission.READ_CALENDAR)
        }
    }
    val feed = remember(context) {
        CardFeed(save = { context.saveReminder(it) }, remove = { context.removeReminder(it) }, words = context::getString,
            move = context::moveReminder)
    }
    LaunchedEffect(shelf, feed, city) {
        shelf.onAction = { card, action -> if (!context.keep(card, action)) feed.acted(card, action) }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            context.phoneCardData(city).collect { data ->
                shelf.stock(feed.cards(data, data.zone ?: ZoneId.systemDefault()))
                feed.comingDue(data, Instant.now())?.let(shelf::bringForward)
            }
        }
    }
}

private const val ASKED_CALENDAR = "asked_calendar"
