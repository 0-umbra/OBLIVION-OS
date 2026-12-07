package com.oblivion.os.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.oblivion.os.web.WebState

class WebViewModel : ViewModel() {
    var state by mutableStateOf(WebState()); private set
    fun add() { state = state.add() }
    fun select(id: Int) { state = state.select(id) }
    fun close(id: Int) { state = state.close(id) }
    fun update(id: Int, url: String, title: String) { state = state.update(id, url, title) }
}
