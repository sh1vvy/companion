package com.sh1vvy.companion.cards

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class WeatherCacheTest {
    private val city = City.Contai
    private val clear = Weather(city, 21.0, 0)

    @Test fun failedFetchWaitsOneMinuteFromFailureEvenAfterRestart() = runBlocking {
        var now = 0L
        var calls = 0
        val cache = WeatherCache({ now }) {
            if (++calls == 1) {
                now += 9_000
                throw IOException()
            }
            clear
        }
        cache.forecasts(city).take(2).collect()
        now = 60_001
        val result = cache.forecasts(city) { now += it }.filterNotNull().first()
        assertEquals(clear, result)
        assertEquals(69_000L, now)
        assertEquals(2, calls)
    }

    @Test fun expiredReadingDisappearsBeforeSlowRefreshAndRecoversAfterFailure() = runBlocking {
        var now = 0L
        var displayed: Weather? = null
        var duringRefresh: Weather? = clear
        val rain = clear.copy(wmoCode = 61)
        val cache = WeatherCache({ now }) {
            when (now) {
                0L -> clear
                in 900_000L until 960_000L -> {
                    duringRefresh = displayed
                    throw IOException()
                }
                else -> rain
            }
        }
        val readings = cache.forecasts(city) { now += it }
            .distinctUntilChanged().onEach { displayed = it }.take(4).toList()
        assertEquals(listOf(null, clear, null, rain), readings)
        assertNull(duringRefresh)
        assertEquals(960_000L, now)
    }

    @Test fun changingCityDoesNotWaitForCancelledFetch() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val other = City.entries.first { it != city }
        val cache = WeatherCache({ 0L }) {
            if (it == city) {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            clear.copy(city = it)
        }
        val shown = mutableListOf<Weather>()
        val old = launch(Dispatchers.IO) { cache.forecasts(city).filterNotNull().collect { shown += it } }
        try {
            assertTrue(started.await(2, TimeUnit.SECONDS))
            old.cancel()
            val next = async(Dispatchers.IO) { cache.forecasts(other).filterNotNull().first() }
            assertEquals(clear.copy(city = other), withTimeoutOrNull(2_000) { next.await() })
        } finally {
            release.countDown()
            old.cancelAndJoin()
        }
        assertTrue(shown.isEmpty())
    }

    @Test fun tricklingAndOversizedRepliesStopBeforeEndOfStream() {
        val input = ByteArray(100_000).inputStream()
        assertThrows(IllegalStateException::class.java) { readForecast(input) { 0 } }
        assertTrue(input.available() > 0)

        var reads = 0
        val slow = object : java.io.InputStream() {
            override fun read() = error("Expected bulk read")
            override fun read(b: ByteArray, off: Int, len: Int) = if (++reads < 10) 1 else -1
        }
        assertThrows(IllegalStateException::class.java) { readForecast(slow) { reads * 4_000L } }
        assertEquals(4, reads)
    }

    @Test fun partialCurrentRetriesWhilePartialDailyKeepsCurrent() = runBlocking {
        var now = 0L
        val cache = WeatherCache({ now }) {
            val body = when (now) {
                0L -> """{"current":"""
                60_000L -> """{"current":{"temperature_2m":21}}"""
                else -> """{"current":{"temperature_2m":21,"weather_code":0},"daily":{"time":[]}}"""
            }
            parseWeather(it, readForecast(body.byteInputStream()) { 1 })
        }
        assertEquals(clear, cache.forecasts(city) { now += it }.filterNotNull().first())
        assertEquals(120_000L, now)
    }

    @Test fun restartingWithFreshWeatherWaitsOnlyUntilOriginalExpiry() = runBlocking {
        var now = 0L
        val calls = mutableListOf<Long>()
        val cache = WeatherCache({ now }) {
            calls += now
            clear
        }
        assertEquals(clear, cache.forecasts(city).filterNotNull().first())
        now = 899_999
        val readings = cache.forecasts(city) { now += it }.filterNotNull().take(2).toList()
        assertEquals(listOf(clear, clear), readings)
        assertEquals(listOf(0L, 900_000L), calls)
    }
}
