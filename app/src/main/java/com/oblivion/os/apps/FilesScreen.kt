package com.oblivion.os.apps

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import android.net.Uri
import com.oblivion.os.viewmodel.PreferencesViewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oblivion.os.viewmodel.FilesViewModel

@Composable
fun FilesScreen(preferences: PreferencesViewModel, folder: String?, model: FilesViewModel = viewModel()) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); preferences.folder(uri.toString()); model.select(uri) }
            catch (_: SecurityException) { model.report("Folder access was not granted.") }
        }
    }
    LaunchedEffect(folder) { if (folder != null && model.path.isEmpty()) { try { model.select(Uri.parse(folder)) } catch (_: Exception) { model.report("Saved folder is unavailable.") } } }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row {
            Button(onClick = { picker.launch(null) }) { Text("Choose folder") }
            TextButton(onClick = model::back, enabled = model.path.size > 1) { Text("Up") }
        }
        if (model.path.isEmpty()) Text("Choose a folder to browse files you grant access to.")
        if (model.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (model.path.isNotEmpty() && !model.loading && model.entries.isEmpty() && model.error == null) Text("This folder is empty.")
        LazyColumn { items(model.entries, key = { it.uri.toString() }) { entry ->
            TextButton(onClick = {
                if (entry.folder) model.enter(entry) else {
                    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(entry.uri, entry.mime ?: "application/octet-stream").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try { context.startActivity(intent) } catch (_: ActivityNotFoundException) { model.report("No application can open this file.") } catch (_: SecurityException) { model.report("File is no longer accessible.") }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("${if (entry.folder) "▣" else "▤"}  ${entry.name}${if (entry.folder) "" else "  ·  ${entry.size} bytes"}", modifier = Modifier.fillMaxWidth()) }
        } }
    }
}
