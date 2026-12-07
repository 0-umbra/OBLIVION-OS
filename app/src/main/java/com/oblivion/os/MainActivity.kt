package com.oblivion.os

import android.os.Bundle
import android.os.Build
import android.view.WindowManager
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        setContent {
            val preferences: PreferencesViewModel = viewModel()
            val state by preferences.preferences.collectAsStateWithLifecycle()
            val mouseView = remember { mutableStateOf<VirtualMouseView?>(null) }
            DisposableEffect(state.virtualMouse) {
                val root = findViewById<FrameLayout>(android.R.id.content)
                val desktop = root.getChildAt(0)
                val mouse = if (state.virtualMouse && desktop != null) VirtualMouseView(this@MainActivity, desktop).also {
                    root.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                } else null
                mouseView.value = mouse
                onDispose { if (mouse != null) root.removeView(mouse); mouseView.value = null }
            }
            SideEffect {
                mouseView.value?.apply {
                    configure(state.cursorSize, state.cursorSensitivity, state.cursorStyle, state.mousePanel, state.panelLeft, state.scrollSpeed, state.scrollSensitivity, state.scrollAcceleration, state.smoothScroll, state.panelX, state.panelY, state.buttonSize, state.buttonSpacing, state.buttonOpacity, state.handleOpacity, state.cursorVisible)
                    onPanelMove = preferences::panelPosition
                    onPanelToggle = { preferences.mousePanel(!state.mousePanel) }
                }
            }
            OblivionTheme(darkTheme = state.dark) { DesktopScreen(preferences = preferences, settings = state) }
        }
    }
}
