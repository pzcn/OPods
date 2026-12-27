package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

// Seated turns and side tilts, five-second holds, three repetitions on each side.
// https://www.nhs.uk/live-well/exercise/flexibility-exercises/
// https://www.cuh.nhs.uk/patient-information/neck-exercises-and-advice/
private val neckSequence = buildList {
    repeat(3) {
        add(MobilityDirection.TurnLeft)
        add(MobilityDirection.TurnRight)
    }
    repeat(3) {
        add(MobilityDirection.TiltLeft)
        add(MobilityDirection.TiltRight)
    }
}
private const val readyMs = 3_000L
private const val moveMs = 4_000L
private const val holdMs = 5_000L
private const val returnMs = 3_000L
private const val stepMs = readyMs + moveMs + holdMs + returnMs
internal val exerciseDurationMs = neckSequence.size * stepMs

internal data class NeckCue(val index: Int, val phase: MobilityPhase, val seconds: Int) {
    val direction get() = neckSequence[index]
    val startMs get() = index * stepMs

    fun fraction(elapsedMs: Long) = when (phase) {
        MobilityPhase.Move -> (elapsedMs - startMs - readyMs) / moveMs.toFloat()
        MobilityPhase.Hold -> 1f
        MobilityPhase.Reset -> (startMs + stepMs - elapsedMs) / returnMs.toFloat()
        else -> 0f
    }.coerceIn(0f, 1f)
}

internal fun neckCue(elapsedMs: Long): NeckCue? {
    if (elapsedMs !in 0L until exerciseDurationMs) return null
    val index = (elapsedMs / stepMs).toInt()
    val t = elapsedMs % stepMs
    fun cue(phase: MobilityPhase, until: Long) = NeckCue(index, phase, ((until - t + 999) / 1000).toInt())
    return when {
        t < readyMs -> cue(MobilityPhase.Ready, readyMs)
        t < readyMs + moveMs -> cue(MobilityPhase.Move, readyMs + moveMs)
        t < stepMs - returnMs -> cue(MobilityPhase.Hold, stepMs - returnMs)
        else -> cue(MobilityPhase.Reset, stepMs)
    }
}

@Composable internal fun NeckExerciseDialog(dismiss: () -> Unit) {
    // A practice session is local to this dialog. It never starts an assessment or writes a reading.
    var elapsed by remember { mutableLongStateOf(-1L) }
    var playing by remember { mutableStateOf(false) }
    val cue = remember { derivedStateOf { neckCue(elapsed) } }.value
    val remaining by remember { derivedStateOf { ((exerciseDurationMs - elapsed + 999L) / 1000L).toInt() } }
    val finished by remember { derivedStateOf { elapsed >= exerciseDurationMs } }
    val haptics = LocalHapticFeedback.current
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { playing = false }

    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        val start = withFrameMillis { it } - elapsed
        while (playing) {
            val now = withFrameMillis { it }
            if (!playing) break
            elapsed = now - start
            if (elapsed >= exerciseDurationMs) {
                playing = false
                haptics.result(true)
            }
        }
    }

    kit.Dialog(tr("颈椎健康操", "Neck exercises"), null, dismiss) {
        if (playing) {
            val view = LocalView.current
            DisposableEffect(view) {
                val previous = view.keepScreenOn
                view.keepScreenOn = true
                onDispose { view.keepScreenOn = previous }
            }
        }
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            NeckExerciseIllustration(cue.takeIf { playing }) { elapsed }
            if (cue != null) {
                kit.Progress(1f - remaining * 1000f / exerciseDurationMs, Modifier.fillMaxWidth())
                val time = "${remaining / 60}:${(remaining % 60).toString().padStart(2, '0')}"
                kit.Label(
                    tr("动作 ${cue.index + 1} / ${neckSequence.size}  ·  剩余 $time",
                        "Step ${cue.index + 1} / ${neckSequence.size}  ·  $time left"),
                    size = 14, color = colors.muted,
                )
            }
            val heading = when {
                finished -> tr("跟练完成", "Routine complete")
                cue == null -> tr("3 分钟 · 每侧各 3 次", "3 min · 3 reps per side")
                !playing -> tr("已暂停", "Paused")
                cue.phase == MobilityPhase.Move -> cue.direction.label
                cue.phase == MobilityPhase.Hold -> tr("保持姿势", "Hold gently")
                cue.phase == MobilityPhase.Reset -> tr("慢慢回正", "Return slowly")
                else -> tr("平视前方", "Look ahead")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                kit.Label(heading, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    size = 18, color = colors.primary, bold = true)
                if (playing && cue != null) kit.Label(
                    tr("${cue.seconds} 秒", "${cue.seconds} s"), size = 18, color = colors.primary, bold = true,
                )
            }
            val instruction = when {
                finished -> tr("回到舒适的坐姿，放松双肩。", "Sit comfortably and relax your shoulders.")
                cue == null -> tr("坐直，双脚平放，放松双肩。左右转头和侧屈都以舒适为限。如有疼痛或头晕，请立即停止。",
                    "Sit upright with feet flat and shoulders relaxed. Turn and tilt only as far as feels comfortable. Stop if you feel pain or dizziness.")
                !playing -> tr("先慢慢回正。继续时会从当前动作的起点开始。", "Gently return to center. Resume to restart this movement.")
                cue.phase == MobilityPhase.Move -> tr("双肩保持放松，幅度以舒适为限。", "Keep your shoulders relaxed. Stay within a comfortable range.")
                else -> tr("自然呼吸。如有疼痛或头晕，请停止。", "Breathe naturally. Stop if you feel pain or dizziness.")
            }
            kit.Label(instruction, size = 14, color = colors.muted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (finished) {
                    kit.Action(tr("完成", "Done"), Modifier.fillMaxWidth(), primary = true, click = dismiss)
                } else {
                    kit.Action(tr("退出", "Exit"), Modifier.weight(1f), click = dismiss)
                    val action = when {
                        playing -> tr("暂停", "Pause")
                        cue != null -> tr("继续", "Resume")
                        else -> tr("开始跟练", "Start")
                    }
                    kit.Action(action, Modifier.weight(1f), primary = true) {
                        // Always give the user a new preparation interval after an interruption.
                        if (!playing) elapsed = cue?.startMs ?: 0L
                        playing = !playing
                    }
                }
            }
        }
    }
}
