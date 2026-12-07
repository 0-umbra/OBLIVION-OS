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
}
class FilesViewModel(app: Application) : AndroidViewModel(app) {
    var entries by mutableStateOf<List<FileEntry>>(emptyList()); private set
    private var navigation by mutableStateOf(FileNavigation())
    val path: List<Uri> get() = navigation.path.map(Uri::parse)
    var canCreate by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var generation = 0
    fun select(uri: Uri) { val root = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)); navigation = navigation.select(root.toString()); load(root) }
    fun enter(entry: FileEntry) { if (entry.folder) { navigation = navigation.enter(entry.uri.toString()); load(entry.uri) } }
    fun back() { if (path.size > 1) { navigation = navigation.back(); load(path.last()) } }
    fun report(message: String) { error = message }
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
