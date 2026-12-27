package dev.pedroz.opods

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONObject

private fun mobilityDegrees(value: Number?) = if (value == null) "—" else "${value.toDouble().roundToInt()}°"

internal fun mobilityDate(record: JSONObject): String {
    val ms = record.optLong("time")
    if (ms <= 0L) return "—"
    return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}

private fun mobilityCount(done: Int) = tr("$done/6 项", "$done/6 dirs")

internal fun mobilityCount(record: JSONObject) =
    mobilityCount(mobilityKeys.count { record.has(it) && record.optDouble(it).isFinite() })

@Composable internal fun Screen.HealthPage(page: Page) = key(s.deviceId, page) { HealthPageContent(page) }

@Composable private fun Screen.HealthPageContent(page: Page) {
    if (page == Page.Mobility || page == Page.MobilityFull) {
        key(s.session) { Mobility(guided = page == Page.MobilityFull) }
        return
    }
    val power = page == Page.Power || page == Page.PowerDay
    val hearing = page == Page.Listening
    val prefix = if (power) "power" else if (hearing) "listening" else "posture"
    var history by remember { mutableStateOf(HealthHistory()) }
    val source = s.frame.optLong(prefix + "Revision")
    LaunchedEffect(source, s.saved != null) {
        if (s.saved != null && !s.preview) request(prefix + "History", json("address" to s.selected)) { result ->
            val latest = vm.state.value
            if (latest.deviceId == s.deviceId && latest.frame.optLong(prefix + "Revision") == source && result is HealthHistory) {
                history = result
                dashboardData.fromDetail(prefix, source, result)
            }
        }
    }
    if (power) {
        BatteryDetails(history.power, fromTrend = page == Page.PowerDay)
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
            request("listeningClear", json("address" to s.selected)) { cleared ->
                if (cleared == true) dashboardData.listeningCleared(vm.state.value.frame.optLong("listeningRevision"))
            }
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
    var exercising by remember { mutableStateOf(false) }
    Section(tr("颈椎活动度", "Neck mobility"))
    kit.Panel {
        kit.Link(
            tr("颈椎健康操", "Neck exercises"),
            tr("3 分钟 · 跟随动画转头和侧屈", "3 min · Guided turns and side tilts"),
            icon = R.drawable.ic_card_play,
        ) { exercising = true }
        if (detect) {
            kit.Divider(66)
            kit.Link(
                Page.MobilityFull.title,
                tr("依次检测六个方向，比较活动范围", "Compare your range in all six directions"),
                s.ready,
                R.drawable.ic_health_target,
            ) { go(Page.MobilityFull) }
            kit.Divider(66)
            kit.Link(
                tr("单项检测", "Single direction"),
                tr("选择方向，测量活动角度", "Measure your range in one direction"),
                s.ready,
                R.drawable.ic_health_rotate,
            ) { go(Page.Mobility) }
        }
        if (detect || records.isNotEmpty() || s.saved != null) {
            kit.Divider(66)
            val record = records.firstOrNull()
            val detail = if (record == null) tr("暂无记录", "No records") else mobilityDate(record) + " · " + mobilityCount(record)
            kit.Link(Page.MobilityHistory.title, detail, icon = R.drawable.ic_dash_history) { go(Page.MobilityHistory) }
        }
    }
    if (exercising) NeckExerciseDialog { exercising = false }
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
                tr("在手机上显示姿态提醒", "Show posture alerts on phone"),
                env.optBoolean("postureAlert"),
                enabled = !s.preview,
                icon = R.drawable.ic_dash_bell,
            ) { command("notification", "postureAlert" to it) }
        }
    }
    Hint(tr("移除耳机会清除本机的姿态和活动度记录，已有备份不受影响。", "Removing earbuds clears local posture and mobility records. Existing backups are kept."))
}

// OPods times its own illustration. The earbuds may send only one frame at the end.
internal const val mobilityMotionMillis = 4_000L
internal const val mobilityResetMillis = 1_600L
private const val mobilityAdvanceMillis = 2_000L
private const val mobilityResultWaitMillis = 2_000L

private fun motionIssue(code: Int): String = when (code) {
    0 -> tr("角度无效，请重新检测。", "Invalid angle. Try again.")
    1 -> tr("检测失败，请回正后重试。", "Measurement failed. Return to the center and retry.")
    2 -> tr("未检测到动作，请按示范缓慢移动。", "No movement detected. Follow the demonstration slowly.")
    3 -> tr("头部晃动较大，请放慢动作。", "Too much movement. Slow down and steady your head.")
    4 -> tr("方向不符，请回正后按示范移动。", "Return to the center and follow the direction shown.")
    5 -> tr("耳机未开始检测，请重试。", "The earbuds did not start measuring. Try again.")
    6 -> failureLabel("postureMusicErr")
    7 -> failureLabel("postureCallErr")
    8 -> failureLabel("postureTwsErr")
    9 -> failureLabel("wear")
    10 -> tr("检测超时，请回正后重试。", "Measurement timed out. Return to the center and retry.")
    11 -> tr("耳机不支持活动度检测。", "These earbuds do not support mobility assessment.")
    12 -> tr("当前耳机固件不支持活动度检测。", "This firmware does not support mobility assessment.")
    else -> tr("耳机未返回有效角度，请回正后重试。", "No valid angle received. Return to the center and retry.")
}

@Composable private fun Screen.Mobility(guided: Boolean) {
    val directions = if (guided) assessmentOrder else MobilityDirection.entries
    var prepared by remember { mutableStateOf(false) }
    var calibrating by remember { mutableStateOf(false) }
    var afterCalibration by remember { mutableStateOf<MobilityDirection?>(null) }
    val supportsCalibration = "postureCalibrate" in s.keys
    var reviewReading by remember { mutableStateOf<Double?>(null) }
    var results by remember { mutableStateOf(emptyMap<String, Int>()) }
    var failures by remember { mutableIntStateOf(0) }
    var skipped by remember { mutableStateOf<MobilityDirection?>(null) }
    var autoAdvance by remember { mutableStateOf(false) }
    var returning by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<MobilityDirection?>(null) }
    var completed by remember { mutableStateOf<MobilityDirection?>(null) }
    var priorOutcome by remember { mutableLongStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var reportError by remember { mutableStateOf<Int?>(null) }
    var stopFailed by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf<MobilityDirection?>(null) }
    var issue by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val posture = s.device.obj("posture")
    val direction = selected
    val code = direction?.liveReport(posture)?.number("code")
    val finalReport = direction?.completedReport(posture)
    val finalCode = finalReport?.number("code")
    val finalAngle = finalReport?.reportedAngle()
    val currentStep = posture.optInt("activeStep")
    val running = s.canStop("postureDetect") || currentStep > 0
    val outcome = s.device.arr("opOutcomes").objects().lastOrNull { it.str("key") == "postureDetect" }
    val next = directions.firstOrNull { it != skipped && it.key !in results }

    fun calibrateThenMeasure(item: MobilityDirection) {
        afterCalibration = item
        calibrating = true
    }

    fun begin(item: MobilityDirection) {
        val latest = vm.state.value
        if (selected != null || saving || !latest.worn || !latest.accepts("postureDetect", item.step) ||
            latest.session != s.session || latest.deviceId != s.deviceId) return
        if (!prepared && "postureCalibrate" in latest.keys) {
            calibrateThenMeasure(item)
            return
        }
        autoAdvance = false
        returning = false
        reviewReading = null
        results = results - item.key
        completed = null
        started = false
        finishing = false
        reportError = null
        stopFailed = false
        retry = null
        issue = null
        priorOutcome = latest.device.arr("opOutcomes").objects()
            .lastOrNull { it.str("key") == "postureDetect" }?.optLong("id") ?: 0L
        selected = item
        write("postureDetect", item.step)
    }

    fun finish(item: MobilityDirection) {
        if (selected != item || finishing) return
        val latest = vm.state.value
        if (latest.session != s.session || latest.deviceId != s.deviceId) return
        val last = latest.device.obj("posture")
        if (last.optInt("activeStep") != item.step) return
        val sample = item.liveReport(last)
        if (sample != null && sample.reportedAngle() == null) reportError = sample.number("code") ?: 0
        finishing = true
        write("postureDetect", 0)
    }

    // Start timing on the direction ACK. A sample or an unrelated UI refresh
    // must never restart this clock, even on devices with animations disabled.
    LaunchedEffect(direction, currentStep, finishing, stopFailed) {
        if (direction == null || currentStep != direction.step || finishing || stopFailed) return@LaunchedEffect
        delay(mobilityMotionMillis)
        finish(direction)
    }

    LaunchedEffect(direction, running, currentStep, finishing, code, finalCode, finalAngle, outcome?.optLong("id")) {
        if (direction == null) return@LaunchedEffect
        val failed = outcome != null && outcome.optLong("id") > priorOutcome &&
            outcome.str("status") in setOf("failed", "cancelled")
        if (running) {
            if (currentStep == direction.step) started = true
            if (code != null && code != 0) {
                reportError = code
                issue = motionIssue(code)
            }
            if (failed && outcome.number("value") == 0) {
                priorOutcome = outcome.optLong("id")
                stopFailed = true
                finishing = false
                issue = failureLabel(outcome.str("reason"))
            } else if (reportError != null && !stopFailed && !finishing) {
                finish(direction)
            }
        } else if (started || finishing || failed) {
            // The stop ACK and the result push are independent. A matching
            // late result changes the effect keys above and cancels the wait.
            val validRun = started && finishing && !failed
            val error = if (finalReport == null) reportError else finalCode?.takeIf { finalAngle == null }
            if (validRun && error == null && finalAngle == null) delay(mobilityResultWaitMillis)
            if (selected != direction) return@LaunchedEffect
            // Only count failures reported by the earbuds. A missing ACK or
            // locally expired wait must not consume the single allowed skip.
            if (guided && validRun && error != null && error != 0) failures++
            val skip = guided && skipped == null && failures >= 3 && error != null
            if (validRun && (finalAngle != null || skip)) {
                // A successful 90° flexion reading needs confirmation. Never
                // reinterpret error frames or change the value sent by the buds.
                when {
                    skip -> skipped = direction
                    direction == MobilityDirection.Forward && finalAngle == 90 ->
                        reviewReading = finalReport.getDouble("angle")
                    else -> results = results + (direction.key to requireNotNull(finalAngle))
                }
                failures = 0
                completed = direction
                returning = !skip
                autoAdvance = guided && reviewReading == null && direction != directions.last()
                issue = null
            } else {
                retry = direction
                issue = when {
                    failed -> failureLabel(outcome.str("reason"))
                    started && error != null -> motionIssue(error)
                    else -> tr("耳机未返回结果，请重试。", "No result from the earbuds. Try again.")
                }
            }
            selected = null
            finishing = false
        }
    }
    LaunchedEffect(completed, returning) {
        if (returning) {
            delay(mobilityResetMillis)
            returning = false
        }
    }
    LaunchedEffect(s.worn) {
        if (!s.worn) {
            prepared = false
            autoAdvance = false
        }
    }
    LaunchedEffect(autoAdvance, completed, next, s.worn, returning) {
        if (!autoAdvance || next == null) return@LaunchedEffect
        if (!s.worn || returning) return@LaunchedEffect
        delay(mobilityAdvanceMillis)
        if (autoAdvance) {
            autoAdvance = false
            begin(next)
        }
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(s.session, s.deviceId) {
        onPauseOrDispose {
            autoAdvance = false
            selected = null
            retry = null
            issue = null
            closeTask("postureDetect")
            if (calibrating) {
                calibrating = false
                afterCalibration = null
                closeTask("postureCalibrate")
            }
        }
    }

    if (calibrating) {
        PostureCalibrationDialog(
            onCalibrated = {
                prepared = true
                afterCalibration?.let(::begin)
            },
            next = afterCalibration,
        ) {
            calibrating = false
            afterCalibration = null
        }
    }
    if (guided && !prepared && supportsCalibration && direction == null && results.isEmpty() && reviewReading == null) {
        kit.Panel {
            Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TaskIllustration("postureCalibrate", active = false, height = 148.dp)
                kit.Label(tr("先校准水平姿势，再按示范完成六个方向的检测。", "Calibrate your neutral position before measuring all six directions."),
                    size = 14, color = colors.muted)
                Spacer(Modifier.height(12.dp))
                kit.Action(controlName("postureCalibrate"), Modifier.fillMaxWidth(),
                    enabled = s.canEdit("postureCalibrate"), primary = true) { calibrating = true }
            }
        }
        return
    }
    val preview = next ?: directions.first()
    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (direction != null) {
                val status = when {
                    finishing -> tr("正在读取结果", "Reading result")
                    !started -> tr("准备中", "Getting ready")
                    else -> tr("检测中", "Measuring")
                }
                kit.Label(
                    "${direction.label} · $status",
                    Modifier.background(colors.primarySoft, CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
                    size = 13,
                    color = colors.primary,
                    bold = true,
                )
                Spacer(Modifier.height(12.dp))
                val phase = when {
                    !started -> MobilityPhase.Ready
                    finishing || stopFailed -> MobilityPhase.Hold
                    else -> MobilityPhase.Move
                }
                MobilityIllustration(direction, phase, 148.dp)
                Spacer(Modifier.height(12.dp))
                if (issue != null || !finishing) kit.Label(
                    issue ?: if (!started) tr("请平视前方，保持静止。", "Look straight ahead and hold still.")
                    else tr("跟随示范缓慢移动，以舒适为限。", "Move slowly as shown, staying within a comfortable range."),
                    size = 14, color = if (issue == null) colors.muted else colors.error,
                )
                Spacer(Modifier.height(12.dp))
                if (guided && !stopFailed) {
                    kit.Action(tr("暂停评估", "Pause assessment"), Modifier.fillMaxWidth()) {
                        selected = null
                        retry = direction
                        issue = null
                        closeTask("postureDetect")
                    }
                } else {
                    kit.Action(tr("结束检测", "Finish direction"), Modifier.fillMaxWidth(), enabled = started && !finishing, primary = true) {
                        finish(direction)
                    }
                }
            } else if (completed != null) {
                val item = requireNotNull(completed)
                val raw = reviewReading
                val value = if (item == skipped) tr("已跳过", "Skipped") else mobilityDegrees(raw?.toInt() ?: results[item.key])
                kit.Label(item.label + " · " + value, size = 20, color = colors.primary, bold = true)
                if (item != skipped) {
                    MobilityIllustration(item, MobilityPhase.Reset, 148.dp)
                    if (returning) kit.Label(tr("请缓慢回正", "Slowly return to center"), size = 14, color = colors.muted)
                }
                Spacer(Modifier.height(12.dp))
                if (raw != null) {
                    kit.Label(
                        tr("耳机报告成功，原始角度为 ${raw}°。请检查耳机佩戴和水平校准，无需刻意低头到这个角度。",
                            "The earbuds reported success with a raw angle of ${raw}°. Check the fit and calibration. Do not try to reach this angle."),
                        size = 14, color = colors.muted,
                    )
                    Spacer(Modifier.height(12.dp))
                    kit.Action(if (supportsCalibration) tr("重新校准并重测", "Recalibrate and retry") else tr("重新检测", "Retry"),
                        Modifier.fillMaxWidth(), enabled = s.worn && s.accepts("postureDetect", item.step), primary = true) {
                        if (supportsCalibration) calibrateThenMeasure(item) else begin(item)
                    }
                    kit.Action(tr("保留本次读数", "Keep reading"), Modifier.fillMaxWidth()) {
                        results = results + (item.key to raw.toInt())
                        reviewReading = null
                        autoAdvance = guided && s.worn
                    }
                } else if (guided && next != null && autoAdvance) {
                    if (!returning) kit.Label(tr("平视前方，等待下一项", "Face forward and wait for the next movement"), size = 14, color = colors.muted)
                    kit.Action(tr("暂停评估", "Pause assessment"), Modifier.fillMaxWidth()) { autoAdvance = false }
                } else if (guided && next != null) {
                    kit.Action(tr("继续评估", "Resume assessment"), Modifier.fillMaxWidth(),
                        enabled = !saving && s.accepts("postureDetect", next.step) && s.worn, primary = true,
                    ) { begin(next) }
                } else {
                    kit.Label(mobilityCount(results.size), size = 13, color = colors.muted)
                }
            } else {
                MobilityIllustration(retry ?: preview, MobilityPhase.Preview, 144.dp)
                Spacer(Modifier.height(12.dp))
                kit.Label(
                    issue ?: if (guided) tr("双耳佩戴，平视前方。各项检测会自动衔接，以舒适为限。",
                        "Wear both earbuds and look straight ahead. The next movement starts automatically. Stay within a comfortable range.")
                    else if (supportsCalibration && !prepared) tr("选择方向后先做水平校准。戴好双耳，平视前方。",
                        "Choose a direction to calibrate first. Wear both earbuds and look straight ahead.")
                    else tr("戴好双耳，平视前方后选择方向。缓慢活动，以舒适为限。结果仅供参考。",
                        "Wear both earbuds and look straight ahead before choosing a direction. Move slowly within a comfortable range. Results are for reference only."),
                    size = 13, color = if (issue == null) colors.muted else colors.error,
                )
                (retry ?: next?.takeIf { guided })?.let { item ->
                    Spacer(Modifier.height(12.dp))
                    val action = if (retry != null) tr("重试", "Retry") else tr("开始", "Start")
                    kit.Action(action + " · " + item.label, Modifier.fillMaxWidth(),
                        enabled = !saving && s.accepts("postureDetect", item.step) && s.worn, primary = true,
                    ) { begin(item) }
                }
            }
        }
    }

    val showReference = direction == null && reviewReading == null && results.isNotEmpty() && (!guided || next == null)
    Section(when {
        showReference -> tr("检测结果", "Results")
        !guided -> tr("选择检测方向", "Choose a movement")
        else -> tr("检测方向", "Directions")
    })
    val haptics = LocalHapticFeedback.current
    directions.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { item ->
                val value = results[item.key]
                val active = direction == item
                val canStart = !guided && !saving && direction == null && reviewReading == null && s.accepts("postureDetect", item.step) && s.worn
                val review = item == completed && reviewReading != null
                val action = if (value == null) tr("开始检测", "Start measurement") else tr("重新检测", "Measure again")
                val arrival = if (completed == item && ValueAnimator.areAnimatorsEnabled()) {
                    val progress = remember { Animatable(0f) }
                    LaunchedEffect(progress) { progress.animateTo(1f, tween(400)) }
                    progress
                } else null
                val tint = colors.primary
                val shape = RoundedCornerShape(18.dp)
                Column(
                    Modifier.weight(1f).fillMaxHeight().heightIn(min = 64.dp)
                        .clip(shape)
                        .background(if (active || value != null || canStart) colors.primarySoft else colors.card)
                        .drawBehind {
                            if (arrival != null) drawRect(tint.copy(alpha = (1f - arrival.value) * .18f))
                        }
                        .then(if (guided) Modifier else Modifier
                            .border(1.dp, if (canStart) tint.copy(alpha = .32f) else colors.divider, shape)
                            .clickable(enabled = canStart, role = Role.Button, onClickLabel = action) {
                                haptics.tick()
                                begin(item)
                            })
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        kit.Label(item.label, Modifier.weight(1f), size = if (guided) 14 else 15,
                            color = if (guided || active || canStart) colors.text else colors.muted, bold = true)
                        if (!guided && !active && !review) {
                            Box(Modifier.padding(start = 6.dp).size(30.dp)
                                .background(if (canStart) tint else colors.divider, CircleShape),
                                contentAlignment = Alignment.Center) {
                                Glyph(if (value == null) R.drawable.ic_card_play else R.drawable.ic_dash_refresh,
                                    if (canStart) colors.onPrimary else colors.muted, 17.dp)
                            }
                        }
                    }
                    if (guided || active || review || value != null) kit.Label(
                        when {
                            active -> tr("检测中…", "Measuring…")
                            review -> tr("待确认", "Review")
                            item == skipped -> tr("已跳过", "Skipped")
                            else -> mobilityDegrees(value)
                        },
                        Modifier.padding(top = 6.dp).graphicsLayer {
                            val remaining = 1f - (arrival?.value ?: 1f)
                            translationY = -8.dp.toPx() * remaining
                            alpha = 1f - .65f * remaining
                        },
                        size = if (active || review) 15 else 20,
                        color = if (active || value != null) colors.primary else colors.muted,
                        bold = true,
                    )
                    if (showReference && value != null) MobilityBandLabel(item, value)
                }
            }
        }
    }

    if (showReference) {
        kit.Panel { MobilityGuide(results) }
        Hint(mobilityAdvice(results))
    }
    kit.Action(
        tr("保存记录", "Save record"),
        Modifier.fillMaxWidth(),
        enabled = !saving && showReference && s.saved != null && !s.preview,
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
                tr("保存检测结果后可对比记录。", "Save a measurement to compare results."),
            )
        }
        return
    }
    records.forEach { record ->
        val values = remember(record) {
            mobilityKeys.mapNotNull { key ->
                record.optDouble(key).takeIf { it in -180.0..180.0 }?.roundToInt()?.let { key to it }
            }.toMap()
        }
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
                            val v = values[item.key]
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
            if (values.isNotEmpty()) {
                kit.Divider()
                MobilityGuide(values, history = true)
            }
        }
    }
}
