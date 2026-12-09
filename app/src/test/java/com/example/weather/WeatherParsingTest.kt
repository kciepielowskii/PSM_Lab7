package com.example.weather

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Testy rozbioru odpowiedzi serwisu - bez sieci i bez emulatora.
 * Plik z prawdziwą odpowiedzią: app/src/test/resources/weather_tarnow.json
 */
class WeatherParsingTest {

    private fun readResource(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource(name)) { "Brak pliku $name w test/resources" }
            .readText()

    @Test
    fun parsesSavedResponse() {
        val body = readResource("weather_tarnow.json")

        val response = weatherJson.decodeFromString<WeatherResponse>(body)
        val data = response.toWeatherData()

        // Wartości przepisane z zapisanego pliku JSON
        assertEquals("Tarnów", data.cityName)
        assertEquals("zachmurzenie duże", data.description)
        assertEquals("https://openweathermap.org/img/wn/04d@2x.png", data.iconUrl)
        assertEquals(0.31, data.temp, 0.001)
        assertEquals(-2.75, data.feelsLike, 0.001)   // feels_like -> feelsLike przez @SerialName
        assertEquals(85, data.humidity)
        assertEquals(1016, data.pressure)
        assertEquals(2.59, data.windSpeed, 0.001)
    }

    @Test
    fun ignoresUnknownField() {
        // Serwis dokłada nowe pole - symulujemy to, dopisując je na początku obiektu
        val body = readResource("weather_tarnow.json")
            .replaceFirst("{", """{"nowe_pole_serwisu": {"cokolwiek": 42}, """)

        val response = weatherJson.decodeFromString<WeatherResponse>(body)

        // Rozbiór przechodzi bez zmian w kodzie, znane pola nadal poprawne
        assertEquals("Tarnów", response.name)
        assertEquals(85, response.main.humidity)
    }
}