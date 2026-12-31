package dev.pedroz.opods

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject

// These ports indicate availability, not which pair is playing media.
internal fun AudioManager?.bluetoothOutputs(): Set<String> {
    if (this == null || Build.VERSION.SDK_INT < 28) return emptySet()
    return runCatching {
        getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNullTo(mutableSetOf<String>()) { port ->
            val bluetooth = port.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                port.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= 31 && port.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            if (bluetooth) port.address else null
        }
    }.getOrDefault(emptySet())
}

/** The picker owns its tap preference, but shares the service's Bluetooth observation. */
internal class DeviceLobby(context: Context) {
    private val app = context.applicationContext
    private var selection: LobbySelection? = LobbySelection(automatic = true)
    private var lastUpdate: String? = null
    val visible get() = selection != null
    var connected = emptySet<String>()
        private set

    init {
        // A running control session may predate this Activity. Its actual
        // device takes precedence over the last requested one at cold start.
        val active = Live.address
        if (Live.status == "connected" && active != null && DeviceStore.hasDevice(app, active) &&
            !active.equals(DeviceStore.selectedAddress(app), true)) {
            DeviceStore.setSelectedAddress(app, active)
        }
    }

    fun show(visible: Boolean, automatic: Boolean, resumed: Boolean) {
        if (!visible) {
            selection = null
            connected = emptySet()
            lastUpdate = null
        } else if (selection?.automatic != automatic) selection = LobbySelection(automatic)
        if (resumed) resume()
    }

    fun select(address: String) {
        selection?.select(address)
        DeviceFollow.manual(address)
    }

    fun remove(address: String) {
        selection?.remove(address)
        DeviceFollow.removed(address)
    }

    fun resume(onLaunch: Boolean = false) = DeviceFollow.resume(app, this, onLaunch)
    fun pause() = DeviceFollow.pause(this)
    fun permissionChanged() = DeviceFollow.refresh()

    fun update(routes: HeadsetRoutes, busy: Boolean): String? {
        val picker = selection ?: return null
        connected = routes.connected
        val update = JSONObject().put("connectedAddresses", JSONArray(connected))
            .put("selectedDevice", DeviceStore.selectedAddress(app) ?: JSONObject.NULL)
            .put("enabled", routes.enabled).put("allowed", routes.allowed).toString()
        if (update != lastUpdate) {
            lastUpdate = update
            Live.sink?.invoke(JSONObject(update))
        }
        return picker.target(routes.saved, connected, routes.outputs, routes.complete, busy)
    }
}

/** A broadcast only prompts a fresh read. Never use its address to select a device. */
@Suppress("MissingPermission")
internal class HeadsetWatcher(private val app: Context, private val changed: () -> Unit) :
    BluetoothProfile.ServiceListener {
    private val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
    private val audio = app.getSystemService(AudioManager::class.java)
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    private val main = Handler(Looper.getMainLooper())
    private var closed = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = changed()
    }
    private val ports = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = changed()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = changed()
    }

    fun start() {
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
            // Some releases change active media devices without adding or removing a port.
            addAction("android.bluetooth.a2dp.profile.action.ACTIVE_DEVICE_CHANGED")
            if (Build.VERSION.SDK_INT >= 33) {
                addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
                addAction("android.bluetooth.action.LE_AUDIO_ACTIVE_DEVICE_CHANGED")
            }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            else app.registerReceiver(receiver, filter)
        }
        runCatching { audio?.registerAudioDeviceCallback(ports, main) }
    }

    private val requested = mutableSetOf<Int>()
    private val profiles = mutableMapOf<Int, BluetoothProfile>()

    private fun bind(profile: Int): Boolean {
        if (!requested.add(profile)) return profile in profiles
        if (!runCatching { adapter?.getProfileProxy(app, this, profile) == true }.getOrDefault(false)) {
            requested.remove(profile)
        }
        return profile in profiles
    }

    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
        if (closed) {
            runCatching { adapter?.closeProfileProxy(profile, proxy) }
            return
        }
        profiles[profile] = proxy
        changed()
    }

    override fun onServiceDisconnected(profile: Int) {
        if (closed) return
        profiles.remove(profile)
        changed()
    }

    fun close() {
        closed = true
        runCatching { app.unregisterReceiver(receiver) }
        runCatching { audio?.unregisterAudioDeviceCallback(ports) }
        profiles.forEach { (id, proxy) -> runCatching { adapter?.closeProfileProxy(id, proxy) } }
        profiles.clear()
    }

    // Setup can inspect paired candidates without saving them or starting auto-connect.
    fun read(candidates: Set<String> = DeviceStore.addresses(app)): HeadsetRoutes {
        val allowed = app.btGranted()
        val enabled = allowed && runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        val available = mutableSetOf<String>()
        val outputs = mutableSetOf<String>()
        var ready = true
        fun match(address: String) = candidates.firstOrNull { it.equals(address, ignoreCase = true) }
        if (enabled && candidates.isNotEmpty()) {
            ready = bind(BluetoothProfile.A2DP)
            if (!bind(BluetoothProfile.HEADSET)) ready = false
            if (Build.VERSION.SDK_INT >= 33) {
                val le = runCatching { adapter?.isLeAudioSupported }.getOrNull()
                if (le == BluetoothStatusCodes.FEATURE_SUPPORTED && !bind(BluetoothProfile.LE_AUDIO)) ready = false
            }
            for (profile in profiles.values) {
                val devices = runCatching { profile.connectedDevices }.getOrNull()
                if (devices == null) {
                    ready = false
                    continue
                }
                for (device in devices) {
                    val address = match(device.address) ?: continue
                    available.add(address)
                    if (profile is BluetoothA2dp && runCatching { profile.isA2dpPlaying(device) }
                            .getOrDefault(false)) outputs.add(address)
                }
            }
            audio.bluetoothOutputs().mapNotNullTo(available, ::match)
            if (Build.VERSION.SDK_INT >= 33) {
                val routed = runCatching { audio?.getAudioDevicesForAttributes(media) }.getOrNull()
                for (device in routed.orEmpty()) {
                    if (device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET) {
                        match(device.address)?.let { outputs.add(it) }
                    }
                }
            }
        }
        return HeadsetRoutes(if (enabled) candidates else emptySet(), available + outputs, outputs,
            ready, allowed, enabled)
    }
}
