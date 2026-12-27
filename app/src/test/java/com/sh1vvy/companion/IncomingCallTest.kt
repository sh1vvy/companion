package com.sh1vvy.companion

import com.sh1vvy.companion.face.FacePose
import com.sh1vvy.companion.face.talking
import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.muse.Reply
import com.sh1vvy.companion.muse.active
import com.sh1vvy.companion.muse.afterEndTap
import com.sh1vvy.companion.muse.available
import com.sh1vvy.companion.muse.resolve
import com.sh1vvy.companion.standby.Tap
import com.sh1vvy.companion.standby.canRespondTo
import com.sh1vvy.companion.standby.tapMeans
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingCallTest {
    private val ring = Call.Ringing(30_000L)

    @Test fun ringWakesTheFaceAndProtectsAgainstDoubleTaps() {
        fun tap(face: Boolean, again: Boolean = false) =
            tapMeans(false, true, face, night = true, wasAwake = false, again = again, ringing = true)
        assertSame(Tap.Talk, tap(true))
        // Off the face is never a decline: that has its own button.
        assertSame(Tap.Wake, tap(false))
        assertSame(Tap.Wake, tap(true, again = true))
        assertSame(Tap.Wake, tap(false, again = true))
    }

    @Test fun ringingReservesTheLineWithoutStartingAudio() {
        assertTrue(Call.None.available)
        assertFalse(ring.active)
        assertFalse(ring.available)
        assertFalse(Call.Starting.available)
        Call.On.entries.forEach { assertFalse(it.available) }
        assertTrue(Call.Missed.available)
        assertTrue(Call.Failed(Call.Why.Audio).available)
    }

    @Test fun answerStartsTheUsualCallOnlyBeforeTheDeadline() {
        assertSame(Call.Starting, ring.resolve(ring, Reply.Answered, 29_999))
        assertSame(Call.Missed, ring.resolve(ring, Reply.Answered, 30_000))
        assertSame(Call.Missed, ring.resolve(ring, Reply.Missed, 30_001))
    }

    @Test fun declineAndWithdrawalLeaveNoMissedCall() {
        assertSame(Call.None, ring.resolve(ring, Reply.Declined, 100))
        assertSame(Call.None, ring.resolve(ring, Reply.Cancelled, 100))
        val why = Call.Why.MicrophoneBlocked
        assertEquals(Call.Failed(why), ring.resolve(ring, Reply.Declined, 100, why))
    }

    @Test fun lateRepliesCannotAffectAnotherCallEvenWithTheSameDeadline() {
        for (current in listOf(Call.None, Call.Missed, Call.Ringing(ring.until), Call.Starting, Call.On.Listening)) {
            Reply.entries.forEach { assertSame(current, current.resolve(ring, it, 200)) }
        }
    }

    @Test fun repeatedEndCannotWithdrawTheNextRingOrEraseItsOutcome() {
        val starting = ring.resolve(ring, Reply.Answered, 100)
        for (active in listOf(starting) + Call.On.entries) {
            assertSame(Call.None, active.afterEndTap().afterEndTap())
        }
        val next = Call.Ringing(31_000)
        for (current in listOf(next, Call.Missed, Call.Failed(Call.Why.Dropped))) {
            assertSame(current, current.afterEndTap())
        }
    }

    @Test fun expiredOrReplacedRingCannotSpendTheNextTapWindow() {
        val next = Call.Ringing(31_000)
        assertFalse(ring.canRespondTo(ring, ring.until, 0))
        assertFalse(next.canRespondTo(ring, 29_999, 0))
        assertFalse(next.canRespondTo(next, 30_000, 29_401))
        assertTrue(next.canRespondTo(next, 30_000, 29_400))
    }

    @Test fun firstReplyWinsThroughPickupDeclineAndLateTimeout() {
        for (first in Reply.entries) {
            val result = ring.resolve(ring, first, 100)
            for (late in Reply.entries) {
                assertSame(result, result.resolve(ring, late, 101))
                assertSame(result, result.resolve(ring, late, ring.until))
            }
        }
    }

    @Test fun ringLooksAtYouAndPulsesMoreSoftlyAtNight() {
        fun pose(time: Double, sleep: Float) = FacePose(gazeX = 1f, sleep = sleep)
            .talking(time, 0f, 0f, 0f, 0f, ringing = 1f)
        val day = pose(0.0, 0f)
        assertEquals(0f, day.gazeX)
        assertEquals(0f, day.mouth)
        assertTrue(day.attend > 0f)
        assertTrue(day.lift < pose(0.5, 0f).lift)
        assertTrue(day.lift > pose(0.0, 1f).lift)
    }

    @Test fun deadlineOverridesFailureAndDeclineWhileEarlyMissedAndAnswerFailureResolveCleanly() {
        val why = Call.Why.NoMicrophone
        // At or past deadline, Missed always wins even over Declined, Cancelled, or a failure reason.
        assertSame(Call.Missed, ring.resolve(ring, Reply.Declined, ring.until))
        assertSame(Call.Missed, ring.resolve(ring, Reply.Cancelled, ring.until))
        assertSame(Call.Missed, ring.resolve(ring, Reply.Answered, ring.until, why))
        // Before deadline: Reply.Missed still misses, and Answered with failure fails with that reason.
        assertSame(Call.Missed, ring.resolve(ring, Reply.Missed, 100))
        assertEquals(Call.Failed(why), ring.resolve(ring, Reply.Answered, 100, why))
        // Ringing on face takes priority over paired/inCall flags.
        assertSame(Tap.Talk, tapMeans(inCall = false, paired = false, onFace = true, night = true, wasAwake = false, again = false, ringing = true))
        assertSame(Tap.Talk, tapMeans(inCall = true, paired = true, onFace = true, night = false, wasAwake = true, again = false, ringing = true))
    }
}
