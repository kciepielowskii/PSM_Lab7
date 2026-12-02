package com.example.weather

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.weather.ui.theme.WeatherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

const val LOG_TAG = "WeatherApp"

class WeatherActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CITY = "com.example.weather.EXTRA_CITY"
        const val EXTRA_ERROR = "com.example.weather.EXTRA_ERROR"
        const val RESULT_ERROR = Activity.RESULT_FIRST_USER
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val city = intent.getStringExtra(EXTRA_CITY) ?: ""

        setContent {
            WeatherTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    WeatherScreen(city = city, modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

// ---------- Stan ekranu: jeden typ, trzy warianty ----------

sealed interface WeatherUiState {
    data object Loading : WeatherUiState
    data class Ready(val data: WeatherData) : WeatherUiState
    data class Failed(@StringRes val message: Int) : WeatherUiState
}

// ---------- Sieć ----------

data class HttpResult(val code: Int, val body: String)

fun buildWeatherUrl(city: String): URL {
    val q = URLEncoder.encode("$city,pl", "UTF-8")
    val lang = Locale.getDefault().language
    val key = BuildConfig.OPENWEATHER_API_KEY
    return URL("https://api.openweathermap.org/data/2.5/weather?q=$q&appid=$key&units=metric&lang=$lang")
}

fun fetchWeather(city: String): HttpResult {
    val connection = buildWeatherUrl(city).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        return HttpResult(code, body)
    } finally {
        connection.disconnect()
    }
}

/** Każde zakończenie zapytania -> jeden stan. Wywoływać na Dispatchers.IO. */
fun loadWeather(city: String): WeatherUiState {
    return try {
        val result = fetchWeather(city)
        Log.d(LOG_TAG, "kod: ${result.code}")
        Log.d(LOG_TAG, "odpowiedź: ${result.body}")
        when (result.code) {
            200 -> WeatherUiState.Ready(parseWeather(result.body))
            404 -> WeatherUiState.Failed(R.string.error_city_not_found)   // nie ma takiego miasta
            401 -> WeatherUiState.Failed(R.string.error_api_key)          // klucz odrzucony
            else -> WeatherUiState.Failed(R.string.error_unexpected)
        }
    } catch (e: IOException) {                                          // brak sieci / przekroczony czas
        Log.d(LOG_TAG, "IOException: $e")
        WeatherUiState.Failed(R.string.error_no_connection)
    } catch (e: JSONException) {                                        // nieoczekiwany kształt odpowiedzi
        Log.d(LOG_TAG, "JSONException: $e")
        WeatherUiState.Failed(R.string.error_unexpected)
    }
}

// ---------- Rozbiór odpowiedzi ----------

data class WeatherData(
    val cityName: String,
    val description: String,
    val temp: Double,
    val feelsLike: Double,
    val humidity: Int,
    val pressure: Int,
    val windSpeed: Double
)

fun parseWeather(body: String): WeatherData {
    val root = JSONObject(body)
    val main = root.getJSONObject("main")
    val weather = root.getJSONArray("weather").getJSONObject(0)
    val wind = root.getJSONObject("wind")
    return WeatherData(
        cityName = root.getString("name"),
        description = weather.getString("description"),
        temp = main.getDouble("temp"),
        feelsLike = main.getDouble("feels_like"),
        humidity = main.getInt("humidity"),
        pressure = main.getInt("pressure"),
        windSpeed = wind.getDouble("speed")
    )
}

// ---------- Ekran ----------

@Composable
fun WeatherScreen(city: String, modifier: Modifier = Modifier) {
    val activity = LocalActivity.current
    var state by remember { mutableStateOf<WeatherUiState>(WeatherUiState.Loading) }

    LaunchedEffect(city) {
        Log.d(LOG_TAG, "wysyłam zapytanie dla: $city")
        state = withContext(Dispatchers.IO) { loadWeather(city) }

        // Nieudane zapytanie: wracamy na pierwszy ekran z powodem
        val s = state
        // Zapis tylko po udanym zapytaniu -> literówka nie zostanie zapamiętana
        if (s is WeatherUiState.Ready) {
            activity?.let { CityStore.save(it, city) }
        }
        if (s is WeatherUiState.Failed) {
            val data = Intent().putExtra(WeatherActivity.EXTRA_ERROR, s.message)
            activity?.setResult(WeatherActivity.RESULT_ERROR, data)
            activity?.finish()
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        when (val s = state) {
            is WeatherUiState.Loading -> LoadingContent(city)
            is WeatherUiState.Ready -> ReadyContent(s.data)
            is WeatherUiState.Failed -> LoadingContent(city)   // chwilę, zanim ekran się zamknie
        }
    }
}

@Composable
fun LoadingContent(city: String) {
    Text(city, style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(24.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator()
        Spacer(Modifier.width(16.dp))
        Text(stringResource(R.string.loading))
    }
}

@Composable
fun ReadyContent(w: WeatherData) {
    Text(w.cityName, style = MaterialTheme.typography.headlineMedium)
    Text(w.description, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(8.dp))
    Text("${w.temp.roundToInt()}°C", style = MaterialTheme.typography.displayMedium)
    Spacer(Modifier.height(16.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        InfoRow(stringResource(R.string.label_feels_like), "${w.feelsLike.roundToInt()}°C")
        InfoRow(stringResource(R.string.label_humidity), "${w.humidity}%")
        InfoRow(stringResource(R.string.label_pressure), "${w.pressure} hPa")
        InfoRow(stringResource(R.string.label_wind), "${w.windSpeed} m/s")
    }
}

@Composable
fun InfoRow(label: String, value: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label)
            Text(value)
        }
    }
}