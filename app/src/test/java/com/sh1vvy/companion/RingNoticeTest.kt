package com.sh1vvy.companion

import app.cash.paparazzi.Paparazzi
import com.sh1vvy.companion.muse.Call
import com.sh1vvy.companion.muse.RingNotice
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
