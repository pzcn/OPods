package dev.pedroz.opods

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

private fun midnight(): Long {
    val zone = ZoneId.systemDefault()
    return LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
}

private val LocalDashboardDay = compositionLocalOf { midnight() }

@Composable internal fun dashboardDayStartMillis(): Long = LocalDashboardDay.current

/** One listener for all visible history tiles. No clock ticks or extra headset reads. */
@Composable internal fun DashboardDay(enabled: Boolean, content: @Composable () -> Unit) {
    var start by remember { mutableLongStateOf(midnight()) }
    if (enabled) {
        val context = LocalContext.current
        LifecycleResumeEffect(context) {
            start = midnight()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { start = midnight() }
            }
            val filter = IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            onPauseOrDispose { context.unregisterReceiver(receiver) }
        }
    }
    CompositionLocalProvider(LocalDashboardDay provides start, content = content)
}

/** At most three dashboard windows. No full-week histories or JSON in saved instance state. */
internal class DashboardHistories {
    private data class Query(val day: Long, val revision: Long)
    private data class Snapshot(val query: Query, val history: HealthHistory)
    private val snapshots = mutableStateMapOf<String, Snapshot>()
    private val pending = mutableMapOf<String, Query>()

    fun read(prefix: String, day: Long): HealthHistory? =
        snapshots[prefix]?.takeIf { prefix == "power" || it.query.day == day }?.history

    fun refresh(screen: Screen, prefix: String, day: Long, revision: Long) {
        val query = Query(day, revision)
        if (snapshots[prefix]?.query == query || pending[prefix] == query) return
        pending[prefix] = query
        val since = if (prefix == "power") System.currentTimeMillis() - DAY_MILLIS else day
        screen.request(prefix + "History", json("address" to screen.s.selected, "sinceMillis" to since)) { rows ->
            // An initial read may finish after opening details. A newer read or a clear wins.
            if (pending[prefix] !== query) return@request
            pending.remove(prefix)
            val current = screen.vm.state.value
            if (rows is HealthHistory && current.deviceId == screen.s.deviceId &&
                current.frame.optLong(prefix + "Revision") == revision) {
                snapshots[prefix] = Snapshot(query, rows)
            }
        }
    }

    fun fromDetail(prefix: String, revision: Long, history: HealthHistory) {
        if (prefix !in snapshots && prefix !in pending) return
        val day = midnight()
        val query = Query(day, revision)
        pending.remove(prefix)
        if (snapshots[prefix]?.query == query) return
        val window = if (prefix == "power") {
            val since = System.currentTimeMillis() - DAY_MILLIS
            HealthHistory(power = history.power.takeLastWhile { it.optLong("time") >= since })
        } else {
            HealthHistory(buckets = history.buckets.takeLastWhile { it.optLong("utc") >= day / 1000L },
                mobility = history.mobility.take(1))
        }
        snapshots[prefix] = Snapshot(query, window)
    }

    fun clear() {
        pending.clear()
        snapshots.clear()
    }

    fun listeningCleared(revision: Long) {
        pending.remove("listening")
        snapshots["listening"] = Snapshot(Query(midnight(), revision), HealthHistory())
    }
}

@Composable internal fun Screen.dashboardHistory(prefix: String): HealthHistory? {
    if (s.saved == null || s.preview) return null
    val start = dashboardDayStartMillis()
    val revision = s.frame.optLong(prefix + "Revision")
    if (!readOnly) LaunchedEffect(dashboardData, prefix, start, revision) {
        dashboardData.refresh(this@dashboardHistory, prefix, start, revision)
    }
    return dashboardData.read(prefix, start)
}

internal data class DailyListening(val low: Int, val moderate: Int, val high: Int) {
    val duration = low + moderate + high
    val highPercent = if (duration > 0) (high * 100.0 / duration).roundToInt() else 0
    val highLabel get() = tr("较高音量 $highPercent%", "High volume $highPercent%")
}

// The cards only need totals. Read the newest live buckets first, then the stored
// buckets without copying the report, constructing a merged map or building a chart.
private fun latestBuckets(rows: List<JSONObject>, live: JSONArray?, seconds: LongRange, count: (JSONObject) -> Unit) {
    val seen = HashSet<Long>()
    fun add(row: JSONObject) {
        val utc = row.optLong("utc")
        if (utc in seconds && seen.add(utc)) count(row)
    }
    if (live != null) for (i in live.length() - 1 downTo 0) live.optJSONObject(i)?.let(::add)
    for (i in rows.indices.reversed()) add(rows[i])
}

internal fun dailyListening(rows: List<JSONObject>, start: Long, zone: ZoneId): DailyListening {
    val date = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
    // Local days can be shorter or longer than 24 hours.
    val today = date.atStartOfDay(zone).toEpochSecond() until date.plusDays(1).atStartOfDay(zone).toEpochSecond()
    var low = 0
    var moderate = 0
    var high = 0
    latestBuckets(rows, null, today) {
        low += it.optInt("safe")
        moderate += it.optInt("moderate")
        high += it.optInt("loud")
    }
    return DailyListening(low, moderate, high)
}

internal fun dailyPosture(rows: List<JSONObject>, live: JSONArray?, start: Long, now: Long): List<Int> {
    var normal = 0
    var mild = 0
    var bad = 0
    latestBuckets(rows, live, start..now) {
        normal += it.optInt("normal")
        mild += it.optInt("mild")
        bad += it.optInt("bad")
    }
    return listOf(normal, mild, bad)
}

@Composable internal fun listeningToday(history: HealthHistory?): DailyListening? {
    val start = dashboardDayStartMillis()
    return remember(history, start) {
        history?.let { dailyListening(it.buckets, start, ZoneId.systemDefault()) }?.takeIf { it.duration > 0 }
    }
}

@Composable internal fun Screen.ListeningCard(modifier: Modifier, compact: Boolean, editPreview: Boolean) {
    val history = if (editPreview) null else dashboardHistory("listening")
    val totals = listeningToday(history)
    val status = when {
        editPreview -> Page.Listening.title
        history == null && !s.preview -> "—"
        totals == null -> tr("暂无记录", "No records yet")
        else -> healthDuration(totals.duration)
    }
    Box(modifier, propagateMinConstraints = true) {
        CompactCard(cardIcon("listening"), cardTitle("listening"), status, totals != null, compact,
            onClick = if (editPreview) null else ({ go(Page.Listening) }),
            footer = {
                if (totals != null) {
                    kit.Label(totals.highLabel, Modifier.padding(top = 8.dp), size = 12, color = colors.muted)
                }
            },
        ) {
            if (totals != null) ListeningRing(totals)
            else Glyph(R.drawable.ic_card_go, colors.muted, 18.dp)
        }
    }
}

@Composable internal fun ListeningRing(totals: DailyListening, diameter: Dp = 30.dp) {
    val palette = healthColors()
    val segments = listOf(totals.low, totals.moderate, totals.high)
    val gap = if (segments.count { it > 0 } > 1) 4f else 0f
    Canvas(Modifier.size(diameter)) {
        val thickness = size.width / 8
        val bounds = Size(size.width - thickness, size.height - thickness)
        var start = -90f
        segments.forEachIndexed { i, secs ->
            val sweep = secs * 360f / totals.duration
            val inset = minOf(gap, sweep / 2)
            if (sweep > 0f) drawArc(palette[i], start + inset / 2, sweep - inset, false,
                Offset(thickness / 2, thickness / 2), bounds, style = Stroke(thickness))
            start += sweep
        }
    }
}
