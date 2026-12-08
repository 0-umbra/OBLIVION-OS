package com.oblivion.os.apps

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.oblivion.os.data.DesktopPreferences
import com.oblivion.os.viewmodel.PreferencesViewModel

@Composable
fun SettingsScreen(model: PreferencesViewModel, preferences: DesktopPreferences) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                model.wallpaper(uri.toString())
            } catch (_: SecurityException) { model.report("Could not retain access to this image.") }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { model.dark(true) }, enabled = !preferences.dark) { Text("Dark") }
            Button(onClick = { model.dark(false) }, enabled = preferences.dark) { Text("Light") }
        }
        MouseControlsContent(model, preferences)
        Text("Desktop appearance", style = MaterialTheme.typography.titleMedium)
        Text("Icon size")
        Slider(value = preferences.iconScale, onValueChange = { model.scale("icon", it) }, valueRange = .8f..1.3f)
        Text("Desktop icon text")
        Slider(value = preferences.desktopTextScale, onValueChange = { model.scale("desktopText", it) }, valueRange = .8f..1.25f)
        Text("Start menu and app-list text")
        Slider(value = preferences.menuTextScale, onValueChange = { model.scale("menuText", it) }, valueRange = .8f..1.25f)
        Text("Taskbar text and icons")
        Slider(value = preferences.taskbarScale, onValueChange = { model.scale("taskbar", it) }, valueRange = .8f..1.25f)
        OutlinedButton(onClick = model::resetAppearance) { Text("Reset cursor and desktop appearance") }
        Text("Desktop wallpaper", style = MaterialTheme.typography.titleMedium)
        Button(onClick = { picker.launch(arrayOf("image/*")) }) { Text("Choose image") }
        OutlinedButton(onClick = { model.wallpaper(null) }, enabled = preferences.wallpaper != null) { Text("Restore default") }
        model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(12.dp))
        Text("About OBLIVION OS", style = MaterialTheme.typography.titleMedium)
        Text("Version ${context.packageManager.getPackageInfo(context.packageName, 0).versionName} · A desktop-inspired Android app, not an operating system replacement.")
    }
}

@Composable
fun MouseControlsContent(model: PreferencesViewModel, preferences: DesktopPreferences) {
        Text("Touch controls", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { model.virtualMouse(true) }, enabled = !preferences.virtualMouse) { Text("Virtual mouse") }
            Button(onClick = { model.virtualMouse(false) }, enabled = preferences.virtualMouse) { Text("Direct touch") }
        }
        Text("Swipe anywhere to move the pointer. Tap to click, hold and release to right-click, hold then move to drag, and use two fingers to scroll.", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Mouse control panel", modifier = Modifier.weight(1f))
            Switch(checked = preferences.mousePanel, onCheckedChange = model::mousePanel)
        }
        if (preferences.mousePanel) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { model.panelLeft(true) }, enabled = !preferences.panelLeft) { Text("Panel left") }
                TextButton(onClick = { model.panelLeft(false) }, enabled = preferences.panelLeft) { Text("Panel right") }
            }
            Text("Hold L and move with another finger to drag. Tap R, ↑ or ↓ at the pointer.", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = model::resetPanelPosition) { Text("Reset panel position") }
            Text("Button size")
            Slider(value = preferences.buttonSize, onValueChange = { model.scale("buttonSize", it) }, valueRange = .75f..1.15f)
            Text("Button spacing")
            Slider(value = preferences.buttonSpacing, onValueChange = { model.scale("buttonSpacing", it) }, valueRange = 0f..6f)
            Text("Button opacity")
            Slider(value = preferences.buttonOpacity, onValueChange = { model.scale("buttonOpacity", it) }, valueRange = .3f..1f)
        }
        TextButton(onClick = model::resetHandlePosition) { Text("Reset handle position") }
        Text("Handle size")
        Slider(value = preferences.handleSize, onValueChange = { model.scale("handleSize", it) }, valueRange = .75f..1.5f)
        Text("Handle opacity")
        Slider(value = preferences.handleOpacity, onValueChange = { model.scale("handleOpacity", it) }, valueRange = .3f..1f)
        Text("Mouse wheel", style = MaterialTheme.typography.titleMedium)
        Text("Scroll speed")
        Slider(value = preferences.scrollSpeed, onValueChange = { model.scale("scrollSpeed", it) }, valueRange = .5f..2f)
        Text("Scroll sensitivity")
        Slider(value = preferences.scrollSensitivity, onValueChange = { model.scale("scrollSensitivity", it) }, valueRange = .5f..2f)
        Text("Scroll acceleration")
        Slider(value = preferences.scrollAcceleration, onValueChange = { model.scale("scrollAcceleration", it) }, valueRange = .5f..2f)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Smooth scroll release", modifier = Modifier.weight(1f))
            Switch(checked = preferences.smoothScroll, onCheckedChange = model::smoothScroll)
        }
        Text("Cursor", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Show cursor", modifier = Modifier.weight(1f))
            Switch(checked = preferences.cursorVisible, onCheckedChange = model::cursorVisible)
        }
        Text("Size")
        Slider(value = preferences.cursorSize, onValueChange = { model.scale("cursorSize", it) }, valueRange = .7f..1.8f)
        Text("Sensitivity")
        Slider(value = preferences.cursorSensitivity, onValueChange = { model.scale("sensitivity", it) }, valueRange = .5f..3f)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Arrow", "Light", "Cross").forEachIndexed { index, label ->
                TextButton(onClick = { model.cursorStyle(index) }, enabled = preferences.cursorStyle != index) { Text(label) }
            }
        }
}
