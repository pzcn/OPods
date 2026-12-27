package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject

/**
 * Session-local view of read-only probes. Only completed reports reach disk.
 * Firmware is checked separately from connection readiness because battery
 * readings usually arrive before the first firmware reply.
 */
internal class FeatureDiscovery(
    val product: String,
    val firmware: String,
    cached: String? = null,
    private val save: (String) -> Unit = {},
) {
    companion object {
        fun storageKey(address: String) = "discovery.v1.${address.uppercase()}"
        private val selectable = setOf("ok", "experimental")
        private val completed = selectable + setOf("condition", "unknown", "timeout", "unsupported")
        private val unlockableKeys = setOf(
            "eq", "spatial", "surround", "host", "cycleRight", "posture",
            "hiddenGestures", "gestures", "phoneLinkGestures",
            "wear", "game", "answer", "voice", "golden", "personalized", "camera",
            "dual", "freeTalk", "lost", "eco", "hires", "wind", "smartVolume",
            "bass", "gameEq", "phone", "gameAudio", "gaming", "autoVolume",
            "adaptiveEar", "conversation", "callMic", "holdVolume", "virtualBass",
            "swift", "hearingAid", "voiceCall", "sleep", "nod", "windPlus",
        )
    }

    private val items = linkedMapOf<String, JSONObject>()
    private val enabled = linkedSetOf<String>()
    private var scannedAt = 0L
    private var running = false
    private var current = ""
    private var subset = emptySet<String>()
    private var published: JSONObject? = null

    init {
        // One entry per device. Probe scan telemetry stays scoped to matching
        // (product, firmware), while user L4 unlocks survive firmware updates
        // and do not require running a debug scan first.
        val stored = cached?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (stored != null && product.isNotBlank() && stored.optString("product") == product) {
            val rows = stored.optJSONArray("items")
            if (firmware.isNotBlank() &&
                stored.optString("firmware") == firmware &&
                stored.optLong("scannedAt") > 0 && !stored.optBoolean("running") &&
                rows != null && (0 until rows.length()).all { i ->
                    val row = rows.optJSONObject(i)
                    row != null && row.optString("key").isNotBlank() && row.optString("status") in completed
                }
            ) {
                scannedAt = stored.getLong("scannedAt")
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    items[row.getString("key")] = row
                }
                // Older completed reports skip the automatic scan. Local gesture
                // options share eligibility, but each requires its own opt-in.
                if (items["gestures"]?.optString("status") == "experimental") {
                    for (key in listOf("hiddenGestures", "phoneLinkGestures")) {
                        if (key !in items) {
                            items[key] = JSONObject().put("key", key)
                                .put("bit", 3).put("cmd", 0).put("status", "experimental")
                        }
                    }
                }
            }
            stored.optJSONArray("enabled")?.let { list ->
                for (i in 0 until list.length()) {
                    val key = list.optString(i)
                    if (key in unlockableKeys && items[key]?.optBoolean("readOnly") != true) {
                        enabled.add(key)
                    }
                }
            }
        }
    }

    fun view(): JSONObject {
        // Progress describes just this attempt. Once it finishes the user
        // gets the whole report, including untouched results from prior runs.
        val visible = if (running && subset.isNotEmpty()) subset.mapNotNull(items::get) else items.values
        return JSONObject().put("running", running).put("current", current)
            .put("items", JSONArray(visible)).put("enabled", JSONArray(enabled))
            .put("scannedAt", scannedAt)
    }

    // A completed scan can be repeated in hundreds of unrelated control frames.
    // Only the live UI shares this view. Disk persistence adds fields to a fresh copy.
    fun publishedView(): JSONObject {
        if (running) return view()
        return published ?: view().also { report ->
            // DiscoveryItem is flat. Preserve the completed rows even if a caller
            // modifies a prior probe response or requests a partial rescan.
            val rows = report.getJSONArray("items")
            for (i in 0 until rows.length()) rows.put(i, rows.getJSONObject(i).shallowCopy())
            published = report
        }
    }

    private fun persist() {
        published = null
        if (product.isNotBlank()) {
            save(view().put("product", product).put("firmware", firmware).toString())
        }
    }

    fun configuration() = JSONObject().put("op", "configure")
        .put("probe", JSONObject().put("enabled", JSONArray(enabled)))

    val hasSelection get() = enabled.isNotEmpty()

    fun begin(input: JSONObject): JSONObject? {
        if (running || input.optBoolean("auto") && scannedAt != 0L) return null
        val keys = input.optJSONArray("keys")
        subset = if (keys == null) emptySet() else
            List(keys.length()) { keys.getString(it) }.toSet().also { require(items.keys.containsAll(it)) }
        running = true
        published = null
        if (subset.isEmpty()) items.clear()
        return JSONObject().put("op", "discover").put("keys", JSONArray(subset))
    }

    /** Returns true if previously enabled controls must be withdrawn. */
    fun update(report: JSONObject?): Boolean {
        // Ordinary control snapshots may repeat the last completed scan.
        if (!running || report == null) return false
        val rows = report.getJSONArray("items")
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val key = row.getString("key")
            if (subset.isEmpty() || key in subset) items[key] = row
        }
        current = report.optString("current", "")
        if (report.optBoolean("running") || items.values.any { it.optString("status") !in completed }) {
            return false
        }
        running = false
        current = ""
        scannedAt = System.currentTimeMillis()
        // User L4 unlocks are advisory and never auto-reverted on probe rejection.
        // Only strip invalid or read-only research entries.
        val changed = enabled.removeAll { key ->
            key !in unlockableKeys || items[key]?.optBoolean("readOnly") == true
        }
        persist()
        return changed
    }

    fun select(key: String, value: Boolean) {
        check(!running)
        when {
            key == "*" && !value -> enabled.clear()
            !value -> enabled.remove(key)
            else -> {
                require(key in unlockableKeys && items[key]?.optBoolean("readOnly") != true)
                enabled.add(key)
            }
        }
        persist()
    }

    fun selectAll(keys: List<String>, value: Boolean) {
        check(!running)
        if (value) {
            for (key in keys) {
                require(key in unlockableKeys && items[key]?.optBoolean("readOnly") != true)
            }
            enabled.addAll(keys)
        } else {
            for (key in keys) {
                if (key == "*") enabled.clear() else enabled.remove(key)
            }
        }
        persist()
    }
}
