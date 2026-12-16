package com.example.weather

import android.app.Application
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException
import java.util.Locale

/** Co ile odświeżamy przy otwartej aplikacji. */
private const val REFRESH_INTERVAL_MS = 5 * 60 * 1000L

// ---------- Cały stan ekranu w jednym obiekcie ----------

data class WeatherUiState(
    val data: WeatherData? = null,          // ostatnie poprawnie pobrane dane
    val isLoading: Boolean = false,         // trwa pobieranie / odświeżanie
    @StringRes val errorMessage: Int? = null,
    val isOnline: Boolean = true,           // dostęp do sieci (zadanie 5)
    val lastUpdated: Long? = null           // czas ostatniego udanego pobrania
)

// ---------- ViewModel: przeżywa obrót ekranu ----------

class WeatherViewModel(
    application: Application,
    savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    // Dwa źródła danych (lab 9): współrzędne z położenia albo miasto z klawiatury.
    // Extra z Intentu trafia do SavedStateHandle automatycznie.
    private val lat: Double? = savedStateHandle[WeatherActivity.EXTRA_LAT]
    private val lon: Double? = savedStateHandle[WeatherActivity.EXTRA_LON]

    // Nagłówek na ekranie ładowania: miasto albo "Moje położenie"
    val city: String = savedStateHandle[WeatherActivity.EXTRA_CITY]
        ?: application.getString(R.string.label_my_location)

    private val _state = MutableStateFlow(WeatherUiState())
    val state: StateFlow<WeatherUiState> = _state.asStateFlow()

    private var lastAttempt = 0L            // czas ostatniej próby (udanej lub nie)
    private var autoRefreshJob: Job? = null
    private var networkJob: Job? = null

    init {
        Log.d(LOG_TAG, "ViewModel utworzony dla: $city")

        refresh()                           // jedno zapytanie na wejście na ekran
    }

    /** Odświeżenie na żądanie: wejście na ekran albo gest pociągnięcia. Bez sieci - bez skutku. */
    fun refresh() {
        if (!_state.value.isOnline) {
            Log.d(LOG_TAG, "brak sieci - odświeżanie pominięte")
            return
        }
        viewModelScope.launch { load() }
    }

    /** Ekran widoczny (onStart): obserwacja sieci + odliczanie. */
    fun onScreenStarted() {
        startNetworkObserving()
        startAutoRefresh()
    }

    /** Ekran niewidoczny (onStop, w tym aplikacja w tle): wszystko wstrzymane, oddzwonienie wyrejestrowane. */
    fun onScreenStopped() {
        networkJob?.cancel()                // anulowanie zbierania -> awaitClose -> unregister
        networkJob = null
        autoRefreshJob?.cancel()
        autoRefreshJob = null
        Log.d(LOG_TAG, "odliczanie wstrzymane")
    }

    private fun startNetworkObserving() {
        if (networkJob?.isActive == true) return
        networkJob = viewModelScope.launch {
            getApplication<Application>().networkStatus().collect { online ->
                val wasOffline = !_state.value.isOnline
                _state.update { it.copy(isOnline = online) }
                if (online && wasOffline) {
                    Log.d(LOG_TAG, "sieć wróciła - odświeżam bez gestu")
                    viewModelScope.launch { load() }
                }
            }
        }
    }

    /** Odliczanie liczone od ostatniej próby, więc obrót go nie zeruje. */
    private fun startAutoRefresh() {
        if (autoRefreshJob?.isActive == true) return
        autoRefreshJob = viewModelScope.launch {
            while (isActive) {
                if (!_state.value.isOnline) {
                    Log.d(LOG_TAG, "brak sieci - odliczanie wstrzymane do powrotu sieci")
                    _state.first { it.isOnline }        // czekamy bez zapytań
                }
                val wait = (lastAttempt + REFRESH_INTERVAL_MS - System.currentTimeMillis())
                    .coerceAtLeast(0)
                if (wait > 0) {
                    Log.d(LOG_TAG, "następne odświeżenie za ${wait / 1000} s")
                    delay(wait)
                    continue                            // po odczekaniu ponownie sprawdzamy sieć
                }
                load()
            }
        }
    }

    private suspend fun load() {
        if (_state.value.isLoading) return  // nie dublujemy zapytań
        if (!_state.value.isOnline) return  // bez sieci nie wysyłamy
        lastAttempt = System.currentTimeMillis()
        _state.update { it.copy(isLoading = true) }
        try {
            val result = if (lat != null && lon != null) {
                Log.d(LOG_TAG, "wysyłam zapytanie dla: lat=$lat, lon=$lon")
                fetchWeatherByCoords(lat, lon)
            } else {
                Log.d(LOG_TAG, "wysyłam zapytanie dla: $city")
                fetchWeather(city)
            }
            when (result) {
                is FetchResult.Success -> {
                    // Zapamiętujemy tylko miasto wpisane ręcznie, nie wynik z położenia
                    if (lat == null) CityStore.save(getApplication(), city)
                    _state.update {
                        it.copy(
                            data = result.data,
                            errorMessage = null,
                            lastUpdated = System.currentTimeMillis()
                        )
                    }
                }
                is FetchResult.Error -> _state.update {
                    it.copy(errorMessage = result.message)    // dane zostają, dochodzi komunikat
                }
            }
        } finally {
            _state.update { it.copy(isLoading = false) }      // zawsze, też przy błędzie
        }
    }

    override fun onCleared() {
        Log.d(LOG_TAG, "ViewModel usunięty (ekran zamknięty na dobre)")
    }
}

// ---------- Sieć ----------

sealed interface FetchResult {
    data class Success(val data: WeatherData) : FetchResult
    data class Error(@StringRes val message: Int) : FetchResult
}

suspend fun fetchWeather(city: String): FetchResult = fetch {
    WeatherApi.service.currentWeather(
        query = "$city,pl",
        apiKey = BuildConfig.OPENWEATHER_API_KEY,
        units = "metric",
        lang = Locale.getDefault().language
    )
}

/** To samo zapytanie, inne parametry: lat/lon zamiast q. */
suspend fun fetchWeatherByCoords(lat: Double, lon: Double): FetchResult = fetch {
    WeatherApi.service.currentWeatherByCoords(
        lat = lat,
        lon = lon,
        apiKey = BuildConfig.OPENWEATHER_API_KEY,
        units = "metric",
        lang = Locale.getDefault().language
    )
}

/** Wspólna obsługa błędów dla obu wariantów zapytania. */
private suspend fun fetch(request: suspend () -> WeatherResponse): FetchResult {
    return try {
        val response = request()
        Log.d(LOG_TAG, "odpowiedź: $response")
        FetchResult.Success(response.toWeatherData())
    } catch (e: HttpException) {                    // kod spoza 2xx
        Log.d(LOG_TAG, "HttpException: ${e.code()}")
        when (e.code()) {
            404 -> FetchResult.Error(R.string.error_city_not_found)
            401 -> FetchResult.Error(R.string.error_api_key)
            else -> FetchResult.Error(R.string.error_unexpected)
        }
    } catch (e: IOException) {                      // brak sieci / przekroczony czas
        Log.d(LOG_TAG, "IOException: $e")
        FetchResult.Error(R.string.error_no_connection)
    } catch (e: SerializationException) {          // nieoczekiwany kształt odpowiedzi
        Log.d(LOG_TAG, "SerializationException: $e")
        FetchResult.Error(R.string.error_unexpected)
    }
}