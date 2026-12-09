package com.oblivion.os.apps

/** Only applications with real content belong in the registry. */
data class DesktopApp(val id: String, val name: String, val icon: String, val category: String, val pinnedByDefault: Boolean, val desktopShortcut: Boolean = true)
object AppRegistry {
    val apps = listOf(DesktopApp("calculator", "Calculator", "∑", "Utilities", false, false), DesktopApp("notes", "Notes", "✎", "Productivity", false, false), DesktopApp("settings", "Settings", "⚙", "System", true), DesktopApp("files", "File Explorer", "▣", "Utilities", true), DesktopApp("web", "Web Workspace", "◎", "Productivity", false), DesktopApp("documents", "Documents", "▤", "Productivity", true))
    fun find(id: String) = apps.firstOrNull { it.id == id }
    fun search(query: String) = apps.filter { it.name.contains(query.trim(), ignoreCase = true) || it.category.contains(query.trim(), ignoreCase = true) }
}
