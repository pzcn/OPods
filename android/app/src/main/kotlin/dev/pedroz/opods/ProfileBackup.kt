package dev.pedroz.opods

import android.content.Context
import android.content.SharedPreferences
import dev.pedroz.opods.DeviceStore.KEY_DASHBOARDS
import dev.pedroz.opods.DeviceStore.KEY_DEVICES
import dev.pedroz.opods.DeviceStore.KEY_SELECTED
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Portable device metadata and locally stored audio preferences. Never issue a device command here. */
internal object ProfileBackup {
    private val address = Regex("(?:[0-9A-F]{2}:){5}[0-9A-F]{2}")
    private val identifier = Regex("[a-zA-Z0-9_.-]{1,128}")
    private val earScan = Regex("[0-9a-fA-F]*")
    private val deviceFields = arrayOf("address", "name", "product", "color")
    private val profileFields = arrayOf("id", "name", "createdAt", "gains", "earScan")
    private val layoutScopes = setOf("default", "preview", "preview:x3", "preview:clip2")
    private val audioScopes = layoutScopes.map { it.uppercase() }.toSet() + "default"

    private fun audioKey(key: String) = key in audioScopes || address.matches(key)
    private fun noiseKey(key: String) = key == "volume" || key == "backgroundMode" || key == "backgroundVolume" ||
        ((key.startsWith("selected_") || key.startsWith("gesture_")) && audioKey(key.substringAfter('_')))

    private fun Context.store(name: String) = applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun export(context: Context): JSONObject {
        val saved = DeviceStore.savedDevices(context)
        val devices = JSONArray()
        for (item in saved.objects()) {
            // Exclude battery levels, discovered capabilities, system grants and session state.
            val clean = JSONObject(item, deviceFields)
            clean.put("address", item.getString("address").uppercase())
            devices.put(clean)
        }
        val layouts = JSONObject()
        val stored = DeviceStore.dashboards(context)
        for (key in stored.keys()) {
            val scope = if (key in layoutScopes) key else key.uppercase()
            if (scope in layoutScopes || address.matches(scope)) layouts.put(scope, stored.getJSONArray(key))
        }
        val golden = JSONObject()
        for ((key, value) in context.store(GoldenStore.PREFS).all) {
            if (!audioKey(key)) continue
            val list = JSONArray()
            for (item in JSONArray(value as String).objects()) list.put(JSONObject(item, profileFields))
            golden.put(key, list)
        }
        val noise = JSONObject()
        for ((key, value) in context.store(WhiteNoiseManager.PREFS).all) {
            // Custom media, filenames, URLs and the downloaded catalog stay on the originating phone.
            if (noiseKey(key) && (!key.startsWith("selected_") || validTrackId(value))) noise.put(key, value)
        }
        return JSONObject()
            .put(KEY_DEVICES, devices)
            .put(KEY_SELECTED, DeviceStore.selectedAddress(context, saved).orEmpty().uppercase())
            .put(KEY_DASHBOARDS, layouts)
            .put("appIcon", LauncherIcons.current(context))
            .put("golden", golden)
            .put("whiteNoise", noise)
            .also(::validate)
    }

    fun validate(data: JSONObject) {
        require(data.length() == 6)
        require(LauncherIcons.choices.any { it.id == data.get("appIcon") })
        val devices = data.getJSONArray(KEY_DEVICES)
        val addresses = mutableSetOf<String>()
        for (i in 0 until devices.length()) {
            val item = devices.getJSONObject(i)
            require(item.keys().asSequence().all { it in deviceFields })
            val mac = item.get("address") as String
            require(address.matches(mac) && addresses.add(mac))
            require((item.get("name") as String).length <= 512)
            if (item.has("product")) require(identifier.matches(item.get("product") as String))
            if (item.has("color")) require(item.get("color") as Int in 0..255)
        }
        val selected = data.get(KEY_SELECTED) as String
        require(if (addresses.isEmpty()) selected.isEmpty() else selected in addresses)
        val layouts = data.getJSONObject(KEY_DASHBOARDS)
        for (key in layouts.keys()) {
            require(key in layoutScopes || address.matches(key))
            val cards = layouts.getJSONArray(key)
            require(cards.length() <= 32)
            for (i in 0 until cards.length()) require(identifier.matches(cards.get(i) as String))
        }
        val golden = data.getJSONObject("golden")
        for (key in golden.keys()) {
            require(audioKey(key))
            validateProfiles(golden.getJSONArray(key))
        }
        val noise = data.getJSONObject("whiteNoise")
        for (key in noise.keys()) {
            require(noiseKey(key))
            val value = noise.get(key)
            when {
                key == "volume" -> require(value is Number && value.toDouble() in 0.05..1.0)
                key == "backgroundVolume" -> require(value is Number && value.toDouble() in 0.0..1.0)
                key == "backgroundMode" || key.startsWith("gesture_") -> require(value is Boolean)
                else -> require(validTrackId(value))
            }
        }
    }

    // The catalog also has localized IDs. Do not export paths, URLs or arbitrary media metadata.
    private fun validTrackId(value: Any?) = value is String && value.isNotBlank() && value.length <= 512 &&
        value.none { it.isISOControl() || it == '/' || it == '\\' }

    private fun validateProfiles(list: JSONArray) {
        require(list.length() <= GoldenStore.MAX_PROFILES)
        val ids = mutableSetOf<Long>()
        for (i in 0 until list.length()) {
            val item = list.getJSONObject(i)
            require(item.length() == profileFields.size)
            val id = item.get("id")
            val created = item.get("createdAt")
            require((id is Int || id is Long) && item.getLong("id") in 0..0xffffffffL && ids.add(item.getLong("id")))
            require((created is Int || created is Long) && item.getLong("createdAt") >= 0L)
            val name = item.get("name") as String
            require(name.isNotEmpty() && name.none { it.isISOControl() } && name.encodeToByteArray().size <= 32)
            val scan = item.get("earScan") as String
            require(scan.length <= 1024 && scan.length % 2 == 0 && earScan.matches(scan))
            val gains = item.getJSONArray("gains")
            require(gains.length() == 2)
            for (ear in 0..1) {
                val bands = gains.getJSONArray(ear)
                require(bands.length() == 6)
                for (band in 0..5) require(bands.get(band) as Int in -128..127)
            }
        }
    }

    private fun SharedPreferences.Editor.save() {
        if (!commit()) throw IOException()
    }

    /** Merge fills gaps. Replacing is scoped to these keys, including when undoing a failed import. */
    fun restore(context: Context, data: JSONObject, replace: Boolean) {
        validate(data)
        val local = if (replace) JSONArray() else DeviceStore.savedDevices(context)
        val selected = if (replace) null else DeviceStore.selectedAddress(context, local)
        val known = local.objects().mapTo(mutableSetOf()) { it.getString("address").uppercase() }
        for (item in data.getJSONArray(KEY_DEVICES).objects()) {
            if (known.add(item.getString("address"))) local.put(item)
        }
        val layouts = if (replace) JSONObject() else DeviceStore.dashboards(context)
        val incoming = data.getJSONObject(KEY_DASHBOARDS)
        for (key in incoming.keys()) if (!layouts.has(key)) layouts.put(key, incoming.getJSONArray(key))
        // DeviceStore.removeDevice also deletes history. Never use it to replace a device list.
        context.prefs().edit()
            .putString(KEY_DEVICES, local.toString())
            .putString(KEY_SELECTED, selected ?: data.getString(KEY_SELECTED).ifEmpty { null })
            .putString(KEY_DASHBOARDS, layouts.toString())
            .remove("dashboard") // Legacy layout has already migrated into dashboards.default.
            .save()

        val golden = context.store(GoldenStore.PREFS)
        val profiles = data.getJSONObject("golden")
        golden.edit().apply {
            if (replace) for (key in golden.all.keys) if (audioKey(key)) remove(key)
            for (key in profiles.keys()) {
                val incomingProfiles = profiles.getJSONArray(key)
                val combined = if (replace) incomingProfiles else {
                    val current = JSONArray(golden.getString(key, null) ?: "[]")
                    val ids = current.objects().mapTo(mutableSetOf()) { it.getLong("id") }
                    for (item in incomingProfiles.objects()) {
                        if (current.length() >= GoldenStore.MAX_PROFILES) break
                        if (ids.add(item.getLong("id"))) current.put(item)
                    }
                    current
                }
                putString(key, combined.toString())
            }
        }.save()

        val noise = context.store(WhiteNoiseManager.PREFS)
        val preferences = data.getJSONObject("whiteNoise")
        noise.edit().apply {
            if (replace) for (key in noise.all.keys) if (noiseKey(key)) remove(key)
            for (key in preferences.keys()) {
                if (!replace && noise.contains(key)) continue
                when (val value = preferences.get(key)) {
                    is Boolean -> putBoolean(key, value)
                    is Number -> putFloat(key, value.toFloat())
                    is String -> putString(key, value)
                }
            }
        }.save()
        if (replace || LauncherIcons.current(context) == "default") {
            check(LauncherIcons.select(context, data.getString("appIcon")))
        }
    }
}
