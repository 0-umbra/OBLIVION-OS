package com.oblivion.os.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oblivion.os.apps.Note
import com.oblivion.os.apps.NotesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NotesViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = NotesRepository(application)
    var notes by mutableStateOf<List<Note>>(emptyList()); private set
    var loading by mutableStateOf(true); private set
    var error by mutableStateOf<String?>(null); private set
    var editing by mutableStateOf(false); private set
    var id by mutableStateOf<Long?>(null); private set
    var title by mutableStateOf("")
    var body by mutableStateOf("")
    init { refresh() }
    private fun refresh() { viewModelScope.launch { loading = true; try { notes = withContext(Dispatchers.IO) { repo.list() }; error = null } catch (e: Exception) { error = "Could not load notes." }; loading = false } }
    fun edit(note: Note?) { id = note?.id; title = note?.title ?: ""; body = note?.body ?: ""; editing = true; error = null }
    fun cancel() { editing = false; error = null }
    fun save() { if (loading) return; val noteId = id; val t = title; val b = body; viewModelScope.launch { loading = true; try { notes = withContext(Dispatchers.IO) { repo.save(noteId, t, b); repo.list() }; editing = false; error = null } catch (e: Exception) { error = "Could not save note. Your edits are still here." }; loading = false } }
    fun delete(noteId: Long) { if (loading) return; viewModelScope.launch { loading = true; try { notes = withContext(Dispatchers.IO) { repo.delete(noteId); repo.list() }; error = null } catch (e: Exception) { error = "Could not delete note." }; loading = false } }
    override fun onCleared() { repo.close(); super.onCleared() }
}
