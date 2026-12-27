package dev.pedroz.opods

import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.json.JSONObject

internal enum class BatterySyncStatus {
    OFF, NEEDS_SHIZUKU, WAITING, SYNCING, SYNCED, PARTIAL, DENIED, UNSUPPORTED, FAILED,
}

/** Immutable copy of the three live readings. Unknown parts must not overwrite system metadata. */
internal data class SystemBatteryReport(
    val session: Long, val address: String, val left: Int, val right: Int, val case: Int,
    val details: Map<BluetoothField, String> = emptyMap(),
    val artworkKey: String? = null, val artworkRevision: Int = 0,
) {
    companion object {
        fun from(session: Long, address: String?, snapshot: JSONObject): SystemBatteryReport? {
            if (Build.VERSION.SDK_INT < 33 || session == 0L || address == null ||
                !snapshot.optBoolean("ready") || !snapshot.optBoolean("verified")) return null
            val mac = ShizukuAudio.target(address) ?: return null
            val parts = snapshot.optJSONArray("parts") ?: return null
            fun level(i: Int) = parts.optJSONObject(i)?.optInt("percent", -1)?.takeIf { it in 1..100 } ?: -1
            val report = SystemBatteryReport(session, mac, level(0), level(1), level(2),
                BluetoothField.from(snapshot), NotificationArtwork.key(snapshot))
            return report.takeIf { it.left > 0 || it.right > 0 || it.case > 0 }
        }
    }
}

/** Main-thread coordinator. A cancellable lease protects an in-flight Binder request. */
internal class SystemBatterySync(
    private val scope: CoroutineScope,
    private val read: () -> SystemBatteryReport?,
    private val selected: (String) -> Boolean,
    private val write: suspend (ShutterTransport, String, IntArray, Map<BluetoothField, String>, () -> Boolean) -> Int,
    private val loadIcons: suspend (String) -> Map<BluetoothField, String>,
    private val status: (BatterySyncStatus, List<Int?>, Map<BluetoothField, String>) -> Unit,
) {
    private var previous: SystemBatteryReport? = null
    private var pending: Job? = null
    private var cachedArt: Pair<String, Int>? = null
    private var icons: Map<BluetoothField, String> = emptyMap()

    fun stop(reason: BatterySyncStatus) {
        pending?.cancel()
        pending = null
        previous = null
        cachedArt = null
        icons = emptyMap()
        status(reason, emptyList(), emptyMap())
    }

    fun update(channel: ShutterTransport) {
        val next = read() ?: return stop(BatterySyncStatus.WAITING)
        if (!selected(next.address)) return stop(BatterySyncStatus.WAITING)
        val old = previous
        if (old == next) return
        pending?.cancel()
        previous = next
        status(BatterySyncStatus.SYNCING, emptyList(), emptyMap())
        pending = scope.launch {
            // Send the first snapshot immediately. Coalesce bursts as a case opens or closes.
            if (old?.session == next.session && old.address == next.address) delay(250)
            val lease = coroutineContext.job
            val levels = intArrayOf(next.left, next.right, next.case)
            val confirmed = arrayOfNulls<Int>(3)
            val details = next.details.toMutableMap()
            next.artworkKey?.let { key ->
                val requested = key to next.artworkRevision
                if (requested != cachedArt) {
                    val prepared = loadIcons(key)
                    if (!isActive) return@launch
                    icons = prepared
                    cachedArt = requested
                }
                details.putAll(icons)
            }
            val verified = mutableMapOf<BluetoothField, String>()
            fun finish(result: BatterySyncStatus) = status(result, confirmed.toList(), verified.toMap())
            repeat(2) { attempt ->
                if (attempt > 0) delay(1_500)
                if (!isActive) return@launch
                if (read() != next || !selected(next.address)) return@launch stop(BatterySyncStatus.WAITING)
                val reply = try {
                    if (channel.current() != AccessStatus.READY) -1
                    else write(channel, next.address, levels.copyOf(), details - verified.keys) {
                        // Runs on a Binder thread. Never read Live or a mutable JSONObject here.
                        lease.isActive && selected(next.address)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    0
                }
                if (!isActive) return@launch
                if (read() != next || !selected(next.address)) return@launch stop(BatterySyncStatus.WAITING)
                if (reply < 0) {
                    if (confirmed.any { it != null } && reply == -2) {
                        return@launch finish(BatterySyncStatus.PARTIAL)
                    }
                    status(when (reply) {
                        -1 -> BatterySyncStatus.NEEDS_SHIZUKU
                        -2 -> BatterySyncStatus.DENIED
                        -3 -> BatterySyncStatus.UNSUPPORTED
                        else -> BatterySyncStatus.FAILED
                    }, emptyList(), emptyMap())
                    return@launch
                }
                // The remote service has already checked the readback. Only retry missing parts.
                for (i in levels.indices) if (levels[i] > 0 && reply and (1 shl i) != 0) {
                    confirmed[i] = levels[i]
                    levels[i] = -1
                }
                for ((field, value) in details) if (reply and field.bit != 0) verified[field] = value
                if (levels.all { it < 0 }) return@launch finish(BatterySyncStatus.SYNCED)
            }
            if (confirmed.any { it != null }) finish(BatterySyncStatus.PARTIAL)
            else status(BatterySyncStatus.FAILED, emptyList(), emptyMap())
        }
    }
}
