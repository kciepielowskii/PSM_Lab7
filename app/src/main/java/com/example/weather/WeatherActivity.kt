package com.example.weather

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.weather.ui.theme.WeatherTheme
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
        setContent {
            WeatherTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    WeatherScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

// ---------- Model danych dla ekranu ----------

data class WeatherData(
    val cityName: String,
    val description: String,
    val temp: Double,
    val feelsLike: Double,
    val humidity: Int,
    val pressure: Int,
    val windSpeed: Double
)

// ---------- Ekran: tylko rysuje to, co dostanie ----------

@Composable
fun WeatherScreen(
    modifier: Modifier = Modifier,
    viewModel: WeatherViewModel = viewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current

    // Pierwsze zapytanie nieudane (brak danych do pokazania) -> powrót z powodem, jak w Lab7
    LaunchedEffect(state.data, state.errorMessage) {
        val error = state.errorMessage
        if (state.data == null && error != null) {
            val data = Intent().putExtra(WeatherActivity.EXTRA_ERROR, error)
            activity?.setResult(WeatherActivity.RESULT_ERROR, data)
            activity?.finish()
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        val data = state.data
        if (data != null) ReadyContent(data) else LoadingContent(viewModel.city)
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