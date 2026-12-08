package com.oblivion.os.apps

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oblivion.os.viewmodel.NotesViewModel

@Composable
fun NotesScreen(model: NotesViewModel = viewModel()) {
    var deleteId by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (model.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (model.editing) {
            OutlinedTextField(model.title, { model.title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(model.body, { model.body = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth().weight(1f))
            Row { TextButton(onClick = model::cancel) { Text("Cancel") }; Button(onClick = model::save, enabled = !model.loading) { Text("Save") } }
        } else {
            Button(onClick = { model.edit(null) }, enabled = !model.loading) { Text("New note") }
            if (model.notes.isEmpty() && !model.loading) Text("No notes yet. Create one to get started.", modifier = Modifier.padding(vertical = 16.dp))
            LazyColumn { items(model.notes, key = { it.id }) { note ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { model.edit(note) }, modifier = Modifier.weight(1f)) { Text(note.title.ifBlank { "Untitled" }, maxLines = 1) }
                    TextButton(onClick = { deleteId = note.id }) { Text("Delete") }
                }
            } }
        }
    }
    deleteId?.let { id -> AlertDialog(onDismissRequest = { deleteId = null }, title = { Text("Delete note?") }, text = { Text("This cannot be undone.") }, confirmButton = { TextButton(onClick = { model.delete(id); deleteId = null }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Cancel") } }) }
}
