package com.sh1vvy.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.semantics.SemanticsProperties as Props
import androidx.compose.ui.semantics.getOrNull
import com.sh1vvy.companion.clocks.ClockGallery
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import org.junit.Assert.assertEquals
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.cards.briefFor
import com.sh1vvy.companion.cards.briefWords
import com.sh1vvy.companion.cards.WEATHER_CARD
import com.sh1vvy.companion.cards.AgendaItem
import com.sh1vvy.companion.cards.AlarmCard
import com.sh1vvy.companion.cards.CardData
import com.sh1vvy.companion.cards.CardFeed
import com.sh1vvy.companion.cards.City
import com.sh1vvy.companion.cards.MUSE_SLOT
import com.sh1vvy.companion.cards.Reminder
import com.sh1vvy.companion.cards.Weather
import com.sh1vvy.companion.cards.deckOf
import com.sh1vvy.companion.cards.withPhoneAlarm
import com.sh1vvy.companion.cards.Card
import com.sh1vvy.companion.cards.CardKind
import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.Customize
import com.sh1vvy.companion.cards.DeliveryCard
import com.sh1vvy.companion.cards.JournalCard
import com.sh1vvy.companion.cards.MovieCard
import com.sh1vvy.companion.cards.PlaybackCard
import com.sh1vvy.companion.cards.Push
import com.sh1vvy.companion.cards.ReminderCard
import com.sh1vvy.companion.cards.TodayCard
import com.sh1vvy.companion.cards.WeatherCard
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.face.talking
import com.sh1vvy.companion.standby.CARD_NIGHT_INK
import com.sh1vvy.companion.standby.CallStrip
import com.sh1vvy.companion.standby.StandbyLayout
import com.sh1vvy.companion.standby.lightAngleAt
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** The cards at the OnePlus 7's size: `./gradlew :app:recordPaparazziDebug`. Made-up content throughout. */
class CardsPictures {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false,
    )
    private val docked = onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE)

    @get:Rule val paparazzi = Paparazzi(deviceConfig = onePlus7, theme = "android:Theme.Material.NoActionBar")

    private val zone = ZoneId.of("Asia/Kolkata")
    private val morning = ZonedDateTime.of(2026, 12, 27, 9, 10, 0, 0, zone)
    private val night = ZonedDateTime.of(2026, 12, 27, 23, 18, 0, 0, zone)

    private val weather = WeatherCard(
        "w", "Contai", 23, "Mostly sunny", 28, 19,
        listOf(9 to 24, 11 to 26, 13 to 28, 15 to 27, 17 to 25).map { (h, c) -> WeatherCard.Hour(LocalTime.of(h, 0), c) },
    )
    private val today = TodayCard(
        "t", LocalDate.of(2026, 12, 27),
        listOf(
            TodayCard.Event(null, "Winter break"),
            TodayCard.Event(LocalTime.of(10, 0), "Portfolio review"),
            TodayCard.Event(LocalTime.of(17, 30), "Weekly planning"),
        ),
    )
    private val alarm = AlarmCard("a", morning.plusDays(1).withHour(5).withMinute(0), "Weekdays", canSkip = true)
    private val song = PlaybackCard("p", "Wildest Dreams", "Taylor Swift", 220, 74, 0L, playing = true)
    private val museSong = PlaybackCard(MUSE_SLOT, "Daybreak", "June", 180, 58, 0L, playing = true, service = "TIDAL")
    private val reminder = ReminderCard("r", "Send the portfolio", morning)
    private val delivery = DeliveryCard(
        "d", "Out for delivery", "USB-C cable · Arriving by noon",
        listOf(
            DeliveryCard.Step("8:42 am", "Left the local hub"),
            DeliveryCard.Step("10:15 am", "With courier nearby"),
            DeliveryCard.Step("Next stop", "Front desk", done = false),
        ),
    )
    private val genericNote = Push("Garden", "The rain should ease by four, so the evening walk is clear.")
    private val fallbackNote = Push("IndiGo 6E", "On time · Boarding at Gate 4 from 6:15 pm")
    private val movieTicket = MovieCard(
        "m", "Past Lives", "INOX Junction", LocalDate.of(2026, 12, 27),
        listOf(LocalTime.of(19, 30)), "IMAX", "G12, G13", "Audi 2",
    )
    private val movieShowtimes = MovieCard(
        "ms", "In the Mood for Love", "PVR City Centre", LocalDate.of(2026, 12, 28),
        listOf(LocalTime.of(14, 15), LocalTime.of(17, 30), LocalTime.of(20, 15), LocalTime.of(22, 45)),
        "2D · Hindi",
    )
    private val movieMinimal = MovieCard(
        "mm", "Pather Panchali", "Nandan I", LocalDate.of(2026, 12, 29), format = "35mm",
    )
    private val all = listOf<Card>(weather, today, alarm, song, reminder, delivery)

    private fun card(
        name: String, card: Card, at: ZonedDateTime = morning, compact: Float = 1f, h24: Boolean = false,
        pose: FacePose = FacePose(), ink: Float = 0.82f, cardInk: Float = 0.92f, drift: Offset = Offset.Zero, places: List<Card> = all,
        probe: SemanticsProbe? = null, active: Boolean = true,
    ) = paparazzi.hearth(name) {
        StandbyLayout(
            time = clock(at, h24), line = "Sunday, 27 December", faceLabel = "", lightAngle = lightAngleAt(at.toLocalTime()),
            pose = { pose }, drift = { drift }, ink = { ink },
            cards = cardStage(card, at, h24, compact, cardInk, Modifier.captureSemantics(probe), active),
        )
    }

    private fun clock(at: ZonedDateTime, h24: Boolean) =
        if (h24) "%02d:%02d".format(at.hour, at.minute) else "${(at.hour + 11) % 12 + 1}:%02d".format(at.minute)

    private fun talking(name: String, card: Card) = paparazzi.hearth(name) {
        StandbyLayout(
            call = CallStrip("1:25") {},
            time = "9:10", line = "Speaking", keepLine = true, faceLabel = "", lightAngle = lightAngleAt(morning.toLocalTime()),
            pose = { FacePose().talking(0.4, 0f, 0f, 1f, 0.6f) },
            drift = { Offset(1f, 1f) }, ink = { 0.6f }, lineInk = { 0.85f },
            cards = cardStage(card, morning),
        )
    }

    @Test fun talkingPlayback() = talking("talkingPlayback", song)
    @Test fun talkingWeather() = talking("talkingWeather", weather)
    @Test fun talkingToday() = talking("talkingToday", today)
    @Test fun talkingDelivery() = talking("talkingDelivery", delivery)
    @Test fun talkingMovie() = talking("talkingMovie", movieTicket)
    @Test fun talkingGeneric() = talking("talkingGeneric", genericNote)
    @Test fun talkingMessage() {
        paparazzi.unsafeUpdateConfig(docked)
        talking("talkingMessage", Push("Garden", "The rain should ease by four."))
    }
    @Test fun dockedTalkingMovie() {
        paparazzi.unsafeUpdateConfig(docked)
        talking("dockedTalkingMovie", movieTicket)
    }
    @Test fun dockedTalkingDelivery() {
        paparazzi.unsafeUpdateConfig(docked)
        talking("dockedTalkingDelivery", delivery)
    }
    @Test fun dockedTalkingWeather() {
        paparazzi.unsafeUpdateConfig(docked)
        talking("dockedTalkingWeather", weather)
    }

    @Test fun briefs() {
        val start = morning.withHour(5).withMinute(0)
        val end = start.minusHours(6).minusMinutes(30)
        val data = listOf(weather.copy(id = WEATHER_CARD, dailyHighs = mapOf(today.day to 28)), today, reminder)
        val prefs = CardPrefs(privateBriefs = true)
        val words = paparazzi.context.briefWords()
        val evening = briefFor(end, prefs, data, start, false, words)!!
        val dawn = briefFor(start, prefs, data, null, false, words)!!
        card("windDownPortrait", evening, end, pose = poseAt(5.2, wake = 0f, sleep = 1f),
            ink = 0.6f, cardInk = CARD_NIGHT_INK, places = all + evening)
        card("morningPortrait", dawn, start, places = all + dawn)
        paparazzi.unsafeUpdateConfig(docked)
        card("morning", dawn, start, places = all + dawn, drift = Offset(1f, 1f))
        card("windDown", evening, end, pose = poseAt(5.2, wake = 0f, sleep = 1f),
            ink = 0.6f, cardInk = 0.6f, places = all + evening, drift = Offset(-1f, -1f))
        paparazzi.hearth("tomorrow") {
            StandbyLayout(time = "10:31", line = "Tomorrow · ${evening.line}", faceLabel = "",
                lightAngle = lightAngleAt(end.toLocalTime()), pose = { poseAt(5.2, wake = 0f, sleep = 1f) },
                drift = { Offset(1f, 1f) }, ink = { 0.6f })
        }
    }

    @Test fun weather() = card("weather", weather)
    @Test fun today() = card("today", today)
    @Test fun alarm() = card("alarm", alarm)
    @Test fun alarmSkipped() = card("alarmSkipped", alarm.copy(skipped = true), h24 = true)
    @Test fun phoneAlarm() = card("phoneAlarm", AlarmCard("phone-alarm", alarm.at))
    @Test fun playback() = card("playback", song)
    @Test fun musePlayback() = card("musePlayback", museSong, places = listOf(museSong))
    @Test fun paused() = card("paused", song.copy(playing = false))
    @Test fun reminder() = card("reminder", reminder)
    @Test fun reminderDone() = card("reminderDone", reminder.copy(done = true))
    // Muse's reminder card: kept with a tap, or already set because shivvy asked Muse aloud.
    private val museReminder = ReminderCard(MUSE_SLOT, "Water the plants", morning.withHour(16).withMinute(0))
    @Test fun museReminder() {
        val probe = SemanticsProbe()
        card("museReminder", museReminder, places = all + museReminder, probe = probe)
        val pane = probe.nodes.single { Props.PaneTitle in it.config }
        assertEquals("Reminder", pane.config[Props.PaneTitle])
        assertEquals(1f, pane.config[Props.TraversalIndex])
        assertEquals(listOf("Back to standby"), pane.config[SemanticsActions.CustomActions].map { it.label })
        assertEquals(1, probe.nodes.count { it.config.getOrNull(Props.ContentDescription) == listOf("Remind me") })
    }
    @Test fun museReminderKept() = card("museReminderKept", museReminder.copy(kept = true), places = all + museReminder)
    @Test fun talkingReminderSet() = talking("talkingReminderSet", museReminder.copy(title = "Stretch", at = morning.plusMinutes(20), kept = true))
    @Test fun delivery() = card("delivery", delivery)
    @Test fun generic() = card("generic", genericNote, places = listOf(genericNote))
    @Test fun fallbackUnknown() = card("fallbackUnknown", fallbackNote, places = listOf(fallbackNote))
    @Test fun genericLong() = card(
        "genericLong",
        Push(
            "Evening check-in",
            "Contai stays clear through tonight with a gentle coastal breeze. Your morning walk at five should be cool and quiet, with sunrise just after six.",
        ),
        places = listOf(genericNote),
    )
    @Test fun movieTicket() = card("movieTicket", movieTicket, places = all + movieTicket)
    @Test fun movieShowtimes() = card("movieShowtimes", movieShowtimes, places = listOf(movieShowtimes))
    @Test fun movieMinimal() = card("movieMinimal", movieMinimal, places = listOf(movieMinimal))
    private fun nightCard(name: String, selected: Card, places: List<Card> = all) = card(
        name, selected, at = night, pose = poseAt(5.2, wake = 1f, sleep = 1f),
        ink = 0.64f, cardInk = CARD_NIGHT_INK, places = places,
    )

    @Test fun reminderAtNight() = nightCard("reminderAtNight", reminder)
    @Test fun weatherAtNight() = nightCard("weatherAtNight", weather)
    @Test fun playbackAtNight() = nightCard("playbackAtNight", song)
    @Test fun dockedWeatherAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        nightCard("dockedWeatherAtNight", weather)
    }
    @Test fun dockedPlaybackAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        nightCard("dockedPlaybackAtNight", song)
    }

    @Test fun longNamesLargeText() {
        val longCity = weather.copy(place = "Santiago de Compostela, Galicia, Spain")
        val longTrack = song.copy(
            title = "The Last Train Home Along the Coast (Live at the Harbour Theatre)",
            artist = "June and the Midnight Harbour Orchestra",
        )
        fun pictures(orientation: String, device: DeviceConfig) {
            paparazzi.unsafeUpdateConfig(device.copy(fontScale = 2f))
            card("${orientation}Weather", longCity)
            nightCard("${orientation}WeatherAtNight", longCity)
            card("${orientation}Playback", longTrack)
            nightCard("${orientation}PlaybackAtNight", longTrack)
        }
        pictures("portrait", onePlus7)
        pictures("docked", docked)
    }

    @Test fun movieAtNight() = nightCard("movieAtNight", movieTicket, listOf(movieTicket))

    @Test fun dockedMovieAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        nightCard("dockedMovieAtNight", movieShowtimes, listOf(movieShowtimes))
    }

    @Test fun movieLongest() {
        val longestMovie = MovieCard(
            "ml", "Everything Everywhere All at Once", "INOX Garden Mall City Centre",
            LocalDate.of(2026, 12, 30),
            listOf(LocalTime.of(10, 15), LocalTime.of(14, 30), LocalTime.of(18, 45), LocalTime.of(22, 30)),
            "Dolby Atmos · English",
        )
        card("movieLongest", longestMovie, h24 = true, drift = Offset(1f, 1f), places = listOf(weather, longestMovie))
    }
    @Test fun dockedControls() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedAlarm", alarm, drift = Offset(-1f, -1f))
        talking("dockedTalkingPlayback", song)
        talking("dockedTalkingToday", today)
        talking("dockedTalkingReminder", museReminder)
    }

    /** Either way up, at both drift extremes, every touch a card offers is a full finger wide and on screen. */
    @Test fun touchTargets() {
        val targetPx = 48 * 420 / 160
        for ((way, device) in listOf("upright" to onePlus7, "docked" to docked)) {
            paparazzi.unsafeUpdateConfig(device)
            listOf(alarm to 1, song to 3, reminder to 2, JournalCard("j", today.day, emptyList()) to 1).forEachIndexed { i, (shown, touches) ->
                listOf(Offset(-1f, -1f), Offset(1f, 1f)).forEachIndexed { j, drift ->
                    val probe = SemanticsProbe()
                    card("${way}Targets$i$j", shown, drift = drift, probe = probe)
                    val taps = probe.nodes.filter { SemanticsActions.OnClick in it.config }
                    assertEquals("$way ${shown.kind}", touches, taps.size)
                    val reach = taps + probe.nodes.filter { SemanticsActions.SetProgress in it.config }
                    assertEquals(if (shown == song) touches + 1 else touches, reach.size)
                    reach.forEach {
                        val b = it.bounds
                        check(b.width >= targetPx - 1 && b.height >= targetPx - 1) { "Small target $b on ${shown.kind}" }
                        check(b.left >= 0 && b.right <= device.screenWidth && b.top >= 0 && b.bottom <= device.screenHeight) { "Off screen $b" }
                    }
                    for (a in reach.indices) for (c in a + 1 until reach.size) check(!reach[a].bounds.overlaps(reach[c].bounds)) { "Touches overlap on ${shown.kind}" }
                }
            }
        }
    }

    @Test fun dockedMovie() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedMovie", movieTicket, places = listOf(movieTicket))
    }
    @Test fun dockedDelivery() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedDelivery", delivery, places = all)
    }
    @Test fun dockedToday() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedToday", today, places = all)
    }
    @Test fun dockedReminder() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedReminder", museReminder, places = all + museReminder)
    }
    @Test fun dockedGeneric() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedGeneric", genericNote, places = listOf(genericNote))
    }
    @Test fun twentyFour() = card("twentyFour", weather, h24 = true)

    // Same pixels as arriving, but the closed deck must already be absent from traversal.
    @Test fun receding() {
        val probe = SemanticsProbe()
        card("receding", reminder, compact = 0.45f, probe = probe, active = false)
        assertEquals(false, probe.nodes.any { Props.PaneTitle in it.config || Props.Selected in it.config ||
            it.config.getOrNull(Props.ContentDescription) == listOf("Back to standby") })
    }

    @Test fun arriving() = card("arriving", reminder, compact = 0.45f)

    @Test fun atNight() = card(
        "atNight", alarm, at = night, pose = poseAt(5.2, wake = 1f, sleep = 1f), ink = 0.64f, cardInk = 0.6f,
    )

    // The furthest the drift goes with a card up: nothing may leave the screen.
    @Test fun cardCorner() = card("cardCorner", today, drift = Offset(1f, 1f))
    @Test fun cardCornerUp() = card("cardCornerUp", weather, drift = Offset(-1f, -1f))

    // The longest words a card might be given.
    @Test fun longest() = card(
        "longest",
        ReminderCard("r", "Call the passport office about the renewal appointment before they close for the day", morning),
        places = listOf(weather, reminder),
    )

    @Test fun dockedCard() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedCard", song)
    }

    @Test fun dockedOpening() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedOpening", weather, compact = 0.7f)
    }

    @Test fun dockedWeather() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedWeather", weather)
    }

    // Standby, filled in: today's temperature beside the date, and the next alarm below.
    @Test fun standbyFilled() = paparazzi.hearth("standbyFilled") {
        StandbyLayout(
            "9:10", "Sun, 27 December", "", lightAngleAt(LocalTime.of(9, 10)), { FacePose() }, { Offset.Zero }, { 0.82f },
            lineInk = { 0.82f }, weather = "23°", alarm = "5:00 am",
        )
    }

    @Test fun standbyFilledNight() = filledNight("standbyFilledNight")

    @Test fun dockedStandbyFilledNight() {
        paparazzi.unsafeUpdateConfig(docked)
        filledNight("dockedStandbyFilledNight")
    }

    private fun filledNight(name: String) = paparazzi.hearth(name) {
        StandbyLayout(
            "11:18", "Sunday, 27 December", "", lightAngleAt(LocalTime.of(23, 18)), { FacePose(eyeOpen = 0f, sleep = 1f) },
            { Offset(1f, 1f) }, { 0.64f }, alarm = "5:00 am",
        )
    }

    // Straight from the phone's data through the feed: what shivvy sees on a swipe, with no Muse involved.
    private val phone get() = CardFeed(save = {}, remove = {}, words = { paparazzi.context.getString(it) }).cards(
        CardData(
            morning.toLocalDate(),
            listOf(
                AgendaItem("Interview prep", morning.withHour(11).withMinute(0).toInstant(), false),
                AgendaItem("Mock call", morning.withHour(16).withMinute(30).toInstant(), false),
            ),
            Weather(CardPrefs().weatherCity, 22.6, 2), morning.plusHours(20),
            listOf(Reminder("Stretch", morning.withHour(9).withMinute(0).toInstant())),
        ),
        zone,
    )
    private val phoneDeck get() = deckOf(withPhoneAlarm(phone, morning.plusHours(20), morning), CardPrefs())

    @Test fun dockedPhoneWeather() {
        paparazzi.unsafeUpdateConfig(docked)
        card("dockedPhoneWeather", phoneDeck[0], places = phoneDeck, drift = Offset(-1f, 1f))
    }

    @Test fun dockedCustomize() {
        paparazzi.unsafeUpdateConfig(docked)
        val probe = SemanticsProbe()
        paparazzi.hearth("customize") {
            Customize(CardPrefs(shown = CardKind.entries.toSet() - CardKind.Delivery), h24 = false,
                onChange = {}, onDone = {}, modifier = Modifier.captureSemantics(probe))
        }
        assertEquals("Customize", probe.nodes.single { Props.PaneTitle in it.config }.config[Props.PaneTitle])
        val names = listOf("Hearth") + ClockGallery.map { it.label }
        val choices = probe.nodes.filter {
            it.config.getOrNull(Props.Role) == Role.RadioButton &&
                it.config.getOrNull(Props.Text)?.singleOrNull()?.text in names
        }
        assertEquals(names, choices.map { it.config[Props.Text].single().text })
        assertEquals("Hearth", choices.single { it.config[Props.Selected] }.config[Props.Text].single().text)
        assertEquals(true, choices.all { SemanticsActions.OnClick in it.config })
        val columns = listOf("Cards", "Standby").map { title ->
            val heading = probe.nodes.single {
                Props.Heading in it.config && it.config.getOrNull(Props.Text)?.singleOrNull()?.text == title
            }
            probe.nodes.single { it.id == heading.parentId && it.config.getOrNull(Props.IsTraversalGroup) == true }
        }
        assertEquals(2, columns.distinct().size)
    }

    @Test fun phoneWeather() = card("phoneWeather", phoneDeck[0], places = phoneDeck)
    @Test fun phoneToday() = card("phoneToday", phoneDeck[1], places = phoneDeck)
    @Test fun phoneDeckAlarm() = card("phoneDeckAlarm", phoneDeck[2], places = phoneDeck)
    @Test fun phoneReminder() = card("phoneReminder", phoneDeck[3], places = phoneDeck)

    @Test fun updateAvailable() = paparazzi.hearth("update") {
        Box(Modifier.fillMaxSize().background(Color.Black).padding(28.dp)) {
            com.sh1vvy.companion.cards.ReleaseCard("v0.0.2", "", downloading = false, ready = false) {}
        }
    }

    @Test fun customizeDisplay() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(screenHeight = 4000))
        paparazzi.hearth("display") {
            Customize(CardPrefs(), h24 = false, onChange = {}, onDone = {})
        }
    }

    @Test fun customize() = paparazzi.hearth("customize") {
        Customize(CardPrefs(shown = CardKind.entries.toSet() - CardKind.Delivery), h24 = false, onChange = {}, onDone = {})
    }

    // Every group at once, on a screen tall enough to need no scrolling, so the whole of it can be checked.
    @Test fun customizeWhole() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(screenHeight = 4100))
        paparazzi.hearth("customizeWhole") {
            Customize(CardPrefs(shown = CardKind.entries.toSet() - CardKind.Delivery, liveMusic = true), h24 = false, onChange = {}, onDone = {})
        }
    }

    @Test fun dockedCustomizeWhole() {
        paparazzi.unsafeUpdateConfig(docked.copy(screenHeight = 2250))
        paparazzi.hearth("dockedCustomizeWhole") {
            Customize(CardPrefs(shown = CardKind.entries.toSet() - CardKind.Delivery, liveMusic = true), h24 = false, onChange = {}, onDone = {})
        }
    }

    @Test fun largeText() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        paparazzi.hearth("settings") {
            Customize(CardPrefs(), h24 = false, onChange = {}, onDone = {})
        }
        talking("playback", song)
        paparazzi.unsafeUpdateConfig(docked.copy(fontScale = 2f))
        card("weather", weather, drift = Offset(1f, 1f))
    }

    @Test fun customizeGroups() {
        // Extend the viewport through the update controls and night note.
        fun snapshot(name: String) = paparazzi.hearth(name) {
            Customize(CardPrefs(clock24 = true, liveMusic = true), h24 = true, onChange = {}, onDone = {}, musicAccess = true)
        }
        paparazzi.unsafeUpdateConfig(onePlus7.copy(screenHeight = 7400))
        snapshot("portrait")
        paparazzi.unsafeUpdateConfig(onePlus7.copy(screenWidth = 2340, screenHeight = 4600))
        snapshot("docked")
    }
}
