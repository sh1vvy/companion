package com.sh1vvy.companion.cards

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.InputStream
import java.net.URL
import java.time.LocalDate
import kotlin.math.roundToInt
import javax.net.ssl.HttpsURLConnection

enum class City(val latitude: Double, val longitude: Double) {
    Contai(21.78, 87.75), Durgapur(23.52, 87.31)
}

data class Weather(val city: City, val celsius: Double, val wmoCode: Int, val highs: Map<LocalDate, Int> = emptyMap())

// Broad sanity bounds for outdoor air, including daily highs. Also excludes NaN and infinities.
private val airCelsius = -100.0..100.0

internal fun parseWeather(city: City, body: String): Weather {
    val root = JSONObject(body)
    val current = root.getJSONObject("current")
    val temperature = current.getDouble("temperature_2m")
    require(temperature in airCelsius)
    // getInt can truncate or wrap a malformed value into a real weather code.
    val code = current.getDouble("weather_code")
    require(code == code.toInt().toDouble())
    val daily = root.optJSONObject("daily")
    val dates = daily?.optJSONArray("time")
    val temperatures = daily?.optJSONArray("temperature_2m_max")
    val highs = buildMap {
        if (dates != null && temperatures != null) for (i in 0 until dates.length()) {
            val date = runCatching { LocalDate.parse(dates.optString(i)) }.getOrNull() ?: continue
            val high = temperatures.optDouble(i)
            if (high in airCelsius) put(date, high.roundToInt())
        }
    }
    return Weather(city, temperature, code.toInt(), highs)
}

internal class WeatherCache(
    private val clock: () -> Long,
    private val fetch: (City) -> Weather,
) {
    private class Entry {
        val lock = Mutex()
        var until = 0L
        var value: Weather? = null
    }

    private val entries = City.entries.associateWith { Entry() }

    fun forecasts(city: City, wait: suspend (Long) -> Unit = { delay(it) }) = flow {
        val entry = entries.getValue(city)
        while (true) {
            // Clear the previous city or expired reading before blocking on the network.
            emit(null)
            val (until, value) = entry.lock.withLock {
                if (clock() >= entry.until) {
                    entry.value = try {
                        fetch(city)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: StackOverflowError) {
                        // Android JSON parsing recurses on deeply nested input.
                        null
                    } catch (_: Exception) {
                        null
                    }
                    entry.until = clock() + if (entry.value == null) 60_000 else 900_000
                }
                entry.until to entry.value
            }
            emit(value)
            wait(until - clock())
        }
    }
}

// A socket timeout applies to each read. Bound the whole two-day reply as well.
internal fun readForecast(input: InputStream, elapsed: () -> Long): String {
    val bytes = ByteArray(64 * 1024 + 1)
    var size = 0
    while (size < bytes.size) {
        val n = input.read(bytes, size, bytes.size - size)
        check(elapsed() < 15_000)
        if (n < 0) return String(bytes, 0, size, Charsets.UTF_8)
        check(n > 0)
        size += n
    }
    error("Oversized forecast")
}

internal val weatherCache = WeatherCache(SystemClock::elapsedRealtime) { city ->
    val start = SystemClock.elapsedRealtime()
    val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${city.latitude}" +
        "&longitude=${city.longitude}&current=temperature_2m,weather_code" +
        "&daily=temperature_2m_max&timezone=Asia%2FKolkata&forecast_days=2")
    val connection = url.openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        check(connection.responseCode == 200)
        val body = connection.inputStream.use { input ->
            readForecast(input) { SystemClock.elapsedRealtime() - start }
        }
        parseWeather(city, body)
    } finally {
        connection.disconnect()
    }
}
