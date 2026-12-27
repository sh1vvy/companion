package com.sh1vvy.companion

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.sh1vvy.companion.face.poseAt
import com.sh1vvy.companion.muse.ConnectLayout
import com.sh1vvy.companion.muse.Pairing
import com.sh1vvy.companion.muse.isSdkKey
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ConnectTest {
    @Test fun `only a whole key is accepted`() {
        val shape = "mgst_" + "x".repeat(42) + "A"
        assertTrue(isSdkKey(shape))
        assertTrue(isSdkKey("  $shape\n"))
        assertFalse(isSdkKey(""))
        assertFalse(isSdkKey(shape.dropLast(1)))
        assertFalse(isSdkKey(shape + "A"))
        assertFalse(isSdkKey("my key is $shape"))
    }
}

class ConnectPictures {
    private val onePlus7 = DeviceConfig(
        screenWidth = 1080, screenHeight = 2340, xdpi = 402, ydpi = 402, density = Density(420), softButtons = false,
    )

    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = onePlus7,
        theme = "android:Theme.Material.NoActionBar",
    )

    private fun draw(name: String, pairing: Pairing, connected: Boolean = false) =
        paparazzi.snapshot(name) { ConnectLayout(pairing, connected, { poseAt(5.2, wake = 0.8f, sleep = 0f) }) }

    @Test fun key() = draw("key", Pairing.NeedsKey)
    @Test fun ready() = draw("ready", Pairing.Ready)
    @Test fun waiting() = draw("waiting", Pairing.Waiting("MuseGadget7A3F2C"))
    @Test fun connected() = draw("connected", Pairing.Paired, connected = true)
    @Test fun offline() = draw("offline", Pairing.Failed(Pairing.Why.Offline))
    @Test fun otherFailure() = draw("otherFailure", Pairing.Failed(Pairing.Why.Other))
    @Test fun failed() = draw("failed", Pairing.Failed(Pairing.Why.BluetoothOff))

    private val docked = onePlus7.copy(screenWidth = 2340, screenHeight = 1080, orientation = ScreenOrientation.LANDSCAPE)

    private fun remainingSteps() {
        draw("wrongKey", Pairing.WrongKey)
        draw("opening", Pairing.Opening)
        draw("connecting", Pairing.Paired)
        draw("permission", Pairing.Failed(Pairing.Why.NoPermission))
        draw("timeout", Pairing.Failed(Pairing.Why.TimedOut))
    }

    @Test fun portraitSteps() = remainingSteps()

    @Test fun dockedSteps() {
        paparazzi.unsafeUpdateConfig(docked)
        remainingSteps()
        draw("key", Pairing.NeedsKey)
        draw("ready", Pairing.Ready)
        draw("connected", Pairing.Paired, connected = true)
        draw("bluetooth", Pairing.Failed(Pairing.Why.BluetoothOff))
        draw("other", Pairing.Failed(Pairing.Why.Other))
    }

    // ConnectLayout has no clock-dependent styling. Exercise Android night resources too.
    private fun largeText(device: DeviceConfig) {
        paparazzi.unsafeUpdateConfig(device.copy(fontScale = 2f, nightMode = com.android.resources.NightMode.NIGHT))
        draw("key", Pairing.NeedsKey)
        draw("wrongKey", Pairing.WrongKey)
        draw("ready", Pairing.Ready)
        draw("waiting", Pairing.Waiting("MuseGadget7A3F2C"))
        draw("offline", Pairing.Failed(Pairing.Why.Offline))
    }

    @Test fun largePortrait() = largeText(onePlus7)
    @Test fun largeDocked() = largeText(docked)

    // The longest step, on its side: the button has to stay in reach.
    @Test fun waitingDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        draw("waitingDocked", Pairing.Waiting("MuseGadget7A3F2C"))
    }

    @Test fun offlineDocked() {
        paparazzi.unsafeUpdateConfig(docked)
        draw("offlineDocked", Pairing.Failed(Pairing.Why.Offline))
    }
}
