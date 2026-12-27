package dev.pedroz.opods

import android.os.Bundle
import org.json.JSONObject

/** Only these supplementary BluetoothDevice.METADATA_* fields may cross the Shizuku boundary. */
internal enum class BluetoothField(val key: Int, val icon: String? = null, val part: Int? = null) {
    BRAND(0), MODEL(1), FIRMWARE(2),
    MAIN_ICON(5, "main"), LEFT_ICON(7, "left"), RIGHT_ICON(8, "right"), CASE_ICON(9, "case"),
    LEFT_CHARGING(13, part = 0), RIGHT_CHARGING(14, part = 1), CASE_CHARGING(15, part = 2),
    SETTINGS(16);

    // The low three bits of the reply are reserved for the battery percentages.
    val bit get() = 1 shl (ordinal + 3)

    fun accepts(value: String): Boolean = when {
        this == SETTINGS -> BluetoothPanel.owns(value)
        part != null -> value == "true" || value == "false"
        icon != null -> BluetoothArtwork.owns(value) && value.endsWith("/$icon.png")
        this == BRAND -> value in brands
        this == MODEL -> value.length <= 100 && brands.any { value.startsWith("$it ") } &&
            value.none(Char::isISOControl)
        else -> value.length in 1..64 && value.any(Char::isDigit) && value.all { it in ' '..'~' }
    }

    companion object {
        private val brands = listOf("OPPO", "OnePlus", "realme")
        val icons = entries.filter { it.icon != null }
        val charging = listOf(LEFT_CHARGING, RIGHT_CHARGING, CASE_CHARGING)

        fun from(snapshot: JSONObject): Map<BluetoothField, String> = buildMap {
            // Only called for a product verified by the protocol. Never use the Bluetooth alias.
            val model = snapshot.optString("model").trim()
            if (MODEL.accepts(model)) {
                put(MODEL, model)
                put(BRAND, model.substringBefore(' '))
            }
            snapshot.optString("firmware").trim().takeIf(FIRMWARE::accepts)?.let { put(FIRMWARE, it) }
            val parts = snapshot.optJSONArray("parts") ?: return@buildMap
            charging.forEachIndexed { index, field ->
                val item = parts.optJSONObject(index) ?: return@forEachIndexed
                // The engine clears charging to false when a component disappears.
                if (item.optInt("percent", -1) in 1..100) {
                    (item.opt("charging") as? Boolean)?.let { put(field, it.toString()) }
                }
            }
        }

        fun decode(data: Bundle): Map<BluetoothField, String> = buildMap {
            for (field in BluetoothField.entries) data.getString(field.name)?.let { put(field, it) }
        }
    }
}

internal fun Map<BluetoothField, String>.encodeDetails() = Bundle().also { data ->
    for ((field, value) in this) data.putString(field.name, value)
}
