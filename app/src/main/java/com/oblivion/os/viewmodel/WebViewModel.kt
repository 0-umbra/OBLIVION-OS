package com.oblivion.os.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.oblivion.os.web.BrowserCommand
import com.oblivion.os.web.WebState

class WebViewModel : ViewModel() {
    var state by mutableStateOf(WebState()); private set

    /**
     * Receives browser overlay commands while the Web Workspace window is open.
     * Registered by the workspace UI; null while it is closed, so `browser_*` control
     * actions are dropped instead of queueing up against a browser that is not there.
     */
    var browserTarget: ((BrowserCommand) -> Unit)? = null

    fun restore(tabs: List<com.oblivion.os.web.WebTab>, activeId: Int) {
        if (tabs.isNotEmpty()) { val safe = tabs.take(8); state = WebState(safe, safe.firstOrNull { it.id == activeId }?.id ?: safe.first().id, (safe.maxOfOrNull { it.id } ?: 0) + 1) }
    }
    fun add() { state = state.add() }
    fun select(id: Int) { state = state.select(id) }
    fun close(id: Int) { state = state.close(id) }
    fun update(id: Int, url: String, title: String) { state = state.update(id, url, title) }
    fun nextTab() { state = state.nextTab() }
    fun prevTab() { state = state.prevTab() }

    /** Routes a `browser_*` control action to the open Web Workspace, if any. */
    fun browserAction(action: String) {
        val command = BrowserCommand.fromAction(action) ?: return
        browserTarget?.invoke(command)
    }
}
