package com.sh1vvy.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.cards.Customize
import com.sh1vvy.companion.cards.JournalWrite
import com.sh1vvy.companion.face.Avatar
import com.sh1vvy.companion.face.poseAt
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/** Sheets mid-rise: `./gradlew :app:recordPaparazziDebug`. */
class OverlayPictures {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420), softButtons = false,
    )
    private val docked = onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE)

    @get:Rule val paparazzi = Paparazzi(deviceConfig = docked, theme = "android:Theme.Material.NoActionBar")

    @Composable
    private fun OverStandby(rise: Float, page: @Composable () -> Unit) = Box(
        Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center,
    ) {
        Avatar({ poseAt(2.0, 1f, 0f) }, 0f, Modifier.size(280.dp))
        SheetFrame(rise) { page() }
    }

    @Test fun customizeRising() = paparazzi.snapshot {
        OverStandby(.55f) { Customize(CardPrefs(), h24 = false, onChange = {}, onDone = {}) }
    }

    @Test fun journalRising() = paparazzi.snapshot {
        OverStandby(.4f) {
            JournalWrite(LocalDate.of(2026, 12, 27), "", "", evening = true, onTitle = {}, onBody = {}, onSave = {}, onCancel = {})
        }
    }

    @Test fun customizeRisingPortrait() {
        paparazzi.unsafeUpdateConfig(onePlus7)
        paparazzi.snapshot { OverStandby(.7f) { Customize(CardPrefs(), h24 = false, onChange = {}, onDone = {}) } }
    }
}
