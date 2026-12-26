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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.*
import org.json.JSONObject

private const val batteryGap = 15 * 60_000L

internal data class BatteryPoint(val level: Int, val charging: Boolean, val linked: Boolean)

internal class BatteryReading(val time: Long, val mode: String, private val points: Array<BatteryPoint?>) {
    operator fun get(side: Int) = points[side]
    val hasBud get() = points[0] != null || points[1] != null
}

internal class BatteryHistory(val start: Long, val end: Long, val readings: List<BatteryReading>, val samples: List<JSONObject>) {
    private val timestamps = LongArray(readings.size) { readings[it].time }
    val times = timestamps.asList()
    fun fraction(time: Long) = (time - start).toFloat() / (end - start)

    fun nearest(fraction: Float): Int {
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
        // PowerLog orders ties by rowid. Prefer the most recent measurement on the same pixel.
        while (selected < timestamps.lastIndex && timestamps[selected + 1] == timestamps[selected]) selected++
        return selected
    }
}

/** PowerLog orders rows by wall time. Only fresh reports can create points. */
internal fun batteryHistory(rows: List<JSONObject>, session: Long?, hours: Int, now: Long): BatteryHistory {
    val since = now - hours * 3_600_000L
    val period = if (hours != 0) rows.filter { it.optLong("time") in since..now } else {
        val id = session ?: rows.lastOrNull { row ->
            row.optLong("time") <= now && row.str("mode") != "end" && (0..2).any { side ->
                row.arr("fresh").optBoolean(side) && row.arr("levels").optInt(side, -1) in 0..100
            }
        }?.optLong("session")
        rows.filter { it.optLong("time") <= now && it.optLong("session") == id }
    }
    val end = if (session == null && hours == 0 && period.isNotEmpty()) period.last().optLong("time") else now
    val start = if (hours == 0) min(period.firstOrNull()?.optLong("time") ?: end, end - 300_000L) else since
    val previous = arrayOfNulls<JSONObject>(3)
    val readings = period.mapNotNull { row ->
        val levels = row.arr("levels")
        val fresh = row.arr("fresh")
        val charges = row.arr("charging")
        val mode = row.str("mode")
        val time = row.optLong("time")
        val points = Array(3) { side ->
            val last = previous[side]
            val charging = charges.optBoolean(side)
            val level = levels.optInt(side, -1)
            val linked = last != null && last.optLong("session") == row.optLong("session") &&
                time - last.optLong("time") in 0..batteryGap &&
                row.optLong("elapsed") - last.optLong("elapsed") in 0..batteryGap &&
                last.arr("charging").optBoolean(side) == charging
            if (!linked || mode == "end" || level !in 0..100) previous[side] = null
            if (mode != "end" && level in 0..100 && fresh.optBoolean(side)) {
                previous[side] = row
                BatteryPoint(level, charging, linked)
            } else null
        }
        if (points.any { it != null }) BatteryReading(time, mode, points) else null
    }
    return BatteryHistory(start, end, readings, period)
}

@Composable internal fun Screen.BatteryDetails(rows: List<JSONObject>, fromTrend: Boolean = false) {
    val current = s.session.takeIf { s.ready && !s.preview }
    var range by rememberSaveable { mutableIntStateOf(if (fromTrend) 1 else 0) }
    val chart = remember(rows, range, current) {
        batteryHistory(rows, current, listOf(0, 24, 168)[range], System.currentTimeMillis())
    }
    if (!fromTrend) {
        if (s.online) BatterySummary()
        Section(if (s.online) tr("电量变化", "Battery history") else s.name + tr(" · 本地电量记录", " · Saved battery history"))
    }
    val first = if (current == null) tr("最近一次", "Latest") else tr("本次", "Current")
    SegmentedTabs(listOf(first, tr("24 小时", "24 hr"), tr("7 天", "7 days")), range) { range = it }
    kit.Panel {
        if (chart.readings.isEmpty()) {
            EmptyHealth(R.drawable.ic_dash_power, tr("这段时间暂无电量记录", "No readings for this period"),
                tr("连接耳机后会自动记录电量变化。", "Battery readings are saved while connected."))
        } else {
            key(range) { BatteryChart(chart, includeCase = fromTrend) }
        }
    }
    BatteryUsage(chart.samples)
}

@Composable private fun Screen.BatterySummary() {
    val estimate = s.frame.obj("endurance")
    val active = (0..1).filter { estimate.arr("active").optBoolean(it) }
    val charging = List(2) { s.parts.optJSONObject(it)?.optBoolean("charging") == true }
    val minutes = List(2) { (estimate.arr("minutes").opt(it) as? Number)?.toInt() }
    val remaining = active.takeIf { s.ready && !s.preview && it.all { i -> minutes[i] != null } }
        ?.mapNotNull { minutes[it] }?.minOrNull()
    val subject = when {
        active.size == 2 -> tr("双耳", "Both earbuds")
        0 in active -> tr("左耳", "Left")
        else -> tr("右耳", "Right")
    }
    val heading = if (remaining == null) s.name + tr(" · 续航预测（实验性）", " · Battery estimate (experimental)")
        else tr("${subject}预计可播放（实验性）", "$subject · Playback estimate (experimental)")
    val title = when {
        s.preview -> tr("模拟预览", "Demo")
        remaining != null -> healthDuration(remaining * 60)
        charging.all { it } -> tr("耳机充电中", "Charging earbuds")
        active.isEmpty() && estimate.has("active") -> tr("佩戴耳机后预估续航", "Wear your earbuds to see an estimate")
        else -> tr("正在学习耗电规律", "Learning battery usage")
    }
    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            kit.Label(heading, size = 14, color = colors.muted)
            kit.Label(title, Modifier.padding(top = 4.dp), size = if (remaining == null) 21 else 28, bold = true)
            if (!s.preview && remaining == null && active.isNotEmpty()) {
                kit.Label(tr("连续播放并记录多次电量下降后显示预估。", "Estimates appear after several battery drops during playback."),
                    Modifier.padding(top = 8.dp), 13, colors.muted)
            }
            if (!s.preview) {
                Spacer(Modifier.height(12.dp))
                listOf(tr("左耳", "Left"), tr("右耳", "Right")).forEachIndexed { i, ear ->
                    val level = s.parts.optJSONObject(i)?.number("percent")?.let { "$it%" } ?: "—"
                    val rate = estimate.arr("rates").optDouble(i).takeIf { it.isFinite() }?.let { "%.1f".format(it) }
                    val detail = if (charging[i]) tr("充电中", "Charging") else minutes[i]?.let {
                        healthDuration(it * 60) + if (rate == null) "" else tr(" · 每小时约 $rate%", " · ~$rate% per hour")
                    } ?: "—"
                    FlowRow(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        kit.Label("$ear $level", Modifier.padding(end = 8.dp), size = 14)
                        kit.Label(detail, size = 13, color = colors.muted)
                    }
                }
            }
        }
    }
}

// Duration uses monotonic time. Consecutive reports from different sessions or over 15 minutes apart are unrelated.
internal fun batteryUsage(samples: List<JSONObject>): LongArray {
    val totals = LongArray(3)
    for (i in 1 until samples.size) {
        val a = samples[i - 1]
        val b = samples[i]
        val elapsed = b.optLong("elapsed") - a.optLong("elapsed")
        val kind = when (a.str("mode")) {
            "anc", "normal" -> 0
            "idle" -> 1
            "call" -> 2
            else -> -1
        }
        if (kind >= 0 && elapsed in 1..batteryGap && a.optLong("session") == b.optLong("session") &&
            (0..1).any { a.arr("active").optBoolean(it) }) totals[kind] += elapsed
    }
    return totals
}

@Composable private fun BatteryUsage(samples: List<JSONObject>) {
    val usage = remember(samples) { batteryUsage(samples) }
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
        val point = Offset(chart.fraction(row.time) * size.width, size.height * (1 - p.level / 100f))
        if (p.linked) {
            val corner = Offset(point.x, previous.y)
            drawLine(color, previous, corner, width, StrokeCap.Round)
            drawLine(color, corner, point, width, StrokeCap.Round)
        }
        drawCircle(color, radius, point)
        previous = point
    }
}

@Composable internal fun BatteryChart(history: BatteryHistory, includeCase: Boolean = false) {
    val hasCase = remember(history) { history.readings.any { it[2] != null } }
    // A case-only report cannot supply either earbud's cursor value when its line is hidden.
    val buds = remember(history) {
        if (!hasCase || history.readings.all { it.hasBud }) history else {
            val rows = history.readings.filter { it.hasBud }
            if (rows.isEmpty()) null else BatteryHistory(history.start, history.end, rows, history.samples)
        }
    }
    var showCase by rememberSaveable { mutableStateOf(includeCase) }
    val onlyCase = buds == null
    val chart = if (showCase) history else buds ?: history
    var focus by remember(chart) { mutableIntStateOf(chart.readings.lastIndex) }
    val palette = batteryColors()
    val lastSide = if (onlyCase || (showCase && hasCase)) 2 else 1
    val longRange = chart.end - chart.start >= 86_400_000L
    fun date(ms: Long, pattern: String) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(pattern))
    val reading = chart.readings[focus]
    val selected = reading.time
    val caption = when (reading.mode) {
        "normal" -> tr("播放", "Playback")
        "anc" -> tr("降噪 / 通透", "ANC / Transparency")
        "idle" -> tr("佩戴待机", "Idle while worn")
        "call" -> tr("通话", "Calls")
        else -> ""
    }
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val time = date(selected, if (longRange || date(selected, "MM-dd") != date(System.currentTimeMillis(), "MM-dd")) "MM-dd HH:mm" else "HH:mm")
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
                    val point = reading[i]
                    val level = point?.let { "${it.level}%" } ?: "—"
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LegendDot(palette[i])
                        kit.Label("$label $level", size = 13, bold = true)
                        if (point?.charging == true) Glyph(R.drawable.ic_dash_bolt, palette[i], 14.dp)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.height(172.dp).padding(end = 10.dp), verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End) {
                for (level in listOf(100, 50, 0)) kit.Label("$level%", size = 12, color = colors.muted)
            }
            val grid = colors.text.copy(.1f)
            val cursor = colors.muted.copy(.34f)
            val entrance = remember { Animatable(0f) }
            LaunchedEffect(Unit) { entrance.animateTo(1f, tween(420)) }
            fun select(x: Float, width: Int) { if (width > 0) focus = chart.nearest(x / width) }
            Spacer(Modifier.weight(1f).padding(vertical = 8.dp).height(156.dp).pointerInput(chart) {
                detectTapGestures { select(it.x, size.width) }
            }.pointerInput(chart) {
                detectHorizontalDragGestures(
                    onDragEnd = { focus = chart.readings.lastIndex },
                    onDragCancel = { focus = chart.readings.lastIndex },
                ) { change, _ -> select(change.position.x, size.width) }
            }.drawWithCache {
                // A week of samples need only be recorded once per visible series.
                // Keep the moving cursor and reveal animation outside the cached layers.
                val traces = List(lastSide + 1) { side ->
                    val layer = obtainGraphicsLayer()
                    layer.record {
                        drawBatteryTrace(chart, side, palette[side], 2.dp.toPx(), 2.dp.toPx())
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
                        val current = chart.readings[focus]
                        val x = chart.fraction(current.time) * size.width
                        drawLine(cursor, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                        traces.forEachIndexed { side, trace ->
                            drawLayer(trace)
                            val point = current[side] ?: return@forEachIndexed
                            val y = size.height * (1 - point.level / 100f)
                            drawCircle(palette[side], 4.dp.toPx(), Offset(x, y))
                        }
                    }
                }
            })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val format = if (chart.end - chart.start > 86_400_000L) "MM-dd" else "HH:mm"
            kit.Label(date(chart.start, format), size = 12, color = colors.muted)
            kit.Label(date(chart.end, format), size = 12, color = colors.muted)
        }
    }
}
