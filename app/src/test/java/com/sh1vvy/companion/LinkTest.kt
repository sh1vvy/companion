package com.sh1vvy.companion

import com.sh1vvy.companion.muse.AfterLink
import com.sh1vvy.companion.muse.Backoff
import com.sh1vvy.companion.muse.Holder
import com.sh1vvy.companion.muse.Holders
import com.sh1vvy.companion.muse.Link
import com.sh1vvy.companion.muse.NetworkWatch
import com.sh1vvy.companion.muse.afterLink
import com.sh1vvy.companion.muse.keepsService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkTest {
    @Test fun `the link stays up while anyone holds it`() {
        val holders = Holders()
        assertFalse(holders.any)
        assertTrue(holders.hold(Holder.Screen))    // first: start
        assertFalse(holders.hold(Holder.Service))  // already up
        assertFalse(holders.release(Holder.Screen))  // screen off, the service still holds it
        assertTrue(holders.any)
        assertTrue(holders.release(Holder.Service))  // last: stop
        assertFalse(holders.any)
    }

    @Test fun `holding twice or letting go of nothing changes nothing`() {
        val holders = Holders()
        holders.hold(Holder.Screen)
        assertFalse(holders.hold(Holder.Screen))
        assertFalse(holders.release(Holder.Service))
        assertTrue(holders.any)
        assertTrue(holders.release(Holder.Screen))
        assertFalse(holders.release(Holder.Screen))
    }

    @Test fun `waits double up to five minutes`() {
        val backoff = Backoff()
        val waits = List(10) { backoff.next() }
        assertEquals(listOf(2_000L, 4_000, 8_000, 16_000, 32_000, 64_000, 128_000, 256_000, 300_000, 300_000), waits)
    }

    @Test fun `a link that was made starts the waits over`() {
        val backoff = Backoff()
        repeat(6) { backoff.next() }
        backoff.reset()
        assertEquals(2_000L, backoff.next())
    }

    @Test fun `a link that breaks while wanted comes back, later each time`() {
        val backoff = Backoff()
        assertEquals(AfterLink.Retry(2_000), afterLink("error", wanted = true, paired = true, backoff))
        assertEquals(AfterLink.Retry(4_000), afterLink("stopped", wanted = true, paired = true, backoff))
    }

    @Test fun `a link that was let go of stays down`() {
        val backoff = Backoff()
        assertEquals(AfterLink.Stop, afterLink("stopped", wanted = false, paired = true, backoff))
        assertEquals(AfterLink.Stop, afterLink("error", wanted = false, paired = true, backoff))
        assertEquals(2_000L, backoff.next())  // stopping doesn't use up a wait
    }

    @Test fun `unpairing ends it, wanted or not`() {
        val backoff = Backoff()
        assertEquals(AfterLink.Unpaired, afterLink("unpaired", wanted = true, paired = true, backoff))
        assertEquals(AfterLink.Unpaired, afterLink("error", wanted = true, paired = false, backoff))
        assertEquals(AfterLink.Unpaired, afterLink("stopped", wanted = false, paired = false, backoff))
    }

    @Test fun `the service runs once there's a Muse to keep`() {
        assertFalse(keepsService(Link.Unpaired))
        assertTrue(keepsService(Link.Connecting))
        assertTrue(keepsService(Link.Connected))
    }

    @Test fun `a new network always tries again`() {
        val watch = NetworkWatch()
        assertTrue(watch.available(1))
        assertTrue(watch.available(2))   // Wi-Fi to mobile
    }

    @Test fun `a network tries again once it's validated, and only then`() {
        val watch = NetworkWatch()
        watch.available(1)
        assertFalse(watch.validated(1, false))
        assertTrue(watch.validated(1, true))
        assertFalse(watch.validated(1, true))   // signal strength and the like: no reconnect storm
        assertFalse(watch.validated(1, false))
        assertTrue(watch.validated(1, true))    // lost and regained validation
    }

    @Test fun `unblocking a network tries again without a new network`() {
        val watch = NetworkWatch()
        watch.available(1)
        watch.validated(1, true)
        assertFalse(watch.blocked(1, true))
        assertFalse(watch.validated(1, true))   // still blocked
        assertTrue(watch.blocked(1, false))
        assertFalse(watch.blocked(1, false))
    }

    @Test fun `blocked from the start, then allowed`() {
        val watch = NetworkWatch()
        watch.available(1)
        assertFalse(watch.blocked(1, true))
        assertFalse(watch.validated(1, true))
        assertTrue(watch.blocked(1, false))
    }

    @Test fun `only the current network counts`() {
        val watch = NetworkWatch()
        watch.available(1)
        watch.available(2)
        assertFalse(watch.validated(1, true))
        assertFalse(watch.blocked(1, false))
        watch.lost(1)                           // the old one going doesn't forget the new one
        assertTrue(watch.validated(2, true))
        watch.lost(2)
        assertFalse(watch.blocked(2, false))
        assertTrue(watch.available(2))          // back again: a new start
        assertTrue(watch.validated(2, true))
    }

    @Test fun `unblocking while offline waits for validation and nudges only once`() {
        val watch = NetworkWatch()
        watch.available(1)
        assertTrue(watch.validated(1, true))
        assertFalse(watch.blocked(1, true))
        assertFalse(watch.validated(1, false))
        assertFalse(watch.blocked(1, false))
        assertTrue(watch.validated(1, true))
        assertFalse(watch.validated(1, true))
    }

    @Test fun `a blocked network cannot suppress retries on its replacement`() {
        val watch = NetworkWatch()
        watch.available(1)
        watch.blocked(1, true)
        watch.available(2)
        assertFalse(watch.blocked(1, true))
        assertTrue(watch.validated(2, true))
        watch.lost(2)
        assertFalse(watch.validated(2, false))
        assertFalse(watch.validated(2, true))
    }

    @Test fun `unpairing during shutdown takes priority without consuming a retry`() {
        val backoff = Backoff()
        assertEquals(AfterLink.Retry(2_000), afterLink("error", wanted = true, paired = true, backoff))
        assertEquals(AfterLink.Unpaired, afterLink("unpaired", wanted = false, paired = true, backoff))
        assertEquals(4_000L, backoff.next())
    }
}
