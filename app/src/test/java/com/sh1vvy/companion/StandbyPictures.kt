package com.sh1vvy.companion

import androidx.compose.ui.geometry.Offset
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.standby.StandbyLayout
import com.sh1vvy.companion.standby.lightAngleAt
import org.junit.Rule
import org.junit.Test
import java.time.LocalTime

/** Draws the standby screen at the OnePlus 7's size: `./gradlew :app:recordPaparazziDebug`. */
class StandbyPictures {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false,
    )

    @get:Rule val paparazzi = Paparazzi(deviceConfig = onePlus7, theme = "android:Theme.Material.NoActionBar")

    private fun draw(name: String, time: String, line: String, at: LocalTime, pose: FacePose, ink: Float, drift: Offset = Offset.Zero) =
        paparazzi.snapshot(name) {
            StandbyLayout(time, line, "", lightAngleAt(at), { pose }, { drift }, { ink })
        }

    @Test fun morning() = draw("morning", "7:10", "Sunday, 27 December", LocalTime.of(7, 10), FacePose(gazeX = 0.4f), 0.82f)

    @Test fun evening() = draw("evening", "8:42", "Alarm at 5:00 AM", LocalTime.of(20, 42), FacePose(), 0.82f)

    @Test fun awake() = draw("awake", "8:42", "Alarm at 5:00 AM", LocalTime.of(20, 42), FacePose(wake = 1f), 1f)

    @Test fun asleep() = draw("asleep", "11:48", "Alarm at 5:00 AM", LocalTime.of(23, 48), FacePose(eyeOpen = 0f, sleep = 1f), 0.64f)

    @Test fun woken() = draw("woken", "2:16", "Alarm at 5:00 AM", LocalTime.of(2, 16), poseAt(5.2, wake = 1f, sleep = 1f), 0.82f)

    @Test fun docked() {
        paparazzi.unsafeUpdateConfig(
            onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE),
        )
        draw("docked", "4:05", "Saturday, 26 December", LocalTime.of(16, 5), FacePose(), 0.82f)
    }

    // The furthest the drift goes, with the widest clock and date: nothing may leave the screen.
    @Test fun corner() = draw("corner", "20:08", "Wednesday, 30 September", LocalTime.of(20, 8), FacePose(), 0.6f, Offset(1f, 1f))

    @Test fun dockedCorner() {
        paparazzi.unsafeUpdateConfig(
            onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE),
        )
        draw("dockedCorner", "20:08", "Wednesday, 30 September", LocalTime.of(20, 8), FacePose(), 0.6f, Offset(1f, -1f))
    }
}
