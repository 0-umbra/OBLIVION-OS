package com.oblivion.os.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.oblivion.os.controlstudio.ControlColors

private val PALETTE = listOf(
    "#282D41", "#A99AE8", "#F0F0F2", "#FFFFFF", "#000000",
    "#FF5252", "#FFB74D", "#FFF176", "#81C784", "#4FC3F7",
    "#7986CB", "#E57373", "#455A64", "#8D6E63",
)

/**
 * A colour editor row for the Control Studio card: live swatch preview, a validated hex
 * input and a visual picker dialog (hue/saturation/brightness sliders plus a palette).
 * Every accepted change updates the control preview canvas immediately; invalid hex
 * input is flagged and never applied. Saved values keep the existing `#RRGGBB` /
 * `#AARRGGBB` storage format, so older profiles stay readable.
 */
@Composable
internal fun ColourField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    onContinuousChange: (String) -> Unit,
    onEndContinuous: () -> Unit,
) {
    var pickerOpen by remember { mutableStateOf(false) }
    var draft by remember(value) { mutableStateOf(value) }
    val draftValid = ControlColors.parse(draft) != null
    val preview = ControlColors.parse(draft)
        ?: ControlColors.parse(value)
        ?: ControlColors.parse(ControlColors.DEFAULT_FILL)!!
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .size(34.dp)
                    .background(Color(preview), RoundedCornerShape(6.dp))
                    .border(1.dp, Color(0xFFA99AE8), RoundedCornerShape(6.dp))
            )
            OutlinedTextField(
                value = draft,
                onValueChange = { text ->
                    draft = text.take(9)
                    ControlColors.normalize(draft)?.let(onChange)
                },
                label = { Text("#RRGGBB") },
                singleLine = true,
                isError = !draftValid,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { pickerOpen = true }) { Text("Pick") }
        }
        if (!draftValid) {
            Text("Enter #RGB, #RRGGBB or #AARRGGBB.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
    }
    if (pickerOpen) ColourPickerDialog(
        title = label,
        current = value,
        onLive = onContinuousChange,
        onApply = onChange,
        onEnd = onEndContinuous,
        onDone = { pickerOpen = false },
    )
}

@Composable
private fun ColourPickerDialog(
    title: String,
    current: String,
    onLive: (String) -> Unit,
    onApply: (String) -> Unit,
    onEnd: () -> Unit,
    onDone: () -> Unit,
) {
    val start = ControlColors.parse(current) ?: ControlColors.parse(ControlColors.DEFAULT_FILL)!!
    val hsv = ControlColors.rgbToHsv(start)
    var hue by remember { mutableStateOf(hsv[0]) }
    var saturation by remember { mutableStateOf(hsv[1]) }
    var brightness by remember { mutableStateOf(hsv[2]) }
    var hex by remember { mutableStateOf(ControlColors.toHex(start)) }
    val hexValid = ControlColors.parse(hex) != null
    val preview = ControlColors.parse(hex) ?: start

    fun pushSlider() {
        val next = ControlColors.toHex(ControlColors.hsvToRgb(hue, saturation, brightness))
        hex = next
        onLive(next)
    }

    AlertDialog(
        onDismissRequest = { onEnd(); onDone() },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(Color(preview), RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFFA99AE8), RoundedCornerShape(8.dp))
                )
                Text("Live preview — the control on the canvas updates as you pick.", style = MaterialTheme.typography.labelSmall)
                Text("Hue ${hue.toInt()}°", style = MaterialTheme.typography.labelMedium)
                Slider(value = hue, onValueChange = { hue = it; pushSlider() }, onValueChangeFinished = onEnd, valueRange = 0f..360f)
                Text("Saturation ${(saturation * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = saturation, onValueChange = { saturation = it; pushSlider() }, onValueChangeFinished = onEnd, valueRange = 0f..1f)
                Text("Brightness ${(brightness * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(value = brightness, onValueChange = { brightness = it; pushSlider() }, onValueChangeFinished = onEnd, valueRange = 0f..1f)
                OutlinedTextField(
                    value = hex,
                    onValueChange = { text ->
                        hex = text.take(9)
                        ControlColors.normalize(hex)?.let { normalized ->
                            hex = normalized
                            onApply(normalized)
                            val picked = ControlColors.rgbToHsv(ControlColors.parse(normalized)!!)
                            hue = picked[0]; saturation = picked[1]; brightness = picked[2]
                        }
                    },
                    label = { Text("#RRGGBB") },
                    singleLine = true,
                    isError = !hexValid,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!hexValid) Text("Enter #RGB, #RRGGBB or #AARRGGBB.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                Text("Palette", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PALETTE.forEach { swatch ->
                        val argb = ControlColors.parse(swatch)!!
                        Box(
                            Modifier
                                .size(30.dp)
                                .background(Color(argb), RoundedCornerShape(6.dp))
                                .border(1.dp, Color(0xFFA99AE8), RoundedCornerShape(6.dp))
                                .clickable {
                                    hex = swatch
                                    onApply(swatch)
                                    val picked = ControlColors.rgbToHsv(argb)
                                    hue = picked[0]; saturation = picked[1]; brightness = picked[2]
                                }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onEnd(); onDone() }) { Text("Done") }
        },
    )
}
