package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    val close = { open = false }
    kit.Dialog(title, null, close, actions = { DialogDone(close) }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            kit.Label(
                tr("开启后直接说出以下口令，无需唤醒词。",
                    "Say the phrases in Chinese. No wake word needed."),
                size = 14, color = colors.muted,
            )
            CommandGroup(tr("媒体播放", "Media"), R.drawable.ic_card_play, ids.filter { it in 1..6 })
            CommandGroup(tr("耳机功能", "Earbuds"), R.drawable.ic_live_buds, ids.filter { it in 7..8 || it in 11..13 })
            CommandGroup(tr("来电", "Incoming calls"), R.drawable.ic_card_phone, ids.filter { it in 9..10 })
        }
    }
}

@Composable private fun CommandGroup(title: String, icon: Int, ids: List<Int>) {
    if (ids.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Leave room for the longest single phrase with quotation marks, even at large font sizes.
        val phraseWidth = with(LocalDensity.current) { 15.sp.toDp() * 7 }
        val inline = maxWidth >= phraseWidth + 10.dp + with(LocalDensity.current) { 14.sp.toDp() * 8 }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.semantics { heading() }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph(icon, colors.primary, 16.dp)
                kit.Label(title, size = 14, bold = true, color = colors.primary)
            }
            ids.forEach { id ->
                val (phrase, meaning) = voiceCommand(id) ?: return@forEach
                val row = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
                if (inline && id != 12) {
                    Row(row, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        kit.Label(phrase, Modifier.width(phraseWidth), bold = true)
                        kit.Label(meaning, Modifier.weight(1f), size = 14, color = colors.muted)
                    }
                } else {
                    Column(row, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        kit.Label(phrase, bold = true)
                        kit.Label(meaning, size = 14, color = colors.muted)
                    }
                }
            }
            if (ids.any { it in 2..6 }) kit.Label(
                tr("暂停、切歌和调节音量仅在播放媒体时可用。", "Pause, track changes and volume controls work only during playback."),
                size = 13, color = colors.muted,
            )
        }
    }
}
