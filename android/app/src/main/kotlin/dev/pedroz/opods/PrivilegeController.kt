package dev.pedroz.opods

import android.app.KeyguardManager
import android.content.Context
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

internal enum class PrivilegeMethod { SHIZUKU, ROOT }
internal enum class AccessStatus { INACTIVE, READY, UNAVAILABLE, DENIED, FAILED }
internal enum class ShutterResult { SENT, UNAVAILABLE, FAILED, LOCKED }
internal enum class PrivilegeAction {
    SELECT_SHIZUKU, SELECT_ROOT, AUTHORIZE, DISCONNECT, REFRESH,
}

internal data class PrivilegeState(
    val method: PrivilegeMethod = PrivilegeMethod.SHIZUKU,
    val status: AccessStatus = AccessStatus.INACTIVE,
    val busy: Boolean = false,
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
) : AutoCloseable {
    // Separate from device and backup preferences. Never persist a live grant.
    private val prefs = context.getSharedPreferences("privileges", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(PrivilegeState(
        method = if (prefs.getBoolean("root", false)) PrivilegeMethod.ROOT else PrivilegeMethod.SHIZUKU,
    ))
    val state = mutable.asStateFlow()
    private var transport: ShutterTransport? = null
    private var pending: Job? = null
    private var closed = false

    fun perform(action: PrivilegeAction) {
        if (closed) return
        val s = state.value
        when (action) {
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
        mutable.value = PrivilegeState(method = state.value.method)
    }

    private fun release() {
        pending?.cancel()
        pending = null
        val old = transport
        transport = null
        old?.close()
    }

    override fun close() {
        closed = true
        release()
    }
}
