package com.oblivion.os.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.oblivion.os.apps.AppRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import java.io.IOException

private val Context.desktopStore by preferencesDataStore(name = "desktop_preferences")
data class DesktopPreferences(val dark: Boolean = true, val wallpaper: String? = null, val pins: Set<String> = defaults(), val folder: String? = null, val virtualMouse: Boolean = true)
fun defaults(): Set<String> = AppRegistry.apps.filter { it.pinnedByDefault }.map { it.id }.toSet()
fun validPins(ids: Set<String>): Set<String> = ids.filter { AppRegistry.find(it) != null }.toSet()

class DesktopPreferencesRepository(private val context: Context) {
    private val themeKey = booleanPreferencesKey("dark")
    private val wallpaperKey = stringPreferencesKey("wallpaper")
    private val folderKey = stringPreferencesKey("folder")
    private val mouseKey = booleanPreferencesKey("virtual_mouse")
    private val pinsKey = stringSetPreferencesKey("pins")
    val preferences: Flow<DesktopPreferences> = context.desktopStore.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }.map { p ->
        DesktopPreferences(p[themeKey] ?: true, p[wallpaperKey], validPins(p[pinsKey] ?: defaults()), p[folderKey], p[mouseKey] ?: true)
    }
    suspend fun setVirtualMouse(value: Boolean) { context.desktopStore.edit { it[mouseKey] = value } }
    suspend fun setDark(value: Boolean) { context.desktopStore.edit { it[themeKey] = value } }
    suspend fun setWallpaper(value: String?) { context.desktopStore.edit { if (value == null) it.remove(wallpaperKey) else it[wallpaperKey] = value } }
    suspend fun setFolder(value: String) { context.desktopStore.edit { it[folderKey] = value } }
    suspend fun setPinned(id: String, pinned: Boolean) {
        if (AppRegistry.find(id) == null) return
        context.desktopStore.edit { p ->
            val current = validPins(p[pinsKey] ?: defaults())
            p[pinsKey] = if (pinned) current + id else current - id
        }
    }
}
