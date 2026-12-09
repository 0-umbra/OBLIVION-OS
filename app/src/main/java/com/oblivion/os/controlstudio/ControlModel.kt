package com.oblivion.os.controlstudio

import com.oblivion.os.web.BrowserCommand
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure Control Studio model: parsing, migration, validation, serialization, built-in
 * presets and profile (preset) import/export. No Android dependencies beyond org.json,
 * so every rule here is covered by plain unit tests.
 */

const val MAX_CONTROLS = 32
const val MAX_LAYOUT_JSON = 16384
const val MAX_PRESETS_JSON = 60000
const val MAX_PROFILES = 64
const val MAX_PROFILE_NAME = 32

/** Action strings understood by the overlay renderer and the editor. */
val CONTROL_ACTIONS: List<String> =
    listOf("key", "left", "right", "click", "scroll_up", "scroll_down") + BrowserCommand.entries.map { it.action }

/** True for `browser_*` actions, which the overlay routes to the Web Workspace. */
fun isBrowserAction(action: String): Boolean = BrowserCommand.fromAction(action) != null

data class ControlItem(
    val id: Int,
    val name: String,
    val label: String,
    val action: String,
    val keyCode: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val size: Float,
    val opacity: Float,
    val fill: String,
    val border: String,
    val text: String,
    val borderWidth: Float,
    val radius: Float,
    val fontSize: Float,
    val visible: Boolean,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("label", label).put("action", action).put("keyCode", keyCode)
        .put("x", x.toDouble()).put("y", y.toDouble()).put("width", width.toDouble()).put("height", height.toDouble())
        .put("size", size.toDouble()).put("opacity", opacity.toDouble())
        .put("fill", fill).put("border", border).put("text", text)
        .put("borderWidth", borderWidth.toDouble()).put("radius", radius.toDouble()).put("fontSize", fontSize.toDouble())
        .put("visible", visible)

    companion object {
        /** Defaults mirror the classic four-button overlay: index-based fallbacks for legacy layouts. */
        fun from(json: JSONObject, fallbackId: Int, fallbackAction: String = "key", fallbackLabel: String? = null): ControlItem {
            val rawAction = json.optString("action", fallbackAction).lowercase()
            return ControlItem(
                id = json.optInt("id", fallbackId).coerceIn(0, Int.MAX_VALUE),
                name = json.optString("name", "Control ${fallbackId + 1}").take(MAX_PROFILE_NAME),
                label = json.optString("label", fallbackLabel ?: "BTN").take(10).ifBlank { "BTN" },
                action = if (rawAction in CONTROL_ACTIONS) rawAction else "key",
                keyCode = json.optInt("keyCode", 0).coerceIn(0, 4096),
                // Negative x/y means "auto": the renderer stacks the classic panel layout.
                x = json.optDouble("x", -1.0).toFloat().coerceIn(-1f, 1f),
                y = json.optDouble("y", -1.0).toFloat().coerceIn(-1f, 1f),
                width = json.optDouble("width", 1.0).toFloat().coerceIn(.55f, 2.2f),
                height = json.optDouble("height", 1.0).toFloat().coerceIn(.55f, 2.2f),
                size = json.optDouble("size", 1.0).toFloat().coerceIn(.55f, 2.2f),
                opacity = json.optDouble("opacity", 1.0).toFloat().coerceIn(.1f, 1f),
                // Valid hex is canonicalized; other legacy strings (e.g. named colours)
                // are preserved so older profiles keep rendering exactly as before.
                fill = ControlColors.normalizeOrPreserved(json.optString("fill", ControlColors.DEFAULT_FILL)),
                border = ControlColors.normalizeOrPreserved(json.optString("border", ControlColors.DEFAULT_BORDER)),
                text = ControlColors.normalizeOrPreserved(json.optString("text", ControlColors.DEFAULT_TEXT)),
                borderWidth = json.optDouble("borderWidth", 1.5).toFloat().coerceIn(0f, 6f),
                radius = json.optDouble("radius", 8.0).toFloat().coerceIn(0f, 24f),
                fontSize = json.optDouble("fontSize", 13.0).toFloat().coerceIn(8f, 24f),
                visible = json.optBoolean("visible", true),
            )
        }
    }
}

data class ControlLayout(val preset: String, val items: List<ControlItem>) {

    fun withItem(id: Int, change: (ControlItem) -> ControlItem): ControlLayout =
        copy(items = items.map { if (it.id == id) change(it) else it })

    fun withoutItem(id: Int): ControlLayout = copy(items = items.filterNot { it.id == id })

    fun addItem(item: ControlItem): ControlLayout =
        if (items.size >= MAX_CONTROLS) this else copy(items = items + item)

    /** Next free control id, stable across deletes. */
    fun nextId(): Int {
        val used = items.map { it.id }.toSet()
        var candidate = 0
        while (candidate in used) candidate++
        return candidate
    }

    fun toJson(): JSONObject {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        return JSONObject().put("preset", preset).put("items", array)
    }

    fun toJsonString(): String = toJson().toString()

    companion object {

        fun default(): ControlLayout = ControlLayout(
            preset = "Default",
            items = listOf(
                legacyItem(0, "L", "left"),
                legacyItem(1, "R", "right"),
                legacyItem(2, "↑", "scroll_up"),
                legacyItem(3, "↓", "scroll_down"),
            ),
        )

        private fun legacyItem(index: Int, label: String, action: String): ControlItem = ControlItem(
            id = index, name = label, label = label, action = action, keyCode = 0,
            x = -1f, y = -1f, width = 1f, height = 1f, size = 1f, opacity = 1f,
            fill = "#282D41", border = "#A99AE8", text = "#F0F0F2",
            borderWidth = 1.5f, radius = 7f, fontSize = 19f, visible = true,
        )

        /**
         * Parses stored layout JSON. Accepts the current `{"preset":..,"items":[..]}` format,
         * the legacy index-keyed `{"0":{..},"1":{..}}` format (migrated in place), a bare
         * `{"items":[..]}` object, and blank/garbage input, which falls back to [default].
         * Clearing every control also falls back to [default], matching the renderer: use the
         * overlay switch rather than an empty layout to hide the panel.
         */
        fun parse(raw: String?): ControlLayout {
            if (raw.isNullOrBlank()) return default()
            val json = runCatching { JSONObject(raw) }.getOrNull() ?: return default()
            val items = when {
                json.has("items") && json.optJSONArray("items") != null -> fromItems(json.optJSONArray("items")!!)
                json.length() == 0 -> return default()
                else -> fromLegacyKeyed(json)
            }
            if (items.isEmpty()) return default()
            return ControlLayout(json.optString("preset", "Custom").take(MAX_PROFILE_NAME), dedupeIds(items))
        }

        private fun fromItems(array: JSONArray): List<ControlItem> {
            val parsed = ArrayList<ControlItem>(array.length())
            for (i in 0 until minOf(array.length(), MAX_CONTROLS)) {
                val element = array.optJSONObject(i) ?: continue
                parsed.add(ControlItem.from(element, fallbackId = i))
            }
            return parsed
        }

        private fun fromLegacyKeyed(json: JSONObject): List<ControlItem> {
            val keys = json.keys().asSequence().toList()
                .mapNotNull { key -> key.toIntOrNull()?.let { it to key } }
                .filter { (_, key) -> json.optJSONObject(key) != null }
                .sortedBy { (index, _) -> index }
            if (keys.isEmpty()) return emptyList()
            val legacyLabels = arrayOf("L", "R", "↑", "↓")
            val legacyActions = arrayOf("left", "right", "scroll_up", "scroll_down")
            return keys.take(MAX_CONTROLS).mapIndexed { position, (index, key) ->
                ControlItem.from(
                    json.optJSONObject(key)!!,
                    fallbackId = index,
                    fallbackAction = legacyActions.getOrElse(position) { "key" },
                    fallbackLabel = legacyLabels.getOrElse(position) { "KEY" },
                )
            }
        }

        /** Guarantees unique ids so editor keys and lookups stay stable. */
        private fun dedupeIds(items: List<ControlItem>): List<ControlItem> {
            val seen = HashSet<Int>(items.size)
            var next = 0
            return items.map { item ->
                val id = if (item.id in seen) { while (next in seen) next++; next } else item.id
                seen.add(id)
                if (id == item.id) item else item.copy(id = id)
            }
        }
    }
}

/** One-tap built-in layouts offered by the editor and the settings screen. */
object ControlPresets {
    private data class Seed(val name: String, val label: String, val action: String, val keyCode: Int)

    /**
     * Preset controls perform only actions OBLIVION actually supports: pointer actions
     * dispatch to the in-app desktop, key actions dispatch real key events (with proper
     * press/release and modifier meta state) to the focused workspace, and `browser_*`
     * actions call the Web Workspace's own navigation, tab and zoom methods. Labels
     * describe what a control does — no preset claims compatibility with external
     * Android games or apps, which an ordinary Android app cannot inject input into.
     */
    private val seeds: Map<String, List<Seed>> = mapOf(
        "Work" to listOf(
            Seed("LEFT", "LEFT", "left", 0),
            Seed("RIGHT", "RIGHT", "right", 0),
            Seed("SCROLL+", "SCROLL+", "scroll_up", 0),
            Seed("SCROLL-", "SCROLL-", "scroll_down", 0),
        ),
        // Pointer and key controls for content inside OBLIVION (for example games
        // running in the Web Workspace). Every label names the action it performs.
        "Gaming" to listOf(
            Seed("Click", "CLICK", "click", 0),
            Seed("Drag hold", "DRAG", "left", 0),
            Seed("Right click", "RMB", "right", 0),
            Seed("Wheel up", "WHEEL+", "scroll_up", 0),
            Seed("Wheel down", "WHEEL-", "scroll_down", 0),
            Seed("Space key", "SPACE", "key", android.view.KeyEvent.KEYCODE_SPACE),
            Seed("Escape key", "ESC", "key", android.view.KeyEvent.KEYCODE_ESCAPE),
        ),
        // Real Web Workspace actions: history navigation, reload, tab switching and zoom.
        "Browser" to listOf(
            Seed("Back", "BACK", "browser_back", 0),
            Seed("Forward", "FWD", "browser_forward", 0),
            Seed("Reload", "RELOAD", "browser_reload", 0),
            Seed("New tab", "NEWTAB", "browser_new_tab", 0),
            Seed("Next tab", "TAB+", "browser_next_tab", 0),
            Seed("Previous tab", "TAB-", "browser_prev_tab", 0),
            Seed("Zoom in", "ZOOM+", "browser_zoom_in", 0),
            Seed("Zoom out", "ZOOM-", "browser_zoom_out", 0),
        ),
        "Presentation" to listOf(
            Seed("PREV", "PREV", "key", android.view.KeyEvent.KEYCODE_PAGE_UP),
            Seed("NEXT", "NEXT", "key", android.view.KeyEvent.KEYCODE_PAGE_DOWN),
            Seed("ESC", "ESC", "key", android.view.KeyEvent.KEYCODE_ESCAPE),
        ),
    )

    val names: List<String> = listOf("Work", "Gaming", "Browser", "Presentation")

    fun isBuiltIn(name: String): Boolean = name in seeds

    fun builtin(name: String): ControlLayout {
        val list = seeds[name] ?: seeds.getValue("Work")
        val items = list.mapIndexed { index, seed ->
            ControlItem(
                id = index, name = seed.name, label = seed.label, action = seed.action, keyCode = seed.keyCode,
                x = (.04 + (index % 3) * .13).toFloat(), y = (.72 + (index / 3) * .13).toFloat(),
                width = 1.15f, height = 1f, size = 1f, opacity = .94f,
                fill = "#282D41", border = "#A99AE8", text = "#F0F0F2",
                borderWidth = 1.5f, radius = 8f, fontSize = 13f, visible = true,
            )
        }
        return ControlLayout(name, items)
    }
}

/**
 * User profile (named preset) store helpers. Profiles are `{name -> layoutJson}` maps
 * persisted by [com.oblivion.os.data.DesktopPreferencesRepository] in DataStore; import and
 * export wrap them in a versioned envelope so files can be shared between installs.
 */
object ControlProfiles {
    const val EXPORT_FORMAT = "oblivion-control-profiles"
    const val EXPORT_VERSION = 1

    /** Reads a stored profile blob into a name -> layout map, skipping malformed entries. */
    fun decodeAll(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val result = LinkedHashMap<String, String>()
        json.keys().forEach { key ->
            val value = json.opt(key)?.toString() ?: return@forEach
            if (key.isNotBlank() && value.length <= MAX_LAYOUT_JSON && isLayoutJson(value)) result[key.take(MAX_PROFILE_NAME)] = value
        }
        return result
    }

    /** A free profile name derived from [base]: "Layout", "Layout (2)", "Layout (3)" ... */
    fun uniqueName(existing: Collection<String>, base: String): String {
        val cleaned = base.trim().take(MAX_PROFILE_NAME).ifBlank { "Profile" }
        if (cleaned !in existing) return cleaned
        // Keep room for the " (n)" suffix so the result can never truncate back into a collision.
        val stem = cleaned.take(MAX_PROFILE_NAME - 5)
        var suffix = 2
        var candidate = "$stem ($suffix)"
        while (candidate in existing && suffix < 999) { suffix++; candidate = "$stem ($suffix)" }
        return candidate
    }

    /**
     * Parses an imported file. Accepts the export envelope
     * `{"format":"oblivion-control-profiles","version":1,"profiles":{..}}`, a plain
     * `{"Name": "{layout}"}` map, or a single bare layout `{"items":[..]}`.
     * Returns null when the payload is not valid JSON or carries nothing importable.
     */
    fun parseImport(text: String?): Map<String, String>? {
        if (text.isNullOrBlank()) return null
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val result = LinkedHashMap<String, String>()
        when {
            json.has("profiles") -> {
                val profiles = json.optJSONObject("profiles") ?: return null
                profiles.keys().forEach { key ->
                    val value = profiles.opt(key)?.toString() ?: return@forEach
                    if (value.length <= MAX_LAYOUT_JSON && isLayoutJson(value)) result[key.take(MAX_PROFILE_NAME)] = value
                }
            }
            looksLikeLayout(json) -> {
                // A single bare layout (current or legacy format): import it as one profile.
                if (isLayoutJson(text)) result["Imported layout"] = text
            }
            else -> json.keys().forEach { key ->
                val value = json.opt(key) as? String ?: return@forEach
                if (value.length <= MAX_LAYOUT_JSON && isLayoutJson(value)) result[key.take(MAX_PROFILE_NAME)] = value
            }
        }
        return result.takeIf { it.isNotEmpty() && it.size <= MAX_PROFILES && result.values.sumOf { v -> v.length } <= MAX_PRESETS_JSON }
    }

    /** Export envelope for one or many profiles. */
    fun export(profiles: Map<String, String>): String {
        val json = JSONObject()
            .put("format", EXPORT_FORMAT)
            .put("version", EXPORT_VERSION)
            .put("profiles", JSONObject().apply { profiles.forEach { (name, value) -> put(name, value) } })
        return json.toString(2)
    }

    private fun isLayoutJson(value: String): Boolean = runCatching { JSONObject(value) }.getOrNull()
        ?.let { looksLikeLayout(it) } == true

    /** True for `{"items":[..]}` layouts and legacy index-keyed `{"0":{..}}` layouts. */
    private fun looksLikeLayout(json: JSONObject): Boolean = json.has("items") ||
        json.keys().asSequence().any { key -> key.toIntOrNull() != null && json.opt(key) is JSONObject }
}
