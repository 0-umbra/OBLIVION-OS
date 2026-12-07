package com.oblivion.os.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.oblivion.os.window.WindowState

class WindowViewModel : ViewModel() {
    var state by mutableStateOf(WindowState())
        private set
    fun open(id: String) { state = state.open(id) }
    fun close(id: String) { state = state.close(id) }
    fun minimize(id: String) { state = state.minimize(id) }
    fun maximize(id: String) { state = state.toggleMaximize(id) }
}
