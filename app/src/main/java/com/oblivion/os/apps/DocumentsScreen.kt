package com.oblivion.os.apps

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class WorkspaceDocument(val id: String, val title: String, val body: String, val updated: Long)

/**
 * Multi-document local workspace. Documents are private to the app until explicitly
 * exported. Storage is bounded for low-memory devices: [MAX_DOCS] documents,
 * [MAX_DOC_CHARS] per document, and [MAX_STORE_CHARS] total. Limits are enforced with
 * visible messages — data is never dropped silently.
 */
private const val MAX_DOCS = 100
private const val MAX_DOC_CHARS = 200_000
private const val MAX_STORE_CHARS = 2_000_000
private const val STORAGE_FULL = "Not saved: local document storage is full. Export and delete older documents."

private enum class SaveStatus { OK, TRUNCATED, FULL }

@Composable
fun DocumentsScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("oblivion_documents_v2", 0) }
    fun readDocuments(): List<WorkspaceDocument> = runCatching {
        val array = JSONArray(prefs.getString("documents", "[]"))
        buildList { for (i in 0 until array.length()) { val o = array.getJSONObject(i); add(WorkspaceDocument(o.getString("id"), o.optString("title", "Untitled"), o.optString("body", ""), o.optLong("updated"))) } }
    }.getOrDefault(emptyList())
    var docs by remember { mutableStateOf(readDocuments()) }
    var activeId by remember { mutableStateOf(prefs.getString("active", null)?.takeIf { id -> docs.any { it.id == id } } ?: docs.firstOrNull()?.id) }
    var title by remember { mutableStateOf(docs.firstOrNull { it.id == activeId }?.title.orEmpty()) }
    var body by remember { mutableStateOf(docs.firstOrNull { it.id == activeId }?.body.orEmpty()) }
    var showLibrary by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    fun encode(list: List<WorkspaceDocument>): String {
        val array = JSONArray(); list.forEach { array.put(JSONObject().put("id", it.id).put("title", it.title).put("body", it.body).put("updated", it.updated)) }
        return array.toString()
    }
    /** Persists the list and the active document; false when the store cap would be exceeded. */
    fun persist(list: List<WorkspaceDocument>, selected: String?): Boolean {
        val encoded = encode(list)
        if (encoded.length > MAX_STORE_CHARS) return false
        prefs.edit().putString("documents", encoded).putString("active", selected).apply()
        docs = list
        return true
    }
    /** Saves the open document without touching [notice]; callers translate the status. */
    fun saveCurrent(): Pair<List<WorkspaceDocument>, SaveStatus> {
        val id = activeId ?: return docs to SaveStatus.OK
        var truncated = false
        val safeBody = if (body.length > MAX_DOC_CHARS) { truncated = true; body.take(MAX_DOC_CHARS) } else body
        if (truncated) body = safeBody
        val updated = docs.map { if (it.id == id) it.copy(title = title.ifBlank { "Untitled document" }, body = safeBody, updated = System.currentTimeMillis()) else it }
        return if (persist(updated, id)) updated to if (truncated) SaveStatus.TRUNCATED else SaveStatus.OK
        else docs to SaveStatus.FULL
    }
    fun openDocument(doc: WorkspaceDocument) {
        val (saved, status) = saveCurrent()
        activeId = doc.id; title = doc.title; body = doc.body
        val stored = persist(saved, doc.id)
        showLibrary = false
        notice = if (!stored || status == SaveStatus.FULL) STORAGE_FULL else "Opened ${doc.title}"
    }
    fun createDocument() {
        if (docs.size >= MAX_DOCS) { notice = "Document limit of $MAX_DOCS reached. Delete or export older documents."; return }
        val (saved, _) = saveCurrent()
        val doc = WorkspaceDocument(UUID.randomUUID().toString(), "Untitled document", "", System.currentTimeMillis())
        if (!persist(listOf(doc) + saved, doc.id)) { notice = STORAGE_FULL; return }
        activeId = doc.id; title = doc.title; body = ""
        showLibrary = false; notice = "New document created"
    }
    LaunchedEffect(activeId, title, body) {
        if (activeId != null) {
            delay(650)
            val (_, status) = saveCurrent()
            notice = when (status) {
                SaveStatus.OK -> "Saved automatically"
                SaveStatus.TRUNCATED -> "Document limited to $MAX_DOC_CHARS characters."
                SaveStatus.FULL -> STORAGE_FULL
            }
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
        if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(body) } }.onSuccess { notice = "Exported successfully" }.onFailure { notice = "Export failed" }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: "" }.onSuccess { text ->
            if (docs.size >= MAX_DOCS) { notice = "Document limit of $MAX_DOCS reached. Delete or export older documents."; return@onSuccess }
            val (saved, _) = saveCurrent()
            val imported = text.take(MAX_DOC_CHARS)
            val doc = WorkspaceDocument(UUID.randomUUID().toString(), (uri.lastPathSegment ?: "Imported document").substringAfterLast('/').take(80), imported, System.currentTimeMillis())
            if (!persist(listOf(doc) + saved, doc.id)) { notice = STORAGE_FULL; return@onSuccess }
            activeId = doc.id; title = doc.title; body = imported
            notice = if (text.length > MAX_DOC_CHARS) "Imported and limited to $MAX_DOC_CHARS characters." else "Imported as a new document"
        }.onFailure { notice = "Could not import this file" }
    }
    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = ::createDocument) { Text("New") }
            OutlinedButton(onClick = { saveCurrent(); showLibrary = true }) { Text("Documents (${docs.size})") }
            OutlinedButton(onClick = { open.launch(arrayOf("text/*", "application/json")) }) { Text("Import") }
            OutlinedButton(onClick = { saveCurrent(); export.launch((title.ifBlank { "document" }).let { if (it.endsWith(".txt", true)) it else "$it.txt" }) }, enabled = activeId != null) { Text("Export") }
        }
        if (activeId == null) {
            Text("Your documents", style = MaterialTheme.typography.titleLarge)
            Text("Create a document or import a text file to begin.")
            docs.take(8).forEach { TextButton(onClick = { openDocument(it) }) { Text("▤  ${it.title}") } }
        } else {
            OutlinedTextField(title, { title = it.take(100) }, label = { Text("Document title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(body, { body = it }, label = { Text("Start writing…") }, modifier = Modifier.fillMaxWidth().weight(1f), minLines = 8)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${body.length} characters · ${docs.size} documents", style = MaterialTheme.typography.labelSmall)
                TextButton(onClick = {
                    val (_, status) = saveCurrent()
                    notice = when (status) {
                        SaveStatus.OK -> "Saved"
                        SaveStatus.TRUNCATED -> "Document limited to $MAX_DOC_CHARS characters."
                        SaveStatus.FULL -> STORAGE_FULL
                    }
                }) { Text("Save now") }
            }
        }
        notice?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (showLibrary) AlertDialog(onDismissRequest = { showLibrary = false }, title = { Text("Document library") }, text = {
        Column(Modifier.heightIn(max = 420.dp)) {
            if (docs.isEmpty()) Text("No saved documents yet.")
            LazyColumn { items(docs, key = { it.id }) { doc ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f).clickable { openDocument(doc) }.padding(vertical = 7.dp)) {
                        Text(doc.title, style = MaterialTheme.typography.titleSmall)
                        Text("${doc.body.length} characters", style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = { renameTarget = doc.id; renameText = doc.title }) { Text("Rename") }
                    TextButton(onClick = { deleteTarget = doc.id }) { Text("Delete") }
                }
            } }
        }
    }, confirmButton = { TextButton(onClick = { showLibrary = false }) { Text("Close") } }, dismissButton = { TextButton(onClick = ::createDocument) { Text("New document") } })
    renameTarget?.let { id -> AlertDialog(onDismissRequest = { renameTarget = null }, title = { Text("Rename document") }, text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true) }, confirmButton = { TextButton(onClick = {
        val renamed = docs.map { if (it.id == id) it.copy(title = renameText.ifBlank { "Untitled document" }) else it }
        if (persist(renamed, activeId)) { if (activeId == id) title = renameText.ifBlank { "Untitled document" } } else notice = STORAGE_FULL
        renameTarget = null
    }) { Text("Save") } }, dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }) }
    deleteTarget?.let { id -> AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text("Delete document?") }, text = { Text("This permanently deletes this local document.") }, confirmButton = { TextButton(onClick = {
        val remaining = docs.filterNot { it.id == id }
        val next = if (activeId == id) remaining.firstOrNull() else docs.firstOrNull { it.id == activeId }
        if (!persist(remaining, next?.id)) { notice = STORAGE_FULL; deleteTarget = null; return@TextButton }
        if (activeId == id) { activeId = next?.id; title = next?.title.orEmpty(); body = next?.body.orEmpty() }
        deleteTarget = null
    }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }) }
}
