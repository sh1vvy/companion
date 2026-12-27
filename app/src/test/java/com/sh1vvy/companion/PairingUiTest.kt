package com.sh1vvy.companion

import com.sh1vvy.companion.muse.Pairing
import com.sh1vvy.companion.muse.PairingAttempt
import com.sh1vvy.companion.muse.PairingUi
import com.sh1vvy.companion.muse.grantedNearby
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PairingUiTest {
    @get:Rule val files = TemporaryFolder()
    private val record get() = File(files.root, "pairing.json")
    private fun attempt() = PairingAttempt({ it.run() }) {}
    private fun ready(): PairingUi {
        files.newFile("sdk_token")
        return PairingUi(files.root)
    }

    @Test fun incompletePermissionResultCannotStartSetup() {
        val required = arrayOf("advertise", "connect")
        assertFalse(grantedNearby(required, emptyMap()))
        assertFalse(grantedNearby(required, mapOf("connect" to true)))
        assertFalse(grantedNearby(required, mapOf("connect" to true, "advertise" to false)))
        assertTrue(grantedNearby(required, required.associateWith { true }))
    }

    @Test fun leaveDuringOpeningCancelsEvenBeforeWaitingIsRendered() {
        val ui = ready()
        val first = attempt()
        assertTrue(ui.begin(first))
        ui.leave()
        assertTrue(first.cancelled)
        ui.opened(first, "first")
        assertEquals(Pairing.Opening, ui.state.value)
        assertFalse(ui.begin(attempt()))
        assertFalse(ui.finish(first, "window_closed"))
        assertEquals(Pairing.Ready, ui.state.value)
    }

    @Test fun expiredSetupCannotOverwriteRetry() {
        val ui = ready()
        val first = attempt()
        ui.begin(first)
        ui.opened(first, "first")
        ui.finish(first, "window_closed")
        assertEquals(Pairing.Failed(Pairing.Why.TimedOut), ui.state.value)
        val retry = attempt()
        assertTrue(ui.begin(retry))
        ui.opened(retry, "second")
        ui.opened(first, "late")
        ui.finish(first, "offline")
        ui.fail(Pairing.Why.NoPermission)
        ui.linkEnded()
        assertEquals(Pairing.Waiting("second"), ui.state.value)
        ui.cancel()
        ui.finish(retry, "window_closed")
        assertEquals(Pairing.Ready, ui.state.value)
    }

    @Test fun successWithoutSavedPairingDoesNotLeaveConnectingScreen() {
        val ui = ready()
        val first = attempt()
        ui.begin(first)
        assertFalse(ui.finish(first, "paired"))
        assertEquals(Pairing.Ready, ui.state.value)
    }

    @Test fun savedPairingWinsCancellationAndBlocksLateActionsUntilRemoved() {
        val ui = ready()
        val first = attempt()
        ui.begin(first)
        ui.cancel()
        record.createNewFile()
        assertTrue(ui.finish(first, "window_closed"))
        assertFalse(ui.begin(attempt()))
        ui.fail(Pairing.Why.NoPermission)
        assertEquals(Pairing.Paired, ui.state.value)
        assertTrue(record.delete())
        ui.linkEnded()
        assertEquals(Pairing.Ready, ui.state.value)
    }

    @Test fun staleRetryAfterKeyDisappearsReturnsToKeyEntry() {
        val ui = ready()
        ui.fail(Pairing.Why.NoPermission)
        assertTrue(File(files.root, "sdk_token").delete())
        assertFalse(ui.begin(attempt()))
        assertEquals(Pairing.NeedsKey, ui.state.value)
    }
}
