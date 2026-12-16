package com.example.weather

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.example.weather.ui.theme.WeatherTheme
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

const val LOG_TAG = "WeatherApp"

class WeatherActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CITY = "com.example.weather.EXTRA_CITY"
        const val EXTRA_LAT = "com.example.weather.EXTRA_LAT"
        const val EXTRA_LON = "com.example.weather.EXTRA_LON"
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
    val iconUrl: String?,                  // adres ikony warunków (zadanie 4)
    val temp: Double,
    val feelsLike: Double,
    val humidity: Int,
    val pressure: Int,
    val windSpeed: Double
)

// ---------- Ekran: tylko rysuje to, co dostanie ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherScreen(
    modifier: Modifier = Modifier,
    viewModel: WeatherViewModel = viewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current

    // Sieć i odliczanie tylko, gdy ekran jest widoczny: onStart -> start, onStop -> stop
    LifecycleStartEffect(viewModel) {
        viewModel.onScreenStarted()
        onStopOrDispose { viewModel.onScreenStopped() }
    }

    // Pierwsze zapytanie nieudane (brak danych do pokazania) -> powrót z powodem, jak w Lab7
    LaunchedEffect(state.data, state.errorMessage) {
        val error = state.errorMessage
        if (state.data == null && error != null) {
            val data = Intent().putExtra(WeatherActivity.EXTRA_ERROR, error)
            activity?.setResult(WeatherActivity.RESULT_ERROR, data)
            activity?.finish()
        }
    }

    val data = state.data
    if (data == null) {                     // pierwsze pobieranie: pełny ekran ładowania
        Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
            LoadingContent(viewModel.city)
        }
        return
    }

    PullToRefreshBox(
        isRefreshing = state.isLoading,
        onRefresh = viewModel::refresh,
        modifier = modifier.fillMaxSize()
    ) {
        // verticalScroll: gest działa tylko na przewijalnej zawartości (i mieści się w poziomie)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // Brak sieci: pasek u góry + wiek danych (zadanie 5)
            if (!state.isOnline) {
                OfflineBanner()
                Spacer(Modifier.height(8.dp))
            }

            // Nieudane odświeżenie: komunikat DOKŁADANY do danych, nie zamiast nich
            if (state.isOnline) state.errorMessage?.let {
                Text(
                    stringResource(it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(8.dp))
            }
            ReadyContent(data)
            state.lastUpdated?.let {
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.label_updated_at, formatTime(it)),
                    style = MaterialTheme.typography.bodySmall
                )
                if (!state.isOnline) DataAge(it)    // bez sieci: jak stare są dane
            }
        }
    }
}

/** Pasek u góry ekranu - wspólny dla obu ekranów. */
@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.banner_offline),
        color = MaterialTheme.colorScheme.onErrorContainer,
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

/** "Dane sprzed X min" - przelicza się co 30 s, żeby nie stało w miejscu. */
@Composable
fun DataAge(lastUpdated: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val minutes = ((now - lastUpdated) / 60_000).toInt()
    Text(
        stringResource(R.string.label_data_age, minutes),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall
    )
}

fun formatTime(millis: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))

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
    Row(verticalAlignment = Alignment.CenterVertically) {
        WeatherIcon(w)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(w.cityName, style = MaterialTheme.typography.headlineMedium)
            Text(w.description, style = MaterialTheme.typography.bodyMedium)
        }
    }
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

/**
 * Ikona z sieci (Coil). Stały rozmiar 64 dp -> ekran nie podskakuje, gdy obrazek dojdzie;
 * obrazek serwisu ma 100 px, więc większy wyglądałby na rozmyty.
 */
@Composable
fun WeatherIcon(w: WeatherData) {
    AsyncImage(
        model = w.iconUrl,
        contentDescription = w.description,   // czytnik ekranu odczyta warunki, nie ciszę
        placeholder = painterResource(R.drawable.ic_weather_placeholder),
        error = painterResource(R.drawable.ic_weather_error),
        fallback = painterResource(R.drawable.ic_weather_error),   // gdy brak kodu ikony
        modifier = Modifier.size(64.dp)
    )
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