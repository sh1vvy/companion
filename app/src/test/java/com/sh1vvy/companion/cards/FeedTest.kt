package com.sh1vvy.companion.cards

import com.sh1vvy.companion.R
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class FeedTest {
    @Test fun defaultForecastIsContai() {
        assertEquals(City.Contai, CardPrefs().weatherCity)
    }

    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 27, 9, 10, 0, 0, zone)
    private val day: LocalDate = now.toLocalDate()
    private fun at(h: Int, m: Int = 0): Instant = now.withHour(h).withMinute(m).toInstant()

    private val words = mapOf(R.string.sky_clear to "Clear", R.string.sky_rain to "Rain", R.string.sky_partly to "Partly cloudy")

    /** A phone whose reminders live in [store], as the real one keeps them in preferences. */
    private class Phone(vararg items: Reminder) {
        val store = items.toMutableSet()
        fun data(day: LocalDate, weather: Weather? = null, events: List<AgendaItem>? = null) =
            CardData(day, events, weather, null, store.sortedBy { it.due })
    }

    private fun feed(phone: Phone) =
        CardFeed(save = { phone.store += it }, remove = { phone.store -= it }, words = { words[it] ?: "?" })

    @Test fun everythingThePhoneKnowsBecomesACard() {
        val phone = Phone(Reminder("Send the portfolio", at(18)))
        val cards = feed(phone).cards(phone.data(day, Weather(City.Durgapur, 23.6, 0),
            listOf(AgendaItem("Standup", at(10), false))), zone)
        assertEquals(listOf(CardKind.Weather, CardKind.Today, CardKind.Reminder), cards.map { it.kind })
        assertEquals(WeatherCard(WEATHER_CARD, "Durgapur", 24, "Clear"), cards[0])
        assertEquals(TodayCard(TODAY_CARD, day, listOf(TodayCard.Event(LocalTime.of(10, 0), "Standup"))), cards[1])
        assertEquals(ReminderCard(reminderId(Reminder("Send the portfolio", at(18))), "Send the portfolio",
            now.withHour(18).withMinute(0)), cards[2])
        assertTrue(cards.all { it.id.startsWith(PHONE_CARD) })
    }

    @Test fun nothingIsMadeUp() {
        val phone = Phone()
        // No forecast yet, no calendar access: no weather card, no "Nothing planned".
        assertEquals(emptyList<Card>(), feed(phone).cards(phone.data(day), zone))
        // Calendar allowed but empty: Today says so.
        assertEquals(listOf(TodayCard(TODAY_CARD, day, emptyList())), feed(phone).cards(phone.data(day, events = emptyList()), zone))
        // A weather code we don't know gets no words rather than wrong ones.
        assertEquals("", (feed(phone).cards(phone.data(day, Weather(City.Durgapur, 20.0, 42)), zone)[0] as WeatherCard).summary)
    }

    @Test fun weatherWordsCoverOpenMeteoCodes() {
        assertEquals(R.string.sky_clear, weatherWords(0))
        for (c in listOf(1, 2)) assertEquals(R.string.sky_partly, weatherWords(c))
        assertEquals(R.string.sky_cloudy, weatherWords(3))
        for (c in listOf(45, 48)) assertEquals(R.string.sky_fog, weatherWords(c))
        for (c in listOf(51, 53, 55, 56, 57)) assertEquals(R.string.sky_drizzle, weatherWords(c))
        for (c in listOf(61, 63, 65, 66, 67, 80, 81, 82)) assertEquals(R.string.sky_rain, weatherWords(c))
        for (c in listOf(71, 73, 75, 77, 85, 86)) assertEquals(R.string.sky_snow, weatherWords(c))
        for (c in listOf(95, 96, 99)) assertEquals(R.string.sky_storm, weatherWords(c))
        for (c in listOf(-1, 4, 44, 100)) assertNull(weatherWords(c))
    }

    @Test fun todayPutsAllDayFirstThenByTime() {
        val events = listOf(
            AgendaItem("Lunch", at(13), false),
            AgendaItem(" ", at(11), false),
            AgendaItem("Holiday", day.atStartOfDay(java.time.ZoneOffset.UTC).toInstant(), true),
            AgendaItem("Standup", at(10), false),
            AgendaItem("Overnight shift", at(0).minusSeconds(3600), false),
        )
        assertEquals(
            listOf(null to "Holiday", null to "Overnight shift", LocalTime.of(10, 0) to "Standup", LocalTime.of(13, 0) to "Lunch"),
            todayCard(day, events, zone).events.map { it.at to it.title },
        )
    }

    @Test fun doneStaysTickedAndCanBeUndone() {
        val item = Reminder("Water the plants", at(8))
        val phone = Phone(item)
        val feed = feed(phone)
        val card = feed.cards(phone.data(day), zone).single() as ReminderCard
        feed.acted(card, CardAction.Done)
        assertTrue(phone.store.isEmpty())
        val ticked = feed.cards(phone.data(day), zone).single() as ReminderCard
        assertEquals(card.copy(done = true), ticked)
        feed.acted(ticked, CardAction.Done)
        assertEquals(setOf(item), phone.store)
        assertEquals(card, feed.cards(phone.data(day), zone).single())
        // A new day forgets what was ticked.
        feed.acted(card, CardAction.Done)
        assertEquals(emptyList<Card>(), feed.cards(phone.data(day.plusDays(1)), zone))
    }

    @Test fun laterMovesTheReminderButKeepsItsCard() {
        val item = Reminder("Call home", at(9))
        val phone = Phone(item)
        val feed = feed(phone)
        val card = feed.cards(phone.data(day), zone).single() as ReminderCard
        feed.acted(card, CardAction.Later(10))
        assertEquals(setOf(Reminder("Call home", at(9, 10))), phone.store)
        val moved = feed.cards(phone.data(day), zone).single() as ReminderCard
        assertEquals(card.id, moved.id)
        assertEquals(now.withHour(9).withMinute(10), moved.at)
        assertTrue(moved.snoozed)
        // Between the save and the remove both are stored; there's still one card.
        phone.store += item
        assertEquals(1, feed.cards(phone.data(day), zone).size)
    }

    @Test fun otherCardsIgnoreActions() {
        val phone = Phone(Reminder("x", at(9)))
        val feed = feed(phone)
        feed.cards(phone.data(day), zone)
        feed.acted(WeatherCard(WEATHER_CARD, "Durgapur", 20, ""), CardAction.Done)
        feed.acted(ReminderCard("someone-else", "x", now), CardAction.Done)
        assertEquals(1, phone.store.size)
    }

    @Test fun stockReplacesOnlyThePhonesCardsQuietly() {
        val shelf = Shelf()
        val muse = ReminderCard("muse-1", "From Muse", now)
        shelf.put(muse)
        val arrival = shelf.arrival.value
        val weather = WeatherCard(WEATHER_CARD, "Durgapur", 20, "Clear")
        val today = TodayCard(TODAY_CARD, day, emptyList())
        shelf.stock(listOf(weather, today))
        assertEquals(listOf(muse, weather, today), shelf.cards.value)
        shelf.stock(listOf(weather.copy(nowC = 21)))
        assertEquals(listOf(muse, weather.copy(nowC = 21)), shelf.cards.value)
        assertEquals(arrival, shelf.arrival.value)   // the phone's cards never pop up by themselves
    }

    @Test fun phoneCardsAndAlarmMakeTheDeckByDefault() {
        val phone = Phone(Reminder("Send the portfolio", at(18)))
        val shelf = Shelf()
        shelf.stock(feed(phone).cards(phone.data(day, Weather(City.Durgapur, 23.0, 1), emptyList()), zone))
        val deck = deckOf(withPhoneAlarm(shelf.cards.value, now.plusHours(20), now), CardPrefs())
        assertEquals(listOf(CardKind.Weather, CardKind.Today, CardKind.Alarm, CardKind.Reminder), deck.map { it.kind })
        // From standby a swipe reaches the first card.
        assertEquals(WEATHER_CARD, stepFrom(deck, null, forward = true)?.id)
    }

    @Test fun forecastLossDropsOnlyWeatherAndRecoveryUsesTheNewReading() {
        val item = Reminder("Walk", at(18))
        val phone = Phone(item)
        val feed = feed(phone)
        val shelf = Shelf()
        fun refresh(weather: Weather?) = shelf.stock(feed.cards(phone.data(day, weather), zone))

        refresh(Weather(City.Contai, 23.0, 0))
        val reminder = ReminderCard(reminderId(item), item.text, item.due.atZone(zone))
        assertEquals(listOf(WeatherCard(WEATHER_CARD, "Contai", 23, "Clear"), reminder), shelf.cards.value)
        refresh(null)
        assertEquals(listOf(reminder), shelf.cards.value)
        refresh(Weather(City.Contai, 21.0, 61))
        assertEquals(listOf(reminder, WeatherCard(WEATHER_CARD, "Contai", 21, "Rain")), shelf.cards.value)
        assertNull(shelf.arrival.value)
    }

    @Test fun rapidLaterAndDoneAgreeWithStorageBeforeAndAfterRefill() {
        val phone = Phone(Reminder("Walk", at(9)))
        val feed = feed(phone)
        val shelf = Shelf().apply { onAction = feed::acted }
        fun refill() = shelf.stock(feed.cards(phone.data(day), zone))
        refill()
        val original = shelf.cards.value.single() as ReminderCard
        repeat(2) { shelf.act(original, CardAction.Later(15)) }
        val later = original.copy(at = original.at.plusMinutes(30), snoozed = true)
        assertEquals(setOf(Reminder("Walk", later.at.toInstant())), phone.store)
        assertEquals(later, shelf.cards.value.single())
        shelf.act(original, CardAction.Done)
        shelf.act(original, CardAction.Later(15))
        assertTrue(phone.store.isEmpty())
        assertEquals(later.copy(done = true), shelf.cards.value.single())
        refill()
        assertEquals(later.copy(done = true), shelf.cards.value.single())
        shelf.act(original, CardAction.Done)
        refill()
        assertEquals(later, shelf.cards.value.single())
        assertEquals(setOf(Reminder("Walk", later.at.toInstant())), phone.store)
    }
}
