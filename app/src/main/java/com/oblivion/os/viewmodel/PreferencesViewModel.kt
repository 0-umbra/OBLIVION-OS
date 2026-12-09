package com.oblivion.os.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.oblivion.os.data.DesktopPreferences
import com.oblivion.os.data.DesktopPreferencesRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PreferencesViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = DesktopPreferencesRepository(app)
    val preferences = repo.preferences.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DesktopPreferences())
    var error by mutableStateOf<String?>(null); private set
    /** Number of profiles the last import actually stored; surfaced once, then cleared. */
    var lastImportCount by mutableStateOf<Int?>(null); private set
    private fun save(block: suspend () -> Unit) { viewModelScope.launch { try { block(); error = null } catch (_: Exception) { error = "Could not save preference." } } }
    fun report(message: String) { error = message }
    fun scale(name: String, value: Float) = save { repo.setScale(name, value) }
    fun controlLayout(value: String) = save { repo.setControlLayout(value) }
    fun controlPreset(name: String, value: String) = save { repo.setControlPreset(name, value) }
    fun deleteControlPreset(name: String) = save { repo.deleteControlPreset(name) }
    fun clearImportCount() { lastImportCount = null }
    fun importControlPresets(profiles: Map<String, String>) {
        viewModelScope.launch {
            try {
                lastImportCount = repo.importControlPresets(profiles)
                error = null
            } catch (_: Exception) {
                lastImportCount = null
                error = "Could not import profiles."
            }
        }
    }
    fun renameControlPreset(from: String, to: String) {
        viewModelScope.launch {
            try {
                error = if (repo.renameControlPreset(from, to)) null else "That profile name is already used."
            } catch (_: Exception) { error = "Could not rename this profile." }
        }
    }
    fun cursorStyle(value: Int) = save { repo.setCursorStyle(value) }
    fun resetAppearance() = save { repo.resetAppearance() }
    fun cursorVisible(value: Boolean) = save { repo.setCursorVisible(value) }
    fun handlePosition(x: Float, y: Float) = save { repo.setHandlePosition(x, y) }
    fun resetHandlePosition() = save { repo.resetHandlePosition() }
    fun panelPosition(x: Float, y: Float) = save { repo.setPanelPosition(x, y) }
    fun resetPanelPosition() = save { repo.resetPanelPosition() }
    fun smoothScroll(value: Boolean) = save { repo.setSmoothScroll(value) }
    fun mousePanel(value: Boolean) = save { repo.setMousePanel(value) }
    fun panelLeft(value: Boolean) = save { repo.setPanelLeft(value) }
    fun virtualMouse(value: Boolean) = save { repo.setVirtualMouse(value) }
    fun dark(value: Boolean) = save { repo.setDark(value) }
    fun wallpaper(uri: String?) = save { repo.setWallpaper(uri) }
    fun folder(uri: String) = save { repo.setFolder(uri) }
    fun pin(id: String, value: Boolean) = save { repo.setPinned(id, value) }
}
