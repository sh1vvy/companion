package com.sh1vvy.companion

import com.sh1vvy.companion.cards.CardPrefs
import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.muse.Link
import com.sh1vvy.companion.muse.mayRing
import com.sh1vvy.companion.muse.ringsAway
import com.sh1vvy.companion.muse.sameRing
import com.sh1vvy.companion.muse.showsOverLock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RingAwayTest {
    private val ring = Call.Ringing(30_000L)

    @Test fun ringingWhileClosedIsOffUntilChosen() {
        assertFalse(CardPrefs().ringAway)
        assertFalse(mayRing(standby = false, ringAway = false, wanted = true, link = Link.Connected, call = Call.None))
        assertTrue(mayRing(standby = false, ringAway = true, wanted = true, link = Link.Connected, call = Call.None))
    }

    @Test fun standbyOnScreenAlwaysRingsAsBefore() {
        assertTrue(mayRing(standby = true, ringAway = false, wanted = true, link = Link.Connected, call = Call.None))
        // A missed call or a failure on the line doesn't stop a new ring.
        assertTrue(mayRing(true, false, true, Link.Connected, Call.Missed))
        assertTrue(mayRing(true, false, true, Link.Connected, Call.Failed(Call.Why.Audio)))
    }

    @Test fun neverRingsWithoutALinkOrOverAnotherCall() {
        for (away in listOf(false, true)) {
            assertFalse(mayRing(true, away, wanted = false, link = Link.Connected, call = Call.None))
            assertFalse(mayRing(true, away, true, Link.Connecting, Call.None))
            assertFalse(mayRing(true, away, true, Link.Unpaired, Call.None))
            assertFalse(mayRing(true, away, true, Link.Connected, ring))
            assertFalse(mayRing(true, away, true, Link.Connected, Call.Starting))
            Call.On.entries.forEach { assertFalse(mayRing(true, away, true, Link.Connected, it)) }
        }
    }

    @Test fun theNotificationRingsOnlyWhileStandbyCantBeSeen() {
        assertTrue(ringsAway(ring, standby = false))
        // On screen, standby chimes itself: never both at once.
        assertFalse(ringsAway(ring, standby = true))
        for (call in listOf(Call.None, Call.Missed, Call.Starting, Call.On.Listening, Call.Failed(Call.Why.Dropped))) {
            assertFalse(ringsAway(call, standby = false))
        }
    }

    @Test fun overTheLockScreenOnlyForTheRingAndItsCall() {
        assertTrue(showsOverLock(fromRing = true, call = ring))
        assertTrue(showsOverLock(true, Call.Starting))
        Call.On.entries.forEach { assertTrue(showsOverLock(true, it)) }
        // Declined, missed, failed or over: the lock comes back.
        for (call in listOf(Call.None, Call.Missed, Call.Failed(Call.Why.Unreachable))) assertFalse(showsOverLock(true, call))
        // Opened any other way, it never skips the lock.
        assertFalse(showsOverLock(false, ring))
        assertFalse(showsOverLock(false, Call.On.Speaking))
    }

    @Test fun anOldNotificationCantTouchANewerRing() {
        assertSame(ring, sameRing(ring, ring.until))
        assertNull(sameRing(Call.Ringing(60_000L), ring.until))
        assertNull(sameRing(Call.None, ring.until))
        assertNull(sameRing(Call.On.Listening, ring.until))
    }
}
