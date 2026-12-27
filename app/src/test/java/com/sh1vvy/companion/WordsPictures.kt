package com.sh1vvy.companion

import androidx.compose.ui.geometry.Offset
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.cards.Card
import com.sh1vvy.companion.cards.CardStage
import com.sh1vvy.companion.cards.MUSE_SLOT
import com.sh1vvy.companion.cards.PlaybackCard
import com.sh1vvy.companion.cards.Push
import com.sh1vvy.companion.cards.ReminderCard
import com.sh1vvy.companion.cards.TodayCard
import com.sh1vvy.companion.cards.WeatherCard
import com.sh1vvy.companion.cards.WordScreen
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.standby.CARD_NIGHT_INK
import com.sh1vvy.companion.standby.StandbyLayout
import com.sh1vvy.companion.standby.lightAngleAt
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Cards as scattered words, docked sideways at the OnePlus 7's size. Made-up content throughout. */
class WordsPictures {
    private val docked = DeviceConfig(
        screenWidth = 2340, screenHeight = 1080, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false, orientation = ScreenOrientation.LANDSCAPE,
    )

    @get:Rule val paparazzi = Paparazzi(deviceConfig = docked, theme = "android:Theme.Material.NoActionBar")

    private val zone = ZoneId.of("Asia/Kolkata")
    private val morning = ZonedDateTime.of(2026, 12, 27, 9, 10, 0, 0, zone)

    private fun words(name: String, card: Card, at: ZonedDateTime = morning, ink: Float = 1f, drift: Offset = Offset.Zero) =
        paparazzi.hearth(name) {
            val time = "${(at.hour + 11) % 12 + 1}:%02d".format(at.minute)
            StandbyLayout(
                time = time, line = "Sunday, 27 December", faceLabel = "", lightAngle = lightAngleAt(at.toLocalTime()),
                pose = { FacePose() }, drift = { drift }, ink = { 0.82f },
                cards = CardStage({ 1f }, fullScreen = true) {
                    WordScreen(card, at, 0L, false, time, reveal = { 1f }, ink = { ink })
                },
            )
        }

    @Test fun weather() = words("weather", WeatherCard("w", "Contai", 21, "Cloudy", 26, 18))
    @Test fun weatherSunnyLongTown() = words("weatherLongTown", WeatherCard("w", "Thiruvananthapuram", 31, "Mostly sunny", 33, 25))
    @Test fun weatherRain() = words("weatherRain", WeatherCard(MUSE_SLOT, "Kolkata", 19, "Light rain showers"))

    @Test fun music() = words("music", PlaybackCard(MUSE_SLOT, "Hong Kong", "The Weeknd", 232, 134, 0L, playing = true))
    @Test fun musicLocalLongTitle() = words(
        "musicLocalLongTitle", PlaybackCard("p", "Everything In Its Right Place", "Radiohead", 251, 74, 0L, playing = false),
    )

    @Test fun reminder() = words("reminder", ReminderCard("r", "Call Maa", morning.withHour(19).withMinute(30)))
    @Test fun reminderMuse() = words("reminderMuse", ReminderCard(MUSE_SLOT, "Send the portfolio to Riya before lunch", morning.plusMinutes(48)))
    @Test fun reminderKept() = words("reminderKept", ReminderCard(MUSE_SLOT, "Water the plants", morning.plusDays(1).withHour(7).withMinute(0), kept = true))

    @Test fun today() = words(
        "today",
        TodayCard(
            "t", LocalDate.of(2026, 12, 27),
            listOf(
                TodayCard.Event(null, "Winter break"),
                TodayCard.Event(LocalTime.of(10, 0), "Portfolio review"),
                TodayCard.Event(LocalTime.of(17, 30), "Weekly planning"),
            ),
        ),
    )
    @Test fun todayClear() = words("todayClear", TodayCard("t", LocalDate.of(2026, 12, 27), emptyList()))

    @Test fun message() = words("message", Push("Garden", "The rain should ease by four, so the evening walk is clear."))
    @Test fun messageFlight() = words("messageFlight", Push("IndiGo 6E", "On time · Boarding at Gate 4 from 6:15 pm"))
    @Test fun messageShort() = words("messageShort", Push("", "Dinner's ready"))

    @Test fun night() = words(
        "night", WeatherCard("w", "Contai", 17, "Clear", 26, 15),
        at = morning.withHour(23).withMinute(18), ink = CARD_NIGHT_INK, drift = Offset(1f, -1f),
    )
}
