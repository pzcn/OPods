package dev.pedroz.opods

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import java.lang.reflect.InvocationTargetException

/** AOSP BluetoothDevice metadata keys. The public SDK omits these @SystemApi members. */
internal object ShizukuBattery {
    private const val UNTETHERED = 6
    private const val LEFT = 10
    private const val DEVICE_TYPE = 17 // Read only. SettingsLib checks UNTETHERED first.
    private const val FAST_PAIR_FIELDS = 25

    fun valid(levels: IntArray) = levels.size == 3 && levels.any { it in 1..100 } &&
        levels.all { it == -1 || it in 1..100 }

    fun exchange(
        context: Context, address: String, levels: IntArray, details: Map<BluetoothField, String>,
        deadline: Long, lease: IAudioLease,
    ): Int {
        if (!valid(levels)) return -1
        return withDevice(context, address, deadline, lease) { current, read, write ->
            publish(levels, current, read, details, write)
        }
    }

    fun syncNativeControls(
        context: Context, address: String, panelUri: String?, deadline: Long, lease: IAudioLease,
    ): Int = withDevice(context, address, deadline, lease, removingPanel = panelUri == null) { current, read, write ->
        registerPanel(panelUri, current, read, write)
    }

    // Android has no paired-device page to restore after the user forgets the earbuds.
    // An empty bonded list alone may also mean Bluetooth is restarting.
    internal fun missingDeviceResult(removingPanel: Boolean, state: Int, ready: Boolean) =
        if (removingPanel && ready && state == BluetoothDevice.BOND_NONE) 1 else -1

    @SuppressLint("MissingPermission")
    private fun withDevice(
        context: Context, address: String, deadline: Long, lease: IAudioLease,
        removingPanel: Boolean = false,
        operation: (() -> Boolean, (Int) -> String?, (Int, String) -> Boolean) -> Int,
    ): Int {
        if (Build.VERSION.SDK_INT < 33) return -3
        val mac = ShizukuAudio.target(address) ?: return -1
        if (Looper.myLooper() === Looper.getMainLooper() ||
            deadline - SystemClock.elapsedRealtime() !in 1..ShizukuAudio.TIMEOUT_MS) return -1
        return try {
            if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_PRIVILEGED) != PackageManager.PERMISSION_GRANTED) return -2
            if (!lease.valid(true)) return -1
            val adapter = ShizukuAudio.localAdapter() ?: return -1
            if (!adapter.isEnabled) return -1
            val device = adapter.bondedDevices.firstOrNull { it.address == mac }
            if (device == null) {
                if (!removingPanel) return -1
                return missingDeviceResult(removingPanel, adapter.getRemoteDevice(mac).bondState,
                    adapter.isEnabled && lease.valid(true) && SystemClock.elapsedRealtime() < deadline)
            }
            val get = BluetoothDevice::class.java.getMethod("getMetadata", Integer.TYPE)
            val set = BluetoothDevice::class.java.getMethod("setMetadata", Integer.TYPE, ByteArray::class.java)
            operation({
                device.bondState == BluetoothDevice.BOND_BONDED && lease.valid(true) &&
                    SystemClock.elapsedRealtime() < deadline
            }, { key ->
                (get.invoke(device, key) as ByteArray?)?.decodeToString()
            }, { key, value ->
                set.invoke(device, key, value.encodeToByteArray()) == true
            })
        } catch (_: NoSuchMethodException) {
            -3
        } catch (_: IllegalAccessException) {
            -3
        } catch (_: SecurityException) {
            -2
        } catch (_: InvocationTargetException) {
            -2
        } catch (_: Exception) {
            -1
        } catch (_: LinkageError) {
            -3
        }
    }

    // Never splice into Fast Pair data or accept a service name from the caller. A stale
    // panel can be removed after the key-16 link has changed, but only on an exact match.
    internal fun registerPanel(
        panelUri: String?, current: () -> Boolean, read: (Int) -> String?, write: (Int, String) -> Boolean,
    ): Int {
        if (!current()) return -1
        val ours = NativePanelConfig.metadata
        if (panelUri != null && (!BluetoothPanel.owns(panelUri) ||
                read(BluetoothField.SETTINGS.key) != panelUri)) return -1
        val previous = read(FAST_PAIR_FIELDS)
        if (panelUri == null) {
            if (previous != ours) return 1
        } else {
            if (previous == ours) return 1
            if (!previous.isNullOrEmpty()) return 0
        }
        val desired = if (panelUri == null) "" else ours
        if (!current() || !write(FAST_PAIR_FIELDS, desired) || !current()) return -1
        return if (read(FAST_PAIR_FIELDS).orEmpty() == desired) 1 else -1
    }

    // A successful setMetadata alone doesn't prove the system retained a reading.
    // Return one bit per verified value, or a negative status if the channel failed.
    internal fun publish(
        levels: IntArray, current: () -> Boolean, read: (Int) -> String?,
        details: Map<BluetoothField, String> = emptyMap(), write: (Int, String) -> Boolean,
    ): Int {
        if (!valid(levels) || !current()) return -1
        val type = read(DEVICE_TYPE)
        if (!type.isNullOrEmpty() && type != "Default" && type != "Untethered Headset") return -2
        val marker = read(UNTETHERED)
        if (marker.isNullOrEmpty()) {
            if (!current()) return -1
            if (!write(UNTETHERED, "true") || read(UNTETHERED) != "true") return -2
        } else if (!marker.equals("true", ignoreCase = true)) return -2

        var confirmed = 0
        var rejected = false
        for (i in levels.indices) {
            if (levels[i] == -1) continue
            val key = LEFT + i
            val value = levels[i].toString()
            if (read(key) != value) {
                if (!current()) return -1
                if (!write(key, value)) {
                    rejected = true
                    continue
                }
                if (read(key) != value) continue
            }
            confirmed = confirmed or (1 shl i)
        }
        // Optional keys vary by ROM. A rejected icon or version must not invalidate
        // successful battery updates. Leave other providers' images and settings alone.
        if (confirmed != 0) for ((field, value) in details) {
            val part = field.part
            if (part != null && confirmed and (1 shl part) == 0) continue
            if (!current()) return -1
            try {
                if (!field.accepts(value)) continue
                val old = read(field.key)
                if (old != value) {
                    if (!old.isNullOrEmpty()) {
                        if (field.icon != null && !BluetoothArtwork.owns(old)) continue
                        if (field == BluetoothField.SETTINGS && !BluetoothPanel.owns(old)) continue
                        if (field == BluetoothField.BRAND || field == BluetoothField.MODEL) continue
                    }
                    if (!current()) return -1
                    if (!write(field.key, value) || read(field.key) != value) continue
                }
                confirmed = confirmed or field.bit
            } catch (_: ReflectiveOperationException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        if (!current()) return -1
        return if (confirmed == 0 && rejected) -2 else confirmed
    }
}
