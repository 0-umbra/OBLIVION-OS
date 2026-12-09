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
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.oblivion.os.apps.MouseControlsContent
import com.oblivion.os.viewmodel.PreferencesViewModel
import com.oblivion.os.viewmodel.WebViewModel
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
            // Same Activity-scoped instance the Web Workspace window uses, so overlay
            // `browser_*` control actions reach the open browser.
            val webModel: WebViewModel = viewModel()
            val state by preferences.preferences.collectAsStateWithLifecycle()
            var controlsOpen by remember { mutableStateOf(false) }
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
                    configure(state.cursorSize, state.cursorSensitivity, state.cursorStyle, state.mousePanel, state.panelLeft, state.scrollSpeed, state.scrollSensitivity, state.scrollAcceleration, state.smoothScroll, state.panelX, state.panelY, state.buttonSize, state.buttonSpacing, state.buttonOpacity, state.handleOpacity, state.cursorVisible, state.handleX, state.handleY, state.handleSize, state.controlLayout)
                    onPanelMove = preferences::panelPosition
                    onHandleMove = preferences::handlePosition
                    onPanelToggle = { controlsOpen = true }
                    onBrowserAction = webModel::browserAction
                }
            }
            OblivionTheme(darkTheme = state.dark) {
                DesktopScreen(preferences = preferences, settings = state)
                if (controlsOpen) Dialog(onDismissRequest = { controlsOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                    Surface(modifier = Modifier.fillMaxWidth(.9f).fillMaxHeight(.9f), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 8.dp) {
                        Column(Modifier.fillMaxSize().padding(16.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Mouse and Controls", style = MaterialTheme.typography.titleLarge)
                                TextButton(onClick = { controlsOpen = false }) { Text("Close") }
                            }
                            HorizontalDivider()
                            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                MouseControlsContent(preferences, state)
                            }
                        }
                    }
                }
            }
        }
    }
}
