package com.oblivion.os

import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.DisposableEffect
import com.oblivion.os.input.VirtualMouseView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        setContent {
            val preferences: PreferencesViewModel = viewModel()
            val state by preferences.preferences.collectAsStateWithLifecycle()
            DisposableEffect(state.virtualMouse) {
                val root = findViewById<FrameLayout>(android.R.id.content)
                val desktop = root.getChildAt(0)
                val mouse = if (state.virtualMouse && desktop != null) VirtualMouseView(this@MainActivity, desktop).also {
                    root.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                } else null
                onDispose { if (mouse != null) root.removeView(mouse) }
            }
            OblivionTheme(darkTheme = state.dark) { DesktopScreen(preferences = preferences, settings = state) }
        }
    }
}
