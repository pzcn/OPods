package dev.pedroz.opods

import android.os.Build
import android.os.Bundle
import android.os.Parcel
import androidx.annotation.ChecksSdkIntAtLeast

/** SettingsLib discovers the provider from the Bluetooth service's per-device metadata.
 * Retain the component names and field order so a preview installation can take over
 * and subsequently remove its earlier experimental registration. */
internal object NativePanelConfig {
    const val CONFIG_ACTION = BuildConfig.APPLICATION_ID + ".SETTINGS_CONFIG"
    const val PROVIDER_ACTION = BuildConfig.APPLICATION_ID + ".SETTINGS_PROVIDER"
    const val metadata =
        "<DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>${BuildConfig.APPLICATION_ID}</DEVICE_SETTINGS_CONFIG_PACKAGE_NAME>" +
        "<DEVICE_SETTINGS_CONFIG_CLASS>dev.pedroz.opods.ClipSettingsConfig</DEVICE_SETTINGS_CONFIG_CLASS>" +
        "<DEVICE_SETTINGS_CONFIG_ACTION>$CONFIG_ACTION</DEVICE_SETTINGS_CONFIG_ACTION>"

    // Android 16 QPR1 and QPR2 share the base release's SDK level. Systems that
    // never request a layout continue using the existing shortcut slice.
    @ChecksSdkIntAtLeast(api = 36)
    fun supported() = Build.VERSION.SDK_INT >= 36

    const val MORE = 2006
    val ids = mapOf("anc" to 2003, "spatial" to 2002, "game" to 2001, "wind" to 2004, "hires" to 2005)

    fun readDevice(data: Parcel): String? {
        if (!supported() || data.readInt() != 1) return null
        val address = data.readString() ?: return null
        data.readBundle(Bundle::class.java.classLoader) ?: return null
        return ShizukuAudio.target(address)
    }

    fun readOptions(code: Int, data: Parcel): Boolean {
        // Android 17 adds a typed DeviceSettingConfigOptions after the callback.
        // Our layout does not depend on the optional-items feature.
        if (code == 2) {
            if (data.dataAvail() < Int.SIZE_BYTES) return false
            when (data.readInt()) {
                0 -> Unit
                1 -> data.readBundle(Bundle::class.java.classLoader) ?: return false
                else -> return false
            }
        } else if (code != 1) return false
        return data.dataAvail() == 0
    }

    fun writeStatus(data: Parcel, enabled: Boolean) {
        data.writeInt(1) // non-null typed service status
        data.writeInt(if (enabled) 1 else 0)
        data.writeBundle(Bundle.EMPTY)
    }

    fun writeConfiguration(data: Parcel, enabled: Boolean) {
        writeStatus(data, enabled)
        data.writeInt(if (enabled) 1 else 0)
        if (enabled) PanelParcel.writeLayout(data, ids.values.toList() + MORE)
    }

    fun command(snapshot: org.json.JSONObject, visible: List<NativeControl>, update: PanelParcel.Update): org.json.JSONObject? {
        val row = visible.firstOrNull { ids[it.id] == update.id } ?: return null
        if (update.isSwitch != row.options.isEmpty()) return null
        return NativeControls.command(snapshot, row, update.index)
    }
}
