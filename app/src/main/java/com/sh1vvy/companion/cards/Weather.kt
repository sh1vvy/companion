package com.sh1vvy.companion.cards

import android.os.SystemClock
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

enum class City(val latitude: Double, val longitude: Double) {
    Contai(21.78, 87.75), Durgapur(23.52, 87.31)
}

data class Weather(val city: City, val celsius: Double, val wmoCode: Int)

internal fun parseWeather(city: City, body: String): Weather {
    val current = JSONObject(body).getJSONObject("current")
    return Weather(city, current.getDouble("temperature_2m"), current.getInt("weather_code"))
}

private val cache = mutableMapOf<City, Pair<Long, Weather?>>()

@Synchronized internal fun weather(city: City): Weather? {
    val now = SystemClock.elapsedRealtime()
    cache[city]?.let { (until, value) -> if (now < until) return value }
    val result = runCatching {
        val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${city.latitude}" +
            "&longitude=${city.longitude}&current=temperature_2m,weather_code")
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
