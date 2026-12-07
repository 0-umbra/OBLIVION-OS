package com.oblivion.os.model

/** The shell's state is deliberately small; no background work or persistence is required. */
data class DesktopState(val isStartMenuOpen: Boolean = false) {
    fun toggleStartMenu(): DesktopState = copy(isStartMenuOpen = !isStartMenuOpen)
    fun closeStartMenu(): DesktopState = copy(isStartMenuOpen = false)
}
