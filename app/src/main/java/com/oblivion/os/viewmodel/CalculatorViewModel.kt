package com.oblivion.os.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.oblivion.os.apps.CalculatorState

class CalculatorViewModel : ViewModel() {
    var state by mutableStateOf(CalculatorState())
        private set
    fun press(key: String) {
        state = when (key) {
            "C" -> CalculatorState()
            "⌫" -> state.backspace()
            "=" -> state.result()
            "+", "−", "×", "÷" -> state.operation(key)
            else -> state.digit(key.first())
        }
    }
}
