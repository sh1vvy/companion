package com.sh1vvy.companion

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.face.talking
import com.sh1vvy.companion.muse.Wake
import com.sh1vvy.companion.standby.CallStrip
import com.sh1vvy.companion.standby.CameraSwitch
import com.sh1vvy.companion.muse.CallCamera.State
import com.sh1vvy.companion.standby.RingingLayout
import com.sh1vvy.companion.standby.StandbyLayout
import com.sh1vvy.companion.standby.lightAngleAt
import org.junit.Rule
import org.junit.Test
import java.time.LocalTime

/** Muse calling, and the call itself, at the OnePlus 7's size: `./gradlew :app:recordPaparazziDebug`. */
class CallPictures {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420),
        softButtons = false,
    )
    private val docked = onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE)

    @get:Rule val paparazzi = Paparazzi(deviceConfig = onePlus7, theme = "android:Theme.Material.NoActionBar")

    /** [since] seconds into ringing: 0.6 has both rings of a chime out, 0.05 the first just leaving. */
    private fun ring(name: String, at: LocalTime, since: Double, sleep: Float = 0f) = paparazzi.snapshot(name) {
        RingingLayout(
            "Muse", "", lightAngleAt(at),
            { poseAt(5.2, 1f, sleep * 0.25f).talking(since, 0f, 0f, 0f, 0f, ringing = 1f) },
            { since }, {}, {}, night = sleep > 0f,
        )
    }

    @Test fun ringing() = ring("ringing", LocalTime.of(16, 40), 0.6)

    @Test fun ringingChime() = ring("ringingChime", LocalTime.of(9, 10), 0.05)

    @Test fun ringingAtNight() = ring("ringingAtNight", LocalTime.of(2, 16), 0.6, sleep = 1f)

    @Test fun ringingDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        ring("ringingDocked", LocalTime.of(16, 40), 0.6)
    }

    @Test fun ringingDockedAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        ring("ringingDockedAtNight", LocalTime.of(2, 16), 0.6, sleep = 1f)
    }

    private fun inCall(name: String, line: String, pose: FacePose, elapsed: String?, at: LocalTime = LocalTime.of(20, 42), drift: Offset = Offset.Zero, camera: State? = null) =
        paparazzi.snapshot(name) {
            StandbyLayout(
                "8:42", line, "", lightAngleAt(at), { pose }, { drift }, { 0.6f }, lineInk = { 0.85f },
                call = CallStrip(elapsed, camera?.let { CameraSwitch(it) {} }) {},
            )
        }

    @Test fun cameraOff() = inCall("cameraOff", "I’m listening", FacePose(wake = 1f), "0:04", camera = State.Off)

    @Test fun cameraLive() = inCall("cameraLive", "Speaking", FacePose(wake = 1f), "5:59:59", drift = Offset(1f, 1f), camera = State.Live)

    @Test fun cameraDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall("cameraDocked", "Thinking", FacePose(wake = 1f), "1:07", drift = Offset(-1f, -1f), camera = State.Live)
    }

    @Test fun connecting() = inCall("connecting", "One moment", FacePose(wake = 1f).talking(1.2, 0f, 0f, 0f, 0f), null)

    @Test fun callListening() = inCall("callListening", "I’m listening", FacePose(wake = 1f).talking(1.2, 1f, 0f, 0f, 0f), "0:04")

    @Test fun callThinking() = inCall("callThinking", "Thinking", FacePose(wake = 1f).talking(1.2, 0f, 1f, 0f, 0f), "2:31")

    @Test fun callSpeaking() = inCall("callSpeaking", "Speaking", FacePose(wake = 1f).talking(1.2, 0f, 0f, 1f, 0.8f), "14:09")

    // Hours in, at the furthest drift: nothing leaves the screen.
    @Test fun callLongCorner() = inCall(
        "callLongCorner", "I’m listening", FacePose(wake = 1f).talking(1.2, 1f, 0f, 0f, 0f), "5:59:59",
        drift = Offset(1f, 1f),
    )

    @Test fun callAtNight() = inCall(
        "callAtNight", "Speaking", poseAt(5.2, wake = 1f, sleep = 1f).talking(1.2, 0f, 0f, 1f, 0.4f), "3:12", LocalTime.of(2, 16),
    )

    @Test fun callDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall("callDocked", "I’m listening", FacePose(wake = 1f).talking(1.2, 1f, 0f, 0f, 0f), "1:07")
    }

    @Test fun missed() = paparazzi.snapshot("missed") {
        StandbyLayout(
            "9:14", "Muse called · Tap my face to call back", "", lightAngleAt(LocalTime.of(9, 14)),
            { FacePose() }, { Offset(-1f, -1f) }, { 0.82f },
        )
    }

    @Test fun ringingLargeText() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        ring("ringingLargeText", LocalTime.of(16, 40), 0.6)
    }

    @Test fun missedDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        paparazzi.snapshot("missedDocked") {
            StandbyLayout(
                "20:08", stringResource(R.string.call_missed), "", lightAngleAt(LocalTime.of(20, 8)),
                { FacePose() }, { Offset(1f, -1f) }, { 0.82f }, wakeWord = Wake.Off,
            )
        }
    }
}
