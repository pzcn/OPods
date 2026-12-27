package dev.pedroz.opods

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

internal data class WidgetHistoryData(
    val left: Int?, val right: Int?, val case: Int?, val lastAt: Long?, val todaySeconds: Int?,
)

/** One selected headset across all widget sizes. Only the health queue touches SQLite. */
internal object WidgetHistory {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var current: Entry? = null

    fun clear() { current = null }

    fun read(context: Context, address: String, refresh: Boolean, onChanged: () -> Unit): WidgetHistoryData? {
        if (address.isBlank()) {
            clear()
            return null
        }
        val app = context.applicationContext
        val entry = current?.takeIf { it.context === app && it.address.equals(address, true) }
            ?: Entry(app, address.uppercase()).also { current = it }
        entry.changed = onChanged
        entry.load(refresh)
        return entry.data
    }

    // The listening tracker already flushes audible segments every 30 s, as well as
    // on volume and playback changes. No timer, audio access or extra flush is needed.
    fun listeningChanged() { current?.load(true) }

    private class Entry(val context: Context, val address: String) {
        lateinit var changed: () -> Unit
        var data: WidgetHistoryData? = null
        private var online = false
        private var dayStart = 0L
        private var tomorrow = 0L
        private var pending = false
        private var again = false

        fun load(force: Boolean) {
            val now = System.currentTimeMillis()
            val live = Live.status == "connected" && Live.address.equals(address, true)
            val expired = data?.lastAt?.let { now - it !in 0..PowerLog.WEEK_MS } == true
            val sameDay = now >= dayStart && now < tomorrow
            if (!force && live == online && sameDay && !expired) return
            if (live != online || expired) data = null
            if (!sameDay) data = data?.copy(todaySeconds = null)
            if (pending) {
                again = true
                return
            }
            online = live
            val zone = ZoneId.systemDefault()
            val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val start = date.atStartOfDay(zone).toEpochSecond()
            val end = date.plusDays(1).atStartOfDay(zone).toEpochSecond()
            dayStart = start * 1000L
            tomorrow = end * 1000L
            pending = true
            HealthBackup.enqueue {
                val seconds = runCatching { today(start, end) }.getOrNull()
                val latest = if (live) null else runCatching { lastPower(now) }.getOrNull()
                val result = latest?.copy(todaySeconds = seconds) ?: WidgetHistoryData(null, null, null, null, seconds)
                main.post {
                    if (current !== this) return@post
                    pending = false
                    if (again) {
                        again = false
                        load(true)
                    } else if (result != data) {
                        data = result
                        changed()
                    }
                }
            }
        }

        // The same local-day bounds and three volume bands as dailyListening.
        private fun today(start: Long, end: Long): Int = ListeningHealthLog.database(context).rawQuery(
            "SELECT COALESCE(SUM(safe_secs + moderate_secs + loud_secs),0) FROM buckets WHERE device=? AND utc>=? AND utc<?",
            arrayOf(address, start.toString(), end.toString()),
        ).use { it.moveToFirst(); it.getInt(0) }

        private fun lastPower(now: Long): WidgetHistoryData? {
            val levels = arrayOfNulls<Int>(3)
            var at: Long? = null
            var session = 0L
            // Bound the work after disconnection. Repeated polls for one side must
            // never date an older sample from a previous session as the latest one.
            PowerLog.database(context).rawQuery(
                "SELECT time,sample FROM readings WHERE device=? AND time BETWEEN ? AND ? " +
                    "ORDER BY time DESC,rowid DESC LIMIT 64",
                arrayOf(address, (now - PowerLog.WEEK_MS).toString(), now.toString()),
            ).use { rows ->
                while (rows.moveToNext()) {
                    val time = rows.getLong(0)
                    val row = runCatching { JSONObject(rows.getString(1)) }.getOrNull() ?: continue
                    val id = row.optLong("session")
                    val latest = at
                    if (latest != null && (id != session || latest - time > 15 * 60_000L)) break
                    if (row.optString("mode") == "end") continue
                    val fresh = row.optJSONArray("fresh") ?: continue
                    val values = row.optJSONArray("levels") ?: continue
                    for (i in levels.indices) {
                        if (levels[i] != null || !fresh.optBoolean(i)) continue
                        levels[i] = values.optInt(i, -1).takeIf { it in 0..100 } ?: continue
                        if (at == null) {
                            at = time
                            session = id
                        }
                    }
                    if (levels.all { it != null }) break
                }
            }
            return at?.let { WidgetHistoryData(levels[0], levels[1], levels[2], it, null) }
        }
    }
}
