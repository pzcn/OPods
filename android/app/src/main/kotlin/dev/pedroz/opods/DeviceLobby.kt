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

/** Watch only the foreground picker. The service continues to own its control session. */
@Suppress("MissingPermission")
internal class DeviceLobby(
    private val context: Context,
    private val connect: (String) -> Unit,
) {
    private val app = context.applicationContext
    private val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
    private val audio = app.getSystemService(AudioManager::class.java)
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    private val main = Handler(Looper.getMainLooper())
    private var selection: LobbySelection? = LobbySelection(automatic = true)
    private var routes: Routes? = null
    private val refresh = Runnable { routes?.read() }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Broadcasts may precede the updated profile lists. Never trust an
            // address from the broadcast itself to select a device.
            main.removeCallbacks(refresh)
            main.postDelayed(refresh, 200)
        }
    }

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
            pause()
            selection = null
            connected = emptySet()
        } else {
            if (selection?.automatic != automatic) selection = LobbySelection(automatic)
            if (resumed) routes?.read() ?: resume()
        }
    }

    fun select(address: String) {
        selection?.select(address)
        routes?.read()
    }

    fun remove(address: String) {
        selection?.remove(address)
        routes?.read()
    }

    fun resume() {
        if (!visible || routes != null) return
        Live.lobbyVisible = true
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            // Includes LE connections on Android 12, before the profile broadcast.
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            else context.registerReceiver(receiver, filter)
        }
        val observer = Routes()
        routes = observer
        observer.read()
    }

    fun pause() {
        val previous = routes ?: return
        routes = null
        Live.lobbyVisible = false
        main.removeCallbacks(refresh)
        runCatching { context.unregisterReceiver(receiver) }
        previous.close()
    }

    fun permissionChanged() = routes?.read()

    private inner class Routes : BluetoothProfile.ServiceListener {
        private val requested = mutableSetOf<Int>()
        private val profiles = mutableMapOf<Int, BluetoothProfile>()
        private var lastUpdate: String? = null

        private fun bind(profile: Int): Boolean {
            if (!requested.add(profile)) return profile in profiles
            if (!runCatching { adapter?.getProfileProxy(app, this, profile) == true }.getOrDefault(false)) {
                requested.remove(profile)
            }
            return profile in profiles
        }

        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (routes !== this) {
                runCatching { adapter?.closeProfileProxy(profile, proxy) }
                return
            }
            profiles[profile] = proxy
            read()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (routes !== this) return
            profiles.remove(profile)
            read()
        }

        fun close() {
            profiles.forEach { (id, proxy) -> runCatching { adapter?.closeProfileProxy(id, proxy) } }
            profiles.clear()
        }

        fun read() {
            val picker = selection ?: return
            val allowed = app.btGranted()
            val enabled = allowed && runCatching { adapter?.isEnabled == true }.getOrDefault(false)
            val saved = DeviceStore.savedDevices(app).let { list ->
                (0 until list.length()).mapNotNull { i ->
                    list.optJSONObject(i)?.optString("address")?.takeIf { it.isNotBlank() }
                }.toSet()
            }
            val available = mutableSetOf<String>()
            val outputs = mutableSetOf<String>()
            var ready = true
            fun match(address: String) = saved.firstOrNull { it.equals(address, ignoreCase = true) }
            if (enabled && saved.isNotEmpty()) {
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
            connected = available + outputs
            val target = picker.target(
                if (enabled) saved else emptySet(), connected, outputs,
                profilesReady = ready,
                busy = Live.preview || Live.service != null,
            )
            if (target != null) connect(target)
            val update = JSONObject().put("connectedAddresses", JSONArray(connected))
                .put("selectedDevice", DeviceStore.selectedAddress(app) ?: JSONObject.NULL)
                .put("enabled", enabled).put("allowed", allowed).toString()
            if (update != lastUpdate) {
                lastUpdate = update
                Live.sink?.invoke(JSONObject(update))
            }
        }
    }
}
