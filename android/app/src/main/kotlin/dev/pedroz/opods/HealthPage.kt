package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject

private val directions = listOf("backward", "forward", "leftTilt", "rightTilt", "rotateLeft", "rotateRight")
private fun direction(i: Int) = if (NativeLanguage.english) listOf("Look up","Look down","Tilt left","Tilt right","Turn left","Turn right")[i]
    else listOf("后仰","前屈","左侧屈","右侧屈","左旋","右旋")[i]
private fun degrees(v: Double?) = v?.takeIf { it.isFinite() }?.let { "%.1f°".format(it) } ?: "—"
private fun duration(sec: Int) = "%d h %02d min".format(sec / 3600, (sec % 3600) / 60)

@Composable internal fun Screen.HealthPage(page: Page) = key(s.deviceId, page) { HealthPageContent(page) }

@Composable private fun Screen.HealthPageContent(page: Page) {
    if (page == Page.Mobility) {
        Mobility()
        return
    }
    val power = page == Page.Power
    val hearing = page == Page.Listening
    val prefix = if (power) "power" else if (hearing) "listening" else "posture"
    var history by remember { mutableStateOf("") }
    val source = s.frame.optLong(prefix + "Revision")
    LaunchedEffect(source, s.saved != null) {
        if (s.saved != null && !s.preview) request(prefix + "History",json("address" to s.selected)) { result ->
            val latest = vm.state.value
            if (latest.deviceId == s.deviceId && latest.frame.optLong(prefix + "Revision") == source && result is String) history = result
        }
    }
    val data = remember(history) { if (!power && history.isNotEmpty()) JSONObject(history) else JSONObject() }
    if (power) {
        val rows = remember(history) { if (history.isEmpty()) emptyList() else JSONArray(history).objects() }
        val current = s.session.takeIf { s.ready && !s.preview }
        var range by remember { mutableIntStateOf(0) }
        val chart = remember(rows, range, current) {
            batteryHistory(rows, current, listOf(0, 24, 168)[range], System.currentTimeMillis())
        }
        kit.Panel {
            if (current != null) {
                kit.Info(tr("预估播放时长","Estimated playback"), remaining(s) ?: tr("等待有效播放样本","Waiting for playback samples"))
            } else {
                kit.Info(s.name, if (s.preview) tr("模拟耳机","Simulated earbuds") else tr("本地电量记录","Saved battery history"))
            }
            val first = if (current == null) tr("最近一次","Latest") else tr("本次连接","Current")
            kit.Choice(tr("时间范围","Period"), listOf(first, "24 h", "7 d"), range) { range = it }
            BatteryChart(chart)
        }
        return
    }
    if (hearing) {
        val live = s.frame.obj("listeningLive")
        var clear by remember { mutableStateOf(false) }
        kit.Panel {
            val volume = live.number("volumePct")?.takeIf { s.online && live.optBoolean("active") }
            kit.Info(tr("当前系统音量","Current system volume"), value = volume?.let { "$it%" } ?: "—")
            kit.Link(tr("清除听音记录","Clear listening history"),enabled = s.saved != null && !s.preview) { clear = true }
        }
        if (clear) Confirm(tr("清除记录？","Clear history?"),s.name,{ clear = false }) {
            command("listeningClear","address" to s.selected)
        }
        Hint(tr("记录系统音量和时长，无法推算实际声压。","Records system volume and duration. Actual sound pressure is unknown."))
    } else {
        kit.Panel {
            s.keys.filter { it.startsWith("posture") && it != "postureDetect" && it != "posture" }.forEach { Setting(it) }
            if ("postureDetect" in s.keys) kit.Link(Page.Mobility.title, enabled = s.ready) { go(Page.Mobility) }
            kit.Link(tr("同步记录","Sync records"), enabled = s.ready && s.device.has("posture")) { command("syncPosture","since" to 0) }
        }
    }
    val buckets = if (s.preview && !hearing) s.device.obj("posture").arr("buckets") else data.arr("buckets")
    var week by remember { mutableStateOf(false) }
    kit.Panel {
        kit.Choice(tr("时间范围","Period"),listOf(tr("今日","Today"),tr("近 7 天","7 days")),if (week) 1 else 0) { week = it == 1 }
        val keys = if (hearing) listOf("safe","moderate","loud") else listOf("normal","mild","bad","unknown")
        val labels = if (hearing) listOf(tr("较低","Lower"),tr("中等","Moderate"),tr("较高","Higher"))
            else listOf(tr("正常","Normal"),tr("轻度","Mild"),tr("低头","Bent"),tr("未知","Unknown"))
        val now = LocalDate.now()
        val values = remember(buckets,week,now) {
            val a = List(if (week) 7 else 24) { IntArray(keys.size) }
            buckets.objects().forEach { b ->
                val dt = Instant.ofEpochSecond(b.optLong("utc")).atZone(ZoneId.systemDefault())
                val days = now.toEpochDay() - dt.toLocalDate().toEpochDay()
                val i = if (week) 6 - days.toInt() else if (days == 0L) dt.hour else -1
                if (i in a.indices) keys.forEachIndexed { j,k -> a[i][j] += b.optInt(k) }
            }
            a
        }
        var active by remember(week,history) { mutableIntStateOf(-1) }
        val max = values.maxOf { it.sum() }.coerceAtLeast(1)
        val palette = listOf(colors.primary,Color(0xFFE9A53E),Color(0xFFDE6760),colors.muted.copy(.4f))
        if (values.none { it.sum() > 0 }) Hint(tr("暂无记录","No records")) else {
            InteractiveChart(values.size, { index, tap -> active = if (tap && index == active) -1 else index }) {
                val width = size.width / values.size
                values.forEachIndexed { i, bucket ->
                    var y = size.height
                    bucket.forEachIndexed { j, sec ->
                        val h = size.height * sec / max
                        y -= h
                        drawRect(palette[j],Offset((i + .13f) * width, y),Size(.74f * width,h),alpha = if (active < 0 || active == i) 1f else .4f)
                    }
                }
            }
            val total = keys.indices.map { k -> if (active >= 0) values[active][k] else values.sumOf { it[k] } }
            val heading = when {
                active < 0 -> tr("合计","Total")
                week -> now.minusDays(6L - active).toString()
                else -> "%02d:00".format(active)
            }
            kit.Info(heading, value = duration(total.sum()))
            for (i in total.indices) kit.Info(labels[i], value = duration(total[i]))
            if (!hearing) {
                val known = total.take(3).sum()
                kit.Info(tr("低头占比","Head-down share"),value = if (known == 0) "—" else "%.1f%%".format(100.0 * (total[1] + total[2]) / known))
            }
        }
    }
    if (!hearing) {
        val records = data.arr("mobility").objects()
        Section(tr("活动度记录","Mobility history"))
        records.forEachIndexed { i, record ->
            val previous = records.getOrNull(i + 1)
            kit.Panel {
                kit.Info(date(record.optLong("time")))
                directions.forEachIndexed { j, k ->
                    val angle = record.optDouble(k)
                    val delta = angle - (previous?.optDouble(k) ?: Double.NaN)
                    kit.Info(direction(j), if (delta.isFinite()) "%+.1f°".format(delta) else null, degrees(angle))
                }
            }
        }
        if (records.isEmpty()) Hint(tr("暂无记录","No records"))
    }
}

private fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

@Composable private fun InteractiveChart(count: Int, select: (Int, Boolean) -> Unit, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    val latest by rememberUpdatedState(select)
    Canvas(Modifier.fillMaxWidth().height(174.dp).padding(16.dp).pointerInput(count) {
        detectTapGestures { latest((it.x / size.width * count).toInt().coerceIn(0,count - 1), true) }
    }.pointerInput(count) {
        detectHorizontalDragGestures { c,_ -> latest((c.position.x / size.width * count).toInt().coerceIn(0,count - 1), false) }
    }, onDraw = draw)
}

private const val batteryGap = 15 * 60_000L

internal data class BatteryPoint(val time: Long, val level: Int, val charging: Boolean, val linked: Boolean)

internal class BatteryHistory(val start: Long, val end: Long, val readings: List<List<BatteryPoint?>>) {
    val times = readings.map { row -> row.firstNotNullOf { it?.time } }
    fun fraction(time: Long) = (time - start).toFloat() / (end - start)

    fun nearest(fraction: Float): Int {
        val time = start + ((end - start) * fraction.coerceIn(0f, 1f).toDouble()).roundToLong()
        val index = times.binarySearch(time)
        if (index >= 0) return index
        val next = -index - 1
        return when {
            next == 0 -> 0
            next == times.size -> times.lastIndex
            time - times[next - 1] < times[next] - time -> next - 1
            else -> next
        }
    }
}

/** PowerLog orders rows by wall time. Only fresh reports can create points. */
internal fun batteryHistory(rows: List<JSONObject>, session: Long?, hours: Int, now: Long): BatteryHistory {
    val since = now - hours * 3_600_000L
    val samples = rows.filter { it.optLong("time") <= now && (hours == 0 || it.optLong("time") >= since) }
    fun fresh(row: JSONObject, side: Int) = row.str("mode") != "end" &&
        row.arr("fresh").optBoolean(side) && row.arr("levels").optInt(side, -1) in 0..100
    val period = if (hours != 0) samples else {
        val id = session ?: samples.lastOrNull { row -> (0..2).any { fresh(row, it) } }?.optLong("session")
        samples.filter { it.optLong("session") == id }
    }
    val end = if (session == null && hours == 0 && period.isNotEmpty()) period.last().optLong("time") else now
    val start = if (hours == 0) min(period.firstOrNull()?.optLong("time") ?: end, end - 300_000L) else since
    val previous = arrayOfNulls<JSONObject>(3)
    val readings = period.mapNotNull { row ->
        val levels = row.arr("levels")
        val time = row.optLong("time")
        val points = List(3) { side ->
            val last = previous[side]
            val charging = row.arr("charging").optBoolean(side)
            val linked = last != null && last.optLong("session") == row.optLong("session") &&
                time - last.optLong("time") in 0..batteryGap &&
                row.optLong("elapsed") - last.optLong("elapsed") in 0..batteryGap &&
                last.arr("charging").optBoolean(side) == charging
            if (!linked || row.str("mode") == "end" || levels.optInt(side, -1) !in 0..100) previous[side] = null
            if (fresh(row, side)) {
                previous[side] = row
                BatteryPoint(time, levels.getInt(side), charging, linked)
            } else null
        }
        points.takeIf { it.any { point -> point != null } }
    }
    return BatteryHistory(start, end, readings)
}

@Composable private fun BatteryChart(chart: BatteryHistory) {
    if (chart.readings.isEmpty()) { Hint(tr("这段时间暂无电量记录","No readings for this period")); return }
    var focus by remember(chart) { mutableIntStateOf(chart.readings.lastIndex) }
    val palette = listOf(colors.primary, Color(0xffdf9731), colors.muted)
    fun select(x: Float, width: Int) { if (width > 0) focus = chart.nearest(x / width) }
    Canvas(Modifier.fillMaxWidth().height(174.dp).padding(16.dp).pointerInput(chart) {
        detectTapGestures { select(it.x, size.width) }
    }.pointerInput(chart) {
        detectHorizontalDragGestures(
            onDragEnd = { focus = chart.readings.lastIndex },
            onDragCancel = { focus = chart.readings.lastIndex },
        ) { change, _ -> select(change.position.x, size.width) }
    }) {
        for (i in 0..4) {
            val y = size.height * i / 4
            drawLine(palette[2].copy(alpha = .18f), Offset(0f, y), Offset(size.width, y))
        }
        val x = chart.fraction(chart.times[focus]) * size.width
        drawLine(palette[2].copy(alpha = .5f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
        for (side in 0..2) {
            var previous = Offset.Zero
            chart.readings.forEachIndexed { index, row ->
                val p = row[side] ?: return@forEachIndexed
                val point = Offset(chart.fraction(p.time) * size.width, size.height * (1 - p.level / 100f))
                if (p.linked) {
                    val corner = Offset(point.x, previous.y)
                    drawLine(palette[side], previous, corner, 2.dp.toPx(), StrokeCap.Round)
                    drawLine(palette[side], corner, point, 2.dp.toPx(), StrokeCap.Round)
                }
                drawCircle(palette[side], (if (index == focus) 4.dp else 2.dp).toPx(), point)
                previous = point
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        kit.Label(date(chart.start), size = 12, color = colors.muted)
        kit.Label(date(chart.end), size = 12, color = colors.muted)
    }
    Hint(date(chart.times[focus]))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(tr("左耳","Left"), tr("右耳","Right"), tr("充电盒","Case")).forEachIndexed { i, label ->
            val p = chart.readings[focus][i]
            val level = if (p == null) "—" else "${p.level}%" + if (p.charging) " ⚡" else ""
            kit.Label("$label $level", Modifier.weight(1f), size = 13, color = palette[i], bold = true)
        }
    }
}

@Composable private fun Screen.Mobility() = key(s.session) {
    var results by remember { mutableStateOf(emptyMap<String,Double>()) }
    var selected by remember { mutableIntStateOf(-1) }
    var peak by remember { mutableStateOf<Double?>(null) }
    var priorOutcome by remember { mutableLongStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val posture = s.device.obj("posture")
    val live = posture.obj("liveRange")
    val angle = live.optDouble("angle").takeIf {
        selected >= 0 && posture.optInt("activeStep") == selected + 1 && live.optInt("step") == selected + 1 &&
            live.optInt("code",-1) == 0 && abs(it) <= 180
    }?.let(::abs)
    LaunchedEffect(angle) { if (angle != null) peak = max(peak ?: 0.0, angle) }
    val running = s.canStop("postureDetect") || posture.optInt("activeStep") > 0
    val outcome = s.device.arr("opOutcomes").objects().lastOrNull { it.str("key") == "postureDetect" }
    LaunchedEffect(selected, running, outcome?.optLong("id")) {
        if (selected >= 0) {
            val failed = outcome != null && outcome.optLong("id") > priorOutcome &&
                outcome.str("status") in setOf("failed", "cancelled")
            if (running) started = true
            else if (started || failed) {
                peak?.let { results = results + (directions[selected] to it) }
                selected = -1
            }
        }
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(s.session, s.deviceId) {
        onPauseOrDispose {
            selected = -1
            vm.closeTask(s, "postureDetect")
        }
    }
    Hint(tr("戴好双耳，按顺序缓慢活动。可跳过或重测任一方向。结果仅用于个人记录。","Wear both earbuds. Move slowly. Skip or repeat any direction. For personal tracking only."))
    if (selected >= 0) {
        kit.Panel {
            kit.Info(direction(selected),tr("峰值","Peak") + " " + degrees(peak),degrees(angle))
            kit.Action(tr("结束本项","Finish direction"),Modifier.fillMaxWidth(),primary = true) {
                write("postureDetect",0)
                peak?.let { results = results + (directions[selected] to it) }
                selected = -1
            }
        }
    }
    kit.Panel {
        directions.forEachIndexed { i,k ->
            kit.Link(direction(i), degrees(results[k]), !saving && selected < 0 && s.accepts("postureDetect", i + 1) && s.worn) {
                peak = null
                started = false
                priorOutcome = outcome?.optLong("id") ?: 0L
                selected = i
                write("postureDetect",i+1)
            }
        }
    }
    kit.Action(tr("保存记录","Save record"),Modifier.fillMaxWidth(), enabled = !saving && selected < 0 && results.isNotEmpty() && s.saved != null && !s.preview,primary = true) {
        if (saving) return@Action
        saving = true
        val record = json("address" to s.selected, "time" to System.currentTimeMillis())
        results.forEach { (k,v) -> record.put(k,v) }
        request("saveMobility",record) { ok ->
            val latest = vm.state.value
            if (!scope.isActive || latest.session != s.session || latest.deviceId != s.deviceId) return@request
            saving = false
            if (ok == true) back() else message(tr("保存失败，请重试","Could not save. Try again."))
        }
    }
}
