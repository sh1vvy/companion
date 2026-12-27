package com.sh1vvy.companion

import app.cash.paparazzi.Paparazzi
import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.muse.RingNotice
import com.sh1vvy.companion.muse.Reply
import com.sh1vvy.companion.muse.resolve
import com.sh1vvy.companion.muse.ringsAway
import com.sh1vvy.companion.muse.sameRing
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RingNoticeTest {
    @get:Rule val paparazzi = Paparazzi()

    private fun intents(ring: Call.Ringing) = listOf(
        RingNotice.ringIntent(paparazzi.context, MainActivity.ACTION_RING, ring),
        RingNotice.ringIntent(paparazzi.context, MainActivity.ACTION_ANSWER, ring),
        RingNotice.declineIntent(paparazzi.context, ring),
    )

    @Test fun rapidRepostsCarryOnlyTheCurrentDeadlineAndExpireCleanly() {
        var previous = Call.Ringing(30_000L)
        repeat(100) {
            val next = Call.Ringing(previous.until + 1)
            val retained = intents(previous)
            assertSame(Call.None, previous.resolve(previous, Reply.Cancelled, next.until - 30_000))
            // The cancelled timer would fire one millisecond before the new deadline.
            assertSame(next, next.resolve(previous, Reply.Missed, previous.until))
            assertTrue(ringsAway(next, standby = false))
            assertFalse(ringsAway(next, standby = true))
            val expired = next.resolve(next, Reply.Missed, next.until)
            assertSame(Call.Missed, expired)
            assertFalse(ringsAway(expired, standby = false))
            intents(next).forEachIndexed { index, intent ->
                val key = RingNotice.EXTRA_UNTIL
                assertEquals(setOf(key), intent.extras!!.keySet())
                assertNull(sameRing(next, retained[index].getLongExtra(key, -1)))
                assertSame(next, sameRing(next, intent.getLongExtra(key, -1)))
                assertNull(sameRing(expired, intent.getLongExtra(key, -1)))
            }
            previous = next
        }
    }

    @Test fun retainedActionsHaveDifferentIntentFiltersFromLaterRings() {
        val ring = Call.Ringing(30_000L)
        val original = intents(ring)
        val repost = intents(ring)
        val next = intents(Call.Ringing(ring.until + 1))
        val wrapped = intents(Call.Ringing(ring.until + (1L shl 32)))
        original.forEachIndexed { index, intent ->
            assertTrue(intent.filterEquals(repost[index]))
            assertFalse(intent.filterEquals(next[index]))
            assertFalse(intent.filterEquals(wrapped[index]))
            assertEquals(ring.until, intent.getLongExtra(RingNotice.EXTRA_UNTIL, -1))
        }
        assertFalse(original[0].filterEquals(original[1]))
    }
}
