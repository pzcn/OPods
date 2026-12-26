package dev.pedroz.opods

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.json.JSONObject

private const val HOUR_MILLIS = 3_600_000L
internal const val DAY_MILLIS = 24 * HOUR_MILLIS

// Each column represents one hour. Leave missing hours empty, including after the last case reading.
internal fun batteryHours(samples: List<JSONObject>, now: Long): List<List<Int?>> {
    val window = batteryHistory(samples, null, 24, now)
    val series = List(3) { MutableList<Int?>(24) { null } }
    for (row in window.readings) {
        val slot = ((row.time - window.start) / HOUR_MILLIS).toInt().coerceAtMost(23)
        for (side in series.indices) {
            row[side]?.let { series[side][slot] = it.level }
        }
    }
    return series
}

@Composable internal fun Screen.BatteryTrendCard(modifier: Modifier, editPreview: Boolean) {
    val history = if (editPreview) null else dashboardHistory("power")
    var visible by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Slide the time axis even when disconnected. A tick only reuses the in-memory readings.
    var now by remember(history) { mutableLongStateOf(System.currentTimeMillis()) }
    if (visible && history?.power?.isNotEmpty() == true) LaunchedEffect(lifecycle, history) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000L - now % 60_000L)
            }
        }
    }
    val series = remember(history, now) { history?.let { batteryHours(it.power, now) } }
    val open: (() -> Unit)? = if (editPreview) null else ({ go(Page.PowerDay) })
    val card = modifier.onGloballyPositioned { visible = it.boundsInWindow().height > 0f }
    if (series == null || series.none { row -> row.any { it != null } }) {
        val message = when {
            editPreview -> tr("过去 24 小时", "Last 24 hours")
            history == null && !s.preview && s.saved != null -> "—"
            else -> tr("过去 24 小时暂无记录", "No readings in the last 24 hours")
        }
        Box(card, propagateMinConstraints = true) {
            CompactCard(cardIcon("batteryTrend"), Page.PowerDay.title, message, false, compact = true, onClick = open) {
                Glyph(R.drawable.ic_card_go, colors.muted, 18.dp)
            }
        }
        return
    }
    val palette = batteryColors()
    Column(card.fillMaxWidth().heightIn(min = 108.dp)
        .tilePress(open, shape = RoundedCornerShape(20.dp), fill = colors.card).padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            kit.Label(Page.PowerDay.title, Modifier.weight(1f), size = 15, bold = true)
            Glyph(R.drawable.ic_card_go, colors.muted, 15.dp)
        }
        val narrow = LocalWindowInfo.current.containerSize.width < with(LocalDensity.current) { 340.sp.toPx() }
        val names = listOf(tr("左耳", "Left"), tr("右耳", "Right"), tr("充电盒", "Case"))
        val shortNames = listOf(tr("左", "L"), tr("右", "R"), tr("盒", "C"))
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            names.forEachIndexed { index, name ->
                BatteryHourRow(name, shortNames[index].takeIf { narrow }, series[index], palette[index])
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            kit.Label(if (narrow) tr("24 小时", "24h") else tr("过去 24 小时", "Last 24h"),
                size = 11, color = colors.muted)
            kit.Label(tr("最近", "Last"), size = 11, color = colors.muted)
        }
    }
}

@Composable private fun BatteryHourRow(name: String, shortName: String?, levels: List<Int?>, color: Color) {
    val latest = levels.lastOrNull { it != null }
    val text = latest?.let { "$it%" } ?: "—"
    val track = colors.muted.copy(.28f)
    val density = LocalDensity.current
    val labelWidth = with(density) { if (shortName != null) 14.sp.toDp() else 34.sp.toDp() }
    val percentWidth = with(density) { 34.sp.toDp() }
    val summary = if (latest == null) tr("$name 暂无记录", "$name, no readings")
        else tr("$name 最近一次电量 $text", "$name, last reading $text")
    Row(Modifier.fillMaxWidth().semantics { contentDescription = summary },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        kit.Label(shortName ?: name, Modifier.width(labelWidth), size = 11, color = colors.muted)
        Canvas(Modifier.weight(1f).height(18.dp)) {
            val step = size.width / levels.size
            val stroke = minOf(step * .68f, 3.dp.toPx())
            val base = size.height - stroke / 2
            levels.forEachIndexed { i, level ->
                val x = (i + .5f) * step
                if (level == null) {
                    drawCircle(track, stroke / 2, Offset(x, base))
                } else {
                    val y = base - (size.height - stroke) * level / 100f
                    drawLine(color, Offset(x, base), Offset(x, y), stroke, StrokeCap.Round)
                }
            }
        }
        Box(Modifier.width(percentWidth), contentAlignment = Alignment.CenterEnd) {
            kit.Label(text, size = 12, color = if (latest == null) colors.muted else colors.text, bold = latest != null)
        }
    }
}
