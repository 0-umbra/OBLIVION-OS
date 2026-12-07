package com.oblivion.os.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.oblivion.os.model.DesktopState

class DesktopViewModel : ViewModel() {
    var state by mutableStateOf(DesktopState())
        private set

    fun toggleStartMenu() { state = state.toggleStartMenu() }
    fun closeStartMenu() { state = state.closeStartMenu() }
}
