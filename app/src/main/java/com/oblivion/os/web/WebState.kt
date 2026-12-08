package com.oblivion.os.web

import java.net.URI
import java.net.URLEncoder

const val WEB_HOME = "https://duckduckgo.com/"

/** Only ordinary web addresses may be loaded; other schemes are rejected. */
fun webAddress(input: String): String? {
    val text = input.trim()
    if (text.isEmpty()) return null
    if (text.contains("://") || text.startsWith("http:", true) || text.startsWith("https:", true)) {
        return try {
            val uri = URI(text)
            if (uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrEmpty() && uri.userInfo == null) text else null
        } catch (_: Exception) { null }
    }
    if (text.contains(':')) return null
    if (!text.contains(' ') && text.contains('.')) return webAddress("https://$text")
    return "https://duckduckgo.com/?q=" + URLEncoder.encode(text, "UTF-8")
}

data class WebTab(val id: Int, val url: String = WEB_HOME, val title: String = "New tab")
data class WebState(val tabs: List<WebTab> = listOf(WebTab(0)), val activeId: Int = 0, val nextId: Int = 1) {
    val active: WebTab get() = tabs.first { it.id == activeId }
    fun add(): WebState = if (tabs.size >= 3) this else copy(tabs = tabs + WebTab(nextId), activeId = nextId, nextId = nextId + 1)
    fun select(id: Int): WebState = if (tabs.any { it.id == id }) copy(activeId = id) else this
    fun close(id: Int): WebState {
        if (tabs.size == 1 || tabs.none { it.id == id }) return this
        val remaining = tabs.filterNot { it.id == id }
        return copy(tabs = remaining, activeId = if (activeId == id) remaining.last().id else activeId)
    }
    fun update(id: Int, url: String, title: String): WebState = copy(tabs = tabs.map { if (it.id == id) it.copy(url = url, title = title.take(100)) else it })
}
