package com.sh1vvy.companion

import androidx.compose.ui.geometry.Offset
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.cards.museCard
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.standby.StandbyLayout
import com.sh1vvy.companion.standby.lightAngleAt
import org.junit.Rule
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** What Muse can be asked, as it would send it, laid out by its parts. Made-up content throughout. */
class AnswerPictures {
    private val upright = DeviceConfig(screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420), softButtons = false)
    private val docked = upright.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE)

    @get:Rule val paparazzi = Paparazzi(deviceConfig = docked, theme = "android:Theme.Material.NoActionBar")

    private val now = ZonedDateTime.of(2026, 12, 27, 16, 10, 0, 0, ZoneId.of("Asia/Kolkata"))

    private fun both(name: String, json: String, page: Int = 0) {
        val card = museCard(json, now, "TIDAL")
        for ((way, device) in listOf("Docked" to docked, "Upright" to upright)) {
            paparazzi.unsafeUpdateConfig(device)
            paparazzi.hearth(name + way) {
                StandbyLayout(
                    time = "4:10", line = "Sunday, 27 December", faceLabel = "", lightAngle = lightAngleAt(now.toLocalTime()),
                    pose = { FacePose() }, drift = { Offset.Zero }, ink = { .82f }, cards = cardStage(card, now, page = page),
                )
            }
        }
    }

    @Test fun films() = both("films", """{"component":"answer","title":"Three films tonight","topic":"INOX Junction","look":"reel","rows":[
        {"text":"Past Lives","times":["19:30","22:15"],"pick":true},{"text":"In the Mood for Love","times":["14:15","17:30","20:15","22:45"]},{"text":"Perfect Days","times":["18:00"]}]}""")
    @Test fun cinemas() = both("cinemas", """{"component":"answer","title":"Avengers: Doomsday today","topic":"Hindi 3D","look":"reel","rows":[
        {"text":"Regal City Centre, Longtown","times":["11:00","17:20"]},{"text":"Odeon Garden Mall, Middleham","times":["10:45","20:45"]},{"text":"Plaza Junction, Middleham","times":["09:45","10:20","12:30","23:10"]}]}""")
    private val town = List(11) { """{"text":"${listOf("Regal", "Odeon", "Plaza", "Rex")[it % 4]} ${listOf("City Centre", "Garden Mall", "Junction")[it % 3]}, ${listOf("Longtown", "Middleham")[it % 2]}","times":[${List(1 + it * 5 % 7) { t -> "\"%02d:%02d\"".format(9 + 2 * t, 5 * it) }.joinToString(",")}]}""" }
    private val everywhere = """{"component":"answer","title":"Avengers: Doomsday today","topic":"Hindi 3D","look":"reel","rows":[${town.joinToString(",")}]}"""
    @Test fun everywhereFirst() = both("everywhereFirst", everywhere)
    @Test fun everywhereSecond() = both("everywhereSecond", everywhere, page = 1)
    @Test fun everywhereLast() = both("everywhereLast", everywhere, page = -1)
    @Test fun oneCinema() = both("oneCinema", """{"component":"answer","title":"Avengers Doomsday today","note":"No English today","look":"reel","rows":[{"text":"Regal Hindi 3D","times":["11:00","17:20"]}]}""")
    @Test fun oneFilm() = both("oneFilm", """{"component":"movie","title":"Past Lives","cinema":"INOX Junction","date":"2026-12-27","format":"IMAX","timings":["10:00","13:15","16:30","19:30","22:15"]}""")
    @Test fun swapped() = both("swapped", """{"component":"today","events":[{"title":"Portfolio review","at":"17:30","was":"19:30"},{"title":"Dinner with Maa","at":"19:30","was":"17:30"},{"title":"Winter break"},{"title":"Call the bank","at":"21:00"}]}""")
    @Test fun moved() = both("moved", """{"component":"today","events":[{"title":"Dinner with Maa","at":"20:30","was":"19:30"},{"title":"Call the bank","at":"18:00"}]}""")
    @Test fun changedOne() = both("changedOne", """{"component":"answer","title":"Film moved","topic":"Tonight","rows":[{"text":"Past Lives","at":"22:15","was":"19:30","note":"INOX Junction"}]}""")
    @Test fun busyDay() = both("busyDay", """{"component":"today","events":[{"title":"Winter break"},{"title":"Portfolio review","at":"17:30"},{"title":"Groceries","at":"18:30"},{"title":"Past Lives","at":"19:30"},{"title":"Call Maa","at":"22:00"}]}""")
    @Test fun score() = both("score", """{"component":"answer","title":"India won by 6 wickets","topic":"Third T20","look":"ball","facts":[{"label":"India","value":"187/4"},{"label":"Australia","value":"183/9"},{"label":"Best","value":"Gill 82"}]}""")
    @Test fun recipe() = both("recipe", """{"component":"answer","title":"Masala chai","topic":"For two","look":"bowl","note":"Simmer for five minutes","rows":[{"text":"Milk","label":"1 cup"},{"text":"Water","label":"1 cup"},{"text":"Assam tea","label":"2 tsp"},{"text":"Ginger, crushed","label":"1 inch"},{"text":"Cardamom","label":"3 pods"}]}""")
    @Test fun flight() = both("flight", """{"component":"answer","title":"On time","topic":"IndiGo 6E 512","look":"ticket","note":"Kolkata to Bengaluru","facts":[{"label":"Leaves","value":"6:15 pm"},{"label":"Gate","value":"4"},{"label":"Lands","value":"8:50 pm"}]}""")
    @Test fun places() = both("places", """{"component":"answer","title":"Coffee near you","look":"pin","rows":[{"text":"Blue Tokai","note":"400 m","pick":true},{"text":"Roastery Coffee House","note":"1.2 km"},{"text":"Sienna Store","note":"2 km"},{"text":"Third Wave","note":"2.4 km"},{"text":"Artsy","note":"3 km"},{"text":"The Bikers Cafe","note":"3.1 km"}]}""")
    @Test fun words() = both("words", """{"component":"answer","title":"Canberra","topic":"Capital of Australia","note":"Halfway between Sydney and Melbourne"}""")
    @Test fun longest() = both("longest", """{"component":"answer","title":"Everything you asked about in one answer","topic":"A topic that is as long as it can ever be","note":"${"n".repeat(12)} ${"more words ".repeat(6)}","rows":[${List(8) { """{"text":"Row $it that says as much as forty letters","label":"A long label here","times":["10:15","12:45","16:30","19:15","21:45","23:30"],"note":"and a note","pick":${it == 6}}""" }.joinToString(",")}]}""")
}
