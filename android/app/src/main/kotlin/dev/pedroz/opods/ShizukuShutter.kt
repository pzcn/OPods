package dev.pedroz.opods

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.view.KeyEvent
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/** Shizuku 13+ supplies the Context. Older servers still support the camera. */
class ShutterUserService @JvmOverloads constructor(private val context: Context? = null) : IShutterService.Stub() {
    override fun audioCodec(address: String, request: Bundle?, deadline: Long, lease: IAudioLease): Bundle? {
        if (Build.VERSION.SDK_INT < 33 || context == null) return null
        return ShizukuAudio.exchange(context, address, request, deadline, lease)
    }

    override fun syncBattery(address: String, levels: IntArray, details: Bundle, deadline: Long, lease: IAudioLease): Int {
        if (Build.VERSION.SDK_INT < 33 || context == null) return -3
        return ShizukuBattery.exchange(context, address, levels, BluetoothField.decode(details), deadline, lease)
    }

    override fun syncNativeControls(address: String, panelUri: String?, deadline: Long, lease: IAudioLease): Int {
        if (Build.VERSION.SDK_INT < 36 || context == null) return -3
        return ShizukuBattery.syncNativeControls(context, address, panelUri, deadline, lease)
    }

    override fun foregroundPackage(): String? {
        val process = try {
            ProcessBuilder("/system/bin/sh", "-c", FOCUS_QUERY).start()
        } catch (_: Exception) {
            return null
        }
        return try {
            if (!process.waitFor(FOCUS_TIMEOUT_MS, TimeUnit.MILLISECONDS) || process.exitValue() != 0) null
            else process.inputStream.bufferedReader().use { focusedPackage(it.readLines()) }
        } catch (_: Exception) {
            null
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    override fun pressCameraKey(): Boolean {
        val process = try {
            ProcessBuilder("/system/bin/input", "keyevent", KeyEvent.KEYCODE_CAMERA.toString()).start()
        } catch (_: Exception) {
            return false
        }
        return try {
            process.waitFor(3, TimeUnit.SECONDS) && process.exitValue() == 0
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    override fun destroy() { exitProcess(0) }
}

internal class ShizukuShutter(
    packageName: String,
    private val prompt: Boolean,
    private val changed: () -> Unit,
) : ShutterTransport {
    private val args = Shizuku.UserServiceArgs(ComponentName(packageName, ShutterUserService::class.java.name))
        // Preview builds can share a versionCode across AIDL revisions.
        .processNameSuffix("shutter").daemon(false).version(BuildConfig.VERSION_CODE * 10 + 4)
    private val connected = CompletableDeferred<Boolean>()
    private val permission = CompletableDeferred<Boolean>()
    private var binding = false
    @Volatile private var closed = false
    @Volatile private var service: IShutterService? = null
    private val audioWorker = Dispatchers.IO.limitedParallelism(1).asExecutor()
    private val dead = Shizuku.OnBinderDeadListener { disconnected() }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (closed) return
            service = IShutterService.Stub.asInterface(binder)
            connected.complete(binder.isBinderAlive)
        }

        override fun onServiceDisconnected(name: ComponentName) = disconnected()
    }

    private fun disconnected() {
        if (closed) return
        service = null
        permission.complete(false)
        connected.complete(false)
        changed()
    }

    private fun granted() = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    private suspend fun requestGrant(): Boolean {
        val code = nextCode.incrementAndGet()
        val listener = Shizuku.OnRequestPermissionResultListener { request, result ->
            if (request == code) permission.complete(result == PackageManager.PERMISSION_GRANTED)
        }
        Shizuku.addRequestPermissionResultListener(listener)
        return try {
            Shizuku.requestPermission(code)
            withTimeoutOrNull(45_000L) { permission.await() } == true
        } finally {
            Shizuku.removeRequestPermissionResultListener(listener)
        }
    }

    override suspend fun authorize(): AccessStatus {
        if (closed || !Shizuku.pingBinder() || Shizuku.getVersion() < 12) return AccessStatus.UNAVAILABLE
        Shizuku.addBinderDeadListener(dead)
        if (!granted() && (!prompt || !requestGrant())) {
            return if (Shizuku.pingBinder()) AccessStatus.DENIED else AccessStatus.UNAVAILABLE
        }
        if (closed || !Shizuku.pingBinder()) return AccessStatus.UNAVAILABLE
        binding = true
        Shizuku.bindUserService(args, connection)
        if (withTimeoutOrNull(8_000L) { connected.await() } != true) return AccessStatus.UNAVAILABLE
        return current()
    }

    override fun current(): AccessStatus = try {
        when {
            closed -> AccessStatus.INACTIVE
            service?.asBinder()?.isBinderAlive != true || !Shizuku.pingBinder() -> AccessStatus.UNAVAILABLE
            !granted() -> AccessStatus.DENIED
            else -> AccessStatus.READY
        }
    } catch (_: Exception) {
        AccessStatus.UNAVAILABLE
    }

    suspend fun audioCodec(address: String, request: Bundle?, canSubmit: () -> Boolean = { true }): Bundle? {
        return bluetoothCall<Bundle?>(address, null, { request != null && canSubmit() }) { remote, mac, deadline, lease ->
            remote.audioCodec(mac, request, deadline, lease)
        }
    }

    suspend fun syncBattery(
        address: String, levels: IntArray, details: Map<BluetoothField, String> = emptyMap(), canSubmit: () -> Boolean,
    ): Int {
        if (Build.VERSION.SDK_INT < 33) return -3
        val sample = levels.copyOf()
        if (!ShizukuBattery.valid(sample)) return -1
        return bluetoothCall(address, -3, canSubmit) { remote, mac, deadline, lease ->
            if (!lease.valid(true)) -1 else remote.syncBattery(mac, sample, details.encodeDetails(), deadline, lease)
        } ?: -1
    }

    suspend fun syncNativeControls(address: String, panelUri: String?, canSubmit: () -> Boolean): Int {
        if (panelUri != null && !BluetoothPanel.owns(panelUri)) return -1
        return bluetoothCall(address, -3, canSubmit) { remote, mac, deadline, lease ->
            if (!lease.valid(true)) -1 else remote.syncNativeControls(mac, panelUri, deadline, lease)
        } ?: -1
    }

    private suspend fun <T> bluetoothCall(
        address: String, unsupported: T, canSubmit: () -> Boolean,
        exchange: (IShutterService, String, Long, IAudioLease) -> T,
    ): T? {
        if (Build.VERSION.SDK_INT < 33) return unsupported
        val active = service ?: return null
        val mac = ShizukuAudio.target(address) ?: return null
        val deadline = SystemClock.elapsedRealtime() + ShizukuAudio.TIMEOUT_MS
        // A blocked Binder transaction cannot be interrupted. Let cancellation
        // revoke this operation even if the remote side is still binding A2DP.
        return withTimeoutOrNull(ShizukuAudio.TIMEOUT_MS) {
            suspendCancellableCoroutine<T?> { continuation ->
                val lease = object : IAudioLease.Stub() {
                    override fun valid(submitting: Boolean): Boolean =
                        continuation.isActive && service === active && current() == AccessStatus.READY &&
                            (!submitting || canSubmit()) &&
                            SystemClock.elapsedRealtime() < deadline && continuation.isActive
                }
                audioWorker.execute {
                    val reply = try {
                        when {
                            !lease.valid(false) -> null
                            Shizuku.getVersion() < 13 -> unsupported
                            else -> exchange(active, mac, deadline, lease).takeIf { lease.valid(false) }
                        }
                    } catch (_: Exception) {
                        null
                    } catch (_: LinkageError) {
                        null
                    }
                    continuation.resume(reply)
                }
            }
        }
    }

    override suspend fun foregroundPackage(): String? {
        val active = service ?: return null
        if (current() != AccessStatus.READY) return null
        val focused = try {
            withContext(Dispatchers.IO) { active.foregroundPackage() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return focused?.takeIf { service === active && current() == AccessStatus.READY }
    }

    override suspend fun send(): ShutterResult {
        val active = service ?: return ShutterResult.UNAVAILABLE
        if (current() != AccessStatus.READY) return ShutterResult.UNAVAILABLE
        return withContext(Dispatchers.IO) {
            try {
                if (active.pressCameraKey()) ShutterResult.SENT else ShutterResult.FAILED
            } catch (_: android.os.RemoteException) {
                ShutterResult.UNAVAILABLE
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        service = null
        Shizuku.removeBinderDeadListener(dead)
        if (binding) {
            // Detach local callbacks as well as stopping the remote process.
            try {
                Shizuku.unbindUserService(args, connection, false)
                Shizuku.unbindUserService(args, connection, true)
            } catch (_: RuntimeException) {
                // The server may already be gone or permission may have been revoked.
            }
        }
    }

    private companion object {
        val nextCode = AtomicInteger()
    }
}
