package com.sh1vvy.companion

import com.sh1vvy.companion.muse.PairingAttempt
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingAttemptTest {
    private val queued = ArrayDeque<Runnable>()
    private val stopper = Executor { queued.addLast(it) }
    private var stops = 0
    private fun attempt() = PairingAttempt(stopper) { stops++ }

    @Test fun lateCancelCannotCloseRetriedSetup() {
        val first = attempt()
        first.cancel()
        first.finish()

        val retry = attempt()
        queued.removeFirst().run()
        assertEquals(0, stops)
        assertFalse(retry.cancelled)
        retry.cancel()
        queued.removeFirst().run()
        assertEquals(1, stops)
    }

    @Test fun cancelBeforeOpenCanBeRepeatedWhenSetupOpens() {
        val setup = attempt()
        setup.cancel()
        assertTrue(setup.cancelled)
        assertEquals(0, stops)
        queued.removeFirst().run()
        setup.cancel()
        queued.removeFirst().run()
        assertEquals(2, stops)
    }
}
