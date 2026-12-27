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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sh1vvy.companion.R
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Turns what the phone knows ([CardData]) into cards. Only what's really there becomes a card: no weather until a
 * forecast arrives, no Today without calendar access. The phone's alarm joins later, in [withPhoneAlarm].
 *
 * Reminders ticked off stay on their card, ticked, for the rest of the day, so a tap can be undone; a snoozed
 * reminder keeps its card.
 */
class CardFeed(
    private val save: (Reminder) -> Unit,
    private val remove: (Reminder) -> Unit,
    private val words: (Int) -> String,
) {
    private val done = mutableSetOf<Reminder>()
    /** A reminder moved by Later keeps the card it had. */
    private val moved = mutableMapOf<Reminder, String>()
    private var shown = mapOf<String, Reminder>()
    private var day: LocalDate? = null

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
        val ids = mutableMapOf<String, Reminder>()
        for ((item, ticked) in reminders.sortedBy { it.first.due }) {
            val id = moved[item] ?: reminderId(item)
            if (id in ids) continue
            ids[id] = item
            cards += ReminderCard(id, item.text, item.due.atZone(zone), done = ticked, snoozed = item in moved)
        }
        shown = ids
        return cards
    }

    /** Makes a card's action real. [card] is as it was before the tap. */
    @Synchronized fun acted(card: Card, action: CardAction) {
        if (card !is ReminderCard) return
        val item = shown[card.id] ?: return
        when {
            // Each change keeps the card on the shelf the whole way through, so it never blinks out.
            action == CardAction.Done && !card.done -> { done += item; remove(item) }
            action == CardAction.Done -> { save(item); done -= item }
            action is CardAction.Later && !card.done -> {
                val later = item.copy(due = item.due.plusSeconds(action.minutes * 60L))
                moved.remove(item)
                moved[later] = card.id
                save(later)
                remove(item)
            }
        }
    }
}

/** Cards the phone keeps on the shelf start with this; anyone else's (Muse's) are left alone. */
const val PHONE_CARD = "phone-"
const val WEATHER_CARD = "phone-weather"
const val TODAY_CARD = "phone-today"
internal fun reminderId(item: Reminder) = "phone-reminder:${item.due.toEpochMilli()}|${item.text}"

internal fun weatherCard(weather: Weather, words: (Int) -> String) =
    WeatherCard(WEATHER_CARD, weather.city.name, weather.celsius.roundToInt(), weatherWords(weather.wmoCode)?.let(words).orEmpty())

internal fun todayCard(day: LocalDate, events: List<AgendaItem>, zone: ZoneId): TodayCard {
    val start = day.atStartOfDay(zone).toInstant()
    val items = events.filter { it.title.isNotBlank() }
        // All-day, and already going when the day began, have no time of their own today.
        .map { it to (if (it.allDay || it.start < start) null else it.start.atZone(zone).toLocalTime()) }
        .sortedWith(compareBy({ it.second != null }, { it.second }))
        .map { (event, at) -> TodayCard.Event(at, event.title.trim()) }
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

val HOME = City.Contai

/**
 * Keeps the phone's cards on [shelf] while the screen is up, and asks once for the calendar, so Today has
 * something true to say.
 */
@Composable
fun rememberMusicAndRefreshCards(shelf: Shelf = Shelf.Main, city: City = HOME): Boolean {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cardsChanged() }
    LaunchedEffect(Unit) {
        val asked = context.getSharedPreferences("cards", Context.MODE_PRIVATE)
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED &&
            !asked.getBoolean(ASKED_CALENDAR, false)) {
            asked.edit().putBoolean(ASKED_CALENDAR, true).apply()
            askCalendar.launch(Manifest.permission.READ_CALENDAR)
        }
    }
    val feed = remember(context) {
        CardFeed(save = { context.saveReminder(it) }, remove = { context.removeReminder(it) }, words = context::getString)
    }
    val music = remember { mutableStateOf(false) }
    LaunchedEffect(shelf, feed, city) {
        shelf.onAction = { card, action -> feed.acted(card, action) }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            context.cardData(city).collect { data ->
                music.value = data.musicActive
                shelf.stock(feed.cards(data, ZoneId.systemDefault()))
            }
        }
    }
    return music.value
}

private const val ASKED_CALENDAR = "asked_calendar"
