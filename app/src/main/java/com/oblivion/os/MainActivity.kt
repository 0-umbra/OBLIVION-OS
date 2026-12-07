package com.oblivion.os

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import com.oblivion.os.viewmodel.PreferencesViewModel
import com.oblivion.os.ui.desktop.DesktopScreen
import com.oblivion.os.ui.theme.OblivionTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val preferences: PreferencesViewModel = viewModel()
            val state by preferences.preferences.collectAsStateWithLifecycle()
            OblivionTheme(darkTheme = state.dark) { DesktopScreen(preferences = preferences, settings = state) }
        }
    }
}
