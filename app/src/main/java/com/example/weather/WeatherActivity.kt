package com.example.weather

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.weather.ui.theme.WeatherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

const val LOG_TAG = "WeatherApp"

class WeatherActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CITY = "com.example.weather.EXTRA_CITY"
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

/** Wynik surowego zapytania: kod HTTP + treść. */
data class HttpResult(val code: Int, val body: String)

/** 1.2: adres z ZAKODOWANĄ nazwą miasta, zawsze https (1.3). */
fun buildWeatherUrl(city: String): URL {
    val q = URLEncoder.encode("$city,pl", "UTF-8")          // "Zielona Góra" -> "Zielona+G%C3%B3ra"
    val lang = Locale.getDefault().language                  // język opisu = język urządzenia
    val key = BuildConfig.OPENWEATHER_API_KEY                // klucz spoza kodu (1.4)
    return URL("https://api.openweathermap.org/data/2.5/weather?q=$q&appid=$key&units=metric&lang=$lang")
}

/** 1.5: zapytanie GET z limitami czasu. Wywoływać tylko poza wątkiem głównym. */
fun fetchWeather(city: String): HttpResult {
    val connection = buildWeatherUrl(city).openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000   // ms na nawiązanie połączenia
        connection.readTimeout = 10_000      // ms na odpowiedź
        val code = connection.responseCode
        // przy kodzie błędu treść jest w errorStream, nie w inputStream
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        return HttpResult(code, body)
    } finally {
        connection.disconnect()
    }
}

@Composable
fun WeatherScreen(city: String, modifier: Modifier = Modifier) {
    var status by rememberSaveable { mutableStateOf("pobieranie…") }

    // Klucz `city`: zapytanie idzie RAZ po wejściu na ekran, a nie przy każdej rekompozycji
    LaunchedEffect(city) {
        Log.d(LOG_TAG, "wysyłam zapytanie dla: $city")
        val result = withContext(Dispatchers.IO) {          // wątek roboczy, nie główny
            fetchWeather(city)
        }
        Log.d(LOG_TAG, "kod: ${result.code}")
        Log.d(LOG_TAG, "odpowiedź: ${result.body}")
        status = "kod odpowiedzi: ${result.code}"
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Text(city, style = MaterialTheme.typography.headlineMedium)
        Text(status, style = MaterialTheme.typography.bodySmall)
    }
}