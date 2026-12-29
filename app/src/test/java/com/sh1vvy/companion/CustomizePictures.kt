package com.sh1vvy.companion

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.clocks.ClockFace
import com.sh1vvy.companion.cards.CardKind
import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.Customize
import com.sh1vvy.companion.cards.ReleaseCard
import com.sh1vvy.companion.cards.RingAlert
import org.junit.Rule
import org.junit.Test
import java.time.LocalTime

/** Customize groups across orientations, day/night, large text and scrolled states: `./gradlew :app:recordPaparazziDebug`. */
class CustomizePictures {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false, nightMode = NightMode.NOTNIGHT,
    )
    private val onePlus7Night = onePlus7.copy(nightMode = NightMode.NIGHT)
    private val docked = onePlus7.copy(
        screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE,
    )
    private val dockedNight = docked.copy(nightMode = NightMode.NIGHT)

    @get:Rule val paparazzi = Paparazzi(deviceConfig = onePlus7, theme = "android:Theme.Material.NoActionBar")

    private val expanded = CardPrefs(
        liveMusic = true,
        recedeAfterS = 60,
        ringAlert = RingAlert.Vibrate,
        ringAway = true,
        eveningPrompt = true,
        museJournal = true,
        proximity = true,
        motion = true,
        windDown = true,
        bedtime = LocalTime.of(22, 30),
        privateBriefs = true,
    )

    private fun draw(
        name: String,
        prefs: CardPrefs = expanded,
        h24: Boolean = false,
        musicAccess: Boolean = false,
        scrollPx: Int = 0,
    ) = paparazzi.hearth(name) {
        Customize(
            prefs = prefs,
            h24 = h24,
            onChange = {},
            onDone = {},
            musicAccess = musicAccess,
            scrollState = ScrollState(scrollPx),
        )
    }

    // Portrait (day): scrolled from top through Standby, Sensors/OLED, Calls, Journal, Wind down and Updates.
    @Test fun portraitTopDay() = draw("portraitTopDay", musicAccess = false, scrollPx = 0)
    @Test fun portraitStandbyDisplayDay() = draw("portraitStandbyDisplayDay", musicAccess = true, scrollPx = 1950)
    @Test fun portraitCallsJournalDay() = draw("portraitCallsJournalDay", musicAccess = true, scrollPx = 3900)
    @Test fun portraitBottomDay() = draw("portraitBottomDay", musicAccess = true, scrollPx = Int.MAX_VALUE)

    // Portrait (night mode + wind-down states: 12h expanded, 24h expanded, wind-down off, weather off).
    @Test fun portraitTopNight() {
        paparazzi.unsafeUpdateConfig(onePlus7Night)
        draw("portraitTopNight", prefs = expanded.copy(shown = CardKind.entries.toSet() - CardKind.Weather), scrollPx = 0)
    }

    @Test fun portraitBottomNight() {
        paparazzi.unsafeUpdateConfig(onePlus7Night)
        draw("portraitBottomNight", prefs = expanded.copy(clock24 = true), h24 = true, musicAccess = true, scrollPx = Int.MAX_VALUE)
    }

    @Test fun portraitWindDownOff() = draw(
        "portraitWindDownOff",
        prefs = expanded.copy(windDown = false, ringAlert = RingAlert.Silent),
        scrollPx = Int.MAX_VALUE,
    )

    // Landscape (day): two-column layout scrolled top, mid, and bottom.
    @Test fun landscapeTopDay() {
        paparazzi.unsafeUpdateConfig(docked)
        draw("landscapeTopDay", musicAccess = false, scrollPx = 0)
    }

    @Test fun landscapeMidDay() {
        paparazzi.unsafeUpdateConfig(docked)
        draw("landscapeMidDay", musicAccess = true, scrollPx = 1250)
    }

    @Test fun landscapeLowerDay() {
        paparazzi.unsafeUpdateConfig(docked)
        draw("landscapeLowerDay", musicAccess = true, scrollPx = 2200)
    }

    @Test fun landscapeBottomDay() {
        paparazzi.unsafeUpdateConfig(docked)
        draw("landscapeBottomDay", musicAccess = true, scrollPx = Int.MAX_VALUE)
    }

    // Landscape (night mode): top and bottom scrolled states, plus wind-down collapsed.
    @Test fun landscapeTopNight() {
        paparazzi.unsafeUpdateConfig(dockedNight)
        draw("landscapeTopNight", prefs = expanded.copy(clock24 = true, clockFace = ClockFace.Dot), h24 = true, musicAccess = true, scrollPx = 0)
    }

    @Test fun landscapeBottomNight() {
        paparazzi.unsafeUpdateConfig(dockedNight)
        draw("landscapeBottomNight", prefs = expanded.copy(clock24 = true), h24 = true, musicAccess = true, scrollPx = Int.MAX_VALUE)
    }

    @Test fun landscapeWindDownOff() {
        paparazzi.unsafeUpdateConfig(docked)
        draw("landscapeWindDownOff", prefs = expanded.copy(windDown = false), scrollPx = Int.MAX_VALUE)
    }

    // Large text (2.0x) in portrait: header/cards, Standby choices, Calls/Journal, Wind down (12h & 24h) + Updates.
    @Test fun largeTextPortraitTop() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        draw("largeTextPortraitTop", scrollPx = 0)
    }

    @Test fun largeTextPortraitStandby() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        draw("largeTextPortraitStandby", scrollPx = 2800)
    }

    @Test fun largeTextPortraitCalls() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        draw("largeTextPortraitCalls", scrollPx = 6050)
    }

    @Test fun largeTextPortraitWindDown() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        draw("largeTextPortraitWindDown", scrollPx = 8150)
    }

    @Test fun largeTextPortraitBottom() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        draw("largeTextPortraitBottom", scrollPx = Int.MAX_VALUE)
    }

    @Test fun largeTextPortraitBottom24hNight() {
        paparazzi.unsafeUpdateConfig(onePlus7Night.copy(fontScale = 2f))
        draw("largeTextPortraitBottom24hNight", prefs = expanded.copy(clock24 = true), h24 = true, scrollPx = Int.MAX_VALUE)
    }

    // Large text (2.0x) in landscape: two columns top, mid, and bottom.
    @Test fun largeTextLandscapeTop() {
        paparazzi.unsafeUpdateConfig(docked.copy(fontScale = 2f))
        draw("largeTextLandscapeTop", scrollPx = 0)
    }

    @Test fun largeTextLandscapeMid() {
        paparazzi.unsafeUpdateConfig(docked.copy(fontScale = 2f))
        draw("largeTextLandscapeMid", scrollPx = 2100)
    }

    @Test fun largeTextLandscapeBottom() {
        paparazzi.unsafeUpdateConfig(dockedNight.copy(fontScale = 2f))
        draw("largeTextLandscapeBottom", scrollPx = Int.MAX_VALUE)
    }

    // Update release card states in portrait, landscape, and large text.
    @Test fun releaseStatesPortrait() = paparazzi.hearth("releaseStatesPortrait") {
        Box(Modifier.fillMaxSize().background(Color.Black).padding(28.dp)) {
            Column {
                ReleaseCard(null, stringResource(R.string.update_checking), downloading = false, ready = false, checking = true) {}
                ReleaseCard("v0.0.2", "", downloading = false, ready = false) {}
                ReleaseCard("v0.0.2", stringResource(R.string.update_downloading), downloading = true, ready = false) {}
                ReleaseCard("v0.0.2", stringResource(R.string.update_install_hint), downloading = false, ready = true) {}
                ReleaseCard(null, stringResource(R.string.update_check_failed), downloading = false, ready = false) {}
            }
        }
    }

    @Test fun releaseStatesLandscapeLargeText() {
        paparazzi.unsafeUpdateConfig(dockedNight.copy(fontScale = 2f))
        paparazzi.hearth("releaseStatesLandscapeLargeText") {
            Box(Modifier.fillMaxSize().background(Color.Black).padding(28.dp)) {
                ReleaseCard("v0.0.2", stringResource(R.string.update_install_hint), downloading = false, ready = true) {}
            }
        }
    }
}
