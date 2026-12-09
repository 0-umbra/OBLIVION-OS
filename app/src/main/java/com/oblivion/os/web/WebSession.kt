package com.oblivion.os.web

import org.json.JSONArray
import org.json.JSONObject

/** Browser session persistence: bounded, scheme-checked tab metadata shared with the workspace UI. */
const val MAX_SESSION_TABS = 8
const val MAX_URL_LENGTH = 2048

/** Encodes tab metadata for SharedPreferences; URLs and titles are length-bounded. */
fun encodeSessionTabs(tabs: List<WebTab>): String {
    val array = JSONArray()
    tabs.take(MAX_SESSION_TABS).forEach { tab ->
        array.put(JSONObject().put("id", tab.id).put("url", tab.url.take(MAX_URL_LENGTH)).put("title", tab.title.take(100)))
    }
    return array.toString()
}

/**
 * Parses persisted tab metadata. Entries with unsupported schemes, invalid addresses or
 * oversized URLs are dropped rather than restored; malformed JSON yields no tabs, so the
 * workspace starts fresh instead of crashing.
 */
fun parseSessionTabs(raw: String?): List<WebTab> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until minOf(array.length(), MAX_SESSION_TABS)) {
                val item = array.getJSONObject(i)
                val url = item.optString("url", WEB_HOME)
                if (url.length <= MAX_URL_LENGTH && webAddress(url) != null && (url.startsWith("https://") || url.startsWith("http://")))
                    add(WebTab(item.optInt("id", i), url, item.optString("title", "Web").take(100)))
            }
        }
    }.getOrDefault(emptyList())
}
