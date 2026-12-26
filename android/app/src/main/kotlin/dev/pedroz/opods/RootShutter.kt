package dev.pedroz.opods

import com.topjohnwu.superuser.NoShellException
import com.topjohnwu.superuser.Shell
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** One activation owns one shell. Never let a key press open or replace it. */
internal class RootShutter(
    private val requestShell: () -> Shell = {
        // Explicit commands disable libsu's fallback to an unprivileged sh.
        Shell.Builder.create().setCommands("su").setTimeout(20).build()
    },
) : ShutterTransport {
    private var requested = false
    @Volatile private var closed = false
    private var shell: Shell? = null

    override suspend fun authorize(): AccessStatus {
        synchronized(this) {
            if (requested || closed) return current()
            requested = true
        }
        var candidate: Shell? = null
        try {
            // Keep the handle reachable even if cancellation wins the dispatch back to the UI.
            runInterruptible(Dispatchers.IO) {
                if (!closed) candidate = requestShell()
            }
            val opened = candidate ?: return AccessStatus.INACTIVE
            synchronized(this) {
                if (closed) return AccessStatus.INACTIVE
                if (!opened.isRoot) return AccessStatus.DENIED
                if (!opened.isAlive) return AccessStatus.UNAVAILABLE
                shell = opened
                candidate = null
                return AccessStatus.READY
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: NoShellException) {
            return AccessStatus.UNAVAILABLE
        } catch (_: SecurityException) {
            return AccessStatus.DENIED
        } catch (_: Exception) {
            return AccessStatus.FAILED
        } finally {
            candidate?.release()
        }
    }

    @Synchronized
    override fun current(): AccessStatus {
        val active = shell ?: return AccessStatus.INACTIVE
        return if (active.isRoot && active.isAlive) AccessStatus.READY else AccessStatus.UNAVAILABLE
    }

    override suspend fun foregroundPackage(): String? {
        try {
            return runInterruptible(Dispatchers.IO) {
                val pending = synchronized(this) {
                    val active = shell?.takeIf { it.isRoot && it.isAlive }
                        ?: return@runInterruptible null
                    active.newJob().add(FOCUS_QUERY).to(ArrayList<String>()).enqueue()
                }
                val result = pending.get(FOCUS_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                if (result.isSuccess && current() == AccessStatus.READY) focusedPackage(result.out) else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
    }

    override suspend fun send(): ShutterResult {
        try {
            return runInterruptible(Dispatchers.IO) {
                val result = synchronized(this) {
                    val active = shell?.takeIf { it.isRoot && it.isAlive }
                        ?: return@runInterruptible ShutterResult.UNAVAILABLE
                    active.newJob().add("/system/bin/input keyevent 27").enqueue()
                }
                if (result.get(3, TimeUnit.SECONDS).isSuccess) ShutterResult.SENT else ShutterResult.FAILED
            }
        } catch (e: CancellationException) {
            close()
            throw e
        } catch (_: Exception) {
            // A timeout has an unknown outcome. Discard the shell and never retry the key.
            close()
            return ShutterResult.FAILED
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        shell?.release()
        shell = null
    }

    private fun Shell.release() {
        Shell.EXECUTOR.execute {
            try {
                this.close()
            } catch (_: java.io.IOException) {
                // The shell process may already have died.
            }
        }
    }
}
