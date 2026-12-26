package dev.pedroz.opods

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withTimeoutOrNull

private const val calibrationKey = "postureCalibrate"

private fun PodsState.calibrationStart() = device.arr("opOutcomes").objects().lastOrNull {
    it.str("key") == calibrationKey && it.optInt("value") == 1
}

// A terminal push can precede the start ACK, or arrive in the same UI frame.
// "calibrated" can still refer to a previous run, so never use it as the result.
private suspend fun Screen.awaitCalibration(previous: Long): String {
    var observed = false
    // The device task expires in 20 s. Allow for the wear check and queued reads
    // before it starts, but don't strand the dialog if the service stops reporting.
    return withTimeoutOrNull(30_000) {
        vm.state.mapNotNull { current ->
            if (!current.online || current.session != s.session || current.deviceId != s.deviceId) {
                return@mapNotNull "notReady"
            }
            val posture = current.device.obj("posture")
            val op = current.calibrationStart()?.takeIf { it.optLong("id") > previous }
            val reason = current.device.str("result")
            when {
                op?.str("status") == "failed" -> op.str("reason")
                op?.str("status") == "cancelled" -> "cancelled"
                current.canStop(calibrationKey) || posture.optBoolean("calibrating") -> {
                    observed = true
                    if (current.worn) null else "wear"
                }
                !observed && op == null -> null
                reason == "timeout" -> "postureCalibrationTimeout"
                op?.str("reason") == "postureCalibrated" || posture.number("calibrationCode") == 0 -> "postureCalibrated"
                reason == "wear" || reason == "postureCalibrated" -> reason
                posture.has("calibrationCode") && reason.startsWith("posture") -> reason
                else -> "postureCalibrationFailed"
            }
        }.first()
    } ?: "postureCalibrationTimeout"
}

@Composable internal fun Screen.PostureCalibrationDialog(
    onCalibrated: () -> Unit = {},
    next: MobilityDirection? = null,
    dismiss: () -> Unit,
) {
    var running by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun cancel() {
        if (running && seconds == 0) closeTask(calibrationKey)
        running = false
        dismiss()
    }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        while (seconds > 0) {
            delay(1000)
            val current = vm.state.value
            if (!running || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                current.session != s.session || current.deviceId != s.deviceId) return@LaunchedEffect
            if (!current.worn || !current.accepts(calibrationKey, 1)) {
                result = if (!current.worn) "wear" else "busy"
                running = false
                return@LaunchedEffect
            }
            seconds--
        }
        val previous = vm.state.value.calibrationStart()?.optLong("id") ?: 0L
        write(calibrationKey, 1)
        result = awaitCalibration(previous)
        if (result == "wear" || result == "postureCalibrationTimeout") closeTask(calibrationKey)
        running = false
    }

    val success = result == "postureCalibrated"
    val failed = result != null && !success
    val status = when {
        success -> tr("校准完成", "Calibration complete")
        failed -> tr("校准未完成", "Calibration incomplete")
        running && seconds > 0 -> tr("$seconds 秒后开始", "Starting in $seconds s")
        running && !s.device.obj("posture").optBoolean("calibrating") -> tr("等待耳机响应", "Waiting for earbuds")
        running -> tr("正在校准", "Calibrating")
        s.worn -> tr("已佩戴双耳", "Both earbuds in")
        else -> tr("请佩戴双耳", "Wear both earbuds")
    }
    val guide = when {
        success -> null
        failed -> result?.let { failureLabel(it).takeUnless { label -> label == it } }
            ?: failureLabel("postureCalibrationFailed")
        running -> tr("平视前方，保持头部静止。", "Look straight ahead and hold your head still.")
        else -> tr("坐直并平视前方，倒计时 3 秒后开始校准。", "Sit upright and look straight ahead. Calibration begins after a 3-second countdown.")
    }
    kit.Dialog(controlName(calibrationKey), null, ::cancel) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            TaskIllustration(calibrationKey, active = running || success, height = 150.dp)
            Spacer(Modifier.height(12.dp))
            val tint = if (failed) colors.error else colors.primary
            kit.Label(status, Modifier.background(tint.copy(.1f), CircleShape)
                .padding(horizontal = 12.dp, vertical = 5.dp), size = 14, color = tint, bold = true)
            if (guide != null) {
                Spacer(Modifier.height(10.dp))
                kit.Label(guide, size = 14, color = colors.muted)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (success) {
                    val label = if (next == null) tr("完成", "Done") else tr("开始", "Start") + " · " + next.label
                    kit.Action(label, Modifier.weight(1f), enabled = next == null ||
                        (s.worn && s.accepts("postureDetect", next.step)), primary = true) {
                        onCalibrated()
                        dismiss()
                    }
                } else {
                    kit.Action(if (failed) tr("关闭", "Close") else tr("取消", "Cancel"), Modifier.weight(1f), click = ::cancel)
                    if (!running) kit.Action(
                        if (failed) tr("重试", "Retry") else tr("开始校准", "Start calibration"),
                        Modifier.weight(1f), enabled = s.worn && s.accepts(calibrationKey, 1), primary = true,
                    ) {
                        result = null
                        seconds = 3
                        running = true
                    }
                }
            }
        }
    }
}
