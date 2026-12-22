package dev.pedroz.opods

import android.content.Context
import org.json.JSONObject

/** The chip has its own preferences. Its master switch remains the existing "live" setting. */
data class LiveOptions(
    val pin: String = "off",
    val content: String = "battery",
    val duration: Int = 5,
    val step: Int = 10,
    val gap: Int = 20,
    private val flags: Map<String, Boolean> = emptyMap(),
) {
    fun enabled(key: String): Boolean = flags[key] ?: defaults[key] ?: false

    fun toJson() = JSONObject().apply {
        put("pin", pin)
        put("content", content)
        put("duration", duration)
        put("step", step)
        put("gap", gap)
        for (key in defaults.keys) put(key, enabled(key))
    }

    companion object {
        private val defaults = mapOf(
            "screenOnly" to true, "hideInApp" to true,
            "low" to true, "caseLow" to true, "chargeStart" to true, "chargeFull" to true,
            "connect" to true, "caseBattery" to true, "wear" to false, "dock" to true,
            "disconnect" to true, "reconnect" to true,
            "anc" to true, "strength" to true, "game" to true, "spatial" to true,
            "wind" to true, "eq" to true, "codec" to false, "peers" to false,
            "drop" to true, "findBuds" to true, "findPhone" to true,
        )

        fun fromJson(json: JSONObject): LiveOptions {
            val fallback = LiveOptions()
            fun <T> choice(key: String, default: T, vararg allowed: T): T {
                val value = json.opt(key)
                return allowed.firstOrNull { it == value } ?: default
            }
            val flags = buildMap {
                for ((key, default) in defaults) {
                    val value = json.opt(key)
                    if (value is Boolean && value != default) put(key, value)
                }
            }
            return LiveOptions(
                pin = choice("pin", fallback.pin, "off", "worn", "connected"),
                content = choice("content", fallback.content, "battery", "anc", "icon"),
                duration = choice("duration", fallback.duration, 3, 5, 10),
                step = choice("step", fallback.step, 0, 1, 5, 10, 20),
                gap = choice("gap", fallback.gap, 0, 10, 20, 30),
                flags = flags,
            )
        }

        fun read(c: Context): LiveOptions = runCatching {
            c.prefs().getString("liveOptions", null)?.let { fromJson(JSONObject(it)) }
        }.getOrNull() ?: LiveOptions()
    }
}
