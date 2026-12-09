package com.example.weather

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.weather.ui.theme.WeatherTheme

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
    var city by rememberSaveable { mutableStateOf(CityStore.load(context)) }
    // id komunikatu z zasobów (0 = brak błędu); przetrwa obrót
    var errorRes by rememberSaveable { mutableStateOf(0) }
    // true, dopóki drugi ekran jest otwarty -> blokada podwójnego kliknięcia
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
    }
}