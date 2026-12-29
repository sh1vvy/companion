package com.sh1vvy.companion.cards

internal enum class Sky { Clear, Partly, Overcast, Fog, Drizzle, Rain, Snow, Storm, Unknown }

// Both the phone feed and Muse supply display text. Keep unrecognised forecasts neutral.
internal fun skyFor(summary: String): Sky {
    val words = summary.lowercase()
    return when {
        "thunder" in words || "storm" in words -> Sky.Storm
        "snow" in words || "sleet" in words -> Sky.Snow
        "drizzle" in words -> Sky.Drizzle
        "rain" in words || "shower" in words -> Sky.Rain
        "fog" in words || "mist" in words || "haze" in words -> Sky.Fog
        "partly" in words || "mostly sunny" in words -> Sky.Partly
        "cloud" in words || "overcast" in words -> Sky.Overcast
        "clear" in words || "sunny" in words -> Sky.Clear
        else -> Sky.Unknown
    }
}
