package com.example.weather

import android.app.Application
import android.util.Log

/**
 * Klasa aplikacji – uruchamia się zawsze, zanim powstanie jakikolwiek ekran
 * (także gdy pracę w tle wywoła system w zadaniu 4). Dlatego kanał tworzymy tutaj, a nie w aktywności.
 */
class WeatherApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        Log.d(LOG_TAG, "kanał powiadomień utworzony")
    }
}