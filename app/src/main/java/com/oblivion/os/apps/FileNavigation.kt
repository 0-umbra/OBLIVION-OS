package com.oblivion.os.apps

/** Navigation never walks above the selected root; provider URIs remain opaque. */
data class FileNavigation(val path: List<String> = emptyList()) {
    fun select(uri: String): FileNavigation = if (uri.isBlank()) this else FileNavigation(listOf(uri))
    fun enter(uri: String): FileNavigation = if (path.isEmpty() || uri.isBlank()) this else copy(path = path + uri)
    fun back(): FileNavigation = if (path.size > 1) copy(path = path.dropLast(1)) else this
}
