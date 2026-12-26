package dev.pedroz.opods

import android.animation.ValueAnimator
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

internal enum class WhiteNoiseAction { Play, Download, Stop }

internal data class DashboardNoise(
    val id: String, val name: String, val scene: String, val action: WhiteNoiseAction?,
    val playing: Boolean, val downloading: Boolean, val endsAt: Long, val error: String,
)

internal fun PodsState.dashboardNoise(): DashboardNoise? {
    if (!online || preview) return null
    val data = frame.optJSONObject("whiteNoise")?.takeIf { it.str("deviceKey") == deviceId.uppercase() } ?: return null
    val playing = data.optBoolean("playing")
    val pending = data.str("pendingPlayId")
    val download = data.str("downloadingId")
    // A gesture can start a different track from the one selected in the player.
    val id = pending.ifBlank { data.str(if (playing) "activeTrackId" else "selectedTrackId") }
    val track = if (id.isBlank()) null else data.arr("tracks").objects().firstOrNull { it.str("id") == id }
    val action = when {
        playing || pending.isNotBlank() -> WhiteNoiseAction.Stop
        track == null -> null
        track.optBoolean("downloaded") -> WhiteNoiseAction.Play
        // Never replace a manual download in progress or fetch an unknown track.
        download.isNotBlank() || track.optBoolean("custom") || track.opt("downloaded") != false -> null
        else -> WhiteNoiseAction.Download
    }
    return DashboardNoise(id, track?.str("name").orEmpty(), track?.str("scene").orEmpty(), action,
        playing, download.isNotBlank(), data.optLong("timerEndsAt"), data.str("error"))
}

@Composable internal fun Screen.DashboardWhiteNoise(modifier: Modifier, editPreview: Boolean) {
    val noise = remember(s.deviceId, s.session, s.online, s.frame.optJSONObject("whiteNoise")) { s.dashboardNoise() }
    if (noise == null && s.online && !s.preview && !editPreview) {
        LaunchedEffect(s.deviceId, s.session) { command("whiteNoiseState") }
    }
    val action = noise?.action
    val stopping = action == WhiteNoiseAction.Stop
    val enabled = !editPreview && action != null
    val label = when (action) {
        WhiteNoiseAction.Stop -> tr("停止白噪音", "Stop white noise")
        WhiteNoiseAction.Download -> tr("下载并播放白噪音", "Download and play white noise")
        else -> tr("播放白噪音", "Play white noise")
    }
    val subtitle = when {
        !s.online -> tr("耳机未连接", "Earbuds disconnected")
        s.preview -> tr("模拟预览", "Demo")
        noise == null && !editPreview -> tr("正在读取…", "Loading…")
        noise != null && noise.name.isNotBlank() -> noise.name
        stopping -> tr("正在播放", "Playing")
        else -> tr("选择音源", "Choose a sound")
    }
    val haptics = LocalHapticFeedback.current
    var visible by remember { mutableStateOf(true) }
    val open = if (s.online && !editPreview) Modifier.clickable(role = Role.Button) { go(Page.White) } else Modifier
    kit.Panel(modifier) {
        Row(Modifier.fillMaxWidth().onGloballyPositioned { visible = it.boundsInWindow().height > 0f }
            .then(open)
            .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(colors.primarySoft, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center) {
                if (noise?.playing == true && visible && !editPreview &&
                    env.optBoolean("playbackEffects", true) && ValueAnimator.areAnimatorsEnabled()) {
                    PlayingBars(colors.primary)
                } else SceneGlyph(noise?.scene.orEmpty(), colors.primary, 22.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    kit.Label(Page.White.title, Modifier.weight(1f, fill = false), 16, bold = true)
                    Glyph(R.drawable.ic_card_go, colors.muted, 14.dp)
                }
                kit.Label(subtitle, size = 13, color = colors.muted, maxLines = 1)
                if (noise != null && !editPreview) NoiseStatus(noise, visible)
            }
            Box(Modifier.size(48.dp).clip(CircleShape).background(if (enabled) colors.primary else colors.cardHigh)
                .semantics { contentDescription = label }
                .clickable(enabled = enabled, role = Role.Button) {
                    if (noise == null || !enabled) return@clickable
                    val latest = vm.state.value
                    if (latest.session != s.session || latest.deviceId != s.deviceId || latest.dashboardNoise() != noise) return@clickable
                    when (action) {
                        WhiteNoiseAction.Stop -> command("whiteNoiseStop")
                        WhiteNoiseAction.Play -> command("whiteNoisePlay", "trackId" to noise.id, "selectDefault" to false)
                        WhiteNoiseAction.Download -> command("whiteNoiseDownload", "trackId" to noise.id,
                            "autoPlay" to true, "selectDefault" to false)
                        null -> return@clickable
                    }
                    haptics.toggle(!stopping)
                }, contentAlignment = Alignment.Center) {
                val tint = if (enabled) colors.onPrimary else colors.muted
                if (stopping) Box(Modifier.size(16.dp).background(tint, RoundedCornerShape(4.dp)))
                else Box(Modifier.padding(start = 2.dp)) { Glyph(R.drawable.ic_card_play, tint, 22.dp) }
            }
        }
    }
}

@Composable private fun NoiseStatus(noise: DashboardNoise, visible: Boolean) {
    val text = when {
        noise.playing && noise.endsAt > 0L -> {
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            var now by remember(noise.endsAt) { mutableLongStateOf(System.currentTimeMillis()) }
            if (visible) LaunchedEffect(lifecycle, noise.endsAt) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while (true) {
                        now = System.currentTimeMillis()
                        if (now >= noise.endsAt) break
                        delay(1000L)
                    }
                }
            }
            tr("剩余 ", "Remaining ") + formatWhiteNoiseCountdown(noise.endsAt - now)
        }
        noise.playing -> tr("播放中", "Playing")
        noise.downloading && noise.action != WhiteNoiseAction.Play -> tr("下载中…", "Downloading…")
        noise.action == WhiteNoiseAction.Stop -> tr("准备播放…", "Preparing…")
        noise.action == WhiteNoiseAction.Download -> if (noise.error.isBlank()) tr("下载并播放", "Download and play")
            else tr("重试下载并播放", "Retry download and play")
        noise.error.isNotBlank() -> noise.error
        else -> return
    }
    kit.Label(text, size = 12, color = colors.primary)
}
