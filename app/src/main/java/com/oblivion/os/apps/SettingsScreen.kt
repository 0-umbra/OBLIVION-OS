package com.oblivion.os.apps

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oblivion.os.controlstudio.ControlPresets
import com.oblivion.os.controlstudio.ControlProfiles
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
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            model.wallpaper("video:${uri}")
        } catch (_: SecurityException) { model.report("Could not retain access to this video.") }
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
        OutlinedButton(onClick = { videoPicker.launch(arrayOf("video/mp4", "video/webm", "video/3gpp")) }) { Text("Choose animated video wallpaper") }
        Text("Video wallpapers play inside this desktop workspace, loop while visible, and pause when the app is not active. If a video cannot be decoded, the default background is shown instead. Large videos may affect battery and memory.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { model.wallpaper(null) }, enabled = preferences.wallpaper != null) { Text("Restore default") }
        model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(12.dp))
        Text("About OBLIVION OS", style = MaterialTheme.typography.titleMedium)
        Text("Version ${context.packageManager.getPackageInfo(context.packageName, 0).versionName} · A desktop-inspired Android app, not an operating system replacement.")
    }
}

@Composable
fun MouseControlsContent(model: PreferencesViewModel, preferences: DesktopPreferences) {
    val context = LocalContext.current
    var editorOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    var exportPayload by remember { mutableStateOf<String?>(null) }
    var profileNotice by remember { mutableStateOf<String?>(null) }
    val profiles = remember(preferences.controlPresets) { ControlProfiles.decodeAll(preferences.controlPresets) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val payload = exportPayload
        exportPayload = null
        if (uri != null && payload != null) {
            runCatching { context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(payload) } }
                .onSuccess { profileNotice = "Profile exported." }
                .onFailure { profileNotice = "Export failed." }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
        }.onSuccess { text ->
            val parsed = ControlProfiles.parseImport(text)
            if (parsed == null) profileNotice = "That file is not a valid control profile export."
            else { profileNotice = null; model.importControlPresets(parsed) }
        }.onFailure { profileNotice = "Could not read that file." }
    }
    LaunchedEffect(model.lastImportCount) {
        val count = model.lastImportCount ?: return@LaunchedEffect
        profileNotice = "Imported $count profile(s)."
        model.clearImportCount()
    }

    fun exportOne(name: String, value: String) {
        exportPayload = ControlProfiles.export(mapOf(name to value))
        exportLauncher.launch(name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "profile" } + ".json")
    }

    Text("Touch controls", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { model.virtualMouse(true) }, enabled = !preferences.virtualMouse) { Text("Virtual mouse") }
        Button(onClick = { model.virtualMouse(false) }, enabled = preferences.virtualMouse) { Text("Direct touch") }
    }
    Text("Virtual controls send input only inside OBLIVION OS. Android does not permit ordinary apps to inject arbitrary key events into unrelated games.", style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Control overlay", modifier = Modifier.weight(1f)); Switch(checked = preferences.mousePanel, onCheckedChange = model::mousePanel)
    }
    if (preferences.mousePanel) {
        Text("One-tap control presets", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ControlPresets.names.forEach { name ->
                OutlinedButton(onClick = { model.controlLayout(ControlPresets.builtin(name).toJsonString()) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(name) }
            }
        }
        Text("Choose a preset to replace the active layout. Customize it in the editor and save it as your own profile.", style = MaterialTheme.typography.bodySmall)

        Text("Your saved profiles", style = MaterialTheme.typography.titleSmall)
        if (profiles.isEmpty()) Text("No saved profiles yet. Open the editor and use “Save as profile”.", style = MaterialTheme.typography.bodySmall)
        profiles.forEach { (name, value) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { model.controlLayout(value) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Apply") }
                TextButton(onClick = { model.controlPreset(ControlProfiles.uniqueName(profiles.keys, "$name copy"), value) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Duplicate") }
                TextButton(onClick = { renameTarget = name; renameText = name }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Rename") }
                TextButton(onClick = { deleteTarget = name }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Delete") }
                TextButton(onClick = { exportOne(name, value) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Export") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Import profiles") }
            OutlinedButton(onClick = {
                if (profiles.isNotEmpty()) {
                    exportPayload = ControlProfiles.export(profiles)
                    exportLauncher.launch("oblivion-control-profiles.json")
                } else profileNotice = "No saved profiles to export."
            }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Export all") }
        }
        profileNotice?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

        OutlinedButton(onClick = { editorOpen = true }) { Text("Open control layout editor") }
        Text("Panel position")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { model.panelLeft(true) }, enabled = !preferences.panelLeft) { Text("Left") }
            TextButton(onClick = { model.panelLeft(false) }, enabled = preferences.panelLeft) { Text("Right") }
        }
    }
    Text("Handle size")
    Slider(value = preferences.handleSize, onValueChange = { model.scale("handleSize", it) }, valueRange = .75f..1.5f)
    Text("Handle opacity")
    Slider(value = preferences.handleOpacity, onValueChange = { model.scale("handleOpacity", it) }, valueRange = .3f..1f)
    Text("Mouse wheel", style = MaterialTheme.typography.titleMedium)
    Text("Scroll speed"); Slider(value = preferences.scrollSpeed, onValueChange = { model.scale("scrollSpeed", it) }, valueRange = .5f..2f)
    Text("Scroll sensitivity"); Slider(value = preferences.scrollSensitivity, onValueChange = { model.scale("scrollSensitivity", it) }, valueRange = .5f..2f)
    Text("Scroll acceleration"); Slider(value = preferences.scrollAcceleration, onValueChange = { model.scale("scrollAcceleration", it) }, valueRange = .5f..2f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Smooth scroll release", modifier = Modifier.weight(1f)); Switch(checked = preferences.smoothScroll, onCheckedChange = model::smoothScroll)
    }
    Text("Cursor", style = MaterialTheme.typography.titleMedium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Show cursor", modifier = Modifier.weight(1f)); Switch(checked = preferences.cursorVisible, onCheckedChange = model::cursorVisible)
    }
    Text("Size"); Slider(value = preferences.cursorSize, onValueChange = { model.scale("cursorSize", it) }, valueRange = .7f..1.8f)
    Text("Sensitivity"); Slider(value = preferences.cursorSensitivity, onValueChange = { model.scale("sensitivity", it) }, valueRange = .5f..3f)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("Arrow", "Light", "Cross").forEachIndexed { index, label ->
            TextButton(onClick = { model.cursorStyle(index) }, enabled = preferences.cursorStyle != index) { Text(label) }
        }
    }

    if (editorOpen) ControlStudioDialog(
        initialLayoutJson = preferences.controlLayout,
        profileNames = profiles.keys,
        onReset = { model.controlLayout("") },
        onSave = { json -> model.controlLayout(json) },
        onSavePreset = { name, json ->
            model.controlPreset(name, json)
            profileNotice = "Saved profile \"$name\"."
        },
        onDismiss = { editorOpen = false },
    )
    renameTarget?.let { original ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename profile") },
            text = { OutlinedTextField(renameText, { renameText = it.take(32) }, label = { Text("Profile name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                val target = ControlProfiles.uniqueName(profiles.keys - original, renameText)
                model.renameControlPreset(original, target)
                renameTarget = null
            }) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
        )
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete profile?") },
            text = { Text("“$target” will be removed from this device. Layouts already applied are not affected.") },
            confirmButton = { TextButton(onClick = { model.deleteControlPreset(target); deleteTarget = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}
