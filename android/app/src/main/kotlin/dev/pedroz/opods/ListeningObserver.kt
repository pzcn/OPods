package dev.pedroz.opods

import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper

internal fun Context.zenCallActive(): Boolean {
    // Includes ringing, calls on another Bluetooth route and VoIP. No call log
    // or phone-state permission is needed, and a silent/muted call still counts.
    val mode = getSystemService(AudioManager::class.java)?.mode ?: return false
    return mode >= AudioManager.MODE_RINGTONE
}

// Audio mode and music activity are phone-wide. Neither identifies the headset.
internal fun listeningState(
    mode: Int, callHere: Boolean = false, musicActive: Boolean = false,
    mediaHere: Boolean = false, connected: Boolean = false,
): String = when (mode) {
    AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION ->
        if (callHere) "call" else "unknown"
    AudioManager.MODE_NORMAL -> when {
        musicActive && mediaHere -> "playing"
        !musicActive && connected -> "idle"
        else -> "unknown"
    }
    else -> "unknown"
}

/** One instance per connected headset. All callbacks run on the service's main looper. */
internal class ListeningObserver(
    context: Context,
    private val address: String,
    private val onCallChanged: (Boolean) -> Unit = {},
    private val onA2dpChanged: (BluetoothA2dp?) -> Unit = {},
    private val onChanged: (String) -> Unit,
) : BluetoothProfile.ServiceListener {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
    private val main = Handler(Looper.getMainLooper())
    private val profiles = mutableMapOf<Int, BluetoothProfile>()
    private val releases = mutableListOf<() -> Unit>()
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    private var active = false
    private var inCall = false
    var state = "unknown"
        private set

    // Route changes can precede AudioManager's updated state. Coalesce the burst.
    private val update = Runnable { refresh() }
    private fun schedule() {
        if (!active) return
        main.removeCallbacks(update)
        main.postDelayed(update, 350)
    }

    @Suppress("MissingPermission")
    fun start() {
        val am = audio ?: return
        if (active || !app.btGranted()) return
        active = true
        val playback = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) = schedule()
        }
        runCatching {
            am.registerAudioPlaybackCallback(playback, main)
            releases.add { am.unregisterAudioPlaybackCallback(playback) }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = schedule()
        }
        val filter = IntentFilter(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED).apply {
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            else app.registerReceiver(receiver, filter)
            releases.add { app.unregisterReceiver(receiver) }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            val mode = AudioManager.OnModeChangedListener { schedule() }
            val route = AudioManager.OnCommunicationDeviceChangedListener { schedule() }
            runCatching {
                am.addOnModeChangedListener(app.mainExecutor, mode)
                releases.add { am.removeOnModeChangedListener(mode) }
            }
            runCatching {
                am.addOnCommunicationDeviceChangedListener(app.mainExecutor, route)
                releases.add { am.removeOnCommunicationDeviceChangedListener(route) }
            }
        } else {
            runCatching { adapter?.getProfileProxy(app, this, BluetoothProfile.HEADSET) }
        }
        runCatching { adapter?.getProfileProxy(app, this, BluetoothProfile.A2DP) }
        refresh()
    }

    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
        if (!active) {
            runCatching { adapter?.closeProfileProxy(profile, proxy) }
            return
        }
        profiles[profile] = proxy
        if (proxy is BluetoothA2dp) onA2dpChanged(proxy)
        refresh()
    }

    override fun onServiceDisconnected(profile: Int) {
        if (active && profile == BluetoothProfile.A2DP) onA2dpChanged(null)
        schedule()
    }

    private fun refresh() {
        if (!active) return
        val call = app.zenCallActive()
        if (call != inCall) {
            inCall = call
            onCallChanged(call)
        }
        val next = runCatching { readState() }.getOrDefault("unknown")
        if (state != next) {
            state = next
            onChanged(next)
        }
    }

    @Suppress("MissingPermission")
    private fun readState(): String {
        val am = audio ?: return "unknown"
        if (!app.btGranted()) return "unknown"
        val device = adapter?.getRemoteDevice(address.uppercase()) ?: return "unknown"
        val mode = am.mode
        if (mode != AudioManager.MODE_NORMAL) {
            val callHere = if (Build.VERSION.SDK_INT >= 31) {
                am.communicationDevice?.address.equals(address, true)
            } else {
                (profiles[BluetoothProfile.HEADSET] as? BluetoothHeadset)?.isAudioConnected(device) == true
            }
            return listeningState(mode, callHere = callHere)
        }
        val music = am.isMusicActive
        val a2dp = profiles[BluetoothProfile.A2DP] as? BluetoothA2dp
        val playing = music && a2dp?.isA2dpPlaying(device) == true
        val le = !playing && Build.VERSION.SDK_INT >= 33 && am.getAudioDevicesForAttributes(media).any {
            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET && it.address.equals(address, true)
        }
        return listeningState(mode, musicActive = music, mediaHere = playing || le,
            connected = le || playing || a2dp?.getConnectionState(device) == BluetoothProfile.STATE_CONNECTED)
    }

    fun stop() {
        active = false
        onA2dpChanged(null)
        main.removeCallbacks(update)
        releases.forEach { runCatching { it() } }
        releases.clear()
        profiles.forEach { (id, proxy) -> runCatching { adapter?.closeProfileProxy(id, proxy) } }
        profiles.clear()
        state = "unknown"
    }
}
