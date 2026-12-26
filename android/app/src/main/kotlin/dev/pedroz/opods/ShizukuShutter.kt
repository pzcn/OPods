package dev.pedroz.opods

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.view.KeyEvent
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/** Created by Shizuku in its own non-daemon process. The binder accepts no command or key parameters. */
class ShutterUserService : IShutterService.Stub() {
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
        .processNameSuffix("shutter").daemon(false).version(BuildConfig.VERSION_CODE)
    private val connected = CompletableDeferred<Boolean>()
    private val permission = CompletableDeferred<Boolean>()
    private var binding = false
    private var closed = false
    private var service: IShutterService? = null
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
