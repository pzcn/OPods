package dev.pedroz.opods

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.delay
import org.json.JSONObject

internal const val HOUR_MILLIS = 3_600_000L
internal const val DAY_MILLIS = 24 * HOUR_MILLIS
private const val batteryGap = 15 * 60_000L
private val batteryDotRadius = 2.dp

// Slide the time axis even when disconnected. A tick only reuses the in-memory readings.
@Composable internal fun rememberBatteryTime(rows: List<JSONObject>, visible: Boolean = true): Long {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember(rows) { mutableLongStateOf(System.currentTimeMillis()) }
    if (visible && rows.isNotEmpty()) LaunchedEffect(lifecycle, rows) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000L - now % 60_000L)
            }
        }
    }
    return now
}

internal data class BatteryPoint(val level: Int, val charging: Boolean, val linked: Boolean)

internal class BatteryReading(val time: Long, val mode: String, private val points: Array<BatteryPoint?>, val position: Long) {
    operator fun get(side: Int) = points[side]
    val hasBud get() = points[0] != null || points[1] != null
}

internal class BatteryHistory(
    val start: Long, val end: Long, val readings: List<BatteryReading>,
    val connected: Boolean = false, val breaks: List<Long> = emptyList(),
) {
    private val timestamps = LongArray(readings.size) { readings[it].position }
    val times = timestamps.asList()
    val rollingDay = !connected && end - start == DAY_MILLIS
    // Only the visible period's fresh points qualify. One bud's new report
    // must not move the timestamp of the other bud or the case.
    val latestBySide by lazy { List(3) { side -> readings.lastOrNull { it[side] != null } } }
    fun fraction(position: Long) = if (end == start) 1f else (position - start).toFloat() / (end - start)

    // A line can span intervening reports from another ear or the case. Index each
    // interval by its right endpoint so scrubbing only needs one binary search.
    private val firstTracedSide by lazy {
        // Prefer either bud over the case, which can be toggled off.
        val traced = IntArray(readings.size) { Int.MAX_VALUE }
        for (side in 2 downTo 0) {
            var previous = -1
            readings.forEachIndexed { i, row ->
                val point = row[side] ?: return@forEachIndexed
                if (point.linked) traced.fill(side, previous + 1, i + 1)
                previous = i
            }
        }
        traced
    }

    fun nearest(fraction: Float, hitRadius: Float = Float.POSITIVE_INFINITY, lastSide: Int = 2): Int {
        if (timestamps.isEmpty()) return -1
        val time = start + ((end - start) * fraction.coerceIn(0f, 1f).toDouble()).roundToLong()
        val index = timestamps.binarySearch(time)
        val next = -index - 1
        var selected = when {
            index >= 0 -> index
            next == 0 -> 0
            next == timestamps.size -> timestamps.lastIndex
            time - timestamps[next - 1] < timestamps[next] - time -> next - 1
            else -> next
        }
        if (rollingDay && index < 0 && abs(this.fraction(timestamps[selected]) - fraction) > hitRadius) {
            if (next !in 1..timestamps.lastIndex || firstTracedSide[next] > lastSide) return -1
        }
        // PowerLog orders ties by rowid. Prefer the most recent measurement on the same pixel.
        while (selected < timestamps.lastIndex && timestamps[selected + 1] == timestamps[selected]) selected++
        return selected
    }
}

/** Retain the receipt time for the cursor. Only the horizontal coordinate skips offline time. */
internal class BatteryWindow(
    val rows: List<JSONObject>, val start: Long, val end: Long,
    private val offsets: LongArray? = null, val breaks: List<Long> = emptyList(),
) {
    val connected get() = offsets != null
    fun position(i: Int): Long = offsets?.get(i) ?: rows[i].optLong("time")
}

// Session identifiers are local to a boot. Reject clock jumps or reused IDs from imported data.
private fun connectionInterval(a: JSONObject, b: JSONObject): Long? {
    if (a.str("mode") == "end" || a.isNull("session") || b.isNull("session") ||
        a.optLong("session") != b.optLong("session") || a.isNull("elapsed") || b.isNull("elapsed")) return null
    val elapsed = b.optLong("elapsed") - a.optLong("elapsed")
    val wall = b.optLong("time") - a.optLong("time")
    return elapsed.takeIf { it in 0..PowerLog.WEEK_MS && wall >= 0 && abs(wall - it) <= 60_000L }
}

internal fun connectedBatteryWindow(rows: List<JSONObject>, now: Long): BatteryWindow {
    val recent = rows.filter { it.optLong("time") in (now - PowerLog.WEEK_MS)..now }
    val offsets = LongArray(recent.size)
    val breaks = mutableListOf<Long>()
    var total = 0L
    for (i in 1 until recent.size) {
        val elapsed = connectionInterval(recent[i - 1], recent[i])
        // A silent but continuous link still takes time. It cannot establish battery or wear values.
        if (elapsed != null) {
            total += elapsed
        } else if (breaks.lastOrNull() != total) {
            breaks += total
        }
        offsets[i] = total
    }
    val start = (total - 6 * HOUR_MILLIS).coerceAtLeast(0L)
    return BatteryWindow(recent, start, total, offsets, breaks.filter { it > start && it < total })
}

internal fun batteryHistory(rows: List<JSONObject>, hours: Int, now: Long): BatteryHistory =
    batteryHistory(BatteryWindow(rows, now - hours * HOUR_MILLIS, now))

/** PowerLog orders rows by wall time. Only fresh reports can create points. */
internal fun batteryHistory(window: BatteryWindow): BatteryHistory {
    val previous = arrayOfNulls<JSONObject>(3)
    val readings = window.rows.mapIndexedNotNull { index, row ->
        val position = window.position(index)
        if (position !in window.start..window.end) return@mapIndexedNotNull null
        if (index > 0 && connectionInterval(window.rows[index - 1], row) == null) previous.fill(null)
        val time = row.optLong("time")
        val levels = row.arr("levels")
        val fresh = row.arr("fresh")
        val charges = row.arr("charging")
        val mode = row.str("mode")
        val points = Array(3) { side ->
            val last = previous[side]
            val charging = charges.optBoolean(side)
            val level = levels.optInt(side, -1)
            val linked = last != null &&
                time - last.optLong("time") in 0..batteryGap &&
                row.optLong("elapsed") - last.optLong("elapsed") in 0..batteryGap &&
                last.arr("charging").optBoolean(side) == charging
            if (!linked || mode == "end" || level !in 0..100) previous[side] = null
            if (mode != "end" && level in 0..100 && fresh.optBoolean(side)) {
                previous[side] = row
                BatteryPoint(level, charging, linked)
            } else null
        }
        if (points.any { it != null }) BatteryReading(time, mode, points, position) else null
    }
    return BatteryHistory(window.start, window.end, readings, window.connected, window.breaks)
}

@Composable internal fun Screen.BatteryDetails(rows: List<JSONObject>, fromTrend: Boolean = false) {
    var range by rememberSaveable { mutableIntStateOf(0) }
    val now = rememberBatteryTime(rows, !readOnly)
    val window = remember(rows, range, now) {
        when (range) {
            0 -> connectedBatteryWindow(rows, now)
            1 -> BatteryWindow(rows, now - DAY_MILLIS, now)
            else -> BatteryWindow(rows, now - PowerLog.WEEK_MS, now)
        }
    }
    val chart = remember(window) { batteryHistory(window) }
    val labels = listOf(tr("连接 6 小时", "6h connected"), tr("24 小时", "24 hr"), tr("7 天", "7 days"))
    if (!fromTrend) {
        if (s.online) BatterySummary()
        Section(if (s.online) tr("电量变化", "Battery history") else s.name + tr(" · 本地电量记录", " · Saved battery history"))
    }
    SegmentedTabs(labels, range, compactLabels = listOf(tr("连接 6h", "6h linked"), labels[1], labels[2])) { range = it }
    kit.Panel {
        if (chart.readings.isEmpty()) {
            val last = remember(rows, chart) {
                rows.lastOrNull { row ->
                    row.optLong("time") in (now - PowerLog.WEEK_MS)..now &&
                        row.str("mode") != "end" && (0..2).any { side ->
                            row.arr("fresh").optBoolean(side) && row.arr("levels").optInt(side, -1) in 0..100
                        }
                }?.optLong("time")
            }
            if (last != null) {
                val wider = if (last >= now - DAY_MILLIS) 1 else 2
                val time = batteryDate(last, "MM-dd HH:mm")
                kit.Link(tr("查看过去 ${labels[wider]}", "View last ${labels[wider]}"),
                    tr("上次记录 · $time", "Last reading · $time"), icon = R.drawable.ic_dash_history) { range = wider }
            } else {
                EmptyHealth(R.drawable.ic_dash_power, tr("这段时间暂无电量记录", "No readings for this period"),
                    tr("连接耳机后会自动记录电量变化。", "Battery readings are saved while connected."))
            }
        } else {
            key(range) { BatteryChart(chart, includeCase = fromTrend || !s.online, offline = !s.online) }
        }
    }
    if (chart.breaks.isNotEmpty() && chart.readings.isNotEmpty()) {
        Hint(tr("虚线表示重新连接，断开期间不计时。", "Dashed lines mark reconnects. Time offline is skipped."))
    }
    BatteryUsage(window)
    EarbudBatteryHistory()
}

@Composable private fun Screen.BatterySummary() {
    if (!s.ready || s.preview) return
    val compare = "anc" in s.keys
    val mode = s.playbackProfile
    val forecast = currentForecast()
    if (forecast != null) {
        Section(tr("续航预测", "Playback estimate"))
        kit.Panel {
            RemainingPlayback(forecast)
            if (compare) {
                DeviceDivider()
                ModeComparison(forecast)
            }
        }
        if (compare) return
    }
    Section(tr("满电听音时长", "Playback on a full charge"))
    kit.Panel {
        if (compare) {
            PlaybackRow(tr("降噪或通透", "ANC or transparency"), s.fullPlayback("anc"), mode == "anc")
            DeviceDivider()
        }
        PlaybackRow(
            if (compare) tr("降噪关闭", "ANC off") else null,
            s.fullPlayback("normal"), compare && mode == "normal",
        )
    }
}

@Composable private fun Screen.RemainingPlayback(forecast: PlaybackForecast) {
    val left = forecast.left
    val right = forecast.right
    val subject = when {
        left == null -> tr("右耳", "Right") + " · ${right?.percent}%"
        right == null -> tr("左耳", "Left") + " · ${left.percent}%"
        else -> tr("双耳佩戴", "Both earbuds")
    }
    val mode = when {
        "anc" !in s.keys -> null
        forecast.profile == "normal" -> tr("降噪关闭", "ANC off")
        s.value("anc") in transparencyModes -> tr("通透模式", "Transparency")
        else -> tr("降噪开启", "ANC on")
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        kit.Label(tr("预计还能听", "Estimated playback left"), size = 14, color = colors.muted)
        kit.Label(healthDuration(forecast.minutes * 60), size = 28, bold = true)
        kit.Label(listOfNotNull(subject, mode).joinToString(" · "), size = 13, color = colors.muted)
        if (left != null && right != null) {
            FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((name, ear) in listOf(tr("左耳", "Left") to left, tr("右耳", "Right") to right)) {
                    Column {
                        kit.Label("$name ${ear.percent}%", size = 13, color = colors.muted)
                        kit.Label(healthDuration(ear.minutes * 60), size = 16, bold = true)
                    }
                }
            }
        }
    }
}

@Composable private fun Screen.ModeComparison(forecast: PlaybackForecast) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            kit.Label(tr("播放模式", "Mode"), Modifier.weight(1f), 12, colors.muted)
            kit.Label(tr("预计剩余", "Remaining"), Modifier.weight(1f), 12, colors.muted)
            kit.Label(tr("满电续航", "Full charge"), Modifier.weight(1f), 12, colors.muted)
        }
        for (mode in listOf("anc", "normal")) {
            val full = s.fullPlayback(mode)
            val current = mode == forecast.profile
            val tint = if (current) colors.primary else colors.text
            val remaining = forecast.minutesFor(mode)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    kit.Label(if (mode == "anc") tr("降噪或通透", "ANC or transparency") else tr("降噪关闭", "ANC off"),
                        size = 13, color = tint, bold = current)
                    if (current) kit.Label(tr("当前", "Current"), size = 11, color = tint)
                }
                kit.Label(remaining?.let { healthDuration(it * 60) } ?: tr("记录中", "Collecting data"),
                    Modifier.weight(1f), 13, if (remaining == null) colors.muted else tint, bold = current)
                val fullMinutes = when {
                    forecast.left == null -> full?.right
                    forecast.right == null -> full?.left
                    full?.left != null && full.right != null -> full.minutes
                    else -> null
                }
                kit.Label(fullMinutes?.let { healthDuration(it * 60) } ?: "—",
                    Modifier.weight(1f), 13, tint, bold = current)
            }
        }
        forecast.gainWithoutAnc?.let { minutes ->
            val extra = healthDuration(minutes * 60)
            val hint = if (s.value("anc") in transparencyModes)
                tr("关闭通透预计可多听 $extra", "Turning transparency off could add $extra of playback")
            else tr("关闭降噪预计可多听 $extra", "Turning ANC off could add $extra of playback")
            kit.Label(hint, size = 13, color = colors.primary)
        }
    }
}

@Composable private fun PlaybackRow(label: String?, full: FullPlayback?, current: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (label != null) {
                Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    kit.Label(label, Modifier.weight(1f, fill = false), size = 15, bold = true)
                    if (current) kit.Label(tr("当前", "Current"),
                        Modifier.background(colors.primarySoft, CircleShape).padding(horizontal = 7.dp, vertical = 3.dp),
                        size = 11, color = colors.primary, bold = true)
                }
            }
            if (full != null) {
                val ear = if (full.left == null || full.right == null) full.subject + " " else ""
                kit.Label(ear + tr("约 ", "≈ ") + healthDuration(full.minutes * 60),
                    size = if (label == null) 26 else 17, bold = true,
                    color = if (current) colors.primary else colors.text)
            } else kit.Label(tr("记录中", "Collecting data"), size = 14, color = colors.muted)
        }
        if (full?.left != null && full.right != null) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                kit.Label(tr("左耳 ", "Left ") + healthDuration(full.left * 60), size = 13, color = colors.muted)
                kit.Label(tr("右耳 ", "Right ") + healthDuration(full.right * 60), size = 13, color = colors.muted)
            }
        }
    }
}

// Duration uses monotonic time. Consecutive reports from different sessions or over 15 minutes apart are unrelated.
internal fun batteryUsage(window: BatteryWindow): LongArray {
    val samples = window.rows
    val totals = LongArray(3)
    for (i in 1 until samples.size) {
        val a = samples[i - 1]
        val b = samples[i]
        val to = window.position(i)
        if (to <= window.start || to > window.end) continue
        val from = window.position(i - 1)
        if (b.optLong("time") - a.optLong("time") !in 0..batteryGap) continue
        val elapsed = connectionInterval(a, b) ?: continue
        val kind = when (a.str("mode")) {
            "anc", "normal" -> 0
            "idle" -> 1
            "call" -> 2
            else -> -1
        }
        if (kind >= 0 && elapsed in 1..batteryGap &&
            (0..1).any { a.arr("active").optBoolean(it) }) {
            // The preceding report can establish wear across the left edge, never a chart point.
            totals[kind] += if (from < window.start) min(elapsed, to - window.start) else elapsed
        }
    }
    return totals
}

@Composable private fun BatteryUsage(window: BatteryWindow) {
    val usage = remember(window) { batteryUsage(window) }
    if (usage.none { it > 0 }) return
    Section(tr("使用时长", "Usage"))
    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            listOf(tr("播放", "Playback"), tr("佩戴待机", "Idle while worn"), tr("通话", "Calls")).forEachIndexed { i, mode ->
                if (usage[i] > 0) FlowRow(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                    kit.Label(mode, Modifier.padding(end = 8.dp))
                    kit.Label(if (usage[i] < 60_000) tr("不足 1 分钟", "Less than a minute")
                        else healthDuration((usage[i] / 60_000).toInt() * 60), bold = true)
                }
            }
        }
    }
    Hint(tr("统计至最近一次记录，仅计入可确认的佩戴时段。", "Includes confirmed wear time up to the last reading."))
}

@Composable internal fun batteryColors(): List<Color> {
    val dark = colors.card.luminance() < .5f
    return remember(dark) {
        if (dark) listOf(Color(0xFF83B7FF), Color(0xFFFFB173), Color(0xFF6EDCB9))
        else listOf(Color(0xFF2964CC), Color(0xFFB75413), Color(0xFF128062))
    }
}

internal fun DrawScope.drawBatteryTrace(chart: BatteryHistory, side: Int, color: Color, width: Float, radius: Float) {
    var previous = Offset.Zero
    for (row in chart.readings) {
        val p = row[side] ?: continue
        val point = Offset(chart.fraction(row.position) * size.width, size.height * (1 - p.level / 100f))
        if (p.linked) {
            val corner = Offset(point.x, previous.y)
            drawLine(color, previous, corner, width, StrokeCap.Round)
            drawLine(color, corner, point, width, StrokeCap.Round)
        }
        drawCircle(color, radius, point)
        previous = point
    }
}

private fun batteryDate(ms: Long, pattern: String) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern(pattern))

@Composable internal fun BatteryChart(history: BatteryHistory, includeCase: Boolean = false, offline: Boolean = false) {
    val hasCase = remember(history) { history.readings.any { it[2] != null } }
    // A case-only report cannot supply either earbud's cursor value when its line is hidden.
    val buds = remember(history) {
        if (!hasCase || history.readings.all { it.hasBud }) history else {
            val rows = history.readings.filter { it.hasBud }
            if (rows.isEmpty()) null else BatteryHistory(history.start, history.end, rows, history.connected, history.breaks)
        }
    }
    var showCase by rememberSaveable { mutableStateOf(includeCase) }
    val onlyCase = buds == null
    val chart = if (showCase) history else buds ?: history
    // Keep a selected point across minute ticks while the visible readings stay the same.
    var focus by remember(showCase, chart.times, offline) { mutableStateOf<Int?>(null) }
    val latest = offline && focus == null
    val palette = batteryColors()
    val lastSide = if (onlyCase || (showCase && hasCase)) 2 else 1
    val longRange = chart.connected || chart.end - chart.start >= DAY_MILLIS
    val reading = if (latest) null else chart.readings.getOrNull(focus ?: chart.readings.lastIndex)
    val lastTimes = remember(offline, chart, lastSide) {
        if (offline) List(lastSide + 1) { side ->
            chart.latestBySide[side]?.let { batteryDate(it.time, "MM-dd HH:mm") }
        } else emptyList()
    }
    val commonTime = lastTimes.filterNotNull().distinct().singleOrNull()
    // Keep moving cursor state out of the cache that records the full traces.
    val cursorReading by rememberUpdatedState(reading)
    val showLatest by rememberUpdatedState(latest)
    val caption = when (reading?.mode) {
        "normal" -> tr("播放", "Playback")
        "anc" -> tr("降噪 / 通透", "ANC / Transparency")
        "idle" -> tr("佩戴待机", "Idle while worn")
        "call" -> tr("通话", "Calls")
        else -> ""
    }
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val time = when {
                latest && commonTime != null -> tr("上次记录 · $commonTime", "Last reading · $commonTime")
                latest -> tr("上次记录的电量", "Last known levels")
                reading != null -> batteryDate(reading.time, if (longRange) "MM-dd HH:mm" else "HH:mm")
                else -> tr("暂无记录", "No readings")
            }
            kit.Label(if (caption.isEmpty()) time else "$time · $caption", Modifier.weight(1f), 14, colors.muted)
            if (hasCase && !onlyCase) {
                kit.Label(tr("充电盒", "Case"), Modifier.clip(CircleShape)
                    .background(if (showCase) colors.primary.copy(.13f) else colors.muted.copy(.10f))
                    .clickable { showCase = !showCase }.padding(horizontal = 16.dp, vertical = 8.dp),
                    14, if (showCase) colors.primary else colors.text, bold = true)
            }
        }
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(tr("左耳", "Left"), tr("右耳", "Right"), tr("充电盒", "Case")).forEachIndexed { i, label ->
                if (i <= lastSide && (!onlyCase || i == 2)) {
                    val row = if (latest) chart.latestBySide[i] ?: return@forEachIndexed else reading
                    val point = row?.get(i)
                    val level = point?.let { "${it.level}%" } ?: "—"
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LegendDot(palette[i])
                            kit.Label("$label $level", size = 13, bold = true)
                            if (point?.charging == true) Glyph(R.drawable.ic_dash_bolt, palette[i], 14.dp)
                        }
                        if (latest && commonTime == null) {
                            lastTimes[i]?.let { kit.Label(it, size = 12, color = colors.muted) }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.height(172.dp).padding(end = 10.dp), verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End) {
                for (level in listOf(100, 50, 0)) kit.Label("$level%", size = 12, color = colors.muted)
            }
            Column(Modifier.weight(1f)) {
                val grid = colors.text.copy(.1f)
                val cursor = colors.muted.copy(.34f)
                val entrance = remember { Animatable(0f) }
                LaunchedEffect(Unit) { entrance.animateTo(1f, tween(420)) }
                fun PointerInputScope.select(x: Float) {
                    if (size.width > 0) focus = chart.nearest(x / size.width, batteryDotRadius.toPx() / size.width, lastSide)
                }
                Spacer(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(156.dp).pointerInput(chart) {
                    detectTapGestures { select(it.x) }
                }.pointerInput(chart) {
                    detectHorizontalDragGestures(
                        onDragEnd = { focus = null },
                        onDragCancel = { focus = null },
                    ) { change, _ -> select(change.position.x) }
                }.drawWithCache {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                    // A week of samples need only be recorded once per visible series.
                    // Keep the moving cursor and reveal animation outside the cached layers.
                    val traces = List(lastSide + 1) { side ->
                        val layer = obtainGraphicsLayer()
                        layer.record {
                            drawBatteryTrace(chart, side, palette[side], 2.dp.toPx(), batteryDotRadius.toPx())
                        }
                        layer
                    }
                    onDrawBehind {
                        val pad = 5.dp.toPx()
                        clipRect(-pad, -pad, (size.width + pad) * entrance.value, size.height + pad) {
                            for (i in 0..4) {
                                val y = size.height * i / 4
                                drawLine(grid, Offset(0f, y), Offset(size.width, y))
                            }
                            for (boundary in chart.breaks) {
                                val x = chart.fraction(boundary) * size.width
                                drawLine(cursor, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx(), pathEffect = dash)
                            }
                            val x = cursorReading?.let { chart.fraction(it.position) * size.width }
                            if (x != null) drawLine(cursor, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                            traces.forEachIndexed { side, trace ->
                                drawLayer(trace)
                                val row = (if (showLatest) chart.latestBySide[side] else cursorReading) ?: return@forEachIndexed
                                val point = row[side] ?: return@forEachIndexed
                                val y = size.height * (1 - point.level / 100f)
                                drawCircle(palette[side], 4.dp.toPx(), Offset(chart.fraction(row.position) * size.width, y))
                            }
                        }
                    }
                })
                BatteryTimeAxis(chart)
            }
        }
    }
}

@Composable private fun BatteryTimeAxis(chart: BatteryHistory) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (chart.connected) {
            val duration = chart.end - chart.start
            if (duration < 60_000L) {
                kit.Label(tr("累计连接不足 1 分钟", "Connected for less than a minute"),
                    Modifier.align(Alignment.CenterEnd), size = 12, color = colors.muted)
            } else {
                val middle = healthDuration((duration / 2000).toInt())
                val end = healthDuration((duration / 1000).toInt())
                kit.Label("0", Modifier.align(Alignment.CenterStart), size = 12, color = colors.muted)
                if (duration >= 600_000L && segmentsFit(listOf("0", middle, end), maxWidth, 4.dp, size = 12)) {
                    kit.Label(middle, Modifier.align(Alignment.Center), size = 12, color = colors.muted)
                }
                kit.Label(end, Modifier.align(Alignment.CenterEnd), size = 12, color = colors.muted)
            }
        } else if (chart.rollingDay) {
            val start = batteryDate(chart.start, "MM-dd HH:mm")
            val end = batteryDate(chart.end, "MM-dd HH:mm")
            val fits = segmentsFit(listOf(start, end), maxWidth, 4.dp, size = 12)
            kit.Label(if (fits) start else batteryDate(chart.start, "HH:mm"),
                Modifier.align(Alignment.CenterStart), size = 12, color = colors.muted)
            kit.Label(if (fits) end else tr("现在", "Now"),
                Modifier.align(Alignment.CenterEnd), size = 12, color = colors.muted)
        } else {
            val format = if (chart.end - chart.start > DAY_MILLIS) "MM-dd" else "HH:mm"
            kit.Label(batteryDate(chart.start, format), Modifier.align(Alignment.CenterStart), size = 12, color = colors.muted)
            kit.Label(batteryDate(chart.end, format), Modifier.align(Alignment.CenterEnd), size = 12, color = colors.muted)
        }
    }
}
