package dev.pedroz.opods

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

internal enum class NativeControlStatus {
    OFF, NEEDS_SHIZUKU, WAITING, SYNCING, REGISTERED, CONFLICT, FAILED, REMOVING, PENDING_REMOVAL,
}

/** Only a registration confirmed during this connection can serve Settings. The
 * persisted addresses are solely a cleanup journal, never proof of a live grant. */
internal class NativeControlSync(
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val selected: (String) -> Boolean,
    private val write: suspend (ShutterTransport, String, String?, () -> Boolean) -> Int,
    private val changed: (NativeControlStatus) -> Unit,
) {
    data class Target(val address: String, val session: Long, val uri: String)
    private data class Request(val enabled: Boolean, val channel: ShutterTransport?, val target: Target?)

    private var registered: Target? = null
    private var job: Job? = null
    private var requested: Request? = null
    private var status = NativeControlStatus.OFF
    private val journal = prefs.getStringSet(ADDRESSES, emptySet()).orEmpty().toMutableSet()

    fun registered(address: String, session: Long): Boolean =
        registered?.let { it.session == session && it.address.equals(address, true) } == true

    private fun record(address: String, add: Boolean) {
        val dirty = if (add) journal.add(address) else journal.remove(address)
        if (dirty) prefs.edit { putStringSet(ADDRESSES, journal.toSet()) }
    }

    private fun report(next: NativeControlStatus) {
        status = next
        changed(next)
    }

    fun update(enabled: Boolean, transport: ShutterTransport?, target: Target?, retry: Boolean = false) {
        val next = if (enabled) target else null
        val request = Request(enabled, transport, next)
        if (request == requested && !(retry && status in RETRYABLE)) return
        val removing = !enabled && journal.isNotEmpty()
        job?.cancel()
        registered = null
        requested = request
        if (!enabled && !removing) return report(NativeControlStatus.OFF)
        if (transport == null) return report(if (removing) NativeControlStatus.PENDING_REMOVAL
            else NativeControlStatus.NEEDS_SHIZUKU)
        if (!removing && next == null) return report(NativeControlStatus.WAITING)
        report(if (removing) NativeControlStatus.REMOVING else NativeControlStatus.SYNCING)
        job = scope.launch {
            val lease = coroutineContext.job
            suspend fun exchange(address: String, uri: String?) = try {
                write(transport, address, uri) {
                    // Invoked by a Binder thread. Only a registration needs a live selection.
                    lease.isActive && (uri == null || selected(address))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                -1
            }
            if (next == null) {
                for (address in journal.toList()) {
                    val result = exchange(address, null)
                    if (!isActive) return@launch
                    if (result == 1) record(address, false)
                }
                report(if (journal.isEmpty()) NativeControlStatus.OFF else NativeControlStatus.PENDING_REMOVAL)
            } else {
                // The write can succeed even if its Binder reply is lost or cancelled.
                record(next.address, true)
                val result = exchange(next.address, next.uri)
                if (!isActive) return@launch
                when {
                    result == 0 -> {
                        record(next.address, false)
                        report(NativeControlStatus.CONFLICT)
                    }
                    result == 1 && selected(next.address) -> {
                        registered = next
                        report(NativeControlStatus.REGISTERED)
                    }
                    else -> report(NativeControlStatus.FAILED)
                }
            }
        }
    }

    private companion object {
        const val ADDRESSES = "nativeControlAddresses"
        val RETRYABLE = setOf(NativeControlStatus.FAILED, NativeControlStatus.CONFLICT,
            NativeControlStatus.PENDING_REMOVAL)
    }
}
