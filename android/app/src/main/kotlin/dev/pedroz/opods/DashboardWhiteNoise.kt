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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

internal enum class WhiteNoiseAction { Play, Download, Stop, StopEarbuds }

internal data class DashboardNoise(
    val id: String, val name: String, val action: WhiteNoiseAction?,
    val playing: Boolean, val downloading: Boolean, val endsAt: Long, val error: String,
) {
    val cancellingDownload get() = action == WhiteNoiseAction.Stop && downloading && !playing
}

internal fun PodsState.dashboardNoise(): DashboardNoise? {
    if (!online || preview) return null
    val data = frame.optJSONObject("whiteNoise")?.takeIf { it.str("deviceKey") == deviceId.uppercase() }
    // A physical long press starts the earbuds without the phone player. A
    // phone catalog may not even be attached yet, or belong to a prior device.
    if (value("offlineZen") == 1) {
        val file = device.optJSONObject("zenFile")?.takeIf { it.optBoolean("valid") }
        val name = file?.let { storedZenScene(it, data?.arr("tracks")?.objects().orEmpty()) }
        return DashboardNoise(file?.str("id").orEmpty(), name.orEmpty(), WhiteNoiseAction.StopEarbuds,
            playing = true, downloading = false, endsAt = 0L, error = "")
    }
    if (data == null) return null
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
    return DashboardNoise(id, track?.str("name").orEmpty(), action, playing,
        download.isNotBlank() && download == id, data.optLong("timerEndsAt"), data.str("error"))
}

@Composable internal fun Screen.DashboardWhiteNoise(modifier: Modifier, editPreview: Boolean) {
    val noise = remember(s.deviceId, s.session, s.online, s.frame.optJSONObject("whiteNoise"),
        s.value("offlineZen"), s.device.optJSONObject("zenFile"), NativeLanguage.english) { s.dashboardNoise() }
    if (noise == null && s.online && !s.preview && !editPreview) {
        LaunchedEffect(s.deviceId, s.session) { command("whiteNoiseState") }
    }
    val subtitle = when {
        !s.online -> tr("耳机未连接", "Earbuds disconnected")
        s.preview -> tr("连接耳机后可播放", "Connect to play")
        noise == null && !editPreview -> tr("正在读取…", "Loading…")
        noise != null && noise.name.isNotBlank() -> noise.name
        noise?.action == WhiteNoiseAction.StopEarbuds -> controlName("offlineZen")
        noise?.action == WhiteNoiseAction.Stop -> tr("当前音源", "Current sound")
        else -> tr("选择音源", "Choose a sound")
    }
    var visible by remember { mutableStateOf(true) }
    Box(modifier.onGloballyPositioned { visible = it.boundsInWindow().height > 0f }, propagateMinConstraints = true) {
        CompactCard(cardIcon("white"), Page.White.title, subtitle, noise?.playing == true, compact = true,
            onClick = if (s.online && !editPreview) ({ go(Page.White) }) else null,
            footer = { if (noise != null && !editPreview) NoiseStatus(noise, visible) },
        ) {
            if (noise?.playing == true && visible && !editPreview &&
                env.optBoolean("playbackEffects", true) && ValueAnimator.areAnimatorsEnabled()) {
                PlayingBars(colors.primary, Modifier.padding(end = 10.dp))
            }
            NoiseButton(noise, editPreview)
        }
    }
}

@Composable private fun Screen.NoiseButton(noise: DashboardNoise?, editPreview: Boolean) {
    val action = noise?.action
    val onEarbuds = action == WhiteNoiseAction.StopEarbuds
    val stopping = onEarbuds || action == WhiteNoiseAction.Stop
    val enabled = !editPreview && action != null && (!onEarbuds || s.accepts("offlineZen", 0))
    val label = when {
        noise?.cancellingDownload == true -> tr("取消下载白噪音", "Cancel white noise download")
        onEarbuds -> tr("停止耳机专注", "Stop Zen Mode Air")
        stopping -> tr("停止白噪音", "Stop white noise")
        action == WhiteNoiseAction.Download -> tr("下载并播放白噪音", "Download and play white noise")
        else -> tr("播放白噪音", "Play white noise")
    }
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val tap = if (editPreview) Modifier else Modifier.semantics { contentDescription = label }
        .clickable(enabled = enabled, role = Role.Button) {
            if (noise == null || !enabled) return@clickable
            val latest = vm.state.value
            if (latest.session != s.session || latest.deviceId != s.deviceId || latest.dashboardNoise() != noise) return@clickable
            if (!stopping && !canPlayPhoneNoise(context)) return@clickable
            when (action) {
                WhiteNoiseAction.StopEarbuds -> write("offlineZen", 0)
                WhiteNoiseAction.Stop -> command("whiteNoiseStop")
                WhiteNoiseAction.Play -> command("whiteNoisePlay", "trackId" to noise.id, "selectDefault" to false)
                WhiteNoiseAction.Download -> command("whiteNoiseDownload", "trackId" to noise.id,
                    "autoPlay" to true, "selectDefault" to false)
            }
            haptics.toggle(!stopping)
        }
    // The 48 dp touch area extends into the card padding without growing the icon row.
    Box(Modifier.size(32.dp).requiredSize(48.dp).clip(CircleShape).then(tap), contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).background(if (enabled) colors.primary else colors.cardHigh, CircleShape),
            contentAlignment = Alignment.Center) {
            val tint = if (enabled) colors.onPrimary else colors.muted
            if (stopping) Box(Modifier.size(12.dp).background(tint, RoundedCornerShape(3.dp)))
            else Box(Modifier.padding(start = 1.dp)) { Glyph(R.drawable.ic_card_play, tint, 18.dp) }
        }
    }
}

@Composable private fun NoiseStatus(noise: DashboardNoise, visible: Boolean) {
    val text = when {
        noise.action == WhiteNoiseAction.StopEarbuds -> tr("耳机播放中", "Playing on earbuds")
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
    kit.Label(text, Modifier.padding(top = 4.dp), size = 12, color = colors.primary, maxLines = 2)
}
