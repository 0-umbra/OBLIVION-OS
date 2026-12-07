package com.oblivion.os

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.oblivion.os.ui.desktop.DesktopScreen
import com.oblivion.os.ui.theme.OblivionTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { OblivionTheme { DesktopScreen() } }
    }
}
