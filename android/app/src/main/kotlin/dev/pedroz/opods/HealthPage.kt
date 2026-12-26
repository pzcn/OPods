package dev.pedroz.opods

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.isActive
import org.json.JSONObject

private fun mobilityDegrees(value: Double?) = if (value == null) "—" else "${value.roundToInt()}°"

internal fun mobilityDate(record: JSONObject): String {
    val ms = record.optLong("time")
    if (ms <= 0L) return "—"
    return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}

internal fun mobilityCount(record: JSONObject): String {
    val done = mobilityKeys.count { record.has(it) && record.optDouble(it).isFinite() }
    return tr("$done/6 项", "$done/6 dirs")
}

@Composable internal fun Screen.HealthPage(page: Page) = key(s.deviceId, page) { HealthPageContent(page) }

@Composable private fun Screen.HealthPageContent(page: Page) {
    if (page == Page.Mobility || page == Page.MobilityFull) {
        Mobility(guided = page == Page.MobilityFull)
        return
    }
    val power = page == Page.Power
    val hearing = page == Page.Listening
    val prefix = if (power) "power" else if (hearing) "listening" else "posture"
    var history by remember { mutableStateOf(HealthHistory()) }
    val source = s.frame.optLong(prefix + "Revision")
    LaunchedEffect(source, s.saved != null) {
        if (s.saved != null && !s.preview) request(prefix + "History", json("address" to s.selected)) { result ->
            val latest = vm.state.value
            if (latest.deviceId == s.deviceId && latest.frame.optLong(prefix + "Revision") == source && result is HealthHistory) history = result
        }
    }
    if (power) {
        BatteryDetails(history.power)
        return
    }
    val records = history.mobility
    if (page == Page.MobilityHistory) {
        MobilityHistory(records)
        return
    }
    val posture = s.device.optJSONObject("posture")
    val liveBuckets = if (hearing) null else posture?.optJSONArray("buckets")
    val buckets = remember(history, liveBuckets) {
        if (liveBuckets == null) history.buckets else history.buckets + liveBuckets.objects()
    }
    if (hearing) {
        val live = s.frame.obj("listeningLive")
        val volume = live.number("volumePct")?.takeIf { s.online && live.optBoolean("active") && it in 0..100 }
        ListeningLive(volume, live.str("mode"))
        HealthTrend(buckets, true, tr("连接耳机播放音频后，这里会显示听音时长。", "Listen with your earbuds to see the duration here."))
        Hint(tr("记录系统音量和时长，无法推算实际声压。", "Records system volume and duration. Actual sound pressure is unknown."))
        var clear by remember { mutableStateOf(false) }
        kit.Panel {
            kit.CommandRow(
                tr("清除听音记录", "Clear listening history"), destructive = true,
                enabled = s.saved != null && !s.preview,
                icon = R.drawable.ic_dash_history,
            ) { clear = true }
        }
        if (clear) Confirm(tr("清除记录？", "Clear history?"), s.name, { clear = false }, destructiveLabel = tr("清除", "Clear")) {
            command("listeningClear", "address" to s.selected)
        }
    } else {
        val empty = when {
            !s.online -> tr("连接耳机后可同步记录。", "Connect your earbuds to sync records.")
            s.value("postureMonitor") == 0 -> tr("开启实时姿态监测后可查看记录。", "Enable posture monitoring to start tracking.")
            posture?.opt("calibrated") == false -> tr("请先佩戴双耳并校准姿态。", "Wear both earbuds and calibrate your posture.")
            else -> tr("佩戴耳机一段时间后可同步记录。", "Wear the earbuds for a while, then sync your records.")
        }
        HealthTrend(buckets, false, empty)
        PostureOptions(records)
    }
}

@Composable private fun Screen.PostureOptions(records: List<JSONObject>) {
    val detect = "postureDetect" in s.keys
    if (detect || records.isNotEmpty() || s.saved != null) {
        Section(tr("颈椎活动度", "Neck mobility"))
        kit.Panel {
            if (detect) {
                kit.Link(
                    Page.MobilityFull.title,
                    tr("依次检测六个方向，比较活动范围", "Compare your range in all six directions"),
                    s.ready,
                    R.drawable.ic_health_target,
                ) { go(Page.MobilityFull) }
                kit.Divider(66)
                kit.Link(
                    tr("单项检测", "Single direction"),
                    tr("选择方向，查看实时角度和峰值", "See the live angle and peak for one direction"),
                    s.ready,
                    R.drawable.ic_health_rotate,
                ) { go(Page.Mobility) }
                kit.Divider(66)
            }
            val record = records.firstOrNull()
            val detail = if (record == null) tr("暂无记录", "No records") else mobilityDate(record) + " · " + mobilityCount(record)
            kit.Link(Page.MobilityHistory.title, detail, icon = R.drawable.ic_dash_history) { go(Page.MobilityHistory) }
        }
    }
    val tracking = listOf("postureMonitor", "postureCalibrate").filter { it in s.keys }
    if (tracking.isNotEmpty()) {
        Section(tr("姿态监测", "Posture monitoring"))
        kit.Panel {
            if ("postureMonitor" in tracking) {
                Setting("postureMonitor", tr("实时姿态监测", "Live posture tracking"), R.drawable.ic_card_posture)
            }
            if ("postureMonitor" in tracking && "postureCalibrate" in tracking) kit.Divider(66)
            if ("postureCalibrate" in tracking) Setting("postureCalibrate", icon = R.drawable.ic_health_ruler)
        }
    }
    val reminders = s.keys.filter { it.startsWith("posture") && it !in tracking && it != "postureDetect" && it != "posture" }
    val icons = mapOf(
        "postureFatigue" to R.drawable.ic_health_alarm,
        "postureExercise" to R.drawable.ic_control_lotus,
        "postureTone" to R.drawable.ic_card_sound,
    )
    if (reminders.isNotEmpty() || tracking.isNotEmpty()) {
        Section(tr("提醒设置", "Reminders"))
        kit.Panel {
            reminders.sortedBy { icons.keys.indexOf(it) }.forEach { Setting(it, icon = icons[it] ?: R.drawable.ic_dash_bell) }
            kit.Toggle(
                tr("手机通知提醒", "Phone notifications"),
                env.optBoolean("postureAlert"),
                tr("在手机上显示耳机发出的姿态提醒", "Show posture alerts from your earbuds on this phone"),
                enabled = !s.preview,
                icon = R.drawable.ic_dash_bell,
            ) { command("notification", "postureAlert" to it) }
        }
    }
    Hint(tr("移除耳机会清除本机的姿态和活动度记录，已有备份不受影响。", "Removing earbuds clears local posture and mobility records. Existing backups are kept."))
}

@Composable private fun Screen.Mobility(guided: Boolean) = key(s.session, guided) {
    var results by remember { mutableStateOf(emptyMap<String, Double>()) }
    var selected by remember { mutableStateOf<MobilityDirection?>(null) }
    var completed by remember { mutableStateOf<MobilityDirection?>(null) }
    var peak by remember { mutableStateOf<Double?>(null) }
    var priorOutcome by remember { mutableLongStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val posture = s.device.obj("posture")
    val direction = selected
    val angle = direction?.angle(posture)
    var received by remember(direction) { mutableStateOf(false) }
    if (angle != null && !received) SideEffect { received = true }
    fun record(item: MobilityDirection, value: Double) {
        results = results + (item.key to value)
        completed = item
    }
    val reportedPeak = direction?.peak(posture) ?: angle
    LaunchedEffect(direction, reportedPeak) {
        if (reportedPeak != null) peak = max(peak ?: 0.0, reportedPeak)
    }
    val running = s.canStop("postureDetect") || posture.optInt("activeStep") > 0
    val outcome = s.device.arr("opOutcomes").objects().lastOrNull { it.str("key") == "postureDetect" }
    LaunchedEffect(direction, running, outcome?.optLong("id")) {
        if (direction != null) {
            val failed = outcome != null && outcome.optLong("id") > priorOutcome &&
                outcome.str("status") in setOf("failed", "cancelled")
            if (running) started = true
            else if (started || failed) {
                peak?.let { record(direction, it) }
                selected = null
            }
        }
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(s.session, s.deviceId) {
        onPauseOrDispose {
            selected = null
            closeTask("postureDetect")
        }
    }

    val preview = remember(results) {
        MobilityDirection.entries.firstOrNull { it.key !in results } ?: MobilityDirection.Forward
    }
    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (direction != null) {
                val demo = angle == null && !received && !posture.has("liveRange")
                val status = when {
                    demo -> tr("动作示范", "Demo")
                    angle != null -> tr("实时", "Live")
                    else -> tr("等待数据", "Waiting for data")
                }
                kit.Label(
                    "${direction.label} · $status",
                    Modifier.background(colors.primarySoft, CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
                    size = 13,
                    color = colors.primary,
                    bold = true,
                )
                Spacer(Modifier.height(12.dp))
                MobilityIllustration(direction, demo, angle, 148.dp)
                Spacer(Modifier.height(12.dp))
                HealthGauge(
                    value = mobilityDegrees(angle),
                    fraction = ((angle ?: 0.0) / 90.0).toFloat(),
                    detail = tr("峰值 ", "Peak ") + mobilityDegrees(peak),
                    tint = colors.primary,
                )
                Spacer(Modifier.height(12.dp))
                kit.Action(tr("结束检测", "Finish direction"), Modifier.fillMaxWidth(), primary = true) {
                    if (selected != direction) return@Action
                    // A report may have reached the ViewModel since the last rendered frame.
                    val latest = vm.state.value
                    if (latest.session != s.session || latest.deviceId != s.deviceId) return@Action
                    val last = latest.device.obj("posture")
                    val finalPeak = direction.peak(last) ?: direction.angle(last)
                    val result = finalPeak?.let { max(peak ?: 0.0, it) } ?: peak
                    write("postureDetect", 0)
                    result?.let { record(direction, it) }
                    selected = null
                }
            } else {
                MobilityIllustration(preview, demo = true, angle = null, height = 144.dp)
                Spacer(Modifier.height(12.dp))
                kit.Label(
                    if (guided) tr("颈椎六向完整评估", "Six-direction assessment") else tr("颈椎活动度检测", "Neck mobility check"),
                    size = 18,
                    bold = true,
                )
                kit.Label(
                    tr("戴好双耳，选择下方任意方向缓慢活动至舒适极限。结果仅用于个人参考。",
                        "Wear both earbuds, choose a direction below and move slowly to a comfortable limit."),
                    Modifier.padding(top = 6.dp),
                    13,
                    colors.muted,
                )
            }
        }
    }

    Section(tr("检测方向", "Directions"))
    MobilityDirection.entries.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { item ->
                val value = results[item.key]
                val active = direction == item
                val canStart = !saving && direction == null && s.accepts("postureDetect", item.step) && s.worn
                val arrival = if (completed == item && ValueAnimator.areAnimatorsEnabled()) {
                    val progress = remember { Animatable(0f) }
                    LaunchedEffect(progress) { progress.animateTo(1f, tween(400)) }
                    progress
                } else null
                val tint = colors.primary
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .background(if (active || value != null) colors.primarySoft else colors.card)
                        .drawBehind {
                            if (arrival != null) drawRect(tint.copy(alpha = (1f - arrival.value) * .18f))
                        }
                        .clickable(enabled = canStart) {
                            if (selected != null || saving) return@clickable
                            peak = null
                            completed = null
                            started = false
                            priorOutcome = outcome?.optLong("id") ?: 0L
                            selected = item
                            write("postureDetect", item.step)
                        }
                        .padding(14.dp),
                ) {
                    kit.Label(item.label, size = 14, color = colors.text, bold = true)
                    Spacer(Modifier.height(6.dp))
                    kit.Label(
                        if (active) tr("检测中…", "Measuring…") else mobilityDegrees(value),
                        Modifier.graphicsLayer {
                            val remaining = 1f - (arrival?.value ?: 1f)
                            translationY = -8.dp.toPx() * remaining
                            alpha = 1f - .65f * remaining
                        },
                        size = 20,
                        color = if (active || value != null) colors.primary else colors.muted,
                        bold = true,
                    )
                }
            }
        }
    }

    kit.Action(
        tr("保存记录", "Save record"),
        Modifier.fillMaxWidth(),
        enabled = !saving && direction == null && results.isNotEmpty() && s.saved != null && !s.preview,
        primary = true,
    ) {
        if (saving || selected != null) return@Action
        saving = true
        val record = json("address" to s.selected, "time" to System.currentTimeMillis())
        results.forEach { (k, v) -> record.put(k, v) }
        request("saveMobility", record) { ok ->
            val latest = vm.state.value
            if (!scope.isActive || latest.session != s.session || latest.deviceId != s.deviceId) return@request
            saving = false
            if (ok == true) back() else message(tr("保存失败，请重试", "Could not save. Try again."))
        }
    }
}

@Composable private fun Screen.MobilityHistory(records: List<JSONObject>) {
    if (records.isEmpty()) {
        kit.Panel {
            EmptyHealth(
                R.drawable.ic_dash_history,
                tr("暂无活动度记录", "No mobility records"),
                tr("完成颈椎活动度检测并保存后，将在此展示历史对比。", "Completed mobility assessments will appear here."),
            )
        }
        return
    }
    records.forEach { record ->
        kit.Panel {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    kit.Label(mobilityDate(record), Modifier.weight(1f), 15, bold = true)
                    kit.Label(mobilityCount(record), size = 12, color = colors.primary, bold = true)
                }
                val columns = if (NativeLanguage.english || LocalDensity.current.fontScale > 1.15f) 2 else 3
                MobilityDirection.entries.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { item ->
                            val v = record.optDouble(item.key).takeIf { it.isFinite() }
                            Column(
                                Modifier.weight(1f).fillMaxHeight().background(colors.surface, RoundedCornerShape(12.dp)).padding(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                kit.Label(item.label, size = 11, color = colors.muted)
                                kit.Label(mobilityDegrees(v), Modifier.padding(top = 2.dp), 15, colors.text, bold = true)
                            }
                        }
                    }
                }
            }
        }
    }
}
