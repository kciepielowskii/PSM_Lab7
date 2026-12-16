package com.example.weather

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Kolejność preferencji: GPS (punkt z emulatora), systemowy FUSED, sieć. */
private val PROVIDER_PREFERENCE = listOf(
    LocationManager.GPS_PROVIDER,
    LocationManager.FUSED_PROVIDER,
    LocationManager.NETWORK_PROVIDER
)

/**
 * Jednorazowy odczyt bieżącego położenia (2.2).
 * getCurrentLocation włącza odbiornik, czeka na wynik i oddaje go raz
 * – przez funkcję zwrotną, więc opakowujemy ją w funkcję zawieszającą.
 * Zwraca null, gdy położenia nie udało się ustalić.
 */
@SuppressLint("MissingPermission") // uprawnienie sprawdza hasLocationPermission() przed wywołaniem
suspend fun Context.currentLocation(): Location? {
    val lm = getSystemService(LocationManager::class.java)

    // getProviders(true): tylko dostawcy włączeni ORAZ dozwoleni przy obecnym uprawnieniu
    // (dokładne / samo przybliżone) – nie zgadujemy, pytamy system.
    val available = lm.getProviders(true)
    val provider = PROVIDER_PREFERENCE.firstOrNull { it in available }
    Log.d(LOG_TAG, "dostawcy dostępni: $available, wybrany: $provider")
    if (provider == null) return null

    return suspendCancellableCoroutine { cont ->
        val signal = CancellationSignal()
        cont.invokeOnCancellation { signal.cancel() } // ekran zamknięty -> wyłączamy odbiornik

        LocationManagerCompat.getCurrentLocation(
            lm, provider, signal, ContextCompat.getMainExecutor(this)
        ) { location -> cont.resume(location) }       // location może być null
    }
}

/** Czy usługi lokalizacji są w ogóle włączone w systemie (5). */
fun Context.isLocationEnabled(): Boolean =
    LocationManagerCompat.isLocationEnabled(getSystemService(LocationManager::class.java))