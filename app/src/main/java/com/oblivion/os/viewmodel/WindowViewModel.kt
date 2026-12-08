package com.oblivion.os.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.oblivion.os.window.WindowState
import com.oblivion.os.apps.AppRegistry

class WindowViewModel : ViewModel() {
    var state by mutableStateOf(WindowState())
        private set
    var recent by mutableStateOf<List<String>>(emptyList())
        private set
    fun open(id: String) {
        if (AppRegistry.find(id) == null) return
        state = state.open(id)
        recent = (listOf(id) + recent.filterNot { it == id }).take(4)
    }
    fun close(id: String) { state = state.close(id) }
    fun minimize(id: String) { state = state.minimize(id) }
    fun move(id: String, dx: Float, dy: Float) { state = state.open(id).move(id, dx, dy) }
    fun resize(id: String, dx: Float, dy: Float) { state = state.open(id).resize(id, dx, dy) }
    fun taskbarClick(id: String) { state = state.taskbarClick(id) }
    fun cycle() { state = state.cycle() }
    fun maximize(id: String) { state = state.toggleMaximize(id) }
}
