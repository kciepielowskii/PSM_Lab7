package com.example.weather

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

// ---------- Odpowiedź serwisu: tylko pola, których używamy ----------

@Serializable
data class WeatherResponse(
    val name: String,
    val weather: List<WeatherDescription>,
    val main: MainInfo,
    val wind: WindInfo
)

@Serializable
data class WeatherDescription(
    val description: String,
    val icon: String                        // kod ikony, np. "04d" (dzień) / "04n" (noc)
)

@Serializable
data class MainInfo(
    val temp: Double,
    @SerialName("feels_like") val feelsLike: Double,
    val humidity: Int,
    val pressure: Int
)

@Serializable
data class WindInfo(val speed: Double)

/** Obrazek ikony pod stałym adresem serwisu; @2x = 100x100 px. */
fun iconUrl(code: String) = "https://openweathermap.org/img/wn/$code@2x.png"

fun WeatherResponse.toWeatherData() = WeatherData(
    cityName = name,
    description = weather.firstOrNull()?.description.orEmpty(),
    iconUrl = weather.firstOrNull()?.icon?.let(::iconUrl),
    temp = main.temp,
    feelsLike = main.feelsLike,
    humidity = main.humidity,
    pressure = main.pressure,
    windSpeed = wind.speed
)

// ---------- Zapytanie jako deklaracja ----------

interface OpenWeatherApi {
    @GET("weather")                       // bez "/" na początku, inaczej 404
    suspend fun currentWeather(
        @Query("q") query: String,
        @Query("appid") apiKey: String,
        @Query("units") units: String,
        @Query("lang") lang: String
    ): WeatherResponse

    // Ten sam adres i ta sama odpowiedź – zamiast nazwy miasta współrzędne
    @GET("weather")
    suspend fun currentWeatherByCoords(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("appid") apiKey: String,
        @Query("units") units: String,
        @Query("lang") lang: String
    ): WeatherResponse
}

/** Wspólna konfiguracja JSON - używana przez Retrofit i przez testy. */
val weatherJson = Json { ignoreUnknownKeys = true }
object WeatherApi {
    private const val BASE_URL = "https://api.openweathermap.org/data/2.5/"   // musi kończyć się "/"

    val service: OpenWeatherApi = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .addConverterFactory(weatherJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(OpenWeatherApi::class.java)
}