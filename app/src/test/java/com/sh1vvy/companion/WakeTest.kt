package com.sh1vvy.companion

import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.muse.Link
import com.sh1vvy.companion.muse.canListen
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
        for (call in listOf(Call.Ringing(1), Call.Starting, Call.On.Listening, Call.On.Thinking, Call.On.Speaking))
            assertFalse(canListen(true, true, Link.Connected, call))
        assertTrue(canListen(true, true, Link.Connected, Call.Missed))
        assertTrue(canListen(true, true, Link.Connected, Call.Failed(Call.Why.Unreachable)))
    }
}
