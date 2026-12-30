package dev.pedroz.opods

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

internal fun listeningVolumePct(current: Int, max: Int, muted: Boolean): Int {
    if (muted || current <= 0 || max <= 0) return 0
    return (current * 100.0 / max).roundToInt().coerceIn(1, 100)
}

// Keep the same order as the listening chart and its three colors.
internal enum class ListeningVolumeBand(val range: IntRange, val column: String) {
    LOW(1..20, "safe_secs"),
    MODERATE(21..50, "moderate_secs"),
    HIGH(51..100, "loud_secs");

    companion object {
        fun fromPercent(pct: Int): ListeningVolumeBand? = entries.firstOrNull { pct in it.range }
    }
}

// Match the local hour used by the chart, including half-hour time zones.
internal fun listeningHours(startSec: Long, endSec: Long, zone: ZoneId, add: (Long, Int) -> Unit) {
    var cursor = startSec
    while (cursor < endSec) {
        val local = Instant.ofEpochSecond(cursor).atZone(zone)
        val hour = cursor - local.minute * 60L - local.second
        val next = minOf(endSec, hour + 3600L)
        add(hour, (next - cursor).toInt())
        cursor = next
    }
}

// Keep the duration independent of wall clock adjustments and delayed handler ticks.
internal class ListeningTimeline {
    private var since: Long? = null

    fun advance(elapsed: Long, wall: Long, pct: Int, record: (Long, Long, Int) -> Unit) {
        val previous = since
        since = elapsed
        if (previous == null || elapsed <= previous || pct <= 0) return
        val start = wall - (elapsed - previous)
        if (start / 1000L < wall / 1000L) record(start, wall, pct)
    }
}

/** Local on-device listening duration & volume exposure history per headset. */
internal object ListeningHealthLog {
    const val RETENTION_SECS = 30L * 24 * 60 * 60
    const val MIN_VALID_UTC = 1_577_836_800L // 2020-01-01T00:00:00Z
    private val main = Handler(Looper.getMainLooper())
    internal val database = HealthDatabase(::Store)

    private class Store(context: Context) : SQLiteOpenHelper(context, "listening_health.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE buckets(" +
                    "device TEXT NOT NULL, utc INTEGER NOT NULL, " +
                    "safe_secs INTEGER NOT NULL, moderate_secs INTEGER NOT NULL, " +
                    "loud_secs INTEGER NOT NULL, peak_pct INTEGER NOT NULL, " +
                    "sum_pct_secs INTEGER NOT NULL, " +
                    "PRIMARY KEY(device, utc))",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private fun submit(context: Context, onError: (() -> Unit)? = null, action: (SQLiteDatabase) -> Unit) {
        val app = context.applicationContext
        HealthBackup.enqueue {
            try {
                action(database(app))
            } catch (e: Exception) {
                Log.w("OPods", "Listening health history unavailable", e)
                if (onError != null) main.post { onError() }
            }
        }
    }

    fun recordSegment(
        context: Context,
        address: String,
        startMs: Long,
        endMs: Long,
        volumePct: Int,
    ) {
        if (endMs <= startMs) return
        val column = ListeningVolumeBand.fromPercent(volumePct)?.column ?: return
        val zone = ZoneId.systemDefault()
        val device = address.uppercase()
        val startSec = startMs / 1000L
        val endSec = endMs / 1000L
        if (endSec <= startSec || startSec < MIN_VALID_UTC) return

        submit(context) { db ->
            val cutoff = (System.currentTimeMillis() / 1000L) - RETENTION_SECS
            db.beginTransaction()
            try {
                // INSERT ... ON CONFLICT DO UPDATE is unavailable on older Android releases.
                listeningHours(maxOf(startSec, cutoff), endSec, zone) { hour, secs ->
                    db.execSQL(
                        "INSERT OR IGNORE INTO buckets(device, utc, safe_secs, moderate_secs, loud_secs, peak_pct, sum_pct_secs) " +
                            "VALUES(?,?,0,0,0,0,0)",
                        arrayOf<Any>(device, hour),
                    )
                    // Bound the combined duration and its weighted sum together on clock rollback.
                    val accepted = "MIN(?, 3600 - safe_secs - moderate_secs - loud_secs)"
                    db.execSQL(
                        "UPDATE buckets SET $column = $column + $accepted, " +
                            "peak_pct = MAX(peak_pct, ?), sum_pct_secs = sum_pct_secs + ? * $accepted " +
                            "WHERE device=? AND utc=? AND safe_secs + moderate_secs + loud_secs < 3600",
                        arrayOf<Any>(secs, volumePct, volumePct, secs, device, hour),
                    )
                }
                db.execSQL("DELETE FROM buckets WHERE utc < ?", arrayOf<Any>(cutoff))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            main.post { Live.bumpListeningRevision() }
        }
    }

    fun history(context: Context, address: String, done: (HealthHistory?) -> Unit) =
        history(context, address, 0L, done)

    fun history(context: Context, address: String, sinceMillis: Long, done: (HealthHistory?) -> Unit) {
        val device = address.uppercase()
        submit(context, { done(null) }) { db ->
            val cutoff = maxOf(sinceMillis / 1000L, System.currentTimeMillis() / 1000L - RETENTION_SECS)
            val buckets = mutableListOf<JSONObject>()
            db.rawQuery(
                "SELECT utc, safe_secs, moderate_secs, loud_secs, peak_pct, sum_pct_secs " +
                    "FROM buckets WHERE device=? AND utc>=? ORDER BY utc ASC",
                arrayOf(device, cutoff.toString()),
            ).use { c ->
                while (c.moveToNext()) {
                    buckets.add(
                        JSONObject()
                            .put("utc", c.getLong(0))
                            .put("safe", c.getInt(1))
                            .put("moderate", c.getInt(2))
                            .put("loud", c.getInt(3))
                            .put("peakPct", c.getInt(4))
                            .put("sumPctSecs", c.getLong(5)),
                    )
                }
            }
            val out = HealthHistory(buckets = buckets)
            main.post { done(out) }
        }
    }

    fun clear(context: Context, address: String, done: (Boolean) -> Unit) {
        val device = address.uppercase()
        submit(context, { done(false) }) { db ->
            db.delete("buckets", "device=?", arrayOf(device))
            main.post {
                Live.bumpListeningRevision()
                done(true)
            }
        }
    }

    fun remove(context: Context, address: String) = submit(context) { db ->
        db.delete("buckets", "device=?", arrayOf(address.uppercase()))
        main.post { Live.bumpListeningRevision() }
    }
}

/**
 * Tracks active playback/call duration and stream volume for the connected headset.
 * Runs exclusively on the main looper with zero background wakeups while idle.
 */
internal class ListeningHealthTracker(
    context: Context,
    private val address: String,
    private val onLiveChanged: (JSONObject) -> Unit,
) {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var started = false
    private var receiverRegistered = false

    private var mode = "idle"
    private val timeline = ListeningTimeline()
    private var lastPct = 0

    private val tick = object : Runnable {
        override fun run() {
            if (!started) return
            // Some systems omit the volume broadcast, including when unmuting.
            onSample(mode, force = true)
        }
    }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!started) return
            if (mode != "idle") onSample(mode)
        }
    }

    fun start(initialMode: String) {
        if (started) return
        started = true
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(volumeReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                app.registerReceiver(volumeReceiver, filter)
            }
            receiverRegistered = true
        }
        onSample(initialMode)
    }

    fun onStateChanged(newMode: String) {
        if (!started) return
        onSample(newMode)
    }

    private fun isAudible(): Boolean = (mode == "playing" || mode == "call") && lastPct > 0

    private fun readVolumePct(forMode: String): Int {
        val am = audio ?: return 0
        val stream = if (forMode == "call") AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
        return runCatching {
            listeningVolumePct(am.getStreamVolume(stream), am.getStreamMaxVolume(stream), am.isStreamMute(stream))
        }.getOrDefault(0)
    }

    fun flush() {
        timeline.advance(SystemClock.elapsedRealtime(), System.currentTimeMillis(), if (isAudible()) lastPct else 0) {
            start, end, pct -> ListeningHealthLog.recordSegment(app, address, start, end, pct)
        }
    }

    private fun onSample(nextMode: String, force: Boolean = false) {
        val next = if (nextMode == "playing" || nextMode == "call") nextMode else "idle"
        val pct = if (next == "idle") 0 else readVolumePct(next)
        val changed = next != mode || pct != lastPct
        if (!force && !changed) return
        flush()
        mode = next
        lastPct = pct
        main.removeCallbacks(tick)
        if (mode != "idle") main.postDelayed(tick, FLUSH_INTERVAL_MS)
        if (changed) onLiveChanged(currentSnapshot())
    }

    fun currentSnapshot(): JSONObject = JSONObject()
        .put("active", isAudible())
        .put("mode", mode)
        .put("volumePct", lastPct)

    fun stop() {
        if (!started) return
        flush()
        started = false
        main.removeCallbacks(tick)
        if (receiverRegistered) {
            runCatching { app.unregisterReceiver(volumeReceiver) }
            receiverRegistered = false
        }
        mode = "idle"
        lastPct = 0
    }

    companion object {
        private const val FLUSH_INTERVAL_MS = 30_000L
    }
}
