package dev.pedroz.opods

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local on-device Golden Sound profiles per headset. Earbuds hold only the active profile. */
internal object GoldenStore {
    internal const val PREFS = "opods_golden"
    internal const val MAX_PROFILES = 20

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keyFor(deviceKey: String): String {
        val clean = deviceKey.trim().uppercase()
        return if (clean.isEmpty()) "default" else clean
    }

    private fun sanitizeName(raw: String): String {
        val cleaned = raw.trim().filter { !it.isISOControl() }
        if (cleaned.isEmpty()) return "Golden Sound"
        val out = StringBuilder()
        var bytes = 0
        for (ch in cleaned) {
            val size = ch.toString().toByteArray(Charsets.UTF_8).size
            if (bytes + size > 32) break
            out.append(ch)
            bytes += size
        }
        return if (out.isEmpty()) "Golden Sound" else out.toString()
    }

    private fun sanitizeHex(raw: String): String {
        val hex = raw.trim().lowercase()
        if (hex.isEmpty() || hex.length % 2 != 0 || hex.length > 1024) return ""
        return if (hex.all { it in '0'..'9' || it in 'a'..'f' }) hex else ""
    }

    private fun parseGains(raw: JSONArray?): JSONArray? {
        if (raw == null || raw.length() != 2) return null
        val out = JSONArray()
        for (side in 0..1) {
            val ear = raw.optJSONArray(side) ?: return null
            if (ear.length() != 6) return null
            val cleanEar = JSONArray()
            for (band in 0..5) {
                cleanEar.put(ear.optInt(band, 0).coerceIn(-128, 127))
            }
            out.put(cleanEar)
        }
        return out
    }

    private fun readList(context: Context, deviceKey: String): MutableList<JSONObject> {
        val raw = prefs(context).getString(keyFor(deviceKey), null) ?: return mutableListOf()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return mutableListOf()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val gains = parseGains(item.optJSONArray("gains")) ?: continue
            val id = item.optLong("id", -1L)
            if (id < 0L || id > 0xFFFFFFFFL) continue
            out.add(
                JSONObject()
                    .put("id", id)
                    .put("name", sanitizeName(item.optString("name")))
                    .put("createdAt", item.optLong("createdAt", 0L))
                    .put("gains", gains)
                    .put("earScan", sanitizeHex(item.optString("earScan"))),
            )
        }
        return out
    }

    private fun writeList(context: Context, deviceKey: String, items: List<JSONObject>): String {
        val arr = JSONArray()
        for (item in items.take(MAX_PROFILES)) {
            arr.put(item)
        }
        val text = arr.toString()
        prefs(context).edit().putString(keyFor(deviceKey), text).apply()
        return text
    }

    fun list(context: Context, deviceKey: String): String {
        val arr = JSONArray()
        for (item in readList(context, deviceKey)) {
            arr.put(item)
        }
        return arr.toString()
    }

    fun save(context: Context, deviceKey: String, input: JSONObject): String {
        val gains = parseGains(input.optJSONArray("gains")) ?: return list(context, deviceKey)
        val id = input.optLong("profileId", input.optLong("id", System.currentTimeMillis() / 1000L))
            .coerceIn(0L, 0xFFFFFFFFL)
        val createdAt = input.optLong("createdAt", System.currentTimeMillis()).coerceAtLeast(0L)
        val entry = JSONObject()
            .put("id", id)
            .put("name", sanitizeName(input.optString("name")))
            .put("createdAt", createdAt)
            .put("gains", gains)
            .put("earScan", sanitizeHex(input.optString("earScan")))
        val items = readList(context, deviceKey)
        items.removeAll { it.optLong("id", -1L) == id }
        items.add(0, entry)
        return writeList(context, deviceKey, items)
    }

    fun rename(context: Context, deviceKey: String, profileId: Long, name: String): String {
        val items = readList(context, deviceKey)
        val clean = sanitizeName(name)
        for (item in items) {
            if (item.optLong("id", -1L) == profileId) {
                item.put("name", clean)
            }
        }
        return writeList(context, deviceKey, items)
    }

    fun delete(context: Context, deviceKey: String, profileId: Long): String {
        val items = readList(context, deviceKey)
        items.removeAll { it.optLong("id", -1L) == profileId }
        return writeList(context, deviceKey, items)
    }

    fun removeDevice(context: Context, deviceKey: String) {
        prefs(context).edit().remove(keyFor(deviceKey)).apply()
    }
}
