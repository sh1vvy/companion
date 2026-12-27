package com.sh1vvy.companion

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import com.sh1vvy.companion.cards.DeckState
import com.sh1vvy.companion.cards.RingAlert
import com.sh1vvy.companion.muse.FRAME_BYTES
import com.sh1vvy.companion.muse.rms
import com.sh1vvy.companion.standby.Ringer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

class StartupPerfTest {
    @Test fun deckOpenNotifiesOnlyOnBooleanEdges() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val deck = DeckState(scope)
            var invalidations = 0
            val onChange: (String) -> Unit = { invalidations++ }
            val observer = SnapshotStateObserver { it() }
            observer.start()
            try {
                fun observe(): Boolean {
                    var result = false
                    observer.observeReads("standby", onChange) { result = deck.open }
                    return result
                }

                assertFalse(observe())
                assertEquals(0, invalidations)

                deck.compact.snapTo(0.25f)
                Snapshot.sendApplyNotifications()
                assertEquals(1, invalidations)
                assertTrue(observe())

                // Intermediate animation frames keep deck.open == true and must not invalidate readers.
                for (frame in listOf(0.5f, 0.75f, 1.0f, 0.6f, 0.05f)) {
                    deck.compact.snapTo(frame)
                    Snapshot.sendApplyNotifications()
                    assertEquals(1, invalidations)
                    assertTrue(deck.open)
                }

                deck.compact.snapTo(0f)
                Snapshot.sendApplyNotifications()
                assertEquals(2, invalidations)
                assertFalse(observe())
            } finally {
                observer.stop()
            }
        } finally {
            scope.cancel()
        }
    }

    @Test fun derivedVisibilityThresholdSuppressesIntermediateFrames() {
        val alpha = mutableFloatStateOf(0f)
        val visible = derivedStateOf { alpha.floatValue > 0f }
        var invalidations = 0
        val onChange: (String) -> Unit = { invalidations++ }
        val observer = SnapshotStateObserver { it() }
        observer.start()
        try {
            fun read(): Boolean {
                var shown = false
                observer.observeReads("ring", onChange) { shown = visible.value }
                return shown
            }
            assertFalse(read())
            alpha.floatValue = 0.05f
            Snapshot.sendApplyNotifications()
            assertEquals(1, invalidations)
            assertTrue(read())

            for (step in listOf(0.2f, 0.5f, 0.9f, 1.0f, 0.4f, 0.01f)) {
                alpha.floatValue = step
                Snapshot.sendApplyNotifications()
                assertEquals(1, invalidations)
            }

            alpha.floatValue = 0f
            Snapshot.sendApplyNotifications()
            assertEquals(2, invalidations)
            assertFalse(read())
        } finally {
            observer.stop()
        }
    }

    @Test fun ringerDefersSystemServicesUntilNonSilentRing() {
        var audioLookups = 0
        var vibratorLookups = 0
        val ringer = Ringer(
            audioService = { audioLookups++; null },
            vibratorService = { vibratorLookups++; null },
        )
        assertEquals(0, audioLookups)
        assertEquals(0, vibratorLookups)

        ringer.stop()
        ringer.start(RingAlert.Silent, night = false)
        ringer.stop()
        assertEquals(0, audioLookups)
        assertEquals(0, vibratorLookups)

        ringer.start(RingAlert.Vibrate, night = true)
        assertEquals(1, audioLookups)
        assertEquals(1, vibratorLookups)
        // Cached on subsequent starts, and stop remains safe without a vibrator.
        ringer.start(RingAlert.Vibrate, night = false)
        ringer.stop()
        assertEquals(1, audioLookups)
        assertEquals(1, vibratorLookups)
    }

    @Test fun rmsMatchesLittleEndianShortBufferWithoutAllocation() {
        fun referenceRms(pcm: ByteArray): Float {
            val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            if (!samples.hasRemaining()) return 0f
            val count = samples.remaining()
            var sum = 0.0
            while (samples.hasRemaining()) samples.get().toDouble().let { sum += it * it }
            return sqrt(sum / count).toFloat()
        }

        val cases = listOf(
            ByteArray(0),
            byteArrayOf(0x7F),
            byteArrayOf(0x00, 0x80.toByte()), // Short.MIN_VALUE (-32768)
            byteArrayOf(0xFF.toByte(), 0x7F), // Short.MAX_VALUE (32767)
            byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0x01, 0x00, 0x55), // -1, +1, trailing odd byte
            ByteArray(FRAME_BYTES) { i -> ((i * 37 + 11) and 0xFF).toByte() },
        )
        for (pcm in cases) {
            assertEquals(referenceRms(pcm), rms(pcm), 0f)
        }
    }
}
