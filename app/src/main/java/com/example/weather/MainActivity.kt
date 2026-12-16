package com.example.weather

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.concurrent.TimeUnit
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.weather.ui.theme.WeatherTheme
import kotlinx.coroutines.launch
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

// Oba naraz: system pokaże jedno okno z wyborem dokładne / przybliżone (2.1)
private val LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION
)

// Wystarczy jedno z dwóch – użytkownik mógł dać samo przybliżone
private fun Context.hasLocationPermission(): Boolean =
    LOCATION_PERMISSIONS.any {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

// true po pierwszej odmowie – system sugeruje wyjaśnić, po co nam uprawnienie
private fun Activity.shouldShowLocationRationale(): Boolean =
    LOCATION_PERMISSIONS.any {
        ActivityCompat.shouldShowRequestPermissionRationale(this, it)
    }

// Trzecia informacja, której system nie daje: czy aplikacja już kiedyś pytała.
// Bez niej "nie pytano" i "odmówiono trwale" wyglądają identycznie (rys. 2).
private const val PREFS_PERMISSIONS = "permissions"
private const val KEY_LOCATION_ASKED = "location_asked"

private fun Context.wasLocationAsked(): Boolean =
    getSharedPreferences(PREFS_PERMISSIONS, Context.MODE_PRIVATE)
        .getBoolean(KEY_LOCATION_ASKED, false)

private fun Context.markLocationAsked() =
    getSharedPreferences(PREFS_PERMISSIONS, Context.MODE_PRIVATE)
        .edit { putBoolean(KEY_LOCATION_ASKED, true) }

// Ekran ustawień tej aplikacji – jedyna droga po odmowie trwałej
private fun Context.openAppSettings() {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", packageName, null))
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WeatherTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    CityScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
fun CityScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // shouldShowRequestPermissionRationale wymaga aktywności, nie samego kontekstu
    val activity = LocalActivity.current

    // Czy pokazać nasze okno z wyjaśnieniem; przetrwa obrót
    var showRationale by rememberSaveable { mutableStateOf(false) }

    var city by rememberSaveable { mutableStateOf(CityStore.load(context)) }
    // id komunikatu z zasobów (0 = brak błędu); przetrwa obrót
    var errorRes by rememberSaveable { mutableStateOf(0) }
    // true, dopóki trwa odczyt położenia albo drugi ekran jest otwarty -> blokada przycisków
    var waiting by rememberSaveable { mutableStateOf(false) }

    // Stan sieci obserwowany tylko, gdy ekran jest widoczny (onStart..onStop);
    // kontekst aplikacji, nie aktywności
    val networkFlow = remember { context.applicationContext.networkStatus() }
    val isOnline by networkFlow.collectAsStateWithLifecycle(initialValue = true)

    // Odbiór wyniku z WeatherActivity (odpowiednik registerForActivityResult w Compose)
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        waiting = false
        if (result.resultCode == WeatherActivity.RESULT_ERROR) {
            errorRes = result.data?.getIntExtra(WeatherActivity.EXTRA_ERROR, 0) ?: 0
        }
    }

    // Odczyt położenia jest asynchroniczny – potrzebny zakres korutyn ekranu
    val scope = rememberCoroutineScope()

    fun useLocation() {
        Log.d(LOG_TAG, "uprawnienie jest – pobieram położenie")

        // Lokalizacja wyłączona w systemie: uprawnienie nic tu nie da, odczyt nie ma sensu
        if (!context.isLocationEnabled()) {
            Log.d(LOG_TAG, "usługi lokalizacji wyłączone")
            Toast.makeText(context, R.string.error_location_disabled, Toast.LENGTH_LONG).show()
            return
        }

        waiting = true                      // przyciski nieaktywne na czas odczytu
        errorRes = 0
        scope.launch {
            val location = context.currentLocation()
            if (location != null) {
                Log.d(LOG_TAG, "położenie: lat=${location.latitude}, lon=${location.longitude}, " +
                        "dokładność=${location.accuracy} m")
                // Ten sam ekran pogody, zamiast miasta – współrzędne
                val intent = Intent(context, WeatherActivity::class.java)
                    .putExtra(WeatherActivity.EXTRA_LAT, location.latitude)
                    .putExtra(WeatherActivity.EXTRA_LON, location.longitude)
                launcher.launch(intent)     // waiting zdejmie powrót z ekranu pogody
            } else {
                // Pusty odczyt to normalny wynik, nie awaria
                Log.d(LOG_TAG, "położenie: brak (null)")
                waiting = false
                Toast.makeText(
                    context, R.string.error_location_unavailable, Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // Rejestracja przy rysowaniu ekranu, nie w onClick (inaczej nie zadziała)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        // Wynik przychodzi tutaj, a nie jako wartość zwracana
        Log.d(LOG_TAG, "wynik prośby o położenie: $grants")
        if (grants.values.any { it }) useLocation()
        // odmowa: nic się nie psuje, miasto wpisywane ręcznie działa dalej
    }

    // Każde pytanie systemu przechodzi tędy – zapamiętujemy, że pytaliśmy
    fun requestLocationPermission() {
        context.markLocationAsked()
        locationPermissionLauncher.launch(LOCATION_PERMISSIONS)
    }

    // ---------- Powiadomienia o zmianie pogody (zadanie 3) ----------

    // Włączone = użytkownik chce ORAZ zgoda jest (mógł ją cofnąć w ustawieniach)
    var weatherAlerts by rememberSaveable {
        mutableStateOf(context.isWeatherAlertsOn() && context.hasNotificationPermission())
    }

    fun setWeatherAlerts(on: Boolean) {
        weatherAlerts = on
        context.setWeatherAlertsOn(on)
        Log.d(LOG_TAG, "powiadomienia o zmianie pogody: $on")
        // Praca w tle tylko przy włączonych powiadomieniach – bez nich nie ma po co jej uruchamiać
        if (on) context.scheduleWeatherRefresh() else context.cancelWeatherRefresh()
    }

    // Osobna prośba – tylko o powiadomienia, w chwili włączania przełącznika
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Log.d(LOG_TAG, "wynik prośby o powiadomienia: $granted")
        if (granted) {
            setWeatherAlerts(true)
        } else {
            // Odmowa: przełącznik zostaje wyłączony, reszta aplikacji działa bez zmian
            Toast.makeText(context, R.string.notifications_denied, Toast.LENGTH_LONG).show()
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        if (!isOnline) {
            OfflineBanner()
            Spacer(Modifier.height(16.dp))
        }
        Text(
            stringResource(R.string.title_current_weather),
            style = MaterialTheme.typography.headlineMedium
        )
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = city,
            onValueChange = {
                city = it
                errorRes = 0          // użytkownik poprawia -> chowamy komunikat
            },
            label = { Text(stringResource(R.string.label_city)) },
            singleLine = true,
            isError = errorRes != 0,
            supportingText = {
                if (errorRes != 0) Text(stringResource(errorRes))
            },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))

        Button(
            onClick = {
                waiting = true
                errorRes = 0
                val intent = Intent(context, WeatherActivity::class.java)
                    .putExtra(WeatherActivity.EXTRA_CITY, city.trim())
                launcher.launch(intent)
            },
            // puste pole / już czekamy / brak sieci -> przycisk nieaktywny
            enabled = city.isNotBlank() && !waiting && isOnline,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.button_check_weather))
        }
        Spacer(Modifier.height(8.dp))

        OutlinedButton(
            onClick = {
                // Stan sprawdzany przy KAŻDYM kliknięciu, nie raz przy starcie
                when {
                    // 1. Przyznane -> użyć
                    context.hasLocationPermission() -> useLocation()
                    // 2. Odmówione raz -> nasze wyjaśnienie, potem drugie pytanie
                    activity?.shouldShowLocationRationale() == true -> showRationale = true
                    // 3. Odmówione trwale (pytaliśmy, a system nie radzi wyjaśniać)
                    //    -> okno by się nie pojawiło, więc prowadzimy do ustawień
                    context.wasLocationAsked() -> {
                        Log.d(LOG_TAG, "odmowa trwała – otwieram ustawienia")
                        Toast.makeText(
                            context, R.string.location_denied_settings, Toast.LENGTH_LONG
                        ).show()
                        context.openAppSettings()
                    }
                    // 4. Nie pytano -> pytamy wprost
                    else -> requestLocationPermission()
                }
            },
            enabled = !waiting && isOnline,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.button_my_location))
        }
        Spacer(Modifier.height(16.dp))

        // Przełącznik powiadomień – tu, a nie przy starcie, pada pytanie o zgodę
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.label_weather_alerts),
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = weatherAlerts,
                onCheckedChange = { on ->
                    when {
                        !on -> setWeatherAlerts(false)
                        // zgoda już jest (albo API < 33, gdzie jej nie ma) -> po prostu włączamy
                        context.hasNotificationPermission() -> setWeatherAlerts(true)
                        // API 33+ bez zgody -> osobne pytanie tylko o powiadomienia
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                            notificationPermissionLauncher.launch(
                                Manifest.permission.POST_NOTIFICATIONS
                            )
                    }
                }
            )
        }
        Spacer(Modifier.height(8.dp))

        // Napisy pobrane w części rysującej – odświeżą się przy zmianie języka/konfiguracji
        val testTitle = stringResource(R.string.notification_test_title)
        val testText = stringResource(R.string.notification_test_text)

        // Próbne powiadomienie (zadanie 3, krok 2) – zanim podłączymy je do zmiany pogody
        TextButton(
            onClick = {
                Log.d(LOG_TAG, "wysyłam próbne powiadomienie")
                context.showWeatherNotification(testTitle, testText)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.button_test_notification))
        }
        // Jednorazowe uruchomienie zadania (zadanie 4, krok 1) – zanim zaplanujemy cykliczne
        // Jednorazowe uruchomienie z opóźnieniem 20 s – czas na zamknięcie aplikacji
        TextButton(
            onClick = {
                Log.d(LOG_TAG, "zlecam jednorazowe odświeżenie w tle (za 20 s)")
                WorkManager.getInstance(context).enqueue(
                    OneTimeWorkRequestBuilder<WeatherWorker>()
                        .setInitialDelay(20, TimeUnit.SECONDS)
                        .build()
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.button_test_worker))
        }
    }

    // Okno z wyjaśnieniem – nasze, nie systemowe
    if (showRationale) {
        AlertDialog(
            onDismissRequest = { showRationale = false },
            title = { Text(stringResource(R.string.rationale_location_title)) },
            text = { Text(stringResource(R.string.rationale_location_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showRationale = false
                    requestLocationPermission() // drugie pytanie
                }) { Text(stringResource(R.string.button_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { showRationale = false }) {
                    Text(stringResource(R.string.button_cancel))
                }
            }
        )
    }
}