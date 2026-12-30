package com.sh1vvy.companion

import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.muse.Link
import com.sh1vvy.companion.muse.Quicker
import com.sh1vvy.companion.muse.Wake
import com.sh1vvy.companion.muse.WakeController
import com.sh1vvy.companion.muse.WakeGain
import com.sh1vvy.companion.muse.WakeInput
import com.sh1vvy.companion.muse.WakeRecovery
import com.sh1vvy.companion.muse.canListen
import com.sh1vvy.companion.muse.FRAME_BYTES
import com.sh1vvy.companion.muse.rms
import com.sh1vvy.companion.muse.wakeEnabled
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeTest {
    @Test fun onlyOptedInPairedStandby() {
        assertFalse(canListen(false, true, Link.Connected, Call.None))
        assertFalse(canListen(true, false, Link.Connected, Call.None))
        assertFalse(canListen(true, true, Link.Unpaired, Call.None))
        assertTrue(canListen(true, true, Link.Connecting, Call.None))
        assertTrue(canListen(true, true, Link.Connected, Call.None))
    }

    @Test fun invitationAndCallHaveExclusiveUse() {
        for (call in listOf(Call.Ringing(1), Call.Starting, Call.Heard, Call.On.Listening, Call.On.Thinking, Call.On.Speaking))
            assertFalse(canListen(true, true, Link.Connected, call))
        assertTrue(canListen(true, true, Link.Connected, Call.Missed))
        assertTrue(canListen(true, true, Link.Connected, Call.Failed(Call.Why.Unreachable)))
    }

    private fun frame(level: Int): ByteArray {
        val buffer = ByteBuffer.allocate(FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        repeat(FRAME_BYTES / 4) { buffer.putShort(level.toShort()).putShort((-level).toShort()) }
        return buffer.array()
    }

    @Test fun everySoundIsLiftedTheSameSoWordsKeepTheirShape() {
        val gain = WakeGain()
        // A quiet room, a soft phrase rising and falling, and the room again.
        for (level in List(50) { 20 } + listOf(60, 150, 240, 90, 300, 40) + List(10) { 20 }) {
            assertEquals(level * 4f, rms(frame(level).also(gain::apply)), 0f)
        }
        assertEquals("silence stays silence", 0f, rms(frame(0).also(gain::apply)), 0f)
    }

    @Test fun aLoudVoiceEasesItDownAtOnceAndItComesBackSlowly() {
        val gain = WakeGain()
        gain.apply(frame(20))
        repeat(5) { assertEquals(24_000f, rms(frame(12_000).also(gain::apply)), 2f) }
        val after = List(200) { rms(frame(100).also(gain::apply)) }
        assertTrue(after.first() < 210f)
        assertTrue("never jumps", after.zipWithNext().all { (a, b) -> b - a in 0f..3f })
        assertTrue("back within eight seconds", after.last() > 370f)
    }

    @Test fun theRoomShowsOnlyAboveItsOwnQuietAndSettles() {
        val gain = WakeGain()
        fun loud(level: Int) = frame(level).let(gain::apply).let { gain.loud }
        assertEquals("nothing to compare with yet", 0, loud(100))
        repeat(50) { assertEquals("a steady hum is quiet", 0, loud(100)) }
        assertEquals(4, loud(4_000))
        assertEquals(listOf(3, 2, 1, 0, 0), List(5) { loud(100) })
        repeat(20) { loud(0) }
        repeat(20) { loud(3) }
        assertEquals("a near-silent room never stirs", 0, loud(20))
    }

    @Test fun fullScaleCannotWrap() {
        val gain = WakeGain()
        gain.apply(frame(20))
        val loud = frame(32_767)
        val samples = ByteBuffer.wrap(loud).order(ByteOrder.LITTLE_ENDIAN).putShort(0, Short.MIN_VALUE)
        gain.apply(loud)
        for (i in 0 until FRAME_BYTES / 2) assertTrue(if (i % 2 == 0 && i > 0) samples.getShort(2 * i) > 0 else samples.getShort(2 * i) < 0)
    }

    @Test fun anIsolatedPeakLowersTheWholeFrame() {
        val gain = WakeGain()
        gain.apply(frame(20))
        val burst = frame(100)
        val samples = ByteBuffer.wrap(burst).order(ByteOrder.LITTLE_ENDIAN)
        samples.putShort(FRAME_BYTES - 2, -20_000)
        gain.apply(burst)
        assertEquals(-24_000.0, samples.getShort(FRAME_BYTES - 2).toDouble(), 2.0)
        assertEquals(120, samples.getShort(0).toInt())
    }

    @Test fun theFasterSoundIsATenthShorterAndHasNoSeams() {
        // A steady climb: every sample taken must sit exactly eleven tenths after the one before, across the joins too.
        val quicker = Quicker()
        val out = ArrayList<Int>()
        repeat(20) { n ->
            val frame = ByteBuffer.allocate(FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            repeat(FRAME_BYTES / 2) { i -> frame.putShort((n * (FRAME_BYTES / 2) + i - 10_000).toShort()) }
            val sound = ByteBuffer.wrap(quicker.of(frame.array())).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            for (i in 0 until sound.limit()) out += sound[i].toInt()
        }
        assertEquals(20 * (FRAME_BYTES / 2) * 10 / 11.0, out.size.toDouble(), 1.0)
        out.forEachIndexed { i, v -> assertEquals(i * 1.1 - 10_000, v.toDouble(), 1.0) }
    }

    @Test fun shortRunsSlowDownButHealthyStreamRearms() {
        val recovery = WakeRecovery()
        for (delay in listOf(250L, 1000L, 4000L)) {
            repeat(249) { recovery.frameRead() }
            assertEquals(delay, recovery.retryDelay())
        }
        repeat(20) {
            assertEquals(30_000L, recovery.retryDelay())
            assertTrue(recovery.waiting)
        }
        repeat(500) { recovery.frameRead() }
        assertEquals(250L, recovery.retryDelay())
    }

    private class FakeToken(val id: Int, val recovery: WakeRecovery) {
        var cancelled = false
    }

    private class Harness(
        enabled: Boolean = false,
        initialLink: Link = Link.Connected,
        var permission: Boolean = true,
        var allowRetry: Boolean = true,
    ) {
        var nextId = 1
        val persisted = mutableListOf<Boolean>()
        val states = mutableListOf<Wake>()
        val started = mutableListOf<FakeToken>()
        val retries = mutableListOf<Pair<FakeToken, Long>>()
        val cancelledTimers = mutableListOf<FakeToken>()

        val controller = WakeController(
            enabled = enabled,
            initialLink = initialLink,
            persistEnabled = { persisted += it },
            hasPermission = { permission },
            onState = { states += it },
            create = { recovery -> FakeToken(nextId++, recovery) },
            cancelToken = { token ->
                token.cancelled = true
                cancelledTimers += token
            },
            start = { started += it },
            scheduleRetry = { token, delay ->
                if (allowRetry) {
                    retries += token to delay
                    true
                } else false
            },
        )
    }

    @Test fun onlyStoredBooleanTrueOptsIn() {
        assertFalse(wakeEnabled(emptyMap<String, Any>()))
        for (value in listOf(null, false, "true", "1", 1, 1L, 1f, setOf("true"))) {
            assertFalse(wakeEnabled(mapOf("hey_muse" to value)))
        }
        assertTrue(wakeEnabled(mapOf("hey_muse" to true)))
    }

    @Test fun rapidTogglesIgnoreLateStartsDetectionsAndLoadFailures() {
        val h = Harness()
        val wake = h.controller
        wake.setResumed(true)
        repeat(20) {
            wake.setEnabled(true)
            wake.setEnabled(false)
        }
        assertTrue(h.started.all { it.cancelled })
        wake.setEnabled(true)
        val current = h.started.last()
        for (old in h.started.dropLast(1)) {
            wake.onFirstFrame(old)
            assertFalse(wake.onFinished(old, detected = old.id % 2 == 0, attemptedCapture = false,
                paired = true, wanted = true, canBeginCall = true))
        }
        assertEquals(21, h.started.size)
        assertEquals(Wake.Starting, wake.state)
        assertTrue(h.persisted.last())
        wake.onFirstFrame(current)
        assertEquals(Wake.Listening, wake.state)
        wake.setEnabled(false)
        wake.onFirstFrame(current)
        assertEquals(Wake.Off, wake.state)
        assertFalse(h.persisted.last())
    }

    @Test fun unpairDuringBackoffCannotReviveOldRetryOrOverrideOptOut() {
        val h = Harness(enabled = true)
        val wake = h.controller
        wake.setResumed(true)
        val old = h.started.single()
        assertFalse(wake.onFinished(old, detected = false, attemptedCapture = true,
            paired = true, wanted = true, canBeginCall = true))
        val retry = h.retries.single().first
        wake.setLink(Link.Unpaired)
        assertTrue(old.cancelled)
        assertEquals(Wake.Off, wake.state)
        wake.setLink(Link.Connecting)
        wake.onRetryTimer(retry)
        wake.setLink(Link.Connected)
        assertEquals(2, h.started.size)
        assertTrue(h.persisted.isEmpty())
        wake.onFirstFrame(h.started.last())
        assertEquals(Wake.Listening, wake.state)
        wake.setLink(Link.Unpaired)
        wake.setEnabled(false)
        wake.setLink(Link.Connected)
        assertEquals(Wake.Off, wake.state)
        assertEquals(2, h.started.size)
        assertEquals(listOf(false), h.persisted)
    }

    @Test fun startsListeningOnlyAfterFirstFrameAndNeverDoubleStarts() {
        val h = Harness(enabled = true)
        h.controller.setResumed(true)
        assertEquals(listOf(Wake.Starting), h.states)
        assertEquals(1, h.started.size)
        val first = h.started.single()

        // Repeated resume, enable, or link updates while active must never spawn a second detector.
        h.controller.setResumed(true)
        h.controller.setEnabled(true)
        h.controller.setLink(Link.Connecting)
        h.controller.setLink(Link.Connected)
        assertEquals(1, h.started.size)
        assertFalse(first.cancelled)

        h.controller.onFirstFrame(first)
        assertEquals(listOf(Wake.Starting, Wake.Listening), h.states)

        h.controller.setResumed(false)
        assertTrue(first.cancelled)
        assertEquals(listOf(Wake.Starting, Wake.Listening, Wake.Off), h.states)
    }

    @Test fun recreateInvalidatesOldSessionAndBlocksStaleCallbacks() {
        val h = Harness(enabled = true)
        h.controller.setResumed(true)
        val first = h.started[0]

        // Pause and resume (e.g. Activity recreation): first is invalidated, second starts.
        h.controller.setResumed(false)
        h.controller.setResumed(true)
        assertEquals(2, h.started.size)
        val second = h.started[1]
        assertTrue(first.cancelled)
        assertFalse(second.cancelled)
        assertEquals(Wake.Starting, h.controller.state)

        // Late first-frame or late detection from the replaced session cannot flip the indicator or start a call.
        h.controller.onFirstFrame(first)
        assertEquals(Wake.Starting, h.controller.state)
        assertFalse(h.controller.onFinished(first, detected = true, attemptedCapture = true, paired = true, wanted = true, canBeginCall = true))
        assertEquals(Wake.Starting, h.controller.state)
        assertFalse(second.cancelled)

        h.controller.onFirstFrame(second)
        assertEquals(Wake.Listening, h.controller.state)
        assertTrue(h.controller.onFinished(second, detected = true, attemptedCapture = true, paired = true, wanted = true, canBeginCall = true))
    }

    @Test fun missingPermissionDisablesWithoutStartingDetector() {
        val h = Harness(enabled = false, permission = false)
        h.controller.setResumed(true)
        h.controller.setEnabled(true)
        assertTrue(h.started.isEmpty())
        assertEquals(listOf(true, false), h.persisted)
        assertEquals(Wake.Off, h.controller.state)
    }

    @Test fun missingNativeRunnerMarksUnavailableDirectlyWithoutRetryOrOffFlicker() {
        val h = Harness(enabled = true)
        h.controller.setResumed(true)
        val first = h.started.single()

        assertFalse(h.controller.onFinished(first, detected = false, attemptedCapture = false, paired = true, wanted = true, canBeginCall = true))
        assertTrue(h.retries.isEmpty())
        assertEquals(listOf(false), h.persisted)
        // Transitions directly from Starting to Unavailable with no transient Off emission.
        assertEquals(listOf(Wake.Starting, Wake.Unavailable), h.states)

        // Background link flaps while paired leave Unavailable intact until toggled or unpaired.
        h.controller.setLink(Link.Connecting)
        h.controller.setLink(Link.Connected)
        assertEquals(Wake.Unavailable, h.controller.state)

        // Tapping the switch again clears Unavailable and starts a fresh detector.
        h.controller.setEnabled(true)
        assertEquals(2, h.started.size)
        assertEquals(Wake.Starting, h.controller.state)
    }

    @Test fun transientFailureRetriesWithStartingIndicatorAndCancelsTimerOnStop() {
        val h = Harness(enabled = true)
        h.controller.setResumed(true)
        val first = h.started[0]
        h.controller.onFirstFrame(first)
        assertEquals(Wake.Listening, h.controller.state)

        // Capture stall drops indicator back to Starting and schedules first retry.
        assertFalse(h.controller.onFinished(first, detected = false, attemptedCapture = true, paired = true, wanted = true, canBeginCall = true))
        assertEquals(Wake.Starting, h.controller.state)
        assertEquals(listOf(first to 250L), h.retries)
        assertTrue(h.persisted.isEmpty())

        // Retry fires and starts second token carrying the same recovery budget.
        h.controller.onRetryTimer(first)
        assertEquals(2, h.started.size)
        val second = h.started[1]
        assertTrue(second.recovery === first.recovery)

        // Second failure backs off to 1000 ms; pausing standby cancels the pending timer.
        assertFalse(h.controller.onFinished(second, detected = false, attemptedCapture = true, paired = true, wanted = true, canBeginCall = true))
        assertEquals(1000L, h.retries.last().second)
        h.controller.setResumed(false)
        assertTrue(second.cancelled)
        assertTrue(second in h.cancelledTimers)
        assertEquals(Wake.Off, h.controller.state)

        // Resuming starts a fresh session; a stale timer from second must not double-start.
        h.controller.setResumed(true)
        assertEquals(3, h.started.size)
        h.controller.onRetryTimer(second)
        assertEquals(3, h.started.size)
    }

    @Test fun aBusyMicrophoneKeepsTheChoiceAndIsTriedUntilItComesBack() {
        val h = Harness(enabled = true)
        h.controller.setResumed(true)
        val delays = mutableListOf<Long>()
        for (i in 0 until 3) {
            val current = h.started.last()
            assertFalse(h.controller.onFinished(current, detected = false, attemptedCapture = true, paired = true, wanted = true, canBeginCall = true))
            delays += h.retries.last().second
            h.controller.onRetryTimer(current)
        }
        assertEquals(listOf(250L, 1_000L, 4_000L), delays)

        // From the 4th on it says so and tries every half minute. Still on, and never flickering.
        h.states.clear()
        repeat(5) {
            val current = h.started.last()
            assertFalse(h.controller.onFinished(current, detected = false, attemptedCapture = true, paired = true, wanted = true, canBeginCall = true))
            assertEquals(30_000L, h.retries.last().second)
            h.controller.onRetryTimer(current)
        }
        assertTrue(h.persisted.isEmpty())
        assertEquals(listOf(Wake.Waiting), h.states)
        // The microphone comes back.
        h.controller.onFirstFrame(h.started.last())
        assertEquals(Wake.Listening, h.controller.state)

        // Fresh session: 250 frames read rearms the retry budget back to 250 ms.
        h.controller.setEnabled(false)
        h.controller.setEnabled(true)
        val fifth = h.started.last()
        assertFalse(h.controller.onFinished(fifth, detected = false, attemptedCapture = true, paired = true, wanted = true, canBeginCall = true))
        h.controller.onRetryTimer(fifth)
        val sixth = h.started.last()
        repeat(250) { sixth.recovery.frameRead() }
        assertFalse(h.controller.onFinished(sixth, detected = false, attemptedCapture = true, paired = true, wanted = true, canBeginCall = true))
        assertEquals(250L, h.retries.last().second)
    }

    @Test fun unpairedUnwantedOrBusyExitStopsCleanlyWithoutDisablingPreference() {
        for ((detected, paired, wanted, canBegin) in listOf(
            listOf(true, false, true, true),
            listOf(true, true, false, true),
            listOf(false, false, true, true),
            listOf(true, true, true, false),
        )) {
            val h = Harness(enabled = true)
            h.controller.setResumed(true)
            val token = h.started.single()
            h.controller.onFirstFrame(token)
            assertFalse(h.controller.onFinished(token, detected, attemptedCapture = true, paired = paired, wanted = wanted, canBeginCall = canBegin))
            assertTrue(token.cancelled)
            assertEquals(Wake.Off, h.controller.state)
            assertTrue(h.persisted.isEmpty())
            assertTrue(h.retries.isEmpty())
        }
    }

    @Test fun ringingCallsAndUnpairingStopAndResumeDetectorCleanly() {
        val h = Harness(enabled = true)
        h.controller.setResumed(true)
        val t1 = h.started[0]
        h.controller.onFirstFrame(t1)
        assertEquals(Wake.Listening, h.controller.state)

        // Incoming ring stops detector immediately; missing it resumes listening.
        h.controller.setCall(Call.Ringing(10_000L))
        assertTrue(t1.cancelled)
        assertEquals(Wake.Off, h.controller.state)
        h.controller.setCall(Call.Missed)
        assertEquals(2, h.started.size)
        assertEquals(Wake.Starting, h.controller.state)

        // Starting and running a call keeps detector off until Call.None.
        val t2 = h.started[1]
        h.controller.setCall(Call.Starting)
        assertTrue(t2.cancelled)
        assertEquals(Wake.Off, h.controller.state)
        for (active in Call.On.entries) {
            h.controller.setCall(active)
            assertEquals(2, h.started.size)
            assertEquals(Wake.Off, h.controller.state)
        }
        h.controller.setCall(Call.None)
        assertEquals(3, h.started.size)
        assertEquals(Wake.Starting, h.controller.state)

        // Unpairing stops detector; re-pairing resumes it.
        val t3 = h.started[2]
        h.controller.setLink(Link.Unpaired)
        assertTrue(t3.cancelled)
        assertEquals(Wake.Off, h.controller.state)
        h.controller.setLink(Link.Connecting)
        assertEquals(4, h.started.size)
        assertEquals(Wake.Starting, h.controller.state)
    }

    @Test fun wakeInputTakeAndCloseAreSafeWithoutOpenRecorder() {
        val input = WakeInput(WakeRecovery()) {}
        assertNull(input.take())
        input.close()
        input.close()
    }
}
