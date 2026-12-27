package dev.pedroz.opods

import android.animation.ValueAnimator
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

// These phrases are recognized by the earbud firmware. Only descriptions are localized.
private fun voiceCommand(id: Int) = when (id) {
    1 -> "“播放音乐”" to tr("继续媒体播放", "Resume playback")
    2 -> "“暂停播放”" to tr("暂停媒体播放", "Pause playback")
    3 -> "“上一首”" to tr("播放歌曲时切回上一首", "Go to the previous track")
    4 -> "“下一首”" to tr("播放歌曲时切换下一首", "Skip to the next track")
    5 -> "“减小音量”" to tr("播放媒体时降低媒体音量", "Turn down media volume")
    6 -> "“增大音量”" to tr("播放媒体时提高媒体音量", "Turn up media volume")
    7 -> "“降噪模式”" to tr("将耳机切换至降噪模式", "Turn on noise cancellation")
    8 -> "“通透模式”" to tr("将耳机切换至通透模式", "Turn on transparency")
    9 -> "“接听电话”" to tr("来电时接听电话", "Answer an incoming call")
    10 -> "“挂断电话”" to tr("来电时拒接电话", "Decline an incoming call")
    11 -> "“自适应模式”" to tr("将耳机切换至自适应模式", "Switch to adaptive mode")
    12 -> "“降噪关闭” / “关闭模式”" to tr("关闭耳机降噪模式", "Turn off noise cancellation")
    13 -> "“打开翻译”" to tr("打开 AI 实时翻译功能", "Turn on AI live translation")
    else -> null
}

@Composable internal fun Screen.VoiceCommandsPage() {
    val value = s.value("voiceCommand")
    if (value == null) {
        Hint(when {
            !s.online -> tr("耳机已断开", "Earbuds disconnected")
            !s.ready -> tr("正在读取语音指令设置…", "Reading voice command settings…")
            else -> tr("当前耳机不支持快捷语音指令", "Voice commands are unavailable for these earbuds")
        })
        return
    }
    val ids = s.device.arr("voiceCommandItems").ints().distinct().filter { it in 1..13 }
    kit.Panel {
        VoiceWave(
            enabled = value == 1,
            animate = !readOnly && !LocalPageLeaving.current && env.optBoolean("playbackEffects", true),
        )
        Setting("voiceCommand", tr("启用语音指令", "Enable voice commands"),
            toggleSummary = tr("直接说出口令，无需唤醒词。", "Say a command in Chinese. No wake word needed."))
    }
    if (ids.isEmpty()) return
    CommandGroup(tr("媒体播放", "Media"), ids.filter { it in 1..6 })
    if (ids.any { it in 2..6 }) Hint(
        tr("暂停、切歌和调节音量仅在播放媒体时可用。", "Pause, track changes and volume controls work only during playback.")
    )
    CommandGroup(tr("耳机功能", "Earbuds"), ids.filter { it in 7..8 || it in 11..13 })
    CommandGroup(tr("来电", "Incoming calls"), ids.filter { it in 9..10 })
}

@Composable private fun CommandGroup(title: String, ids: List<Int>) {
    if (ids.isEmpty()) return
    Section(title)
    kit.Panel {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            val density = LocalDensity.current
            val phraseWidth = with(density) { 15.sp.toDp() * 7 }
            val inline = maxWidth >= phraseWidth + 12.dp + with(density) { 14.sp.toDp() * 8 }
            Column {
                ids.forEach { id ->
                    val (phrase, meaning) = voiceCommand(id) ?: return@forEach
                    val row = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 11.dp)
                    // The two aliases for ANC off need a full line even at normal font sizes.
                    if (inline && id != 12) {
                        Row(row, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            kit.Label(phrase, Modifier.width(phraseWidth), bold = true)
                            kit.Label(meaning, Modifier.weight(1f), size = 14, color = colors.muted)
                        }
                    } else {
                        Column(row, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            kit.Label(phrase, bold = true)
                            kit.Label(meaning, size = 14, color = colors.muted)
                        }
                    }
                }
            }
        }
    }
}

// Decorative only. The earbuds recognise commands, so the phone never needs an audio stream.
@Composable private fun VoiceWave(enabled: Boolean, animate: Boolean) {
    val accent = colors.primary
    val ink = colors.onPrimary
    var visible by remember { mutableStateOf(false) }
    val moving = animate && visible && ValueAnimator.areAnimatorsEnabled()
    val phase = if (moving && enabled) {
        rememberInfiniteTransition(label = "Voice").animateFloat(
            0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "Voice pulse",
        )
    } else null
    val intro = remember { Animatable(0f) }
    LaunchedEffect(moving) {
        if (moving && !enabled && intro.value == 0f) intro.animateTo(1f, tween(1600, easing = LinearEasing))
    }
    Spacer(Modifier.fillMaxWidth().height(110.dp)
        .onVisibilityChanged(minFractionVisible = .01f) { visible = it }
        .drawWithCache {
            val unit = minOf(size.width / 320f, size.height / 110f)
            val bubble = Path().apply {
                moveTo(-26f, 0f)
                cubicTo(-26f, -13f, -15f, -23f, 0f, -23f)
                cubicTo(15f, -23f, 26f, -13f, 26f, 0f)
                cubicTo(26f, 13f, 15f, 23f, 0f, 23f)
                quadraticTo(-4f, 23f, -8f, 22f)
                quadraticTo(-14f, 26f, -21f, 26f)
                quadraticTo(-23f, 26f, -22f, 24f)
                quadraticTo(-18f, 20f, -18f, 16f)
                quadraticTo(-26f, 9f, -26f, 0f)
                close()
            }
            val glow = Brush.radialGradient(
                listOf(accent.copy(.18f), accent.copy(0f)), Offset.Zero, 58f,
            )
            val heights = floatArrayOf(6f, 12f, 8f, 18f, 12f, 22f, 15f, 7f, 11f, 5f, 9f, 4f, 2f, 1f)
            onDrawBehind {
                val t = (phase?.value ?: intro.value) * (2f * PI.toFloat())
                withTransform({
                    translate(center.x, center.y + 2f * unit)
                    scale(unit, unit, Offset.Zero)
                }) {
                    drawCircle(glow, 58f, Offset.Zero)
                    drawCircle(accent.copy(.08f), 35f + 1.5f * sin(t), Offset.Zero)
                    for (side in -1..1 step 2) for (i in heights.indices) {
                        val x = side * (44f + 8f * i)
                        val pulse = .5f + .5f * sin(t * 2f + i * .65f + side * .45f)
                        val h = heights[i] * (.48f + .52f * pulse) * if (enabled) 1f else .68f
                        val opacity = (.78f - .045f * i) * if (enabled) 1f else .65f
                        drawLine(accent.copy(opacity), Offset(x, -h), Offset(x, h), 4f, StrokeCap.Round)
                    }
                    drawPath(bubble, accent)
                    for (i in -2..2) {
                        val x = i * 6f
                        val h = (10f - 1.8f * i * i) * (.96f + .24f * sin(3f * t + 1.5f * i))
                        drawLine(ink, Offset(x, -h), Offset(x, h), 3.2f, StrokeCap.Round)
                    }
                }
            }
        })
}
