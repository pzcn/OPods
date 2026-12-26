package dev.pedroz.opods

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.json.JSONObject

internal fun healthDuration(sec: Int): String {
    if (sec in 1..59) return tr("$sec 秒", "$sec sec")
    val minutes = sec / 60
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> tr("$m 分钟", "$m min")
        m == 0 -> tr("$h 小时", "$h h")
        else -> tr("$h 小时 $m 分", "$h h $m min")
    }
}

@Composable internal fun HealthDivider() {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(colors.text.copy(.11f)))
}

@Composable internal fun LegendDot(tint: Color) {
    Spacer(Modifier.size(9.dp).background(tint, CircleShape))
    Spacer(Modifier.width(7.dp))
}

@Composable internal fun EmptyHealth(icon: Int, title: String, detail: String? = null) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Glyph(icon, colors.primary, 36.dp)
        Spacer(Modifier.height(10.dp))
        kit.Label(title, size = 16, bold = true)
        if (detail != null) kit.Label(detail, Modifier.padding(top = 5.dp), 13, colors.muted)
    }
}

@Composable internal fun healthColors() = if (colors.card.luminance() < .5f)
    listOf(Color(0xFF4ED3B3), Color(0xFFFFC36C), Color(0xFFFF897A))
else listOf(Color(0xFF12A58A), Color(0xFFF5AE43), Color(0xFFED7061))

// A bucket can be present both in SQLite and in the latest earbud report.
// Keep the latest value at each UTC timestamp, then group by local date and hour.
internal fun healthIntervals(
    rows: List<JSONObject>, hearing: Boolean, week: Boolean, today: LocalDate, zone: ZoneId,
): List<IntArray> {
    val keys = if (hearing) listOf("safe", "moderate", "loud") else listOf("normal", "mild", "bad", "unknown")
    val result = List(if (week) 7 else 24) { IntArray(keys.size) }
    rows.associateBy { it.optLong("utc") }.forEach { (utc, row) ->
        val time = Instant.ofEpochSecond(utc).atZone(zone)
        val days = today.toEpochDay() - time.toLocalDate().toEpochDay()
        val slot = when {
            week && days in 0L..6L -> 6 - days.toInt()
            !week && days == 0L -> time.hour
            else -> return@forEach
        }
        keys.forEachIndexed { i, key -> result[slot][i] += row.optInt(key) }
    }
    return result
}

private fun IntArray.tracked() = this[0] + this[1] + this[2]

@Composable internal fun HealthTrend(rows: List<JSONObject>, hearing: Boolean, emptyMessage: String) {
    var week by rememberSaveable { mutableStateOf(false) }
    SegmentedTabs(listOf(tr("今日", "Today"), tr("近 7 天", "7 days")), if (week) 1 else 0) { week = it == 1 }
    val zone = ZoneId.systemDefault()
    val now = LocalDate.now(zone)
    val values = remember(rows, week, now, zone) { healthIntervals(rows, hearing, week, now, zone) }
    var active by remember(week, now) { mutableIntStateOf(-1) }
    val total = if (active >= 0) values[active] else IntArray(values.first().size) { i -> values.sumOf { it[i] } }
    val peak = values.maxOf { it.tracked() }
    val palette = healthColors()
    kit.Panel(Modifier.animateContentSize()) {
        if (peak == 0) {
            val title = if (hearing) tr("这段时间暂无听音记录", "No listening records for this period")
                else tr("这段时间暂无姿态记录", "No posture records for this period")
            EmptyHealth(R.drawable.ic_control_trend, title, emptyMessage)
        } else {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                val duration = healthDuration(total.tracked())
                val title = when {
                    active < 0 -> if (hearing) tr("听音 $duration", "Listened $duration") else tr("监测 $duration", "Tracked $duration")
                    week -> now.minusDays(6L - active).toString()
                    else -> "%02d:00–%02d:00".format(active, active + 1)
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    kit.Label(title, Modifier.padding(end = 8.dp), 16, bold = true)
                    if (active >= 0) {
                        kit.Label(tr("查看全部", "Show all"), Modifier.clickable { active = -1 }.padding(4.dp), 14, colors.primary)
                    } else {
                        val part = healthDuration(if (hearing) total[2] else total[1] + total[2])
                        kit.Label(if (hearing) tr("较高音量 $part", "Higher $part") else tr("低头 $part", "Head down $part"),
                            size = 13, color = colors.muted)
                    }
                }
                val progress = remember(week) { Animatable(0f) }
                LaunchedEffect(week) { progress.animateTo(1f, tween(450)) }
                Spacer(Modifier.height(16.dp))
                HealthBreakdown(total, hearing, palette) { progress.value }
                total.getOrNull(3)?.takeIf { it > 0 }?.let {
                    val unknown = healthDuration(it)
                    kit.Label(tr("未识别 $unknown，未计入监测时长", "$unknown unclassified, excluded from totals"),
                        Modifier.padding(top = 10.dp), 12, colors.muted)
                }
                Spacer(Modifier.height(20.dp))
                HealthDivider()
                Spacer(Modifier.height(14.dp))
                HealthBars(values, active, palette, now, peak, progress = { progress.value }) { i, tap ->
                    active = if (tap && i == active) -1 else i
                }
            }
        }
    }
}

@Composable private fun HealthBreakdown(
    total: IntArray, hearing: Boolean, palette: List<Color>, progress: () -> Float,
) {
    val sum = total.tracked()
    val portion = if (hearing) total[2] else total[1] + total[2]
    val share = if (sum == 0) "—" else "${(portion * 100.0 / sum).roundToInt()}%"
    val labels = if (hearing) listOf(tr("较低音量", "Lower"), tr("中等音量", "Moderate"), tr("较高音量", "Higher"))
        else listOf(tr("正常姿态", "Normal"), tr("轻度低头", "Mild"), tr("重度低头", "Severe"))
    val track = colors.text.copy(.09f)
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    // Keep the percentage inside the ring. Let the legend move below it before values crowd the labels.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(112.dp * scale).aspectRatio(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val width = size.minDimension * .097f
                val inset = Offset(width / 2, width / 2)
                val bounds = Size(size.width - width, size.height - width)
                if (sum == 0) drawCircle(track, bounds.minDimension / 2, style = Stroke(width))
                var start = -90f
                palette.forEachIndexed { i, tint ->
                    if (total[i] > 0) {
                        val sweep = total[i] * 360f / sum * progress()
                        val gap = if (total[i] == sum) 0f else minOf(2.2f, sweep / 3)
                        drawArc(tint, start + gap / 2, sweep - gap, false, inset, bounds, style = Stroke(width))
                        start += sweep
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                kit.Label(share, size = 26, bold = true)
                kit.Label(if (hearing) tr("高音量占比", "High volume") else tr("低头占比", "Head down"), size = 11, color = colors.muted)
            }
        }
        Column(Modifier.weight(1f).widthIn(min = 166.dp * scale), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            labels.forEachIndexed { i, title ->
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LegendDot(palette[i])
                        kit.Label(title, size = 12, color = colors.muted)
                    }
                    kit.Label(healthDuration(total[i]), size = 13, bold = true)
                }
            }
        }
    }
}

@Composable private fun HealthBars(
    values: List<IntArray>, active: Int, palette: List<Color>, now: LocalDate, peak: Int,
    progress: () -> Float, select: (Int, Boolean) -> Unit,
) {
    val week = values.size == 7
    val steps = if (week) 3600 else 60
    val max = if (week) (ceil(peak / 7200.0).toInt() * 7200) else maxOf(3600, peak)
    val grid = colors.text.copy(.11f)
    val latest by rememberUpdatedState(select)
    val count = values.size
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(110.dp).pointerInput(count) {
                detectTapGestures { latest((it.x / size.width * count).toInt().coerceIn(0, count - 1), true) }
            }.pointerInput(count) {
                detectHorizontalDragGestures { c, _ ->
                    latest((c.position.x / size.width * count).toInt().coerceIn(0, count - 1), false)
                }
            }) {
                for (j in 0..2) {
                    val y = size.height * j / 2
                    drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }
                val width = size.width / count
                val bar = minOf(width * .67f, 22.dp.toPx())
                values.forEachIndexed { i, bucket ->
                    var y = size.height
                    val x = (i + .5f) * width
                    val alpha = if (active < 0 || i == active) 1f else .34f
                    if (i == active) drawLine(grid, Offset(x, 0f), Offset(x, y), width * .9f, StrokeCap.Round)
                    palette.forEachIndexed { j, tint ->
                        val h = size.height * bucket[j] / max * progress()
                        y -= h
                        if (h > 0f) drawRect(tint, Offset(x - bar / 2, y), Size(bar, h), alpha)
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val sparse = week && maxWidth < 224.dp * LocalDensity.current.fontScale
                val labels = if (week) {
                    val days = if (sparse) listOf(6L, 3L, 0L) else (6L downTo 0L).toList()
                    days.map { now.minusDays(it).format(DateTimeFormatter.ofPattern("M/d")) }
                } else listOf("00", "06", "12", "18", "24")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    labels.forEach { kit.Label(it, size = if (week) 10 else 11, color = colors.muted) }
                }
            }
        }
        val unit = if (week) tr("时", "h") else tr("分", "m")
        Column(Modifier.padding(start = 9.dp).height(126.dp), horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.SpaceBetween) {
            kit.Label("${max / steps}$unit", size = 11, color = colors.muted)
            kit.Label("${max / (2 * steps)}$unit", size = 11, color = colors.muted)
            kit.Label("0", size = 11, color = colors.muted)
        }
    }
}

@Composable internal fun HealthGauge(value: String, fraction: Float, detail: String, tint: Color) {
    val level = remember { Animatable(0f) }
    LaunchedEffect(fraction) { level.animateTo(fraction.coerceIn(0f, 1f), tween(260)) }
    val track = colors.muted.copy(.16f)
    val diameter = 156.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Box(Modifier.fillMaxWidth().wrapContentWidth().width(diameter).aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = Stroke(10.dp.toPx(), cap = StrokeCap.Round)
            val origin = Offset(5.dp.toPx(), 5.dp.toPx())
            val bounds = Size(size.width - stroke.width, size.height - stroke.width)
            drawArc(track, 144f, 252f, false, origin, bounds, style = stroke)
            if (level.value > 0f) drawArc(tint, 144f, 252f * level.value, false, origin, bounds, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            kit.Label(value, size = 32, bold = true)
            kit.Label(detail, size = 12, color = colors.muted)
        }
    }
}

@Composable internal fun ListeningLive(volume: Int?, mode: String) {
    val palette = healthColors()
    val zone = when {
        volume == null -> null
        volume < 60 -> 0
        volume < 80 -> 1
        else -> 2
    }
    val tint = zone?.let { palette[it] } ?: colors.muted
    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                kit.Label(tr("实时音量", "Live volume"), Modifier.weight(1f), 16, bold = true)
                if (zone != null) {
                    Row(Modifier.background(tint.copy(.12f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        LegendDot(tint)
                        kit.Label(listOf(tr("较低", "Lower"), tr("中等", "Moderate"), tr("较高", "Higher"))[zone], size = 12, bold = true)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            HealthGauge(volume?.let { "$it%" } ?: "—", (volume ?: 0) / 100f, tr("系统音量", "System volume"), tint)
            val activity = when {
                volume == null -> tr("当前未播放", "No active audio")
                mode == "call" -> tr("通话中", "In call")
                else -> tr("媒体播放中", "Playing media")
            }
            kit.Label(activity, Modifier.align(Alignment.CenterHorizontally), 13, colors.muted)
        }
    }
}
