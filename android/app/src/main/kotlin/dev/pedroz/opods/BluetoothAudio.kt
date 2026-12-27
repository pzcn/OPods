package dev.pedroz.opods

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothLeAudio
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Use a working Shizuku session first. An association is specific to the selected earbuds. */
internal suspend fun readAudioParameters(
    privilege: PrivilegeState,
    query: suspend (AudioAccess) -> AudioPanelState?,
): AudioPanelState? {
    val shizuku = if (privilege.method == PrivilegeMethod.SHIZUKU && privilege.status == AccessStatus.READY)
        query(AudioAccess.SHIZUKU) else null
    if (shizuku?.canWrite == true) return shizuku
    val companion = query(AudioAccess.COMPANION)
    if (companion?.canWrite == true) return companion
    return shizuku ?: companion ?: query(AudioAccess.BASIC)
}

internal fun negotiatedResult(current: AudioFormatInfo?, pref: AudioPreference) = when {
    current == null -> AudioResult.UNCONFIRMED
    AudioParameters.matches(current, pref) -> AudioResult.APPLIED
    current.key == pref.codec && (pref.rate != 0 && current.rate == 0 ||
        pref.bits != 0 && current.bits == 0 || pref.channel != 0 && current.channel == 0 ||
        pref.quality != 0 && current.quality == 0) -> AudioResult.UNCONFIRMED
    else -> AudioResult.FALLBACK
}

private enum class AudioRoute { NORMAL, LE, OTHER_HEADSET, UNKNOWN }

/** One receiver per monitor session, independent of control socket retries and page navigation. */
internal object BluetoothAudio {
    private val mutable = MutableStateFlow(AudioPanelState())
    val state = mutable.asStateFlow()

    // Only the service holds the session. Older Android versions never load the API 33 reader.
    interface Session : AutoCloseable {
        fun selected(target: String): Boolean
        fun profile(next: BluetoothA2dp?)
        fun refresh()
        fun apply(pref: AudioPreference)
        fun reset()
    }

    fun attach(owner: MonitorService, device: BluetoothDevice, privilege: PrivilegeController) {
        if (Build.VERSION.SDK_INT < 33) return
        owner.audioLink?.close()
        val active = AudioLink(owner, device, privilege, mutable)
        owner.audioLink = active
        active.start()
    }

    fun detach(owner: MonitorService) {
        owner.audioLink?.close()
        owner.audioLink = null
        if (Live.service === owner) mutable.value = AudioPanelState()
    }

    fun profile(owner: MonitorService, proxy: BluetoothA2dp?) {
        if (owner === Live.service) owner.audioLink?.profile(proxy)
    }

    fun refresh(address: String) = target(address)?.refresh()
    fun apply(address: String, preference: AudioPreference) = target(address)?.apply(preference)
    fun reset(address: String) = target(address)?.reset()
    private fun target(address: String) = Live.service?.audioLink?.takeIf { it.selected(address) }
}

@RequiresApi(33)
@SuppressLint("MissingPermission")
private class AudioLink(
    private val owner: MonitorService,
    private val device: BluetoothDevice,
    private val privilege: PrivilegeController,
    private val state: MutableStateFlow<AudioPanelState>,
) : BluetoothAudio.Session {
    private val address: String = device.address
    private val app = owner.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    @Volatile private var proxy: BluetoothA2dp? = null
    private var passive: BluetoothCodecStatus? = null
    private var reading: Job? = null
    private var applying: Job? = null
    private var attempted = false
    private val codecChanged = "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!scope.isActive) return
            try {
                val target = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                if (!target?.address.equals(address, true)) return
                when (intent.action) {
                    codecChanged -> passive = intent.getParcelableExtra(
                        BluetoothCodecStatus.EXTRA_CODEC_STATUS, BluetoothCodecStatus::class.java,
                    ) ?: return
                    BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> when (
                        intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    ) {
                        BluetoothProfile.STATE_DISCONNECTING, BluetoothProfile.STATE_DISCONNECTED -> {
                            attempted = false
                            passive = null
                            invalidate()
                            return
                        }
                    }
                }
                schedule()
            } catch (_: RuntimeException) {
                // Ignore malformed or vendor-specific parcelables.
            }
        }
    }

    fun start() {
        state.value = AudioPanelState(address = address, preference = AudioPreferenceStore.load(app, address))
        val filter = IntentFilter(codecChanged).apply {
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED)
            addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
        }
        // Limit broadcasts to Bluetooth/system senders. A broadcast is never a write grant.
        try {
            app.registerReceiver(receiver, filter, "android.permission.BLUETOOTH_PRIVILEGED", null, Context.RECEIVER_EXPORTED)
        } catch (_: RuntimeException) {
            // The active readers still work without broadcasts.
        }
        privilege.perform(PrivilegeAction.REFRESH)
        scope.launch {
            privilege.state.distinctUntilChangedBy { Triple(it.method, it.status, it.busy) }
                .drop(1).collect { schedule() }
        }
    }

    override fun selected(target: String) = address.equals(target, true) && selected()

    private fun selected() = scope.isActive && Live.service === owner && Live.status == "connected" &&
        Live.address.equals(address, true) && app.btGranted() &&
        SessionPolicy.currentSelection(address, DeviceStore.selectedAddress(app), Live.preview)

    // Share ListeningObserver's profile proxy. It owns the binding and closes it on stop.
    override fun profile(next: BluetoothA2dp?) {
        proxy = next
        if (next == null) invalidate() else schedule()
    }

    private fun invalidate() {
        reading?.cancel()
        applying?.cancel()
        state.value = AudioPanelState(address = address, preference = state.value.preference)
    }

    override fun close() {
        scope.cancel()
        try { app.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) { }
    }

    override fun refresh() {
        privilege.perform(PrivilegeAction.REFRESH)
        schedule()
    }

    private fun schedule() {
        if (!selected() || applying?.isActive == true) return
        reading?.cancel()
        reading = scope.launch {
            delay(250)
            val next = read(waitForNegotiation = true)
            if (!selected()) return@launch
            val previous = state.value
            val result = when {
                !next.connected || next.le -> AudioResult.IDLE
                previous.result in listOf(AudioResult.APPLIED, AudioResult.FALLBACK, AudioResult.UNCONFIRMED) ->
                    negotiatedResult(next.current, previous.preference)
                else -> previous.result
            }
            state.value = next.copy(result = result)
            if (next.preference.auto && !attempted && next.canWrite && !privilege.state.value.busy &&
                !app.zenCallActive()) {
                reading = null
                apply(next.preference, next)
            }
        }
    }

    private fun route(): AudioRoute = runCatching {
        val devices = runCatching {
            app.getSystemService(AudioManager::class.java)?.getAudioDevicesForAttributes(media)
        }.getOrNull().orEmpty()
        when {
            devices.any { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET && it.address.equals(address, true) } ->
                AudioRoute.LE
            devices.any { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                (it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && it.address.isNotBlank() &&
                    !it.address.equals(address, true)) } -> AudioRoute.OTHER_HEADSET
            // Some phones omit the preferred route even while this A2DP device is playing.
            devices.isEmpty() && proxy?.isA2dpPlaying(device) != true -> AudioRoute.UNKNOWN
            else -> AudioRoute.NORMAL
        }
    }.getOrDefault(AudioRoute.UNKNOWN)

    private fun canSubmit() = scope.isActive && app.btGranted() && !app.zenCallActive() &&
        route() == AudioRoute.NORMAL && DeviceStore.selectedAddress(app).equals(address, true)

    private suspend fun exchange(access: AudioAccess, request: Bundle? = null): Bundle? {
        if (!selected()) return null
        return when (access) {
            AudioAccess.SHIZUKU -> privilege.audioCodec(address, request, ::canSubmit)
            AudioAccess.COMPANION -> {
                val service = proxy ?: return null
                withContext(Dispatchers.IO) {
                    if (address !in CompanionBridge.associatedAddresses(app) || !isActive) return@withContext null
                    A2dpCodecAccess.exchange(service, device, request) {
                        isActive && canSubmit()
                    }
                }
            }
            AudioAccess.BASIC -> null
        }
    }

    private suspend fun read(
        ignore: BluetoothCodecStatus? = null,
        waitForNegotiation: Boolean = false,
    ): AudioPanelState {
        val base = AudioPanelState(address = address, preference = state.value.preference)
        val route = route()
        if (route == AudioRoute.LE) return base.copy(le = true)
        val service = proxy
        val connected = withContext(Dispatchers.IO) {
            runCatching { service?.getConnectionState(device) == BluetoothProfile.STATE_CONNECTED }.getOrDefault(false)
        }
        return readAudioParameters(privilege.state.value) { access ->
            // A stale app proxy cannot veto a privileged reader with its own live proxy.
            if (access == AudioAccess.BASIC && service != null && !connected) return@readAudioParameters null
            var response = exchange(access)
            if (waitForNegotiation && response?.getBoolean("negotiating") == true) {
                delay(900)
                response = exchange(access)
            }
            runCatching {
                val status = if (access == AudioAccess.BASIC) passive?.takeUnless { it === ignore }
                    else response?.getParcelable(BluetoothCodecStatus.EXTRA_CODEC_STATUS, BluetoothCodecStatus::class.java)
                if (status == null) return@runCatching null
                val choices = status.codecsSelectableCapabilities.mapNotNull(A2dpCodecAccess::format).distinct()
                val current = status.codecConfig?.let(A2dpCodecAccess::format)
                if (choices.isEmpty() && current == null) return@runCatching null
                val writable = response?.getBoolean("canWrite") == true && choices.isNotEmpty()
                base.copy(
                    connected = true, current = current, choices = choices, access = access,
                    canWrite = writable && route == AudioRoute.NORMAL,
                    waitingForRoute = writable && route != AudioRoute.NORMAL,
                )
            }.getOrNull()
        } ?: base.copy(connected = connected)
    }

    override fun reset() {
        if (applying?.isActive == true) return
        attempted = true
        reading?.cancel()
        AudioPreferenceStore.clear(app, address)
        state.value = state.value.copy(preference = AudioPreference(), result = AudioResult.RESET)
    }

    override fun apply(pref: AudioPreference) = apply(pref, null)

    private fun apply(pref: AudioPreference, justRead: AudioPanelState?) {
        if (applying?.isActive == true || !state.value.canWrite) return
        attempted = true
        reading?.cancel()
        state.value = state.value.copy(result = AudioResult.APPLYING)
        applying = scope.launch {
            val before = justRead ?: read()
            if (!selected()) return@launch
            val failure = when {
                !before.canWrite || before.le -> AudioResult.UNAVAILABLE
                !AudioParameters.supports(before.choices, pref) -> AudioResult.UNSUPPORTED
                !canSubmit() -> AudioResult.BUSY
                else -> null
            }
            if (failure != null) {
                state.value = before.copy(result = failure)
                return@launch
            }
            val desired = before.copy(preference = pref)
            if (AudioParameters.matches(before.current, pref)) {
                AudioPreferenceStore.save(app, address, pref)
                state.value = desired.copy(result = AudioResult.APPLIED)
                return@launch
            }
            val previousBroadcast = passive
            // Use only the successful reader for this write. A timed-out request might still
            // have reached Android, so never replay it on the other channel.
            val reply = exchange(before.access, A2dpCodecAccess.request(pref))
            if (!selected()) return@launch
            if (reply?.getBoolean("submitted") != true) {
                val result = if (reply?.getBoolean("unsupported") == true) AudioResult.UNSUPPORTED else AudioResult.UNAVAILABLE
                state.value = read().copy(result = result)
                return@launch
            }
            AudioPreferenceStore.save(app, address, pref)
            state.value = desired.copy(result = AudioResult.APPLYING)
            // A2DP renegotiation is asynchronous. Poll a bounded number of times, never rewrite.
            for (wait in listOf(650L, 1500L)) {
                delay(wait)
                val after = read(ignore = previousBroadcast)
                if (!selected()) return@launch
                val result = negotiatedResult(after.current, pref)
                if (result == AudioResult.APPLIED || wait == 1500L) {
                    state.value = after.copy(result = result)
                    break
                }
            }
        }
    }
}
