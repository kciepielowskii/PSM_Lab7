package com.example.weather

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** Od jakiej różnicy temperatury zmiana jest "zauważalna". */
private const val TEMP_CHANGE_THRESHOLD = 2.0

/**
 * Zadanie pobierające pogodę poza aplikacją (zadanie 4).
 * CoroutineWorker: jedna metoda zawieszająca, zwraca wynik – powodzenie, ponowienie albo porażkę.
 * Kontekst: tylko applicationContext – zadanie może działać, gdy żadnej aktywności już nie ma.
 */
class WeatherWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // Ostatnio wpisane miasto – w tle nie mamy bieżącego położenia
        // (wymagałoby osobnego uprawnienia do położenia w tle)
        val city = CityStore.load(applicationContext)
        Log.d(LOG_TAG, "praca w tle: start (id=$id, próba ${runAttemptCount + 1}), miasto: \"$city\"")

        if (city.isBlank()) {
            Log.d(LOG_TAG, "praca w tle: brak zapamiętanego miasta – nic do zrobienia")
            return Result.success()
        }

        return when (val result = fetchWeather(city)) {
            is FetchResult.Success -> {
                val now = result.data
                Log.d(LOG_TAG, "praca w tle: ${now.cityName} ${now.temp}°C, ${now.description}")
                compareAndNotify(now)
                Result.success()
            }
            is FetchResult.Error -> {
                val reason = applicationContext.getString(result.message)
                if (result.message == R.string.error_no_connection) {
                    // Chwilowy problem z siecią -> ponowienie robi WorkManager (z odstępem),
                    // zamiast własnej pętli ponawiania
                    Log.d(LOG_TAG, "praca w tle: $reason – spróbuj ponownie (retry)")
                    Result.retry()
                } else {
                    // Błąd, którego ponawianie nie naprawi (np. 404, klucz API)
                    Log.d(LOG_TAG, "praca w tle: $reason – porażka (failure)")
                    Result.failure()
                }
            }
        }
    }

    /** Porównanie z poprzednim odczytem; powiadomienie tylko przy zauważalnej zmianie. */
    private fun compareAndNotify(now: WeatherData) {
        val ctx = applicationContext
        val previous = ctx.loadLastReading()
        ctx.saveLastReading(now)                        // następne porównanie – z tym odczytem

        if (previous == null) {
            Log.d(LOG_TAG, "praca w tle: pierwszy odczyt – zapisany, brak porównania")
            return
        }

        val tempDiff = abs(now.temp - previous.temp)
        val descriptionChanged = now.description != previous.description
        Log.d(
            LOG_TAG,
            "praca w tle: poprzednio ${"%.1f".format(previous.temp)}°C \"${previous.description}\", " +
                    "różnica ${"%.1f".format(tempDiff)}°C, opis zmieniony: $descriptionChanged"
        )

        if (tempDiff < TEMP_CHANGE_THRESHOLD && !descriptionChanged) {
            Log.d(LOG_TAG, "praca w tle: brak zauważalnej zmiany – bez powiadomienia")
            return
        }

        ctx.showWeatherNotification(
            title = ctx.getString(R.string.notification_weather_title, now.cityName),
            text = ctx.getString(
                R.string.notification_weather_text,
                previous.temp.roundToInt(),
                now.temp.roundToInt(),
                now.description
            )
        )
    }
}

// ---------- Ostatni odczyt (do porównania) ----------

private const val PREFS_LAST_READING = "last_reading"
private const val KEY_TEMP = "temp"
private const val KEY_DESCRIPTION = "description"

private data class LastReading(val temp: Double, val description: String)

private fun Context.loadLastReading(): LastReading? {
    val prefs = getSharedPreferences(PREFS_LAST_READING, Context.MODE_PRIVATE)
    if (!prefs.contains(KEY_TEMP)) return null
    return LastReading(
        temp = prefs.getFloat(KEY_TEMP, 0f).toDouble(),
        description = prefs.getString(KEY_DESCRIPTION, "").orEmpty()
    )
}

private fun Context.saveLastReading(data: WeatherData) =
    getSharedPreferences(PREFS_LAST_READING, Context.MODE_PRIVATE).edit {
        putFloat(KEY_TEMP, data.temp.toFloat())
        putString(KEY_DESCRIPTION, data.description)
    }

// ---------- Harmonogram ----------

/** Nazwa unikalnej pracy – po niej WorkManager rozpoznaje, że to ta sama praca. */
private const val WEATHER_WORK_NAME = "weather_refresh"

/**
 * Planuje odświeżanie co 15 minut (najkrótszy okres; system i tak wybiera moment,
 * więc "co 15 minut" znaczy "nie częściej niż co 15 minut").
 * KEEP: jeśli praca już jest zaplanowana, zostaje – bez kopii i bez zerowania harmonogramu.
 */
fun Context.scheduleWeatherRefresh() {
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)   // bez sieci system nie uruchomi zadania
        .build()

    val request = PeriodicWorkRequestBuilder<WeatherWorker>(15, TimeUnit.MINUTES)
        .setConstraints(constraints)
        .build()

    WorkManager.getInstance(this).enqueueUniquePeriodicWork(
        WEATHER_WORK_NAME,
        ExistingPeriodicWorkPolicy.KEEP,
        request
    )
    Log.d(LOG_TAG, "praca cykliczna zaplanowana (co 15 min, wymaga sieci)")
}

/** Wyłączenie powiadomień = odwołanie zaplanowanej pracy. */
fun Context.cancelWeatherRefresh() {
    WorkManager.getInstance(this).cancelUniqueWork(WEATHER_WORK_NAME)
    Log.d(LOG_TAG, "praca cykliczna odwołana")
}