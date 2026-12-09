package com.oblivion.os.web

/**
 * Real actions the OBLIVION Web Workspace performs on behalf of overlay controls.
 *
 * Control actions named `browser_*` map 1:1 to these commands and are dispatched only
 * while the Web Workspace window is open. They call the WebView's own supported methods
 * (back, forward, reload, home, tabs, zoom) instead of injecting key or touch events, so
 * they work inside OBLIVION's browser and never claim to drive other Android apps.
 */
enum class BrowserCommand(val action: String) {
    BACK("browser_back"),
    FORWARD("browser_forward"),
    RELOAD("browser_reload"),
    HOME("browser_home"),
    NEW_TAB("browser_new_tab"),
    NEXT_TAB("browser_next_tab"),
    PREV_TAB("browser_prev_tab"),
    ZOOM_IN("browser_zoom_in"),
    ZOOM_OUT("browser_zoom_out");

    companion object {
        /** Resolves a control action string to its command; null for non-browser actions. */
        fun fromAction(action: String): BrowserCommand? = entries.firstOrNull { it.action == action }
    }
}
