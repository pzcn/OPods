package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject

/** Only fields needed by the offline UI. Compare before reading SharedPreferences. */
internal data class SavedDeviceInfo(
    val product: String,
    val model: String,
    val color: Int?,
    val verified: Boolean,
    val keys: ControlKeys?,
    val casePercent: Int?,
) {
    companion object {
        fun from(snapshot: JSONObject) = SavedDeviceInfo(
            snapshot.str("product"), snapshot.str("model"),
            snapshot.number("color")?.takeIf { it in 0..255 },
            snapshot.optBoolean("verified"), ControlKeys.from(snapshot),
            snapshot.optJSONArray("parts")?.optJSONObject(2)?.number("percent")?.takeIf { it in 1..100 },
        )
    }

    /** Return the full changed record, never insert a device on a delayed response. */
    fun update(devices: JSONArray, address: String): JSONObject? {
        val item = (0 until devices.length()).firstNotNullOfOrNull { i ->
            devices.optJSONObject(i)?.takeIf { it.str("address").equals(address, true) }
        } ?: return null
        var changed = false
        fun set(field: String, value: Any) {
            if (item.opt(field) == value) return
            item.put(field, value)
            changed = true
        }
        if (product.isNotBlank()) {
            if (item.str("product") != product) {
                item.remove("color")
                if (item.str("product").isNotBlank()) {
                    item.remove("controlKeys")
                    item.remove("lastCasePercent")
                }
                set("product", product)
            }
            if (model.isNotBlank()) set("name", model)
            if (color != null) set("color", color)
            if (keys?.update(devices, address) == true) changed = true
        }
        if (casePercent != null) set("lastCasePercent", casePercent)
        return item.takeIf { changed }
    }
}

/** Names for the offline control page. Never replay a control value or a peer command. */
internal data class ControlKeys(
    private val product: String,
    private val names: Set<String>,
) {
    companion object {
        fun from(snapshot: JSONObject): ControlKeys? {
            // Deferred reads can still add controls after the dashboard becomes usable.
            if (!snapshot.optBoolean("verified") || !snapshot.optBoolean("ready") ||
                !snapshot.optBoolean("controlsReady") || !snapshot.optBoolean("initialReadsComplete")
            ) return null
            val product = snapshot.optString("product").takeIf { it.isNotBlank() } ?: return null
            val controls = snapshot.optJSONObject("controls") ?: return null
            val names = buildSet {
                for (key in controls.keys()) {
                    if (key.startsWith("peer.") || key.startsWith("forget.")) continue
                    if (controls.optJSONObject(key) != null) add(key)
                }
                if (snapshot.optJSONObject("posture") != null) add("posture")
                if (snapshot.optJSONArray("hearing") != null) add("hearing")
                for (key in listOf("peers", "curves", "bands")) {
                    if ((snapshot.optJSONArray(key)?.length() ?: 0) > 0) add(key)
                }
            }
            return ControlKeys(product, names)
        }
    }

    /** Mutate only a matching saved device. A late frame must not recreate a removed entry. */
    fun update(devices: JSONArray, address: String): Boolean {
        for (i in 0 until devices.length()) {
            val item = devices.optJSONObject(i) ?: continue
            if (!item.optString("address").equals(address, ignoreCase = true)) continue
            if (item.optString("product") != product) return false
            val keys = JSONArray(names.sorted())
            if (item.optJSONArray("controlKeys")?.toString() == keys.toString()) return false
            item.put("controlKeys", keys)
            return true
        }
        return false
    }
}
