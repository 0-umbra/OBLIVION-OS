package com.oblivion.os.window

import com.oblivion.os.apps.AppRegistry

data class WindowBounds(val x: Float = .08f, val y: Float = .08f, val width: Float = .72f, val height: Float = .8f) {
    fun move(dx: Float, dy: Float): WindowBounds = copy(x = (x + dx).coerceIn(0f, 1f - width), y = (y + dy).coerceIn(0f, 1f - height))
    fun resize(dw: Float, dh: Float): WindowBounds = copy(width = (width + dw).coerceIn(.3f, 1f - x), height = (height + dh).coerceIn(.3f, 1f - y))
}
data class AppWindow(val appId: String, val minimized: Boolean = false, val maximized: Boolean = true, val bounds: WindowBounds = WindowBounds())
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
    fun move(id: String, dx: Float, dy: Float): WindowState = copy(windows = windows.map { if (it.appId == id && !it.maximized) it.copy(bounds = it.bounds.move(dx, dy)) else it })
    fun resize(id: String, dx: Float, dy: Float): WindowState = copy(windows = windows.map { if (it.appId == id && !it.maximized) it.copy(bounds = it.bounds.resize(dx, dy)) else it })
    fun taskbarClick(id: String): WindowState = if (activeId == id && windows.any { it.appId == id && !it.minimized }) minimize(id) else open(id)
    fun cycle(): WindowState {
        if (windows.isEmpty()) return this
        val target = windows.firstOrNull { it.appId != activeId } ?: windows.first()
        return open(target.appId)
    }
    fun toggleMaximize(id: String): WindowState = copy(windows = windows.map { if (it.appId == id) it.copy(maximized = !it.maximized) else it })
}
