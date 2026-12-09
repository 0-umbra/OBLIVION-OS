package com.oblivion.os.apps

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oblivion.os.viewmodel.FileEntry
import com.oblivion.os.viewmodel.FilesViewModel
import com.oblivion.os.viewmodel.PreferencesViewModel
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(preferences: PreferencesViewModel, folder: String?, model: FilesViewModel = viewModel()) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf<FileEntry?>(null) }
    var rename by remember { mutableStateOf<FileEntry?>(null) }
    var delete by remember { mutableStateOf<FileEntry?>(null) }
    var properties by remember { mutableStateOf<FileEntry?>(null) }
    var create by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf("Name") }
    BackHandler(enabled = menu != null) { menu = null }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                catch (_: SecurityException) { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                preferences.folder(uri.toString()); model.select(uri); menu = null
            } catch (_: SecurityException) { model.report("Folder access was not granted.") }
        }
    }
    fun open(entry: FileEntry, chooser: Boolean = false) {
        menu = null
        if (entry.folder) model.enter(entry) else {
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(entry.uri, entry.mime ?: "application/octet-stream").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try { context.startActivity(if (chooser) Intent.createChooser(intent, "Open with") else intent) }
            catch (_: ActivityNotFoundException) { model.report("No application can open this file.") }
            catch (_: SecurityException) { model.report("File is no longer accessible.") }
        }
    }
    LaunchedEffect(folder) { if (folder != null && model.path.isEmpty()) { try { model.select(Uri.parse(folder)) } catch (_: Exception) { model.report("Saved folder is unavailable.") } } }
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row {
            Button(onClick = { picker.launch(null) }) { Text("Choose folder") }
            TextButton(onClick = { menu = null; model.back() }, enabled = model.path.size > 1) { Text("Up") }
            if (model.canCreate) TextButton(onClick = { name = ""; create = true }, enabled = !model.loading) { Text("New folder") }
            if (model.canPaste) TextButton(onClick = model::paste, enabled = !model.loading) { Text("Paste") }
            if (model.path.isNotEmpty()) TextButton(onClick = model::selectAllVisible) { Text("Select all") }
            if (model.selectedUris.isNotEmpty()) TextButton(onClick = { model.copySelected(false) }, enabled = !model.loading) { Text("Copy (${model.selectedUris.size})") }
            if (model.selectedUris.isNotEmpty()) TextButton(onClick = { model.copySelected(true) }, enabled = !model.loading) { Text("Cut") }
            if (model.selectedUris.isNotEmpty()) TextButton(onClick = model::deleteSelected, enabled = !model.loading) { Text("Delete selected") }
            if (model.selectedUris.isNotEmpty()) TextButton(onClick = model::clearSelection) { Text("Clear") }
        }
        if (model.path.isEmpty()) Text("Choose a folder to browse files you grant access to.")
        else Text("Granted folder  /  ${model.path.size - 1} levels deep", style = MaterialTheme.typography.bodySmall)
        if (model.path.isNotEmpty()) {
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Search this folder") }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { sortMode = when (sortMode) { "Name" -> "Modified"; "Modified" -> "Size"; else -> "Name" } }) { Text("Sort: $sortMode") }
            }
        }
        if (model.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val filtered = model.entries.filter { it.name.contains(query, ignoreCase = true) }
        val visible = when (sortMode) {
            "Modified" -> filtered.sortedWith(compareByDescending<FileEntry> { it.folder }.thenByDescending { it.modified })
            "Size" -> filtered.sortedWith(compareByDescending<FileEntry> { it.folder }.thenByDescending { it.size ?: -1L })
            else -> filtered.sortedWith(compareByDescending<FileEntry> { it.folder }.thenBy { it.name.lowercase() })
        }
        if (model.path.isNotEmpty() && !model.loading && visible.isEmpty() && model.error == null) Text("No matching items.")
        LazyColumn { items(visible, key = { it.uri.toString() }) { entry ->
            Column {
                Row(Modifier.fillMaxWidth().pointerInput(entry.uri) {
                    awaitPointerEventScope { while (true) { val event = awaitPointerEvent(); if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) menu = entry } }
                }.combinedClickable(onClick = { open(entry) }, onLongClick = { menu = entry }).padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Checkbox(checked = entry.uri.toString() in model.selectedUris, onCheckedChange = { model.toggleSelection(entry) })
                    Text("${if (entry.folder) "▣" else "▤"}  ${entry.name}", modifier = Modifier.weight(1f), maxLines = 2)
                    Text(if (entry.folder) "Folder" else "${fileKind(entry.name, false)} · ${entry.size?.let { "$it B" } ?: "Size unknown"}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { menu = entry }) { Text("⋮") }
                }
                if (menu?.uri == entry.uri) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextButton(onClick = { open(entry) }) { Text("Open") }
                            if (!entry.folder) TextButton(onClick = { open(entry, true) }) { Text("Open with") }
                            if (entry.canCopy) TextButton(onClick = { model.copy(entry, false); menu = null }) { Text("Copy") }
                            if (entry.canMove) TextButton(onClick = { model.copy(entry, true); menu = null }) { Text("Cut") }
                            if (entry.canRename) TextButton(onClick = { name = entry.name; rename = entry; menu = null }) { Text("Rename") }
                            if (entry.canDelete) TextButton(onClick = { delete = entry; menu = null }) { Text("Delete") }
                            TextButton(onClick = { properties = entry; menu = null }) { Text("Info") }
                            TextButton(onClick = { menu = null }) { Text("×") }
                        }
                    }
                }
            }
        } }
    }
    if (create || rename != null) AlertDialog(onDismissRequest = { create = false; rename = null }, title = { Text(if (create) "New folder" else "Rename") }, text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) }, confirmButton = { TextButton(onClick = { if (create) model.createFolder(name) else rename?.let { model.rename(it, name) }; create = false; rename = null }) { Text("Save") } }, dismissButton = { TextButton(onClick = { create = false; rename = null }) { Text("Cancel") } })
    delete?.let { entry -> AlertDialog(onDismissRequest = { delete = null }, title = { Text("Delete ${entry.name}?") }, text = { Text("This action depends on the storage provider and may be irreversible.") }, confirmButton = { TextButton(onClick = { model.delete(entry); delete = null }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { delete = null }) { Text("Cancel") } }) }
    properties?.let { entry -> AlertDialog(onDismissRequest = { properties = null }, title = { Text(entry.name) }, text = { Text("Type: ${entry.mime ?: "Unknown"}\nSize: ${entry.size?.let { "$it bytes" } ?: "Unknown"}\nModified: ${if (entry.modified > 0) DateFormat.getDateTimeInstance().format(Date(entry.modified)) else "Unknown"}") }, confirmButton = { TextButton(onClick = { properties = null }) { Text("Close") } }) }
}
