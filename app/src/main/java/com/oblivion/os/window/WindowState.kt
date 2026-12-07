package com.oblivion.os.window

import com.oblivion.os.apps.AppRegistry

data class AppWindow(val appId: String, val minimized: Boolean = false, val maximized: Boolean = true)
data class WindowState(val windows: List<AppWindow> = emptyList(), val activeId: String? = null) {
    fun open(id: String): WindowState {
        if (AppRegistry.find(id) == null) return this
        val current = windows.find { it.appId == id } ?: AppWindow(id)
        return copy(windows = windows.filterNot { it.appId == id } + current.copy(minimized = false), activeId = id)
    }
    fun minimize(id: String): WindowState {
        if (windows.none { it.appId == id }) return this
        val next = windows.map { if (it.appId == id) it.copy(minimized = true) else it }
        return copy(windows = next, activeId = if (activeId == id) next.lastOrNull { !it.minimized }?.appId else activeId)
    }
    fun close(id: String): WindowState {
        val next = windows.filterNot { it.appId == id }
        return copy(windows = next, activeId = if (activeId == id) next.lastOrNull { !it.minimized }?.appId else activeId)
    }
    fun toggleMaximize(id: String): WindowState = copy(windows = windows.map { if (it.appId == id) it.copy(maximized = !it.maximized) else it })
}
