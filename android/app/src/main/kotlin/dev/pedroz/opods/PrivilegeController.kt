package dev.pedroz.opods

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class PrivilegeMethod { SHIZUKU, ROOT }
internal enum class AccessStatus { INACTIVE, READY, UNAVAILABLE, DENIED, FAILED }
internal enum class ShutterResult { SENT, UNAVAILABLE, FAILED, LOCKED }
internal enum class PrivilegeAction {
    SELECT_SHIZUKU, SELECT_ROOT, AUTHORIZE, DISCONNECT, REFRESH, TOGGLE_BATTERY, TOGGLE_NATIVE_CONTROLS,
}

internal data class PrivilegeState(
    val method: PrivilegeMethod = PrivilegeMethod.SHIZUKU,
    val status: AccessStatus = AccessStatus.INACTIVE,
    val busy: Boolean = false,
    val batterySync: Boolean = false,
    val batteryStatus: BatterySyncStatus = if (batterySync) BatterySyncStatus.NEEDS_SHIZUKU else BatterySyncStatus.OFF,
    val batteryReadback: List<Int?> = emptyList(),
    val bluetoothReadback: Map<BluetoothField, String> = emptyMap(),
    val nativeControls: Boolean = false,
    val nativeControlStatus: NativeControlStatus = if (nativeControls) NativeControlStatus.NEEDS_SHIZUKU
        else NativeControlStatus.OFF,
)

internal interface ShutterTransport : AutoCloseable {
    suspend fun authorize(): AccessStatus
    fun current(): AccessStatus
    suspend fun foregroundPackage(): String? = null
    suspend fun send(): ShutterResult
}

// Main-thread owners are the settings ViewModel and the connected-device
// service. Leaving the activity to use the camera must not drop its grant.
internal object PrivilegeSession {
    private var shared: PrivilegeController? = null
    private var owners = 0

    fun nativeControlsRegistered(address: String, session: Long) =
        shared?.nativeControlsRegistered(address, session) == true

    fun acquire(context: Context): PrivilegeController {
        owners++
        return shared ?: PrivilegeController(
            context.applicationContext, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        ).also { shared = it }
    }

    fun release(controller: PrivilegeController) {
        if (controller !== shared) return
        if (--owners == 0) {
            shared = null
            controller.close()
        }
    }
}

internal class PrivilegeController(
    context: Context,
    private val scope: CoroutineScope,
    private val open: (PrivilegeMethod, Boolean, () -> Unit) -> ShutterTransport = { method, prompt, changed ->
        when (method) {
            PrivilegeMethod.SHIZUKU -> ShizukuShutter(context.packageName, prompt, changed)
            PrivilegeMethod.ROOT -> RootShutter()
        }
    },
    private val screenUnlocked: () -> Boolean = {
        context.getSystemService(PowerManager::class.java).isInteractive &&
            !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
    },
    private val readBattery: () -> SystemBatteryReport? = { Live.service?.systemBatteryReport() },
    writeBattery: suspend (ShutterTransport, String, IntArray, Map<BluetoothField, String>, () -> Boolean) -> Int = { channel, address, levels, details, valid ->
        (channel as? ShizukuShutter)?.syncBattery(address, levels, details, valid) ?: -3
    },
    loadIcons: suspend (String) -> Map<BluetoothField, String> = { key ->
        withContext(Dispatchers.IO) {
            buildMap {
                for (field in BluetoothField.icons) {
                    BluetoothArtwork.prepare(context, key, requireNotNull(field.icon))?.let { put(field, it) }
                }
            }
        }
    },
    writeNative: suspend (ShutterTransport, String, String?, () -> Boolean) -> Int = { channel, address, uri, valid ->
        (channel as? ShizukuShutter)?.syncNativeControls(address, uri, valid) ?: -3
    },
    private val nativeSupported: () -> Boolean = { NativePanelConfig.supported() },
) : AutoCloseable {
    // Separate from device and backup preferences. Never persist a live grant.
    private val application = context.applicationContext
    private val prefs = context.getSharedPreferences("privileges", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(PrivilegeState(
        method = if (prefs.getBoolean("root", false)) PrivilegeMethod.ROOT else PrivilegeMethod.SHIZUKU,
        batterySync = prefs.getBoolean("batterySync", false),
        nativeControls = prefs.getBoolean("batterySync", false) && prefs.getBoolean("nativeControls", false),
    ))
    val state = mutable.asStateFlow()
    private var transport: ShutterTransport? = null
    private var pending: Job? = null
    private var closed = false
    private fun selected(address: String) = application.btGranted() &&
        address.equals(DeviceStore.selectedAddress(application), true)

    private val controls = NativeControlSync(scope, prefs, ::selected, writeNative) { status ->
        if (mutable.value.nativeControlStatus != status) {
            mutable.value = mutable.value.copy(nativeControlStatus = status)
            BluetoothPanel.notifyNativeChange()
        }
    }
    private val battery = SystemBatterySync(scope, readBattery, ::selected, writeBattery, loadIcons) { status, levels, details ->
        val current = mutable.value
        if (current.batteryStatus != status || current.batteryReadback != levels || current.bluetoothReadback != details) {
            mutable.value = current.copy(batteryStatus = status, batteryReadback = levels, bluetoothReadback = details)
            if (status != BatterySyncStatus.SYNCING) {
                BluetoothPanel.publish(application, details[BluetoothField.SETTINGS])
                updateNative()
            }
        }
    }

    init {
        updateNative()
    }

    fun nativeControlsRegistered(address: String, session: Long) =
        !closed && state.value.nativeControls && controls.registered(address, session)

    private fun updateNative(retry: Boolean = false) {
        val s = state.value
        val channel = transport?.takeIf { !closed && s.method == PrivilegeMethod.SHIZUKU &&
            s.status == AccessStatus.READY && !s.busy }
        // A key-16 readback is scoped to this connection. Re-read it before
        // registering key 25. Neither battery data nor a cached MAC is sufficient.
        val uri = s.bluetoothReadback[BluetoothField.SETTINGS]
        val target = if (s.nativeControls && channel != null && nativeSupported() && uri != null) {
            readBattery()?.takeIf {
                it.session != 0L && selected(it.address) && it.details[BluetoothField.SETTINGS] == uri &&
                    BluetoothPanel.uri(application, it.address) == uri
            }?.let { NativeControlSync.Target(it.address, it.session, uri) }
        } else null
        controls.update(s.nativeControls, channel, target, retry)
    }

    fun updateBattery(detached: Boolean = false) {
        if (closed) return
        val s = state.value
        val channel = transport
        when {
            !s.batterySync -> battery.stop(BatterySyncStatus.OFF)
            Build.VERSION.SDK_INT < 33 -> battery.stop(BatterySyncStatus.UNSUPPORTED)
            s.method != PrivilegeMethod.SHIZUKU || s.status != AccessStatus.READY || s.busy || channel == null ->
                battery.stop(BatterySyncStatus.NEEDS_SHIZUKU)
            detached -> battery.stop(BatterySyncStatus.WAITING)
            else -> {
                battery.update(channel)
                // Changing a control need not change the battery report.
                val uri = state.value.bluetoothReadback[BluetoothField.SETTINGS]
                if (uri != null) BluetoothPanel.publish(application, uri)
            }
        }
    }

    fun setNativeControls(enabled: Boolean) {
        val s = state.value
        if (closed || s.nativeControls == enabled || enabled && (!s.batterySync || !nativeSupported())) return
        prefs.edit { putBoolean("nativeControls", enabled) }
        mutable.value = s.copy(nativeControls = enabled)
        updateNative()
    }

    fun perform(action: PrivilegeAction) {
        if (closed) return
        val s = state.value
        when (action) {
            PrivilegeAction.TOGGLE_NATIVE_CONTROLS -> setNativeControls(!s.nativeControls)
            PrivilegeAction.TOGGLE_BATTERY -> {
                if (Build.VERSION.SDK_INT < 33 && !s.batterySync) return
                prefs.edit {
                    putBoolean("batterySync", !s.batterySync)
                    if (s.batterySync) remove("nativeControls")
                }
                mutable.value = s.copy(batterySync = !s.batterySync, nativeControls = false)
                updateBattery()
                updateNative()
            }
            PrivilegeAction.SELECT_SHIZUKU, PrivilegeAction.SELECT_ROOT -> {
                val root = action == PrivilegeAction.SELECT_ROOT
                val method = if (root) PrivilegeMethod.ROOT else PrivilegeMethod.SHIZUKU
                if (method == s.method) return
                disconnect()
                prefs.edit { putBoolean("root", root) }
                mutable.value = state.value.copy(method = method)
            }
            PrivilegeAction.AUTHORIZE -> if (!s.busy && s.status != AccessStatus.READY) connect(prompt = true)
            PrivilegeAction.DISCONNECT -> disconnect()
            PrivilegeAction.REFRESH -> {
                if (s.busy) return
                if (s.status == AccessStatus.READY) {
                    if (transport?.current() != AccessStatus.READY) lostAccess()
                    else updateNative(retry = true)
                } else if (s.method == PrivilegeMethod.SHIZUKU && prefs.getBoolean("resumeShizuku", false)) {
                    // A previously granted Shizuku session may rebind silently. Never open su here.
                    connect(prompt = false)
                }
            }
        }
    }

    private fun connect(prompt: Boolean) {
        release()
        val method = state.value.method
        val channel = open(method, prompt) { perform(PrivilegeAction.REFRESH) }
        transport = channel
        mutable.value = state.value.copy(busy = true)
        pending = scope.launch {
            val status = try {
                channel.authorize()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AccessStatus.FAILED
            }
            if (transport !== channel) return@launch
            if (status == AccessStatus.READY && method == PrivilegeMethod.SHIZUKU) {
                prefs.edit { putBoolean("resumeShizuku", true) }
            }
            if (status != AccessStatus.READY) {
                transport = null
                channel.close()
            }
            mutable.value = state.value.copy(status = status, busy = false)
            updateBattery()
            updateNative()
        }
    }

    // Use an existing Shizuku session only. A missing audio API must not
    // disable the camera or trigger another grant request.
    suspend fun audioCodec(address: String, request: Bundle? = null, canSubmit: () -> Boolean = { true }): Bundle? {
        val channel = transport as? ShizukuShutter ?: return null
        val s = state.value
        if (s.method != PrivilegeMethod.SHIZUKU || s.status != AccessStatus.READY || s.busy) return null
        val reply = channel.audioCodec(address, request, canSubmit)
        if (transport !== channel) return null
        if (channel.current() != AccessStatus.READY) {
            lostAccess()
            return null
        }
        return reply
    }

    suspend fun foregroundCamera(packages: Set<String>): Boolean {
        if (packages.isEmpty()) return false
        return foregroundApp()?.let { it in packages } == true
    }

    suspend fun foregroundApp(): String? {
        val channel = transport ?: return null
        if (state.value.status != AccessStatus.READY || !screenUnlocked()) return null
        val focused = try {
            channel.foregroundPackage()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (transport !== channel) return null
        if (channel.current() != AccessStatus.READY) {
            lostAccess()
            return null
        }
        return focused?.takeIf { screenUnlocked() }
    }

    // Only an explicit action may send a key. Recheck the same session before dispatch.
    suspend fun pressShutter(): ShutterResult {
        val channel = transport ?: return ShutterResult.UNAVAILABLE
        if (state.value.status != AccessStatus.READY) return ShutterResult.UNAVAILABLE
        val result = try {
            when {
                channel.current() != AccessStatus.READY -> ShutterResult.UNAVAILABLE
                !screenUnlocked() -> ShutterResult.LOCKED
                else -> channel.send()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ShutterResult.FAILED
        }
        if (transport === channel && (result == ShutterResult.UNAVAILABLE || channel.current() != AccessStatus.READY)) {
            lostAccess()
        }
        return result
    }

    private fun lostAccess() {
        release()
        mutable.value = state.value.copy(status = AccessStatus.UNAVAILABLE)
    }

    private fun disconnect() {
        release()
        prefs.edit { remove("resumeShizuku") }
        mutable.value = state.value.copy(status = AccessStatus.INACTIVE, busy = false)
    }

    private fun release() {
        val old = transport
        transport = null
        BluetoothPanel.publish(application, null)
        battery.stop(if (state.value.batterySync) BatterySyncStatus.NEEDS_SHIZUKU else BatterySyncStatus.OFF)
        updateNative()
        pending?.cancel()
        pending = null
        old?.close()
    }

    override fun close() {
        closed = true
        release()
    }
}
