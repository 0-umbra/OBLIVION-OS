package com.oblivion.os.apps

/** Labels only; no silent installation or execution. */
fun fileKind(name: String, folder: Boolean): String = when {
    folder -> "Folder"
    name.endsWith(".apk", ignoreCase = true) -> "Android APK"
    name.endsWith(".exe", ignoreCase = true) || name.endsWith(".msi", ignoreCase = true) -> "Windows installer (not supported)"
    else -> "File"
}
