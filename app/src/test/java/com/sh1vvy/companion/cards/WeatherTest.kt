package com.sh1vvy.companion.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate

class WeatherTest {
    private fun parse(temp: String = "21", code: String = "0", daily: String = "null") =
        parseWeather(City.Contai, """{"current":{"temperature_2m":$temp,"weather_code":$code},"daily":$daily}""")

    @Test fun invalidCodesCannotTurnIntoClearOrRain() {
        for (code in listOf("0.9", "61.5", "4294967296", "null", "false", "\"NaN\"")) {
            assertThrows(Exception::class.java) { parse(code = code) }
        }
    }

    @Test fun rejectsImpossibleCurrentTemperatures() {
        for (temp in listOf("1e30", "-1e30", "-999", "null", "[]", "\"Infinity\"")) {
            assertThrows(Exception::class.java) { parse(temp = temp) }
        }
    }

    @Test fun malformedDailySectionLeavesCurrentIntact() {
        for (daily in listOf("[]", """{"time":false}""", """{"time":["2026-12-31"],"temperature_2m_max":{}}""")) {
            assertEquals(Weather(City.Contai, 21.0, 0), parse(daily = daily))
        }
    }

    @Test fun dailyHighsKeepLocalDatesAndArrayPositionsAcrossNewYear() {
        val weather = parse(daily = """{
            "time":["2026-12-27","2026-12-28","2026-12-29","2026-12-30","2026-12-31",
                    "2026-12-31T23:59:59-08:00","2027-01-01","2027-02-29"],
            "temperature_2m_max":[null,1e30,-999,"NaN",-2.6,45,24.5,33]
        }""")
        assertEquals(mapOf(LocalDate.of(2026, 12, 31) to -3, LocalDate.of(2027, 1, 1) to 25), weather.highs)
    }
}
