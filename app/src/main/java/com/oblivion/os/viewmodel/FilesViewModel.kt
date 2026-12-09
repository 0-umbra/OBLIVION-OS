package com.oblivion.os.viewmodel

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.provider.DocumentsContract
import com.oblivion.os.apps.FileNavigation
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FileEntry(val uri: Uri, val name: String, val folder: Boolean, val size: Long?, val mime: String?, val modified: Long = 0, val flags: Int = 0) {
    val canRename: Boolean get() = flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0
    val canDelete: Boolean get() = flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0
    val canCopy: Boolean get() = flags and DocumentsContract.Document.FLAG_SUPPORTS_COPY != 0
    val canMove: Boolean get() = flags and DocumentsContract.Document.FLAG_SUPPORTS_MOVE != 0
}
data class FileClipboard(val entry: FileEntry, val parent: Uri, val move: Boolean) {
    fun supportsTarget(target: Uri, writable: Boolean): Boolean = writable && entry.uri.authority == target.authority && (if (move) entry.canMove else entry.canCopy)
}
class FilesViewModel(app: Application) : AndroidViewModel(app) {
    var entries by mutableStateOf<List<FileEntry>>(emptyList()); private set
    private var navigation by mutableStateOf(FileNavigation())
    val path: List<Uri> get() = navigation.path.map(Uri::parse)
    var clipboard by mutableStateOf<FileClipboard?>(null); private set
    var selectedUris by mutableStateOf<Set<String>>(emptySet()); private set
    private var batchClipboard by mutableStateOf<List<FileEntry>>(emptyList())
    private var batchMove by mutableStateOf(false)
    private var batchParent: Uri? = null
    fun toggleSelection(entry: FileEntry) { selectedUris = if (entry.uri.toString() in selectedUris) selectedUris - entry.uri.toString() else selectedUris + entry.uri.toString() }
    fun clearSelection() { selectedUris = emptySet() }
    fun selectAllVisible() { selectedUris = entries.map { it.uri.toString() }.toSet() }
    fun copySelected(move: Boolean) {
        val chosen = entries.filter { it.uri.toString() in selectedUris }
        if (chosen.isEmpty()) return
        val unsupported = chosen.filter { if (move) !it.canMove else !it.canCopy }
        if (unsupported.isNotEmpty()) { error = "Some selected items are not supported by this storage provider."; return }
        batchClipboard = chosen; batchParent = path.lastOrNull(); batchMove = move; clipboard = null; error = "${chosen.size} item(s) ready to ${if (move) "move" else "copy"}."
    }
    fun deleteSelected() {
        val chosen = entries.filter { it.uri.toString() in selectedUris }
        if (chosen.isEmpty()) return
        if (chosen.any { !it.canDelete }) { error = "Some selected items cannot be deleted by this provider."; return }
        val parent = path.lastOrNull() ?: return
        operation(parent) { resolver -> chosen.forEach { check(DocumentsContract.deleteDocument(resolver, it.uri)) { "Provider refused to delete ${it.name}." } } }
        clearSelection()
    }
    var canCreate by mutableStateOf(false); private set
    val canPaste: Boolean get() = path.lastOrNull()?.let { target -> (clipboard?.supportsTarget(target, canCreate) == true) || (batchClipboard.isNotEmpty() && canCreate && batchClipboard.all { it.uri.authority == target.authority && (if (batchMove) it.canMove else it.canCopy) }) } == true
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var generation = 0
    fun select(uri: Uri) { val root = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)); navigation = navigation.select(root.toString()); load(root) }
    fun enter(entry: FileEntry) { if (entry.folder) { navigation = navigation.enter(entry.uri.toString()); load(entry.uri) } }
    fun back() { if (path.size > 1) { navigation = navigation.back(); load(path.last()) } }
    fun report(message: String) { error = message }
    fun copy(entry: FileEntry, move: Boolean) {
        val parent = path.lastOrNull() ?: return
        if (if (move) entry.canMove else entry.canCopy) clipboard = FileClipboard(entry, parent, move)
        else error = "This provider does not support that operation."
    }
    fun paste() {
        val target = path.lastOrNull() ?: return
        val item = clipboard
        val batch = batchClipboard
        if (item == null && batch.isEmpty()) return
        if (loading) return
        if (item != null && !item.supportsTarget(target, canCreate)) { error = "Paste is unavailable for this folder."; return }
        if (item != null && entries.any { it.name == item.entry.name }) { error = "An item with that name already exists."; return }
        if (batch.isNotEmpty() && (!canCreate || batch.any { it.uri.authority != target.authority || (if (batchMove) !it.canMove else !it.canCopy) || entries.any { existing -> existing.name == it.name } })) { error = "Batch paste is unavailable or a name already exists."; return }
        viewModelScope.launch {
            loading = true; error = null
            try {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    if (item != null) {
                        val result = if (item.move) DocumentsContract.moveDocument(resolver, item.entry.uri, item.parent, target) else DocumentsContract.copyDocument(resolver, item.entry.uri, target)
                        checkNotNull(result) { "Provider did not complete the operation." }
                    } else batch.forEach { entry ->
                        val result = if (batchMove) DocumentsContract.moveDocument(resolver, entry.uri, checkNotNull(batchParent), target) else DocumentsContract.copyDocument(resolver, entry.uri, target)
                        checkNotNull(result) { "Provider did not complete the batch operation." }
                    }
                }
                if (item != null && item.move && clipboard == item) clipboard = null
                if (batch.isNotEmpty()) { batchClipboard = emptyList(); batchParent = null; clearSelection() }
                if (path.lastOrNull() == target) load(target) else loading = false
            } catch (_: Exception) { loading = false; error = "Paste failed. Check access, provider support and available space." }
        }
    }
    fun createFolder(name: String) {
        if (!validDocumentName(name) || !canCreate || path.isEmpty() || loading) { error = "Folder name or permission is invalid."; return }
        if (entries.any { it.name == name }) { error = "An item with that name already exists."; return }
        val parent = path.last()
        operation(parent) { resolver ->
            checkNotNull(DocumentsContract.createDocument(resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, name)) { "Provider did not create the folder." }
        }
    }
    fun rename(entry: FileEntry, name: String) {
        if (!entry.canRename || !validDocumentName(name) || loading) { error = "Rename is unavailable or the name is invalid."; return }
        if (entries.any { it.uri != entry.uri && it.name == name }) { error = "An item with that name already exists."; return }
        val parent = path.lastOrNull() ?: return
        operation(parent) { resolver -> checkNotNull(DocumentsContract.renameDocument(resolver, entry.uri, name)) { "Provider did not rename the item." } }
    }
    fun delete(entry: FileEntry) {
        if (!entry.canDelete || loading) { error = "Delete is unavailable."; return }
        val parent = path.lastOrNull() ?: return
        operation(parent) { resolver -> check(DocumentsContract.deleteDocument(resolver, entry.uri)) { "Provider did not delete the item." } }
    }
    private fun operation(parent: Uri, block: (android.content.ContentResolver) -> Unit) {
        viewModelScope.launch {
            loading = true; error = null
            try {
                withContext(Dispatchers.IO) { block(getApplication<Application>().contentResolver) }
                if (path.lastOrNull() == parent) load(parent) else loading = false
            } catch (_: Exception) { loading = false; error = "Operation failed. Check the provider permissions and available space." }
        }
    }
    private fun load(uri: Uri) {
        selectedUris = emptySet()
        val version = ++generation
        viewModelScope.launch {
            loading = true; error = null; entries = emptyList(); canCreate = false
            try {
                val files = withContext(Dispatchers.IO) {
                    val context = getApplication<Application>()
                    val resolver = context.contentResolver
                    val childUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getDocumentId(uri))
                    val folderFlags = resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { if (it.moveToFirst()) it.getInt(0) else 0 } ?: 0
                    val canWrite = context.checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(), android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_FLAGS)
                    val cursor = resolver.query(childUri, columns, null, null, null) ?: error("Folder unavailable")
                    val entries = cursor.use {
                        buildList {
                            while (it.moveToNext()) {
                                val mime = it.getString(2)
                                val child = DocumentsContract.buildDocumentUriUsingTree(uri, it.getString(0))
                                add(FileEntry(child, it.getString(1) ?: "Unnamed", mime == DocumentsContract.Document.MIME_TYPE_DIR, if (it.isNull(3)) null else it.getLong(3), mime, if (it.isNull(4)) 0 else it.getLong(4), if (canWrite && !it.isNull(5)) it.getInt(5) else 0))
                            }
                        }.sortedWith(compareByDescending<FileEntry> { it.folder }.thenBy { it.name.lowercase() })
                    }
                    Pair(entries, canWrite && folderFlags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0)
                }
                if (version == generation) { entries = files.first; canCreate = files.second }
            } catch (_: Exception) { if (version == generation) error = "Folder unavailable or permission denied. Choose a folder again." }
            if (version == generation) loading = false
        }
    }
}

fun validDocumentName(name: String): Boolean = name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\u0000' !in name
