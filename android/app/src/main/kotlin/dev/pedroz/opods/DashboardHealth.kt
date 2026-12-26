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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.suspendCancellableCoroutine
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

@Composable internal fun Screen.dashboardHistory(prefix: String): HealthHistory? {
    if (s.saved == null || s.preview) return null
    val start = dashboardDayStartMillis()
    val revision = s.frame.optLong(prefix + "Revision")
    var history by remember(prefix, s.deviceId, start) { mutableStateOf<HealthHistory?>(null) }
    LaunchedEffect(prefix, s.deviceId, start, revision) {
        // Discard pending reads if the selected device, day, or revision changes.
        history = suspendCancellableCoroutine { continuation ->
            val since = if (prefix == "power") System.currentTimeMillis() - DAY_MILLIS else start
            request(prefix + "History", json("address" to s.selected, "sinceMillis" to since)) {
                continuation.resume(it as? HealthHistory)
            }
        }
    }
    return history
}

internal data class DailyListening(val low: Int, val moderate: Int, val high: Int) {
    val duration = low + moderate + high
    val highPercent = if (duration > 0) (high * 100.0 / duration).roundToInt() else 0
}

internal fun dailyListening(rows: List<JSONObject>, start: Long, zone: ZoneId): DailyListening {
    val date = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
    val hours = healthIntervals(rows, hearing = true, week = false, date, zone)
    return DailyListening(hours.sumOf { it[0] }, hours.sumOf { it[1] }, hours.sumOf { it[2] })
}

@Composable internal fun Screen.ListeningCard(modifier: Modifier, compact: Boolean, editPreview: Boolean) {
    val history = if (editPreview) null else dashboardHistory("listening")
    val start = dashboardDayStartMillis()
    val totals = remember(history, start) {
        history?.let { dailyListening(it.buckets, start, ZoneId.systemDefault()) }?.takeIf { it.duration > 0 }
    }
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
                    kit.Label(tr("较高音量 ${totals.highPercent}%", "High volume ${totals.highPercent}%"),
                        Modifier.padding(top = 8.dp), size = 12, color = colors.muted)
                }
            },
        ) {
            if (totals != null) ListeningRing(totals)
            else Glyph(R.drawable.ic_card_go, colors.muted, 18.dp)
        }
    }
}

@Composable private fun ListeningRing(totals: DailyListening) {
    val palette = healthColors()
    Canvas(Modifier.size(30.dp)) {
        val thickness = 4.dp.toPx()
        val bounds = Size(size.width - thickness, size.height - thickness)
        var start = -90f
        listOf(totals.low, totals.moderate, totals.high).forEachIndexed { i, secs ->
            val sweep = secs * 360f / totals.duration
            if (sweep > 0f) drawArc(palette[i], start, sweep, false,
                Offset(thickness / 2, thickness / 2), bounds, style = Stroke(thickness))
            start += sweep
        }
    }
}
