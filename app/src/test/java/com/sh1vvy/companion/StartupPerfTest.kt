package com.sh1vvy.companion

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import com.sh1vvy.companion.cards.CardData
import com.sh1vvy.companion.cards.CardFeed
import com.sh1vvy.companion.cards.City
import com.sh1vvy.companion.cards.DeckState
import com.sh1vvy.companion.cards.Presentation
import com.sh1vvy.companion.cards.Push
import com.sh1vvy.companion.cards.Reminder
import com.sh1vvy.companion.cards.RingAlert
import com.sh1vvy.companion.cards.Weather
import com.sh1vvy.companion.cards.combineCardData
import com.sh1vvy.companion.cards.combinePhoneCardData
import com.sh1vvy.companion.muse.FRAME_BYTES
import com.sh1vvy.companion.muse.rms
import com.sh1vvy.companion.standby.FIRST_FRAME_FRESH_MS
import com.sh1vvy.companion.standby.Moment
import com.sh1vvy.companion.standby.Ringer
import com.sh1vvy.companion.standby.momentStream
import com.sh1vvy.companion.standby.reuseOnce
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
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

    @Test fun momentStreamDefaultAlwaysEmitsOnEveryCollection() = runBlocking {
        val zone = ZoneId.of("Asia/Kolkata")
        var reads = 0
        var unsubscribed = 0
        var listener: (() -> Unit)? = null
        val flow = momentStream(
            read = {
                reads++
                Moment(ZonedDateTime.of(2026, 12, 27, 7, 30, reads, 0, zone), batteryPercent = 80 + reads)
            },
            subscribe = { onEvent ->
                listener = onEvent
                {
                    unsubscribed++
                    if (listener === onEvent) listener = null
                }
            },
        )

        val firstRun = mutableListOf<Moment>()
        val job1 = launch(Dispatchers.Unconfined) { flow.collect { firstRun += it } }
        yield()
        assertEquals(1, reads)
        assertEquals(1, firstRun.size)

        listener!!.invoke()
        yield()
        assertEquals(2, reads)
        assertEquals(2, firstRun.size)

        job1.cancel()
        job1.join()
        assertEquals(1, unsubscribed)

        val secondRun = mutableListOf<Moment>()
        val job2 = launch(Dispatchers.Unconfined) { flow.collect { secondRun += it } }
        yield()
        assertEquals(3, reads)
        assertEquals(1, secondRun.size)
        assertEquals(83, secondRun.single().batteryPercent)

        job2.cancel()
        job2.join()
        assertEquals(2, unsubscribed)
    }

    @Test fun momentStreamReusesFreshFirstReadingAndRefreshesOnResume() = runBlocking {
        val zone = ZoneId.of("Asia/Kolkata")
        val t0 = ZonedDateTime.of(2026, 12, 27, 7, 30, 10, 0, zone)
        var wall = t0
        var elapsed = 10_000L
        var reads = 0
        var listener: (() -> Unit)? = null
        fun readNow(): Moment {
            reads++
            return Moment(wall, batteryPercent = 70 + reads)
        }

        val first = readNow()
        assertEquals(1, reads)

        val flow = momentStream(
            read = ::readNow,
            subscribe = { onEvent ->
                listener = onEvent
                { if (listener === onEvent) listener = null }
            },
            skipInitial = reuseOnce(first, readAtMs = elapsed, nowMs = { elapsed }, now = { wall }),
        )

        // First collection shortly after composition: registers receiver, skips duplicate readMoment().
        elapsed = 10_015L
        wall = t0.plusNanos(15_000_000)
        val firstRun = mutableListOf<Moment>()
        val job1 = launch(Dispatchers.Unconfined) { flow.collect { firstRun += it } }
        yield()
        assertEquals(1, reads)
        assertTrue(firstRun.isEmpty())

        // Broadcast events during the first collection still read fresh.
        wall = t0.plusMinutes(1)
        listener!!.invoke()
        yield()
        assertEquals(2, reads)
        assertEquals(1, firstRun.size)
        assertEquals(72, firstRun.single().batteryPercent)

        // Stop -> resume: even within the same millisecond/minute, re-collecting MUST read fresh.
        job1.cancel()
        job1.join()
        val resumedRun = mutableListOf<Moment>()
        val job2 = launch(Dispatchers.Unconfined) { flow.collect { resumedRun += it } }
        yield()
        assertEquals(3, reads)
        assertEquals(1, resumedRun.size)
        assertEquals(73, resumedRun.single().batteryPercent)

        job2.cancel()
        job2.join()
    }

    @Test fun reuseOnceRefreshesOnMinuteBoundaryZoneChangeOrDelay() {
        val kolkata = ZoneId.of("Asia/Kolkata")
        val utc = ZoneId.of("UTC")
        val t0 = ZonedDateTime.of(2026, 12, 27, 7, 30, 59, 900_000_000, kolkata)
        val first = Moment(t0)

        // Fresh in same minute and zone: true once, then always false.
        val fresh = reuseOnce(first, readAtMs = 1_000L, nowMs = { 1_000L + FIRST_FRAME_FRESH_MS }, now = { t0.plusNanos(50_000_000) })
        assertTrue(fresh())
        assertFalse(fresh())

        // Crossed minute boundary in 20 ms: must not skip.
        val nextMinute = reuseOnce(first, readAtMs = 1_000L, nowMs = { 1_020L }, now = { t0.plusNanos(200_000_000) })
        assertFalse(nextMinute())

        // Time zone changed even at the exact same instant: must not skip.
        val zoneChanged = reuseOnce(first, readAtMs = 1_000L, nowMs = { 1_005L }, now = { t0.withZoneSameInstant(utc) })
        assertFalse(zoneChanged())

        // Delayed start past freshness threshold (e.g. composed while stopped): must not skip.
        val delayed = reuseOnce(first, readAtMs = 1_000L, nowMs = { 1_001L + FIRST_FRAME_FRESH_MS }, now = { t0 })
        assertFalse(delayed())
    }

    @Test fun phoneCardDataSkipsPushedChurnWhilePublicCardDataPreservesContract() = runBlocking {
        val zone = ZoneId.of("Asia/Kolkata")
        val day = LocalDate.of(2026, 12, 27)
        val due = ZonedDateTime.of(2026, 12, 27, 9, 0, 0, 0, zone).toInstant()
        val base = CardData(day, emptyList(), null, null, listOf(Reminder("Call home", due)))

        val local = MutableStateFlow(base)
        val forecast = MutableStateFlow<Weather?>(null)
        val pushed = MutableStateFlow<Presentation?>(null)

        val phoneEmissions = mutableListOf<CardData>()
        val publicEmissions = mutableListOf<CardData>()
        val phoneJob = launch(Dispatchers.Unconfined) {
            combinePhoneCardData(local, forecast).collect { phoneEmissions += it }
        }
        yield()
        // Phone card stream does not even subscribe to Cards.pushed.
        assertEquals(0, pushed.subscriptionCount.value)
        assertEquals(1, phoneEmissions.size)
        assertNull(phoneEmissions.last().pushed)

        val publicJob = launch(Dispatchers.Unconfined) {
            combineCardData(local, forecast, pushed).collect { publicEmissions += it }
        }
        yield()
        assertEquals(1, pushed.subscriptionCount.value)
        assertEquals(1, publicEmissions.size)
        assertNull(publicEmissions.last().pushed)

        // Muse pushes a card, repeats it, then expires/clears it: zero phone emissions, full public contract.
        val pushCard = Push("Muse", "Rain soon")
        pushed.value = Presentation(pushCard)
        yield()
        assertEquals(1, phoneEmissions.size)
        assertEquals(2, publicEmissions.size)
        assertEquals(pushCard, publicEmissions.last().pushed)

        pushed.value = Presentation(pushCard)
        yield()
        assertEquals(1, phoneEmissions.size)
        assertEquals(2, publicEmissions.size)

        pushed.value = null
        yield()
        assertEquals(1, phoneEmissions.size)
        assertEquals(3, publicEmissions.size)
        assertNull(publicEmissions.last().pushed)

        // Forecast and local updates still flow through both identically.
        val contai = Weather(City.Contai, 24.0, 0)
        forecast.value = contai
        yield()
        assertEquals(2, phoneEmissions.size)
        assertEquals(4, publicEmissions.size)
        assertEquals(contai, phoneEmissions.last().weather)
        assertEquals(contai, publicEmissions.last().weather)

        val updatedLocal = base.copy(minute = due)
        local.value = updatedLocal
        yield()
        assertEquals(3, phoneEmissions.size)
        assertEquals(5, publicEmissions.size)
        assertEquals(due, phoneEmissions.last().minute)
        assertEquals(due, publicEmissions.last().minute)

        // CardFeed output is identical regardless of CardData.pushed.
        val feedA = CardFeed(save = {}, remove = {}, words = { "Clear" })
        val feedB = CardFeed(save = {}, remove = {}, words = { "Clear" })
        val withoutPush = phoneEmissions.last()
        val withPush = withoutPush.copy(pushed = pushCard)
        assertEquals(feedA.cards(withoutPush, zone), feedB.cards(withPush, zone))
        assertEquals(feedA.comingDue(withoutPush, due), feedB.comingDue(withPush, due))

        phoneJob.cancel()
        publicJob.cancel()
        phoneJob.join()
        publicJob.join()
    }
}
