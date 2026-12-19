package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.di.AppContainer
import com.example.ui.navigation.GpsCameraNavHost
import com.example.ui.theme.GpsCameraTheme
import com.example.viewmodel.SettingsViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        setContent {
            val container = remember { AppContainer(applicationContext) }
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(container.preferencesRepository)
            )
            val preferences by settingsViewModel.preferences.collectAsStateWithLifecycle()

            GpsCameraTheme(themeMode = preferences.themeMode) {
                GpsCameraNavHost(
                    container = container,
                    settingsViewModel = settingsViewModel
                )
            }
        }
    }
}
