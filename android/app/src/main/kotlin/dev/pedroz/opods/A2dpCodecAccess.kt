package dev.pedroz.opods

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothCodecType
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi

private val codecPlaceholder = Regex("""(?i)(?:unknown(?: codec)?|(?:codec\s*)?(?:0x[0-9a-f]+|-?\d+))""")
internal fun vendorCodecLabel(name: String?) = name?.trim()?.takeUnless { it.isEmpty() || codecPlaceholder.matches(it) }

/** Shared by the associated app and the Shizuku service. The OS checks the caller on each call. */
@RequiresApi(33)
internal object A2dpCodecAccess {
    // These public methods on the framework class are not in the app SDK. A ROM can hide
    // either method or reject a particular caller. Never infer access from pairing alone.
    private val getter by lazy {
        runCatching {
            BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java)
        }.getOrNull()
    }
    private val setter by lazy {
        runCatching {
            BluetoothA2dp::class.java.getMethod(
                "setCodecConfigPreference", BluetoothDevice::class.java, BluetoothCodecConfig::class.java,
            )
        }.getOrNull()
    }

    fun request(pref: AudioPreference) = Bundle().apply {
        putString("codec", pref.codec)
        putInt("rate", pref.rate)
        putInt("bits", pref.bits)
        putInt("channel", pref.channel)
        putInt("quality", pref.quality)
    }

    @SuppressLint("MissingPermission")
    fun exchange(
        proxy: BluetoothA2dp,
        device: BluetoothDevice,
        request: Bundle?,
        canSubmit: () -> Boolean = { true },
    ): Bundle? = runCatching {
        fun connected() = device.bondState == BluetoothDevice.BOND_BONDED &&
            proxy.getConnectionState(device) == BluetoothProfile.STATE_CONNECTED
        if (!connected()) return null
        val status = getter?.invoke(proxy, device) as? BluetoothCodecStatus ?: return null
        // Android drops changes until the mandatory codec is in the negotiated list.
        val ready = status.codecConfig != null && status.codecsSelectableCapabilities.any { it.isMandatoryCodec }
        val write = setter.takeIf { ready }
        val reply = Bundle().apply {
            putParcelable(BluetoothCodecStatus.EXTRA_CODEC_STATUS, status)
            putBoolean("canWrite", write != null)
            putBoolean("negotiating", !ready)
        }
        if (request != null && write != null) {
            val config = configuration(status, request)
            if (config == null) {
                reply.putBoolean("unsupported", true)
            } else if (connected() && canSubmit()) {
                write.invoke(proxy, device, config)
                // The setter is void. Only subsequent negotiated status can confirm the result.
                reply.putBoolean("submitted", true)
            }
        }
        reply
    }.getOrNull()

    @Suppress("DEPRECATION")
    fun configuration(status: BluetoothCodecStatus, request: Bundle): BluetoothCodecConfig? {
        val pref = AudioPreference(
            codec = request.getString("codec") ?: return null,
            rate = request.getInt("rate", -1), bits = request.getInt("bits", -1),
            channel = request.getInt("channel", -1), quality = request.getInt("quality", -1),
        )
        // Revalidate against one live selectable capability, including in the remote process.
        val source = status.codecsSelectableCapabilities.firstOrNull {
            val info = format(it) ?: return@firstOrNull false
            AudioParameters.supports(listOf(info), pref)
        } ?: return null
        val builder = BluetoothCodecConfig.Builder()
        if (Build.VERSION.SDK_INT >= 35) {
            builder.setExtendedCodecType(source.extendedCodecType ?: return null)
        } else {
            builder.setCodecType(source.codecType)
        }
        builder.setCodecPriority(BluetoothCodecConfig.CODEC_PRIORITY_HIGHEST)
            .setSampleRate(pref.rate).setBitsPerSample(pref.bits).setChannelMode(pref.channel)
        if (pref.quality != 0) builder.setCodecSpecific1(pref.quality.toLong())
        return builder.build().takeIf { status.isCodecConfigSelectable(it) }
    }

    @Suppress("DEPRECATION")
    fun format(config: BluetoothCodecConfig): AudioFormatInfo? {
        val (key, label) = if (Build.VERSION.SDK_INT >= 35) {
            val type = config.extendedCodecType ?: return null
            when (val id = type.codecId) {
                BluetoothCodecType.CODEC_ID_SBC -> "sbc" to "SBC"
                BluetoothCodecType.CODEC_ID_AAC -> "aac" to "AAC"
                BluetoothCodecType.CODEC_ID_APTX -> "aptx" to "aptX"
                BluetoothCodecType.CODEC_ID_APTX_HD -> "aptx-hd" to "aptX HD"
                // The original public LDAC ID was sign-extended on some Android versions.
                -1442763265L, 2852204031L -> "ldac" to "LDAC"
                327307049727L -> "lhdc-v5" to "LHDC V5"
                BluetoothCodecType.CODEC_ID_OPUS -> "opus" to "Opus"
                else -> "id-$id" to (vendorCodecLabel(type.codecName) ?: return null)
            }
        } else {
            // Legacy OEM indices are not stable IDs. Only offer defined A2DP types here.
            when (config.codecType) {
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_SBC -> "sbc" to "SBC"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_AAC -> "aac" to "AAC"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX -> "aptx" to "aptX"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_APTX_HD -> "aptx-hd" to "aptX HD"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_LDAC -> "ldac" to "LDAC"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_LC3 -> "lc3" to "LC3"
                BluetoothCodecConfig.SOURCE_CODEC_TYPE_OPUS -> "opus" to "Opus"
                else -> return null
            }
        }
        val ldac = key == "ldac"
        val quality = if (ldac && config.codecSpecific1 in 1000L..1003L) config.codecSpecific1.toInt() else 0
        return AudioFormatInfo(key, label, config.sampleRate, config.bitsPerSample, config.channelMode, quality, ldac)
    }
}
