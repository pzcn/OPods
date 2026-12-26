package dev.pedroz.opods

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothCodecConfig as Codec
import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

internal enum class AudioAccess { BASIC, COMPANION, SHIZUKU }
internal enum class AudioResult {
    IDLE, APPLYING, APPLIED, FALLBACK, UNAVAILABLE, UNSUPPORTED, RESET, UNCONFIRMED, BUSY,
}

/** Android uses masks in selectable capabilities and single values in the negotiated format. */
internal data class AudioFormatInfo(
    val key: String,
    val name: String,
    val rate: Int = 0,
    val bits: Int = 0,
    val channel: Int = 0,
    val quality: Int = 0,
    val ldac: Boolean = false,
)

/** An empty codec leaves negotiation to Android. Zero leaves an individual field unspecified. */
internal data class AudioPreference(
    val codec: String = "",
    val rate: Int = 0,
    val bits: Int = 0,
    val channel: Int = 0,
    val quality: Int = 0,
    val auto: Boolean = false,
)

internal data class AudioPanelState(
    val address: String = "",
    val connected: Boolean = false,
    val le: Boolean = false,
    val current: AudioFormatInfo? = null,
    val choices: List<AudioFormatInfo> = emptyList(),
    val preference: AudioPreference = AudioPreference(),
    val access: AudioAccess = AudioAccess.BASIC,
    val canWrite: Boolean = false,
    val result: AudioResult = AudioResult.IDLE,
    val waitingForRoute: Boolean = false,
)

// These are compile-time integer masks, never calls into the API 33 Bluetooth framework.
@SuppressLint("InlinedApi")
internal object AudioParameters {
    private val codecKey = Regex("[a-zA-Z0-9._:-]{1,64}")
    private val rates = mapOf(
        Codec.SAMPLE_RATE_44100 to "44.1 kHz",
        Codec.SAMPLE_RATE_48000 to "48 kHz",
        Codec.SAMPLE_RATE_88200 to "88.2 kHz",
        Codec.SAMPLE_RATE_96000 to "96 kHz",
        Codec.SAMPLE_RATE_176400 to "176.4 kHz",
        Codec.SAMPLE_RATE_192000 to "192 kHz",
    )
    private val depths = mapOf(
        Codec.BITS_PER_SAMPLE_16 to 16,
        Codec.BITS_PER_SAMPLE_24 to 24,
        Codec.BITS_PER_SAMPLE_32 to 32,
    )
    private val channels = listOf(Codec.CHANNEL_MODE_MONO, Codec.CHANNEL_MODE_STEREO)

    fun rateLabel(value: Int) = rates[value] ?: "—"
    fun bitsLabel(value: Int) = depths[value]?.let { tr("$it 位", "$it bit") } ?: "—"
    fun channelLabel(value: Int) = when (value) {
        Codec.CHANNEL_MODE_MONO -> tr("单声道", "Mono")
        Codec.CHANNEL_MODE_STEREO -> tr("立体声", "Stereo")
        else -> "—"
    }
    fun qualityLabel(value: Int) = when (value) {
        1000 -> tr("高音质", "High quality")
        1001 -> tr("均衡", "Balanced")
        1002 -> tr("连接优先", "Connection priority")
        1003 -> tr("自适应", "Adaptive")
        else -> "—"
    }

    fun valid(pref: AudioPreference) =
        codecKey.matches(pref.codec) && (pref.rate == 0 || pref.rate in rates) &&
            (pref.bits == 0 || pref.bits in depths) && (pref.channel == 0 || pref.channel in channels) &&
            (pref.quality == 0 || (pref.codec == "ldac" && pref.quality in 1000..1003))

    // Two entries for one codec can describe different combinations, e.g. 48/16 and 96/24.
    // Keep each record intact so the menus never manufacture 96/16 by merging their masks.
    fun supports(choices: List<AudioFormatInfo>, pref: AudioPreference) =
        valid(pref) && choices.any {
            it.key == pref.codec && (pref.quality == 0 || it.ldac) &&
                (pref.rate == 0 || (it.rate and pref.rate) != 0) &&
                (pref.bits == 0 || (it.bits and pref.bits) != 0) &&
                (pref.channel == 0 || (it.channel and pref.channel) != 0)
        }

    fun rates(choices: List<AudioFormatInfo>, pref: AudioPreference) =
        rates.keys.filter { supports(choices, pref.copy(rate = it)) }

    fun depths(choices: List<AudioFormatInfo>, pref: AudioPreference) =
        depths.keys.filter { supports(choices, pref.copy(bits = it)) }

    fun channels(choices: List<AudioFormatInfo>, pref: AudioPreference) =
        channels.filter { supports(choices, pref.copy(channel = it)) }

    fun matches(current: AudioFormatInfo?, pref: AudioPreference) =
        current != null && valid(pref) && current.key == pref.codec &&
            (pref.rate == 0 || current.rate == pref.rate) &&
            (pref.bits == 0 || current.bits == pref.bits) &&
            (pref.channel == 0 || current.channel == pref.channel) &&
            (pref.quality == 0 || (current.ldac && current.quality == pref.quality))
}

/** Local to this phone. Another phone can negotiate a different set of codec parameters. */
internal object AudioPreferenceStore {
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("opods_audio", Context.MODE_PRIVATE)

    private fun key(address: String) = address.uppercase().takeIf(BluetoothAdapter::checkBluetoothAddress)

    fun load(context: Context, address: String): AudioPreference {
        val key = key(address) ?: return AudioPreference()
        return runCatching {
            val value = JSONObject(prefs(context).getString(key, null) ?: return AudioPreference())
            AudioPreference(
                codec = value.get("codec") as String,
                rate = value.get("rate") as Int,
                bits = value.get("bits") as Int,
                channel = value.get("channel") as Int,
                quality = value.get("quality") as Int,
                auto = value.get("auto") as Boolean,
            ).takeIf(AudioParameters::valid)
        }.getOrNull() ?: AudioPreference()
    }

    fun save(context: Context, address: String, preference: AudioPreference) {
        if (preference == AudioPreference()) return clear(context, address)
        val key = key(address) ?: return
        if (!AudioParameters.valid(preference)) return
        val value = json(
            "codec" to preference.codec, "rate" to preference.rate, "bits" to preference.bits,
            "channel" to preference.channel, "quality" to preference.quality, "auto" to preference.auto,
        )
        prefs(context).edit { putString(key, value.toString()) }
    }

    fun clear(context: Context, address: String) {
        val key = key(address) ?: return
        prefs(context).edit { remove(key) }
    }
}
