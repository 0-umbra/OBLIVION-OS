package com.oblivion.os.apps

/** Only applications with real content belong in the registry. */
data class DesktopApp(val id: String, val name: String, val icon: String, val category: String, val pinnedByDefault: Boolean)
object AppRegistry {
    val apps = listOf(DesktopApp("calculator", "Calculator", "∑", "Utilities", true), DesktopApp("notes", "Notes", "✎", "Productivity", true), DesktopApp("settings", "Settings", "⚙", "System", false), DesktopApp("files", "File Explorer", "▣", "Utilities", false))
    fun find(id: String) = apps.firstOrNull { it.id == id }
    fun search(query: String) = apps.filter { it.name.contains(query.trim(), ignoreCase = true) || it.category.contains(query.trim(), ignoreCase = true) }
}
