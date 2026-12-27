package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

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

@Composable internal fun VoiceCommandGuide(items: List<Int>) {
    val ids = items.distinct().filter { it in 1..13 }
    if (ids.isEmpty()) return
    var open by remember(ids) { mutableStateOf(false) }
    val title = tr("语音口令说明", "Voice command guide")
    kit.Link(title, icon = R.drawable.ic_dash_info) { open = true }
    if (!open) return
    kit.Sheet(title, { open = false }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            kit.Label(
                tr("开启快捷语音指令后，无需唤醒词，直接说出引号里的口令。",
                    "With voice commands on, say the exact Chinese phrases shown below. No wake word is needed."),
                size = 14, color = colors.muted,
            )
            CommandGroup(tr("音乐媒体指令", "Media commands"), ids.filter { it in 1..6 })
            CommandGroup(tr("耳机功能指令", "Earbud commands"), ids.filter { it in 7..8 || it in 11..13 })
            CommandGroup(tr("通话指令", "Call commands"), ids.filter { it in 9..10 })
            kit.Action(tr("完成", "Done"), Modifier.fillMaxWidth().padding(top = 8.dp)) { open = false }
        }
    }
}

@Composable private fun CommandGroup(title: String, ids: List<Int>) {
    if (ids.isEmpty()) return
    kit.Label(title, Modifier.padding(top = 8.dp), size = 14, bold = true, color = colors.primary)
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ids.forEach { id ->
            val (phrase, meaning) = voiceCommand(id) ?: return@forEach
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                kit.Label(phrase, Modifier.weight(.4f), bold = true)
                kit.Label(meaning, Modifier.weight(.6f), size = 14, color = colors.muted)
            }
        }
    }
    if (ids.any { it in 2..6 }) kit.Label(
        tr("暂停、切歌和调节音量仅在播放媒体时可用。", "Pause, track changes and volume controls work only during playback."),
        size = 12, color = colors.muted,
    )
}
