package com.oblivion.os.viewmodel

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FileEntry(val uri: Uri, val name: String, val folder: Boolean, val size: Long, val mime: String?)
class FilesViewModel(app: Application) : AndroidViewModel(app) {
    var entries by mutableStateOf<List<FileEntry>>(emptyList()); private set
    var path by mutableStateOf<List<Uri>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var generation = 0
    fun select(uri: Uri) { val root = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)); path = listOf(root); load(root) }
    fun enter(entry: FileEntry) { if (entry.folder) { path = path + entry.uri; load(entry.uri) } }
    fun back() { if (path.size > 1) { path = path.dropLast(1); load(path.last()) } }
    fun report(message: String) { error = message }
    private fun load(uri: Uri) {
        val version = ++generation
        viewModelScope.launch {
            loading = true; error = null; entries = emptyList()
            try {
                val files = withContext(Dispatchers.IO) {
                    val context = getApplication<Application>()
                    val resolver = context.contentResolver
                    val childUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getDocumentId(uri))
                    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE)
                    val cursor = resolver.query(childUri, columns, null, null, null) ?: error("Folder unavailable")
                    cursor.use {
                        buildList {
                            while (it.moveToNext()) {
                                val mime = it.getString(2)
                                val child = DocumentsContract.buildDocumentUriUsingTree(uri, it.getString(0))
                                add(FileEntry(child, it.getString(1) ?: "Unnamed", mime == DocumentsContract.Document.MIME_TYPE_DIR, if (it.isNull(3)) 0 else it.getLong(3), mime))
                            }
                        }.sortedWith(compareByDescending<FileEntry> { it.folder }.thenBy { it.name.lowercase() })
                    }
                }
                if (version == generation) entries = files
            } catch (_: Exception) { if (version == generation) error = "Folder unavailable or permission denied. Choose a folder again." }
            if (version == generation) loading = false
        }
    }
}
