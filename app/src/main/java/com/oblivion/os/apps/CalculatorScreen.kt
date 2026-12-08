package com.oblivion.os.apps

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oblivion.os.viewmodel.CalculatorViewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CalculatorScreen(model: CalculatorViewModel = viewModel()) {
    val state = model.state
    val rows = listOf(listOf("C", "⌫", "÷", "×"), listOf("7", "8", "9", "−"), listOf("4", "5", "6", "+"), listOf("1", "2", "3", "="), listOf("0", "."))
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text(state.display, modifier = Modifier.fillMaxWidth().weight(1f), textAlign = TextAlign.End, fontSize = 32.sp, maxLines = 1)
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { key ->
                    OutlinedButton(onClick = {
                        model.press(key)
                    }, modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(0.dp)) { Text(key, fontSize = 20.sp) }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
