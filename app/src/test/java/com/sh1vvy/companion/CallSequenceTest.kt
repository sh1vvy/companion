package com.sh1vvy.companion

import com.sh1vvy.companion.cards.DeckState
import com.sh1vvy.companion.muse.*
import com.sh1vvy.companion.standby.Hold
import com.sh1vvy.companion.standby.holdMeans
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test

class CallSequenceTest {
    private enum class Event {
        Ring, Answer, Decline, Expire, Cancel, Deny, LateReply, Ready, HangUp,
        WakeWord, LateWake, Customize, Write, Close, HoldFace, HoldBeside
    }

    @Test fun randomInvitationsAndInterruptions() {
        repeat(64) { seed ->
            val random = Random(seed)
            val line = Line()
            repeat(512) { step ->
                val event = Event.entries.random(random)
                try {
                    line.applyEvent(event, random)
                } catch (failure: AssertionError) {
                    throw AssertionError("seed=$seed step=$step event=$event", failure)
                }
            }
            line.applyEvent(Event.Expire, random)
            line.applyEvent(Event.HangUp, random)
            line.applyEvent(Event.Ring, random)
            assertTrue("seed=$seed could not ring again", line.call is Call.Ringing)
        }
    }

    private class Line {
        // Only synchronous deck state matters. Suppress animation jobs in the JVM test.
        private val deck = DeckState(CoroutineScope(Job().apply { cancel() }))
        private var now = 0L
        private var previous: Call.Ringing? = null
        var call: Call = Call.None
            private set
        private var live: Any? = null
        private var retired: Any? = null
        private val wake = WakeController<Any>(
            enabled = true, initialLink = Link.Connected, persistEnabled = {},
            hasPermission = { true }, onState = {}, create = { Any() },
            cancelToken = {
                assertSame(live, it)
                retired = it
                live = null
            },
            start = { assertNull(live); live = it },
            scheduleRetry = { _, _ -> false },
        ).apply { setResumed(true) }

        private fun transition(next: Call) {
            if (call === next) return
            (call as? Call.Ringing)?.let { previous = it }
            call = next
            wake.setCall(next)
            if (next.active || next is Call.Ringing) deck.engage(next is Call.Ringing)
        }

        fun applyEvent(event: Event, random: Random) {
            val ring = call as? Call.Ringing
            val busy = call == Call.Starting || call is Call.On
            val free = !busy && ring == null
            when (event) {
                Event.Ring -> {
                    val allowed = mayRing(true, false, true, Link.Connected, call)
                    assertEquals(free, allowed)
                    if (allowed) transition(Call.Ringing(now + 30_000))
                }
                Event.Answer, Event.Decline, Event.Cancel, Event.Deny, Event.Expire -> if (ring != null) {
                    val (reply, expected) = when (event) {
                        Event.Answer -> Reply.Answered to Call.Starting
                        Event.Decline -> Reply.Declined to Call.None
                        Event.Cancel -> Reply.Cancelled to Call.None
                        Event.Deny -> Reply.Declined to Call.Failed(Call.Why.NoMicrophone)
                        else -> Reply.Missed to Call.Missed
                    }
                    // Sometimes deliver a button or permission result before the queued timeout runs.
                    val late = event == Event.Expire || random.nextInt(4) == 0
                    now = if (late) ring.until + random.nextLong(2) else random.nextLong(now, ring.until)
                    val failure = if (event == Event.Deny) Call.Why.NoMicrophone else null
                    transition(call.resolve(ring, reply, now, failure))
                    assertEquals(if (late) Call.Missed else expected, call)
                }
                Event.LateReply -> previous?.let {
                    assertSame(call, call.resolve(it, Reply.entries.random(random), now))
                }
                Event.Ready -> if (call == Call.Starting) {
                    transition(Signs(true, random.nextBoolean(), random.nextBoolean()).call())
                    assertTrue(call is Call.On)
                }
                Event.HangUp -> {
                    val before = call
                    transition(call.afterEndTap())
                    assertSame(if (busy) Call.None else before, call)
                }
                Event.WakeWord, Event.LateWake -> {
                    val token = if (event == Event.WakeWord) live else retired
                    if (token != null) {
                        wake.onFirstFrame(token)
                        val accepted = wake.onFinished(token, true, true, true, true, !busy)
                        assertEquals(event == Event.WakeWord && free, accepted)
                        if (accepted) transition(Call.Starting)
                    }
                }
                Event.Customize -> if (free) deck.openCustomize()
                Event.Write -> if (free) deck.write(evening = false)
                Event.Close -> deck.close()
                Event.HoldFace, Event.HoldBeside -> {
                    val face = event == Event.HoldFace
                    val covered = deck.customizing || deck.writing
                    val hold = holdMeans(busy, face, false, true, ring != null, covered)
                    if (covered) assertEquals(Hold.None, hold)
                    if (ring != null && !face) assertEquals(Hold.Decline, hold)
                    if (busy && face) assertEquals(Hold.HangUp, hold)
                    when (hold) {
                        Hold.HangUp -> transition(call.afterEndTap())
                        Hold.Decline -> transition(call.resolve(requireNotNull(ring), Reply.Declined, now))
                        Hold.Customize -> deck.openCustomize()
                        else -> Unit
                    }
                }
            }
            val idle = call == Call.None || call == Call.Missed || call is Call.Failed
            assertEquals(idle, call.available)
            assertEquals(idle, live != null)
            assertEquals(if (idle) Wake.Starting else Wake.Off, wake.state)
            if (!idle) assertFalse(deck.customizing || deck.writing)
        }
    }
}
