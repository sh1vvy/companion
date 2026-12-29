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
import com.sh1vvy.companion.standby.Listening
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
    private fun ring(name: String, at: LocalTime, since: Double, sleep: Float = 0f) = paparazzi.hearth(name) {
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

    private fun inCall(
        name: String,
        line: String,
        pose: FacePose,
        elapsed: String?,
        at: LocalTime = LocalTime.of(20, 42),
        drift: Offset = Offset.Zero,
        camera: State? = null,
        time: String = "8:42",
        listening: Listening? = null,
    ) =
        paparazzi.hearth(name) {
            StandbyLayout(
                time, line, "", lightAngleAt(at), { pose }, { drift }, { 0.6f }, lineInk = { 0.85f },
                listening = listening,
                call = CallStrip(elapsed, camera?.let { CameraSwitch(it) {} }) {},
            )
        }

    private fun heard(width: Float, height: Float, night: Float = 0f) = Listening().apply {
        on = true
        this.night = night
        dim = 1f - 0.65f * night
        val words = ArrayDeque(listOf(0.35f to "put", 0.6f to "the", 0.85f to "kettle", 1.15f to "on"))
        val so = mutableListOf<String>()
        var t = 0f
        while (t < 1.55f) {
            while (words.isNotEmpty() && words.first().first <= t) {
                so += words.removeFirst().second
                hear(so, done = false)
            }
            voice = ListeningTest.speech(t.toDouble())
            advance(1f / 60)
            t += 1f / 60
        }
    }

    /** Muse part of the way through an answer, the last word still in the air. */
    private fun answering() = Listening().apply {
        replying = true
        say("Done. Lunch is at one, and Ana knows.\n")
        repeat(165) { advance(1f / 60) }
    }

    @Test fun answeringDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall("answeringDocked", "Speaking", FacePose(wake = 1f).talking(1.2, 0f, 0f, 1f, 0.8f), "0:21", listening = answering())
    }

    @Test fun answeringPortrait() = inCall("answering", "Speaking", FacePose(wake = 1f).talking(1.2, 0f, 0f, 1f, 0.8f), "0:21", listening = answering())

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

    @Test fun missed() = paparazzi.hearth("missed") {
        StandbyLayout(
            "9:14", "Muse called · Tap my face to call back", "", lightAngleAt(LocalTime.of(9, 14)),
            { FacePose() }, { Offset(-1f, -1f) }, { 0.82f },
        )
    }

    @Test fun ringingLargeText() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        ring("ringingLargeText", LocalTime.of(16, 40), 0.6)
    }

    @Test fun ringingDockedLargeText() {
        paparazzi.unsafeUpdateConfig(docked.copy(fontScale = 2f))
        ring("ringingDockedLargeText", LocalTime.of(16, 40), 0.6)
    }

    @Test fun missedDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        paparazzi.hearth("missedDocked") {
            StandbyLayout(
                "20:08", stringResource(R.string.call_missed), "", lightAngleAt(LocalTime.of(20, 8)),
                { FacePose() }, { Offset(1f, -1f) }, { 0.82f }, wakeWord = Wake.Off,
            )
        }
    }

    @Test fun missedAtNight() = paparazzi.hearth("missedAtNight") {
        StandbyLayout(
            "2:16", stringResource(R.string.call_missed), "", lightAngleAt(LocalTime.of(2, 16)),
            { FacePose(eyeOpen = 0f, sleep = 1f) }, { Offset(-1f, -1f) }, { 0.64f },
        )
    }

    @Test fun missedDockedAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        paparazzi.hearth("missedDockedAtNight") {
            StandbyLayout(
                "2:16", stringResource(R.string.call_missed), "", lightAngleAt(LocalTime.of(2, 16)),
                { FacePose(eyeOpen = 0f, sleep = 1f) }, { Offset(1f, -1f) }, { 0.64f }, wakeWord = Wake.Off,
            )
        }
    }

    @Test fun connectingAtNight() = inCall(
        "connectingAtNight", "One moment", poseAt(5.2, wake = 1f, sleep = 1f).talking(1.2, 0f, 0f, 0f, 0f),
        null, LocalTime.of(2, 16), time = "2:16",
    )

    @Test fun connectingDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall("connectingDocked", "One moment", FacePose(wake = 1f).talking(1.2, 0f, 0f, 0f, 0f), null)
    }

    @Test fun connectingDockedAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall(
            "connectingDockedAtNight", "One moment", poseAt(5.2, wake = 1f, sleep = 1f).talking(1.2, 0f, 0f, 0f, 0f),
            null, LocalTime.of(2, 16), time = "2:16",
        )
    }

    @Test fun callListeningField() = inCall(
        "callListeningField", "I’m listening", FacePose(wake = 1f).talking(1.2, 1f, 0f, 0f, 0f),
        "5:59:59", drift = Offset(1f, 1f), listening = heard(1080f, 2340f),
    )

    @Test fun callListeningAtNight() = inCall(
        "callListeningAtNight", "I’m listening", poseAt(5.2, wake = 1f, sleep = 1f).talking(1.2, 1f, 0f, 0f, 0f),
        "0:42", LocalTime.of(2, 16), time = "2:16", listening = heard(1080f, 2340f, night = 1f),
    )

    @Test fun callDockedListeningField() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall(
            "callDockedListeningField", "I’m listening", FacePose(wake = 1f).talking(1.2, 1f, 0f, 0f, 0f),
            "5:59:59", drift = Offset(1f, 1f), listening = heard(2340f, 1080f),
        )
    }

    @Test fun callDockedListeningAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall(
            "callDockedListeningAtNight", "I’m listening", poseAt(5.2, wake = 1f, sleep = 1f).talking(1.2, 1f, 0f, 0f, 0f),
            "1:07", LocalTime.of(2, 16), time = "2:16", listening = heard(2340f, 1080f, night = 1f),
        )
    }

    @Test fun callThinkingAtNight() = inCall(
        "callThinkingAtNight", "Thinking", poseAt(5.2, wake = 1f, sleep = 1f).talking(1.2, 0f, 1f, 0f, 0f),
        "2:31", LocalTime.of(2, 16), time = "2:16",
    )

    @Test fun callDockedThinking() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall("callDockedThinking", "Thinking", FacePose(wake = 1f).talking(1.2, 0f, 1f, 0f, 0f), "2:31")
    }

    @Test fun callDockedThinkingAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall(
            "callDockedThinkingAtNight", "Thinking", poseAt(5.2, wake = 1f, sleep = 1f).talking(1.2, 0f, 1f, 0f, 0f),
            "2:31", LocalTime.of(2, 16), time = "2:16",
        )
    }

    @Test fun callDockedSpeaking() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall("callDockedSpeaking", "Speaking", FacePose(wake = 1f).talking(1.2, 0f, 0f, 1f, 0.8f), "14:09")
    }

    @Test fun callDockedSpeakingAtNight() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall(
            "callDockedSpeakingAtNight", "Speaking", poseAt(5.2, wake = 1f, sleep = 1f).talking(1.2, 0f, 0f, 1f, 0.4f),
            "3:12", LocalTime.of(2, 16), time = "2:16",
        )
    }

    @Test fun callDockedLongCorner() {
        paparazzi.unsafeUpdateConfig(docked)
        inCall(
            "callDockedLongCorner", "Tap End, or my face, to hang up",
            FacePose(wake = 1f).talking(1.2, 1f, 0f, 0f, 0f), "5:59:59", drift = Offset(1f, 1f),
        )
    }

    @Test fun callLargeText() {
        paparazzi.unsafeUpdateConfig(onePlus7.copy(fontScale = 2f))
        inCall(
            "callLargeText", "Tap End, or my face, to hang up",
            FacePose(wake = 1f).talking(1.2, 1f, 0f, 0f, 0f), "5:59:59", drift = Offset(1f, 1f),
        )
    }

    @Test fun callDockedLargeText() {
        paparazzi.unsafeUpdateConfig(docked.copy(fontScale = 2f))
        inCall(
            "callDockedLargeText", "Tap End, or my face, to hang up",
            FacePose(wake = 1f).talking(1.2, 1f, 0f, 0f, 0f), "5:59:59", drift = Offset(1f, 1f),
        )
    }
}
