package com.example.weather

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach

/**
 * "Połączony z siecią" to nie to samo co "ma dostęp do internetu" (np. hotelowe Wi-Fi
 * ze stroną logowania). Pytamy więc o VALIDATED - system sam sprawdził, że ruch przechodzi.
 */
private fun NetworkCapabilities?.hasValidatedInternet(): Boolean =
    this != null &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

/**
 * Strumień: true = jest potwierdzony dostęp do internetu.
 * Oddzwonienie rejestrowane, gdy ktoś zaczyna obserwować, i wyrejestrowywane w awaitClose,
 * gdy nikt już nie obserwuje.
 */
fun Context.networkStatus(): Flow<Boolean> = callbackFlow {
    val cm = getSystemService(ConnectivityManager::class.java)

    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            trySend(caps.hasValidatedInternet())   // system woła to często - filtrujemy niżej
        }

        override fun onLost(network: Network) {
            trySend(false)
        }
    }

    // Stan bieżący na start - oddzwonienie odezwie się dopiero przy pierwszej zmianie
    trySend(cm.getNetworkCapabilities(cm.activeNetwork).hasValidatedInternet())

    cm.registerDefaultNetworkCallback(callback)
    Log.d(LOG_TAG, "oddzwonienie sieci zarejestrowane")

    awaitClose {
        cm.unregisterNetworkCallback(callback)
        Log.d(LOG_TAG, "oddzwonienie sieci wyrejestrowane")
    }
}
    .distinctUntilChanged()                 // tylko prawdziwe zmiany
    .onEach { Log.d(LOG_TAG, "zmiana sieci: dostęp do internetu = $it") }