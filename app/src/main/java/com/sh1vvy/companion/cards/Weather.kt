package com.sh1vvy.companion.cards

import android.os.SystemClock
import org.json.JSONObject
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

private val cache = mutableMapOf<City, Pair<Long, Weather?>>()

@Synchronized internal fun weather(city: City): Weather? {
    val now = SystemClock.elapsedRealtime()
    cache[city]?.let { (until, value) -> if (now < until) return value }
    val result = runCatching {
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${city.latitude}" +
            "&longitude=${city.longitude}&current=temperature_2m,weather_code" +
            "&daily=temperature_2m_max&timezone=Asia%2FKolkata&forecast_days=2")
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            check(connection.responseCode == 200)
            connection.inputStream.bufferedReader().use { parseWeather(city, it.readText()) }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
    cache[city] = (now + if (result == null) 60_000 else 900_000) to result
    return result
}
