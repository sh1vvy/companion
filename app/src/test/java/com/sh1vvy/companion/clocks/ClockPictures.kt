package com.sh1vvy.companion.clocks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.hearth
import org.junit.Rule
import org.junit.Test
import java.time.LocalTime

/** The clock gallery at the OnePlus 7's size, sideways: `./gradlew :app:recordPaparazziDebug`. */
class ClockPictures {
    private val docked = DeviceConfig(
        screenWidth = 2340, screenHeight = 1080, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false, orientation = ScreenOrientation.LANDSCAPE,
    )

    @get:Rule val paparazzi = Paparazzi(deviceConfig = docked, theme = "android:Theme.Material.NoActionBar")

    private val afternoon = ClockMoment(
        LocalTime.of(16, 27), h24 = false, day = "Sat", date = "27 Dec",
        temp = "24°", sky = "clear", next = "5:30 pm   Dentist",
    )
    private val words = RotationWords("next", "Dentist at 5:30.", "Hargrave Street, about 18 minutes away.")

    private fun draw(name: String, face: ClockFace, moment: ClockMoment = afternoon, rotation: Float = 0f, words: RotationWords? = null, mood: CloudMood? = null) =
        paparazzi.hearth(name) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                ClockScreen(face, moment, mood = mood, words = words, labels = ClockLabels(), rotation = { rotation })
            }
        }

    @Test fun dot() {
        draw("dot", ClockFace.Dot, afternoon.copy(time = LocalTime.of(11, 4)))
        draw("dot_24h_bare", ClockFace.Dot, ClockMoment(LocalTime.of(21, 58), h24 = true, day = "Sat", date = "27 Dec"))
    }

    @Test fun tall() {
        draw("tall", ClockFace.Tall)
        draw("tall_wide_time", ClockFace.Tall, afternoon.copy(time = LocalTime.of(22, 48), h24 = true))
    }

    @Test fun word() {
        draw("word", ClockFace.Word, afternoon.copy(time = LocalTime.of(11, 14)))
        draw("word_longest", ClockFace.Word, afternoon.copy(time = LocalTime.of(19, 57)))
    }

    @Test fun standBy() {
        draw("standby", ClockFace.StandBy, afternoon.copy(time = LocalTime.of(9, 41)))
        draw("standby_wide_time", ClockFace.StandBy, afternoon.copy(time = LocalTime.of(12, 48), next = "Lunch with Ana at the riverside café on Marine Drive"))
    }

    @Test fun blob() = draw("blob", ClockFace.Blob, afternoon.copy(time = LocalTime.of(15, 10)))

    @Test fun night() = draw("night", ClockFace.Night, afternoon.copy(time = LocalTime.of(1, 52), alarm = "7:00 am"))

    /** Every face as its corner miniature, alone, then with the words beside it. */
    @Test fun corner() {
        for (face in ClockGallery) {
            paparazzi.hearth("corner_${face.id}") {
                Box(Modifier.fillMaxSize().background(Color.Black)) { CornerClock(face, afternoon) }
            }
        }
    }

    @Test fun rotation() {
        draw("rotation_tall_words", ClockFace.Tall, afternoon.copy(time = LocalTime.of(11, 18)), 1f, words)
        draw("rotation_dot_words", ClockFace.Dot, afternoon, 1f, RotationWords("next", "Lunch with Ana", "12:30, the riverside café."))
        draw("rotation_blob_words", ClockFace.Blob, afternoon, 1f, RotationWords("playing", "Nils Frahm · Says"))
        draw("rotation_dot_flowing", ClockFace.Dot, afternoon, 0.5f, words)
    }

    /** The shell as standby uses it: drifted to a corner and dimmed for the idle hours. */
    @Test fun standbyShell() {
        paparazzi.hearth("shell_dot_drift_dim") {
            ClockStandby(ClockFace.Dot, afternoon, drift = { Offset(1f, -1f) }, ink = { 0.6f }, words = null, shift = Offset(3f, 2f))
        }
    }
}
