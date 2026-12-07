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
        Text("Touch controls", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { model.virtualMouse(true) }, enabled = !preferences.virtualMouse) { Text("Virtual mouse") }
            Button(onClick = { model.virtualMouse(false) }, enabled = preferences.virtualMouse) { Text("Direct touch") }
        }
        Text("In virtual mouse mode, use the touchpad to move the pointer. Tap to click, hold to right-click, use two fingers to scroll, and use Drag to hold or release the left button.", style = MaterialTheme.typography.bodySmall)
        Text("Desktop wallpaper", style = MaterialTheme.typography.titleMedium)
        Button(onClick = { picker.launch(arrayOf("image/*")) }) { Text("Choose image") }
        OutlinedButton(onClick = { model.wallpaper(null) }, enabled = preferences.wallpaper != null) { Text("Restore default") }
        model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(12.dp))
        Text("About OBLIVION OS", style = MaterialTheme.typography.titleMedium)
        Text("Version ${context.packageManager.getPackageInfo(context.packageName, 0).versionName} · A desktop-inspired Android app, not an operating system replacement.")
    }
}
