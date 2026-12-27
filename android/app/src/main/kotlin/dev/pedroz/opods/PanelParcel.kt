package dev.pedroz.opods

import android.app.PendingIntent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Parcel

/**
 * Wire format of AOSP SettingsLib's bluetooth.devicesettings parcelables (16 QPR1–17).
 * These types aren't in the Android SDK. The caller supplies the outer AIDL presence
 * markers. Android 17's optional groups use the existing extras bundles.
 */
internal object PanelParcel {
    private const val ACTION_SWITCH = 1
    private const val MULTI_TOGGLE = 2
    private const val NO_ACTION = 0
    private const val PENDING_INTENT = 2
    private const val MAX_SEGMENTS = 4

    // A custom layout hides omitted system preferences. Retain the AOSP keys around
    // our rows, including alternate headers handled by the system's own controllers.
    private val before = listOf(
        101 to "bluetooth_details_banner", 22 to "general_bluetooth_device_header",
        2 to "advanced_bluetooth_device_header", 3 to "le_audio_bluetooth_device_header",
        4 to "hearing_aid_pair_other_button", 5 to "hearing_aid_space_layout",
        6 to "action_buttons", 7 to "device_stylus", 8 to "bt_extra_control",
        102 to "audio_sharing_control", 9 to "bt_device_slice_category",
    )
    private val after = listOf(
        10 to "device_companion_apps", 11 to "hearing_device_group",
        13 to "spatial_audio_group", 14 to "bluetooth_profiles",
        12 to "bluetooth_audio_device_type_group", 15 to "bt_extra_options",
        16 to "bluetooth_related_tools", 103 to "live_caption", 17 to "data_sync_group",
        18 to "keyboard_settings", 24 to "game_controller_settings", 19 to "device_details_footer",
    )

    private fun Parcel.flag(value: Boolean) = writeInt(if (value) 1 else 0)

    fun writeLayout(parcel: Parcel, ids: List<Int>) = with(parcel) {
        writeInt(before.size + ids.size + after.size)
        for ((id, key) in before) layoutItem(id, key)
        for (id in ids) layoutItem(id, null)
        for ((id, key) in after) layoutItem(id, key)
        writeInt(0) // No separate more-settings screen.
        writeString(null) // No help Parcelable.
        writeBundle(Bundle.EMPTY)
    }

    private fun Parcel.layoutItem(id: Int, key: String?) {
        val external = key == null
        flag(true) // Typed DeviceSettingItem
        writeInt(id)
        writeString(if (external) BuildConfig.APPLICATION_ID else null)
        writeString(if (external) ClipSettingsProvider::class.java.name else null)
        writeString(if (external) BuildConfig.APPLICATION_ID + ".SETTINGS_PROVIDER" else null)
        flag(false) // Not highlighted
        writeString(key)
        writeBundle(Bundle.EMPTY) // In particular, don't suppress any profiles on item 14.
    }

    private fun Parcel.setting(id: Int, type: Int, title: String) {
        writeInt(id)
        writeBundle(Bundle.EMPTY)
        writeInt(type)
        writeString(title)
    }

    fun writeSwitch(
        parcel: Parcel, id: Int, title: String, icon: Bitmap, checked: Boolean, enabled: Boolean, summary: String? = null,
    ) = parcel.action(id, title, icon, null, checked, enabled, summary)

    fun writeLink(parcel: Parcel, id: Int, title: String, icon: Bitmap, intent: PendingIntent) =
        parcel.action(id, title, icon, intent, checked = false, enabled = true, summary = "OPods")

    private fun Parcel.action(
        id: Int, title: String, icon: Bitmap, intent: PendingIntent?, checked: Boolean, enabled: Boolean, summary: String?,
    ) {
        setting(id, ACTION_SWITCH, title)
        writeString(summary)
        writeParcelable(icon, 0)
        if (intent == null) {
            writeInt(NO_ACTION)
        } else {
            writeInt(PENDING_INTENT)
            writeParcelable(intent, 0)
            writeBundle(Bundle.EMPTY)
        }
        flag(intent == null) // hasSwitch
        flag(checked)
        flag(enabled)
        writeBundle(Bundle.EMPTY)
    }

    fun writeMulti(
        parcel: Parcel, id: Int, title: String, options: List<String>, icons: List<Bitmap>,
        index: Int, enabled: Boolean,
    ) = with(parcel) {
        require(options.size in 2..MAX_SEGMENTS && options.size == icons.size && index in options.indices)
        setting(id, MULTI_TOGGLE, title)
        writeInt(options.size)
        for (i in options.indices) {
            flag(true) // Typed ToggleInfo
            writeString(options[i])
            writeParcelable(icons[i], 0)
            writeBundle(Bundle.EMPTY)
        }
        writeInt(index)
        flag(true) // Active, even while changing the selection is temporarily disabled.
        flag(enabled)
        writeBundle(Bundle.EMPTY)
    }

    data class Update(val id: Int, val index: Int, val isSwitch: Boolean)

    /** The typed DeviceSettingState is the last argument to updateDeviceSettings. */
    fun readUpdate(parcel: Parcel): Update? = try {
        with(parcel) {
            // Parcel.readInt() can return zero when truncated. An incomplete message
            // must never become a request to switch off or select the first segment.
            if (dataAvail() < 6 * Int.SIZE_BYTES || readInt() != 1) return null
            val id = readInt()
            if (id <= 0 || readBundle(Bundle::class.java.classLoader) == null ||
                dataAvail() < 3 * Int.SIZE_BYTES) return null
            val isSwitch = when (readInt()) {
                ACTION_SWITCH -> true
                MULTI_TOGGLE -> false
                else -> return null
            }
            val index = readInt()
            if (index !in 0 until (if (isSwitch) 2 else MAX_SEGMENTS)) return null
            if (readBundle(Bundle::class.java.classLoader) == null || dataAvail() != 0) return null
            Update(id, index, isSwitch)
        }
    } catch (_: RuntimeException) {
        null
    }
}
