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
data class DesktopPreferences(val dark: Boolean = true, val wallpaper: String? = null, val pins: Set<String> = defaults(), val folder: String? = null, val virtualMouse: Boolean = true, val cursorSize: Float = 1f, val cursorSensitivity: Float = 1.5f, val cursorStyle: Int = 0, val iconScale: Float = 1f, val desktopTextScale: Float = 1f, val menuTextScale: Float = 1f, val taskbarScale: Float = 1f, val mousePanel: Boolean = true, val panelLeft: Boolean = false, val scrollSpeed: Float = 1f, val scrollSensitivity: Float = 1f, val scrollAcceleration: Float = 1f, val smoothScroll: Boolean = true, val panelX: Float = -1f, val panelY: Float = -1f, val buttonSize: Float = 1f, val buttonSpacing: Float = 0f, val buttonOpacity: Float = .85f, val handleOpacity: Float = .85f, val cursorVisible: Boolean = true, val handleX: Float = -1f, val handleY: Float = -1f, val handleSize: Float = 1f, val controlLayout: String = "", val controlPresets: String = "{}")
fun defaults(): Set<String> = AppRegistry.apps.filter { it.pinnedByDefault }.map { it.id }.toSet()
fun safeScale(value: Float?, default: Float, min: Float, max: Float): Float = if (value == null || !value.isFinite()) default else value.coerceIn(min, max)
fun validPins(ids: Set<String>): Set<String> = ids.filter { AppRegistry.find(it) != null }.toSet()

class DesktopPreferencesRepository(private val context: Context) {
    private val themeKey = booleanPreferencesKey("dark")
    private val wallpaperKey = stringPreferencesKey("wallpaper")
    private val folderKey = stringPreferencesKey("folder")
    private val mouseKey = booleanPreferencesKey("virtual_mouse")
    private val cursorSizeKey = floatPreferencesKey("cursor_size")
    private val sensitivityKey = floatPreferencesKey("cursor_sensitivity")
    private val cursorStyleKey = intPreferencesKey("cursor_style")
    private val iconScaleKey = floatPreferencesKey("icon_scale")
    private val desktopTextKey = floatPreferencesKey("desktop_text")
    private val menuTextKey = floatPreferencesKey("menu_text")
    private val taskbarScaleKey = floatPreferencesKey("taskbar_scale")
    private val mousePanelKey = booleanPreferencesKey("mouse_panel")
    private val panelLeftKey = booleanPreferencesKey("panel_left")
    private val scrollSpeedKey = floatPreferencesKey("scroll_speed")
    private val scrollSensitivityKey = floatPreferencesKey("scroll_sensitivity")
    private val scrollAccelerationKey = floatPreferencesKey("scroll_acceleration")
    private val smoothScrollKey = booleanPreferencesKey("smooth_scroll")
    private val panelXKey = floatPreferencesKey("panel_x")
    private val panelYKey = floatPreferencesKey("panel_y")
    private val buttonSizeKey = floatPreferencesKey("button_size")
    private val buttonSpacingKey = floatPreferencesKey("button_spacing")
    private val buttonOpacityKey = floatPreferencesKey("button_opacity")
    private val handleOpacityKey = floatPreferencesKey("handle_opacity")
    private val cursorVisibleKey = booleanPreferencesKey("cursor_visible")
    private val handleXKey = floatPreferencesKey("handle_x")
    private val handleYKey = floatPreferencesKey("handle_y")
    private val handleSizeKey = floatPreferencesKey("handle_size")
    private val controlLayoutKey = stringPreferencesKey("control_layout")
    private val controlPresetsKey = stringPreferencesKey("control_presets")
    private val pinsKey = stringSetPreferencesKey("pins")
    val preferences: Flow<DesktopPreferences> = context.desktopStore.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }.map { p ->
        DesktopPreferences(p[themeKey] ?: true, p[wallpaperKey], validPins(p[pinsKey] ?: defaults()), p[folderKey], p[mouseKey] ?: true,
            safeScale(p[cursorSizeKey], 1f, .7f, 1.8f), safeScale(p[sensitivityKey], 1.5f, .5f, 3f), (p[cursorStyleKey] ?: 0).coerceIn(0, 2),
            safeScale(p[iconScaleKey], 1f, .8f, 1.3f), safeScale(p[desktopTextKey], 1f, .8f, 1.25f), safeScale(p[menuTextKey], 1f, .8f, 1.25f), safeScale(p[taskbarScaleKey], 1f, .8f, 1.25f), p[mousePanelKey] ?: true, p[panelLeftKey] ?: false, safeScale(p[scrollSpeedKey], 1f, .5f, 2f), safeScale(p[scrollSensitivityKey], 1f, .5f, 2f), safeScale(p[scrollAccelerationKey], 1f, .5f, 2f), p[smoothScrollKey] ?: true, safeScale(p[panelXKey], -1f, 0f, 1f), safeScale(p[panelYKey], -1f, 0f, 1f), safeScale(p[buttonSizeKey], 1f, .75f, 1.15f), safeScale(p[buttonSpacingKey], 0f, 0f, 6f), safeScale(p[buttonOpacityKey], .85f, .3f, 1f), safeScale(p[handleOpacityKey], .85f, .3f, 1f), p[cursorVisibleKey] ?: true, safeScale(p[handleXKey], -1f, 0f, 1f), safeScale(p[handleYKey], -1f, 0f, 1f), safeScale(p[handleSizeKey], 1f, .75f, 1.5f), p[controlLayoutKey] ?: "", p[controlPresetsKey] ?: "{}")
    }
    suspend fun setScale(name: String, value: Float) {
        val (key, min, max) = when (name) {
            "handleSize" -> Triple(handleSizeKey, .75f, 1.5f)
            "buttonSize" -> Triple(buttonSizeKey, .75f, 1.15f)
            "buttonSpacing" -> Triple(buttonSpacingKey, 0f, 6f)
            "buttonOpacity" -> Triple(buttonOpacityKey, .3f, 1f)
            "handleOpacity" -> Triple(handleOpacityKey, .3f, 1f)
            "scrollSpeed" -> Triple(scrollSpeedKey, .5f, 2f)
            "scrollSensitivity" -> Triple(scrollSensitivityKey, .5f, 2f)
            "scrollAcceleration" -> Triple(scrollAccelerationKey, .5f, 2f)
            "cursorSize" -> Triple(cursorSizeKey, .7f, 1.8f)
            "sensitivity" -> Triple(sensitivityKey, .5f, 3f)
            "icon" -> Triple(iconScaleKey, .8f, 1.3f)
            "desktopText" -> Triple(desktopTextKey, .8f, 1.25f)
            "menuText" -> Triple(menuTextKey, .8f, 1.25f)
            "taskbar" -> Triple(taskbarScaleKey, .8f, 1.25f)
            else -> return
        }
        if (!value.isFinite()) return
        context.desktopStore.edit { it[key] = value.coerceIn(min, max) }
    }
    suspend fun setControlLayout(value: String) { if (value.length <= 16384) context.desktopStore.edit { it[controlLayoutKey] = value } }
    suspend fun setControlPreset(name: String, value: String) {
        val safeName = name.trim().take(32)
        if (safeName.isBlank() || value.length > 16384) return
        context.desktopStore.edit { prefs ->
            val presets = runCatching { org.json.JSONObject(prefs[controlPresetsKey] ?: "{}") }.getOrDefault(org.json.JSONObject())
            presets.put(safeName, value)
            val encoded = presets.toString()
            if (encoded.length <= 60000) prefs[controlPresetsKey] = encoded
        }
    }
    /** Removes one saved control profile. Returns false when the profile does not exist. */
    suspend fun deleteControlPreset(name: String): Boolean {
        var removed = false
        context.desktopStore.edit { prefs ->
            val presets = runCatching { org.json.JSONObject(prefs[controlPresetsKey] ?: "{}") }.getOrDefault(org.json.JSONObject())
            if (presets.has(name)) {
                presets.remove(name)
                prefs[controlPresetsKey] = presets.toString()
                removed = true
            }
        }
        return removed
    }
    /** Renames a saved control profile. Returns false when the target name is already used. */
    suspend fun renameControlPreset(from: String, to: String): Boolean {
        val safeTo = to.trim().take(32)
        if (from == safeTo) return true
        if (safeTo.isBlank()) return false
        var renamed = false
        context.desktopStore.edit { prefs ->
            val presets = runCatching { org.json.JSONObject(prefs[controlPresetsKey] ?: "{}") }.getOrDefault(org.json.JSONObject())
            if (presets.has(from) && !presets.has(safeTo)) {
                presets.put(safeTo, presets.getString(from))
                presets.remove(from)
                prefs[controlPresetsKey] = presets.toString()
                renamed = true
            }
        }
        return renamed
    }
    /**
     * Merges imported profiles into the store under collision-free names, respecting the
     * per-profile and total size caps. Returns the number of profiles actually stored.
     */
    suspend fun importControlPresets(incoming: Map<String, String>): Int {
        if (incoming.isEmpty()) return 0
        var added = 0
        context.desktopStore.edit { prefs ->
            val presets = runCatching { org.json.JSONObject(prefs[controlPresetsKey] ?: "{}") }.getOrDefault(org.json.JSONObject())
            for ((rawName, value) in incoming) {
                if (value.isEmpty() || value.length > 16384 || presets.length() >= 64) continue
                val base = rawName.trim().take(32).ifBlank { "Imported profile" }
                val stem = base.take(27)
                var candidate = base
                var suffix = 2
                while (presets.has(candidate) && suffix < 999) { candidate = "$stem ($suffix)"; suffix++ }
                if (presets.has(candidate)) continue
                presets.put(candidate, value)
                if (presets.toString().length > 60000) { presets.remove(candidate); break }
                added++
            }
            prefs[controlPresetsKey] = presets.toString()
        }
        return added
    }
    suspend fun setCursorStyle(value: Int) { context.desktopStore.edit { it[cursorStyleKey] = value.coerceIn(0, 2) } }
    suspend fun resetAppearance() { context.desktopStore.edit { p ->
        listOf(controlLayoutKey, cursorSizeKey, sensitivityKey, iconScaleKey, desktopTextKey, menuTextKey, taskbarScaleKey, scrollSpeedKey, scrollSensitivityKey, scrollAccelerationKey, buttonSizeKey, buttonSpacingKey, buttonOpacityKey, handleOpacityKey, handleSizeKey, handleXKey, handleYKey, panelXKey, panelYKey).forEach { p.remove(it) }
        p.remove(cursorStyleKey)
        p.remove(smoothScrollKey)
        p.remove(cursorVisibleKey)
    } }
    suspend fun setCursorVisible(value: Boolean) { context.desktopStore.edit { it[cursorVisibleKey] = value } }
    suspend fun setHandlePosition(x: Float, y: Float) {
        if (!x.isFinite() || !y.isFinite()) return
        context.desktopStore.edit { it[handleXKey] = x.coerceIn(0f, 1f); it[handleYKey] = y.coerceIn(0f, 1f) }
    }
    suspend fun resetHandlePosition() { context.desktopStore.edit { it.remove(handleXKey); it.remove(handleYKey) } }
    suspend fun setPanelPosition(x: Float, y: Float) {
        if (!x.isFinite() || !y.isFinite()) return
        context.desktopStore.edit { it[panelXKey] = x.coerceIn(0f, 1f); it[panelYKey] = y.coerceIn(0f, 1f) }
    }
    suspend fun resetPanelPosition() { context.desktopStore.edit { it.remove(panelXKey); it.remove(panelYKey) } }
    suspend fun setSmoothScroll(value: Boolean) { context.desktopStore.edit { it[smoothScrollKey] = value } }
    suspend fun setMousePanel(value: Boolean) { context.desktopStore.edit { it[mousePanelKey] = value } }
    suspend fun setPanelLeft(value: Boolean) { context.desktopStore.edit { it[panelLeftKey] = value; it.remove(panelXKey); it.remove(panelYKey) } }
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
