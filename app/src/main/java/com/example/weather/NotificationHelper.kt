package com.example.weather

import android.Manifest
import android.util.Log
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit

/** Id kanału – stały, bo po nim system rozpoznaje kanał przy kolejnych uruchomieniach. */
const val CHANNEL_WEATHER = "weather_changes"

/** Jedno id – kolejne powiadomienie o pogodzie zastępuje poprzednie, zamiast się mnożyć. */
private const val NOTIFICATION_ID_WEATHER = 1

/**
 * Kanał o zmianach pogody (3.1).
 * Nazwa jest widoczna w ustawieniach systemowych – stąd czytelna, z zasobów.
 * Ponowne wywołanie niczego nie psuje: istniejący kanał zostaje, użytkownik zachowuje swoje ustawienia.
 */
fun Context.createNotificationChannels() {
    val channel = NotificationChannelCompat.Builder(
        CHANNEL_WEATHER,
        NotificationManagerCompat.IMPORTANCE_DEFAULT
    )
        .setName(getString(R.string.channel_weather_name))
        .setDescription(getString(R.string.channel_weather_description))
        .build()

    NotificationManagerCompat.from(this).createNotificationChannel(channel)
}

// ---------- Zgoda (3.2) ----------

/** Od API 33 potrzebne POST_NOTIFICATIONS; niżej uprawnienie nie istnieje – zawsze "jest". */
fun Context.hasNotificationPermission(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

// ---------- Wybór użytkownika: czy chce powiadomień o zmianie pogody ----------

private const val PREFS_NOTIFICATIONS = "notifications"
private const val KEY_WEATHER_ALERTS = "weather_alerts"

fun Context.isWeatherAlertsOn(): Boolean =
    getSharedPreferences(PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
        .getBoolean(KEY_WEATHER_ALERTS, false)

fun Context.setWeatherAlertsOn(on: Boolean) =
    getSharedPreferences(PREFS_NOTIFICATIONS, Context.MODE_PRIVATE)
        .edit { putBoolean(KEY_WEATHER_ALERTS, on) }

// ---------- Powiadomienie ----------

/**
 * Powiadomienie w kanale "Zmiany pogody".
 * Wymaga ikony, tytułu i treści – bez ikony nie powstanie.
 * Dotknięcie otwiera aplikację (PendingIntent).
 */
/**
 * Czy powiadomienie w ogóle ma szansę się pokazać (punkt 4).
 * areNotificationsEnabled: zgoda (API 33+) i przełącznik całej aplikacji;
 * do tego sam kanał – użytkownik mógł wyłączyć tylko "Zmiany pogody".
 */
fun Context.canPostWeatherNotifications(): Boolean {
    val nm = NotificationManagerCompat.from(this)
    if (!nm.areNotificationsEnabled()) {
        Log.d(LOG_TAG, "powiadomienia aplikacji wyłączone / brak zgody – pomijam")
        return false
    }
    val channel = nm.getNotificationChannelCompat(CHANNEL_WEATHER)
    if (channel == null || channel.importance == NotificationManagerCompat.IMPORTANCE_NONE) {
        Log.d(LOG_TAG, "kanał \"Zmiany pogody\" wyłączony – pomijam")
        return false
    }
    return true
}

/**
 * Powiadomienie w kanale "Zmiany pogody".
 * Wymaga ikony, tytułu i treści – bez ikony nie powstanie.
 * Dotknięcie otwiera aplikację (PendingIntent).
 */
@SuppressLint("MissingPermission") // zgoda sprawdzona w canPostWeatherNotifications()
fun Context.showWeatherNotification(title: String, text: String) {
    // Bez sprawdzenia notify() nie zgłasza błędu – po prostu nic się nie dzieje
    if (!canPostWeatherNotifications()) return

    // Akcja po dotknięciu: otwarcie pierwszego ekranu aplikacji
    val openApp = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    val notification = NotificationCompat.Builder(this, CHANNEL_WEATHER)
        .setSmallIcon(R.drawable.ic_weather_placeholder)   // obowiązkowa
        .setContentTitle(title)
        .setContentText(text)
        .setContentIntent(openApp)
        .setAutoCancel(true)                               // znika po dotknięciu
        .build()

    NotificationManagerCompat.from(this).notify(NOTIFICATION_ID_WEATHER, notification)
    Log.d(LOG_TAG, "powiadomienie wysłane: $title")
}