package dev.pedroz.opods

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.*
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

@Composable internal fun Screen.DefaultWhiteNoise(tracks: List<JSONObject>, selected: String) {
    kit.Choice(
        title = tr("默认白噪音", "Default white noise"),
        items = tracks.map { it.str("name") },
        descriptions = tracks.map {
            when {
                it.optBoolean("custom") -> tr("本地音频", "Local audio")
                it.optBoolean("downloaded") -> tr("已下载", "Downloaded")
                else -> tr("云端音源 · 未下载", "Cloud · not downloaded")
            }
        },
        index = tracks.indexOfFirst { it.str("id") == selected },
        style = ChoiceStyle.List,
        icon = R.drawable.ic_control_lotus,
    ) { command("whiteNoiseSelect", "trackId" to tracks[it].str("id")) }
}

private data class WhiteScenePalette(val bg: Color, val mid: Color, val bright: Color)

@Composable private fun scenePalette(scene: String): WhiteScenePalette {
    val dark = colors.surface.luminance() < .35f
    return when (scene) {
        "iceland" -> if (dark) WhiteScenePalette(Color(0xFF143542), Color(0xFF28859A), Color(0xFF7BE4F5))
        else WhiteScenePalette(Color(0xFFDFEFF5), Color(0xFF1D7C93), Color(0xFF0E6075))
        "camping" -> if (dark) WhiteScenePalette(Color(0xFF362015), Color(0xFFB45B2A), Color(0xFFF8BC62))
        else WhiteScenePalette(Color(0xFFFCEEE0), Color(0xFFCF6325), Color(0xFFA84512))
        "seashore" -> if (dark) WhiteScenePalette(Color(0xFF0F2B40), Color(0xFF1E7494), Color(0xFF63D4DA))
        else WhiteScenePalette(Color(0xFFDCF1F6), Color(0xFF17789A), Color(0xFF0D5B76))
        "meditation" -> if (dark) WhiteScenePalette(Color(0xFF231D3A), Color(0xFF6D5DB4), Color(0xFFBCA9FA))
        else WhiteScenePalette(Color(0xFFECE8FA), Color(0xFF5E4FA6), Color(0xFF45368A))
        "rain" -> if (dark) WhiteScenePalette(Color(0xFF172638), Color(0xFF447BB5), Color(0xFF91C6F8))
        else WhiteScenePalette(Color(0xFFE2EDF8), Color(0xFF356AA1), Color(0xFF245180))
        else -> WhiteScenePalette(colors.primarySoft, colors.primary, colors.primary)
    }
}

private fun formatWhiteNoiseSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${(bytes / 1024L).coerceAtLeast(1)} KB"
    else -> ""
}

private fun formatWhiteNoiseCountdown(ms: Long): String {
    val totalSec = ((ms + 999L) / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(java.util.Locale.US, "%02d:%02d", m, s)
}

@Composable private fun SceneGlyph(scene: String, tint: Color, size: Dp = 20.dp) {
    when (scene) {
        "meditation" -> Glyph(R.drawable.ic_control_lotus, tint, size)
        "custom" -> Glyph(R.drawable.ic_card_sound, tint, size)
        "iceland" -> Canvas(Modifier.size(size)) {
            val c = center
            val r = this.size.minDimension * .42f
            val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
            repeat(3) { i ->
                val a = (i * PI / 3.0).toFloat()
                val dx = cos(a) * r
                val dy = sin(a) * r
                drawLine(tint, Offset(c.x - dx, c.y - dy), Offset(c.x + dx, c.y + dy), stroke.width, StrokeCap.Round)
            }
            drawCircle(tint, this.size.minDimension * .11f, c)
        }
        "camping" -> Canvas(Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val outer = Path().apply {
                moveTo(w * .50f, h * .10f)
                cubicTo(w * .80f, h * .36f, w * .84f, h * .64f, w * .68f, h * .82f)
                cubicTo(w * .60f, h * .90f, w * .40f, h * .90f, w * .32f, h * .82f)
                cubicTo(w * .16f, h * .64f, w * .22f, h * .40f, w * .38f, h * .28f)
                cubicTo(w * .38f, h * .40f, w * .45f, h * .44f, w * .50f, h * .10f)
                close()
            }
            drawPath(outer, tint)
            val inner = Path().apply {
                moveTo(w * .52f, h * .48f)
                cubicTo(w * .64f, h * .60f, w * .64f, h * .76f, w * .50f, h * .80f)
                cubicTo(w * .38f, h * .76f, w * .40f, h * .60f, w * .52f, h * .48f)
                close()
            }
            drawPath(inner, Color.White.copy(.42f))
        }
        "seashore" -> Canvas(Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val sw = 1.9.dp.toPx()
            for (yFrac in listOf(.36f, .64f)) {
                val p = Path().apply {
                    moveTo(w * .10f, h * yFrac)
                    cubicTo(w * .26f, h * (yFrac - .16f), w * .36f, h * (yFrac + .16f), w * .50f, h * yFrac)
                    cubicTo(w * .64f, h * (yFrac - .16f), w * .74f, h * (yFrac + .16f), w * .90f, h * yFrac)
                }
                drawPath(p, tint, style = Stroke(sw, cap = StrokeCap.Round))
            }
        }
        "rain" -> Canvas(Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val sw = 1.8.dp.toPx()
            for (xFrac in listOf(.28f, .52f, .76f)) {
                val topY = if (xFrac == .52f) .20f else .30f
                drawLine(
                    tint,
                    Offset(w * xFrac, h * topY),
                    Offset(w * (xFrac - .12f), h * (topY + .48f)),
                    sw,
                    StrokeCap.Round,
                )
            }
        }
        else -> Glyph(R.drawable.ic_control_lotus, tint, size)
    }
}

@Composable private fun PlayingBars(tint: Color, modifier: Modifier = Modifier) {
    val anim = rememberInfiniteTransition(label = "WhitePlayingBars")
    val p1 by anim.animateFloat(.32f, 1f, infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b1")
    val p2 by anim.animateFloat(.88f, .28f, infiniteRepeatable(tween(430, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b2")
    val p3 by anim.animateFloat(.45f, .95f, infiniteRepeatable(tween(610, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b3")
    Canvas(modifier.size(18.dp)) {
        val barW = 3.dp.toPx()
        val gap = 2.6.dp.toPx()
        val total = barW * 3 + gap * 2
        val startX = (size.width - total) / 2f
        val maxH = size.height * .76f
        val base = size.height * .88f
        listOf(p1, p2, p3).forEachIndexed { idx, frac ->
            val bh = maxH * frac
            val x = startX + idx * (barW + gap)
            drawRoundRect(
                color = tint,
                topLeft = Offset(x, base - bh),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable private fun AmbientSceneBackdrop(
    scene: String,
    playing: Boolean,
    bg: Color,
    mid: Color,
    bright: Color,
    dark: Boolean,
) {
    val anim = rememberInfiniteTransition(label = "WhiteAmbientStage")
    val phase by anim.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(5400, easing = LinearEasing), RepeatMode.Restart),
        label = "AmbientPhase",
    )
    val energy by animateFloatAsState(if (playing) 1f else .38f, tween(420), label = "AmbientEnergy")
    val animBg by animateColorAsState(bg, tween(420), label = "AmbientBg")
    val animMid by animateColorAsState(mid, tween(420), label = "AmbientMid")
    val animBright by animateColorAsState(bright, tween(420), label = "AmbientBright")
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(
                listOf(animBg, animMid.copy(alpha = if (dark) .42f else .22f)),
            ),
        ),
    )
    Canvas(Modifier.fillMaxSize()) {
        val cycle = phase * (PI * 2.0).toFloat()
        if (scene == "meditation") {
            val c = Offset(size.width / 2f, size.height * .46f)
            drawCircle(
                Brush.radialGradient(
                    listOf(animBright.copy(alpha = .20f * energy), Color.Transparent),
                    center = c,
                    radius = size.height * .72f,
                ),
                radius = size.height * .72f,
                center = c,
            )
            repeat(4) { i ->
                val t = (phase + i / 4f) % 1f
                val r = 34.dp.toPx() + t * size.height * .68f
                val a = sin(t * PI.toFloat()) * .32f * energy
                drawCircle(animBright.copy(alpha = a), r, c, style = Stroke(2.dp.toPx()))
            }
            return@Canvas
        }
        if (scene == "camping") {
            repeat(12) { i ->
                val t = (phase + i * .083f) % 1f
                val x = size.width * (.12f + i * .068f) + sin(cycle + i * 1.4f) * 14.dp.toPx() * energy
                val y = size.height * (.94f - t * .82f)
                val a = sin(t * PI.toFloat()) * .58f * energy
                drawCircle(animBright.copy(alpha = a), (2f + (i % 3) * 1.1f).dp.toPx(), Offset(x, y))
            }
        }
        if (scene == "rain") {
            repeat(14) { i ->
                val t = (phase * 1.4f + i * .071f) % 1f
                val x = size.width * ((i * .087f + .06f) % .92f)
                val y = size.height * (t * 1.15f - .10f)
                val len = (14f + (i % 3) * 6f).dp.toPx()
                val a = sin(t * PI.toFloat()).coerceAtLeast(0f) * .36f * energy
                drawLine(
                    animBright.copy(alpha = a),
                    Offset(x, y),
                    Offset(x - len * .28f, y + len),
                    1.4.dp.toPx(),
                    StrokeCap.Round,
                )
            }
        }
        repeat(3) { layer ->
            val path = Path()
            val baseY = size.height * (.66f + layer * .11f)
            val amp = (9f + layer * 4.5f).dp.toPx() * energy
            val freq = 2.0f + layer * .65f
            val shift = cycle * (if (layer % 2 == 0) 1f else -1f) + layer * 1.3f
            path.moveTo(0f, size.height)
            for (i in 0..36) {
                val u = i / 36f
                val x = u * size.width
                val y = baseY + sin(u * PI.toFloat() * freq + shift) * amp
                path.lineTo(x, y)
            }
            path.lineTo(size.width, size.height)
            path.close()
            val alpha = (.13f - layer * .025f) * (if (playing) 1.2f else .7f)
            drawPath(path, (if (layer == 0) animBright else animMid).copy(alpha = alpha))
        }
    }
}

@Composable internal fun Screen.WhitePage() = key(s.session, s.deviceId) { WhitePageContent() }

@Composable private fun Screen.WhitePageContent() {
    if (!s.online) {
        kit.Panel {
            EmptyHealth(R.drawable.ic_control_lotus, tr("耳机未连接", "Earbuds disconnected"), tr("连接耳机后即可播放与管理专注白噪音。", "Connect your earbuds to play and manage white noise."))
        }
        return
    }
    val scope = s.deviceId.uppercase()
    LaunchedEffect(Unit) { command("whiteNoiseState") }
    val data = s.frame.obj("whiteNoise")
    if (data.str("deviceKey") != scope) {
        kit.Panel { EmptyHealth(R.drawable.ic_control_lotus, tr("正在读取…", "Loading…")) }
        return
    }
    val tracks = data.arr("tracks").objects()
    val defaultId = data.str("selectedTrackId")
    val activeTrackId = data.str("activeTrackId")
    val pendingPlayId = data.str("pendingPlayId")
    val downloadingId = data.str("downloadingId")
    val playing = data.optBoolean("playing")
    val isDownloadingForPlay = pendingPlayId.isNotBlank()
    val supportsFocus = s.supportsFocusGesture
    val binding = s.focusGestureBindingLabel()
    val dark = colors.surface.luminance() < .35f

    var viewedId by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(activeTrackId, pendingPlayId) {
        val live = pendingPlayId.ifBlank { activeTrackId }
        if (live.isNotBlank()) viewedId = live
    }
    val stageId = pendingPlayId
        .ifBlank { activeTrackId }
        .ifBlank { viewedId.takeIf { id -> tracks.any { it.str("id") == id } }.orEmpty() }
        .ifBlank { defaultId }
        .ifBlank { tracks.firstOrNull()?.str("id").orEmpty() }
    val featured = tracks.firstOrNull { it.str("id") == stageId } ?: tracks.firstOrNull()
    val stageScene = featured?.str("scene").orEmpty().ifBlank { "seashore" }
    val stagePalette = scenePalette(stageScene)
    val stageName = featured?.str("name") ?: Page.White.title
    val timer = data.optInt("timerMinutes")
    val timerEndsAt = data.optLong("timerEndsAt")

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timerEndsAt, playing) {
        if (timerEndsAt > 0L && playing) {
            while (true) {
                nowMs = System.currentTimeMillis()
                if (nowMs >= timerEndsAt) break
                delay(1000L)
            }
        }
    }
    val remainingMs = if (playing && timerEndsAt > nowMs) timerEndsAt - nowMs else 0L

    var menuTrack by remember { mutableStateOf<JSONObject?>(null) }
    var delete by remember { mutableStateOf<JSONObject?>(null) }

    fun toggleTrack(track: JSONObject) {
        val id = track.str("id")
        val cached = track.optBoolean("downloaded")
        val isActive = pendingPlayId == id || (playing && activeTrackId == id)
        if (isActive) {
            command("whiteNoiseStop")
        } else {
            viewedId = id
            val selectDefault = !supportsFocus
            if (cached) command("whiteNoisePlay", "trackId" to id, "selectDefault" to selectDefault)
            else command("whiteNoiseDownload", "trackId" to id, "autoPlay" to true, "selectDefault" to selectDefault)
        }
    }

    // Unified immersive ambient player card
    kit.Panel {
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.matchParentSize()) {
                AmbientSceneBackdrop(stageScene, playing || isDownloadingForPlay, stagePalette.bg, stagePalette.mid, stagePalette.bright, dark)
            }
            Column(
                Modifier.fillMaxWidth().heightIn(min = 218.dp).padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    val pillBg = colors.card.copy(alpha = if (dark) .66f else .84f)
                    Row(
                        Modifier.background(pillBg, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier.size(7.dp).background(
                                if (playing || isDownloadingForPlay) stagePalette.mid else colors.muted,
                                CircleShape,
                            ),
                        )
                        kit.Label(
                            when {
                                isDownloadingForPlay -> tr("下载中…", "Downloading…")
                                playing -> tr("专注中", "Playing")
                                else -> tr("待机", "Ready")
                            },
                            size = 12,
                            color = if (playing || isDownloadingForPlay) stagePalette.mid else colors.muted,
                            bold = true,
                        )
                    }
                    val timerPill = when {
                        remainingMs > 0L -> tr("定时 ${formatWhiteNoiseCountdown(remainingMs)}", "Timer ${formatWhiteNoiseCountdown(remainingMs)}")
                        timer > 0 -> tr("${timer} 分钟定时", "${timer}m timer")
                        playing -> tr("持续播放", "Loop")
                        else -> null
                    }
                    if (timerPill != null) {
                        kit.Label(
                            timerPill,
                            Modifier.background(pillBg, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                            size = 12,
                            color = if (remainingMs > 0L) stagePalette.mid else colors.muted,
                            bold = true,
                        )
                    }
                }

                Column(Modifier.padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val orbFill by animateColorAsState(
                        if (featured != null) stagePalette.mid else colors.muted.copy(.35f),
                        tween(260),
                        label = "WhiteOrbFill",
                    )
                    val orbSpin = rememberInfiniteTransition(label = "WhiteOrbSpin")
                    val spinAngle by orbSpin.animateFloat(
                        0f, 360f,
                        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
                        label = "OrbSpinAngle",
                    )
                    Box(
                        Modifier.size(66.dp)
                            .shadow(if (playing) 16.dp else 8.dp, CircleShape, ambientColor = stagePalette.mid, spotColor = stagePalette.mid)
                            .clip(CircleShape)
                            .background(orbFill)
                            .clickable(enabled = featured != null, role = Role.Button) {
                                featured?.let(::toggleTrack)
                            }
                            .semantics {
                                contentDescription = if (playing || isDownloadingForPlay) tr("停止", "Stop") else tr("播放", "Play")
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            isDownloadingForPlay -> Canvas(Modifier.size(24.dp)) {
                                drawArc(
                                    Color.White,
                                    startAngle = spinAngle,
                                    sweepAngle = 250f,
                                    useCenter = false,
                                    style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round),
                                )
                            }
                            playing -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(width = 4.5.dp, height = 18.dp).background(Color.White, RoundedCornerShape(2.5.dp)))
                                Box(Modifier.size(width = 4.5.dp, height = 18.dp).background(Color.White, RoundedCornerShape(2.5.dp)))
                            }
                            else -> Box(Modifier.padding(start = 2.dp)) {
                                Glyph(R.drawable.ic_card_play, Color.White, 28.dp)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    kit.Label(stageName, size = 20, color = colors.text, bold = true, maxLines = 1)
                    val err = data.str("error")
                    if (err.isNotBlank()) {
                        kit.Label(err, Modifier.padding(top = 3.dp), 13, if (dark) Color(0xFFFFADA8) else Color(0xFFAA2929))
                    } else {
                        kit.Label(
                            when {
                                isDownloadingForPlay -> tr("正在下载 · 轻点取消", "Downloading · Tap to cancel")
                                playing -> tr("正在播放 · 轻点停止", "Playing · Tap to stop")
                                else -> tr("轻点开始专注聆听", "Tap to begin listening")
                            },
                            Modifier.padding(top = 3.dp),
                            12,
                            colors.muted,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }

        kit.Range(
            tr("音量", "Volume"),
            ((data.optDouble("volume", .85) * 100).roundToInt() - 5).coerceIn(0, 95),
            (5..100).map { "$it%" },
            true,
        ) { command("whiteNoiseVolume", "volume" to (it + 5) / 100.0) }

        kit.Divider(16)

        // Common durations stay one tap away. Only confirmation resets a running timer.
        var customMinutes by remember { mutableStateOf<Int?>(null) }
        customMinutes?.let { minutes ->
            kit.Dialog(tr("自定义定时", "Custom timer"), null, { customMinutes = null }) {
                kit.NumberWheel(minutes, 1..180, { tr("$it 分钟", "$it min") }) { customMinutes = it }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    kit.Action(tr("取消", "Cancel"), Modifier.weight(1f)) { customMinutes = null }
                    kit.Action(tr("确认", "Confirm"), Modifier.weight(1f), primary = true) {
                        command("whiteNoiseTimer", "minutes" to minutes)
                        customMinutes = null
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    kit.Label(tr("定时关闭", "Sleep timer"), size = 15, color = colors.text, bold = true)
                    kit.Label(
                        if (timer == 0) tr("持续播放", "Loop") else tr("$timer 分钟", "$timer min"),
                        size = 13,
                        color = if (timer > 0) colors.primary else colors.muted,
                        bold = timer > 0,
                    )
                }
                kit.Label(tr("自定义", "Custom"),
                    Modifier.padding(start = 6.dp).clip(CircleShape)
                        .clickable(role = Role.Button) { customMinutes = timer.takeIf { it in 1..180 } ?: 30 }
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                    size = 14, color = colors.primary, bold = true)
            }
            Spacer(Modifier.height(6.dp))
            val timers = (listOf(0, 15, 30, 45, 60, 90, 120) + timer).distinct().sorted()
            Row(
                Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                timers.forEach { mins ->
                    val selected = timer == mins
                    val chipBg by animateColorAsState(
                        if (selected) stagePalette.mid.copy(alpha = if (dark) .26f else .14f)
                        else colors.text.copy(.05f),
                        tween(180),
                        label = "TimerChipBg",
                    )
                    val chipBorder by animateColorAsState(
                        if (selected) stagePalette.mid.copy(.55f) else Color.Transparent,
                        tween(180),
                        label = "TimerChipBorder",
                    )
                    kit.Label(
                        if (mins == 0) tr("持续", "Loop") else tr("${mins}分", "${mins}m"),
                        Modifier.clip(CircleShape)
                            .background(chipBg)
                            .border(1.dp, chipBorder, CircleShape)
                            .selectable(selected, role = Role.RadioButton) { command("whiteNoiseTimer", "minutes" to mins) }
                            .padding(horizontal = 13.dp, vertical = 6.dp),
                        size = 12,
                        color = if (selected) stagePalette.mid else colors.muted,
                        bold = selected,
                    )
                }
            }
        }
    }

    // Visual sound library section
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            kit.Label(tr("白噪音音源", "Soundscapes"), size = 13, color = colors.muted, bold = true)
            if (data.optBoolean("syncing")) kit.Label(tr("更新中…", "Syncing…"), size = 12, color = colors.muted)
        }
        Row(
            Modifier.clip(CircleShape)
                .background(colors.primarySoft)
                .clickable(role = Role.Button) { command("whiteNoiseImport") }
                .padding(horizontal = 11.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Glyph(R.drawable.ic_detail_add, colors.primary, 13.dp)
            kit.Label(tr("导入音频", "Import"), size = 12, color = colors.primary, bold = true)
        }
    }

    if (tracks.isEmpty()) {
        kit.Panel {
            EmptyHealth(
                R.drawable.ic_control_lotus,
                tr("暂无音源", "No sounds yet"),
                tr("点击右上角更新目录或导入本地音频。", "Refresh the catalog or import a local audio file."),
            )
        }
    } else {
        val density = LocalDensity.current
        val width = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
        val columns = if (width < 320.dp || density.fontScale > 1.3f) 1 else 2
        tracks.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { track ->
                    val id = track.str("id")
                    val scene = track.str("scene").ifBlank { if (track.optBoolean("custom")) "custom" else "ambient" }
                    val palette = scenePalette(scene)
                    val isPlaying = playing && activeTrackId == id
                    val isPendingPlay = pendingPlayId == id
                    val isDownloading = downloadingId == id
                    val isDefault = defaultId == id
                    val cached = track.optBoolean("downloaded")
                    val custom = track.optBoolean("custom")
                    val sizeText = formatWhiteNoiseSize(track.optLong("sizeBytes"))

                    val borderTint by animateColorAsState(
                        when {
                            isPlaying || isPendingPlay -> palette.mid
                            supportsFocus && isDefault -> colors.primary.copy(.42f)
                            else -> Color.Transparent
                        },
                        tween(200),
                        label = "TrackBorder",
                    )
                    val cardTint by animateColorAsState(
                        if (isPlaying || isPendingPlay) palette.bg.copy(alpha = if (dark) .82f else .75f) else colors.card,
                        tween(220),
                        label = "TrackCardFill",
                    )
                    Column(
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = 112.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(cardTint)
                            .border(if (isPlaying || isPendingPlay) 1.5.dp else 1.dp, borderTint, RoundedCornerShape(20.dp))
                            .clickable(enabled = !isDownloading || isPendingPlay) { toggleTrack(track) }
                            .padding(start = 14.dp, top = 6.dp, end = 6.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(36.dp).background(
                                    palette.mid.copy(alpha = if (isPlaying) .24f else if (dark) .20f else .12f),
                                    RoundedCornerShape(11.dp),
                                ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isPlaying) PlayingBars(palette.mid)
                                else SceneGlyph(scene, palette.mid, 20.dp)
                            }
                            Spacer(Modifier.weight(1f))
                            val dotTint = colors.muted
                            Box(
                                Modifier.size(48.dp).clip(CircleShape)
                                    .clickable(role = Role.Button) { menuTrack = track }
                                    .semantics { contentDescription = tr("更多操作", "More") + " " + track.str("name") },
                                contentAlignment = Alignment.Center,
                            ) {
                                Canvas(Modifier.size(14.dp)) {
                                    val r = 1.4.dp.toPx()
                                    val cy = size.height / 2f
                                    for (xf in listOf(.2f, .5f, .8f)) {
                                        drawCircle(dotTint, r, Offset(size.width * xf, cy))
                                    }
                                }
                            }
                        }
                        Column(Modifier.padding(top = 6.dp, end = 8.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically) {
                                kit.Label(track.str("name"), size = 15, color = colors.text, bold = true, maxLines = 2)
                                if (supportsFocus && isDefault) {
                                    kit.Label(tr("默认", "Default"),
                                        Modifier.background(colors.primarySoft, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                                        size = 11, color = colors.primary, bold = true)
                                }
                            }
                            val sub = when {
                                isDownloading -> tr("下载中…", "Downloading…")
                                isPlaying -> tr("正在播放", "Playing")
                                custom -> listOf(tr("本地导入", "Local"), sizeText).filter { it.isNotEmpty() }.joinToString(" · ")
                                cached -> listOf(tr("已下载", "Offline"), sizeText).filter { it.isNotEmpty() }.joinToString(" · ")
                                else -> tr("云端 · 点击播放", "Cloud · Tap to play")
                            }
                            kit.Label(
                                sub,
                                Modifier.padding(top = 2.dp),
                                12,
                                if (isPlaying || isDownloading) palette.mid else colors.muted,
                                bold = isPlaying,
                                maxLines = 2,
                            )
                        }
                    }
                }
                if (row.size < columns) Spacer(Modifier.weight(1f))
            }
        }
    }

    // Earbud gesture linkage & default white noise selector (only when gestures support white noise)
    if (supportsFocus) {
        Section(tr("耳机手势联动", "Earbud gesture"))
        kit.Panel {
            val gestureSummary = when {
                binding != null -> tr("已绑定：$binding（耳机专注），锁屏也可触发", "Bound to $binding (Zen Mode Air), works with screen off")
                s.hasFocusTrigger -> tr("已检测到耳机专注手势", "Focus gesture detected")
                else -> tr("将手势设为「耳机专注」后即可一键启停", "Assign a gesture to Zen Mode Air to toggle playback")
            }
            kit.Toggle(
                tr("手势一键启停白噪音", "Toggle via earbud gesture"),
                data.optBoolean("gestureEnabled"),
                summary = gestureSummary,
                icon = R.drawable.ic_card_gestures,
            ) { command("whiteNoiseGesture", "enabled" to it) }
            if (tracks.isNotEmpty()) {
                kit.Divider(66)
                DefaultWhiteNoise(tracks, defaultId)
            }
            if (s.keys.any { it.startsWith("gesture.") }) {
                kit.Divider(66)
                kit.Link(
                    tr("配置耳机手势", "Configure earbud gestures"),
                    binding ?: tr("未绑定耳机专注", "Not bound"),
                    icon = R.drawable.ic_dash_sliders,
                ) { go(Page.Gestures) }
            }
        }
    }

    menuTrack?.let { track ->
        val id = track.str("id")
        val cached = track.optBoolean("downloaded")
        val custom = track.optBoolean("custom")
        val isDefault = defaultId == id
        val isDownloading = downloadingId == id
        val sizeText = formatWhiteNoiseSize(track.optLong("sizeBytes"))
        val subtitle = buildList {
            add(if (custom) tr("本地音频", "Local audio") else if (cached) tr("已缓存至本地", "Cached offline") else tr("欢律云端音源", "HeyMelody cloud"))
            if (sizeText.isNotEmpty()) add(sizeText)
            if (supportsFocus && isDefault) add(tr("当前默认白噪音", "Current default"))
        }.joinToString(" · ")
        kit.Sheet(track.str("name"), { menuTrack = null }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                kit.Label(subtitle, Modifier.padding(horizontal = 4.dp, vertical = 2.dp), size = 13, color = colors.muted)
                if (!cached && !isDownloading) {
                    kit.Action(tr("下载到本地", "Download"), Modifier.fillMaxWidth()) {
                        command("whiteNoiseDownload", "trackId" to id, "autoPlay" to false)
                        menuTrack = null
                    }
                }
                if (supportsFocus && !isDefault) {
                    kit.Action(tr("设为默认白噪音", "Set as default white noise"), Modifier.fillMaxWidth(), primary = true) {
                        command("whiteNoiseSelect", "trackId" to id)
                        menuTrack = null
                    }
                }
                if (cached) {
                    kit.CommandRow(
                        if (custom) tr("删除本地音频", "Delete local audio") else tr("清除音频缓存", "Delete cached audio"),
                        destructive = true, icon = R.drawable.ic_detail_delete,
                    ) {
                        menuTrack = null
                        delete = track
                    }
                }
                kit.Action(tr("取消", "Cancel"), Modifier.fillMaxWidth()) { menuTrack = null }
            }
        }
    }

    delete?.let { track ->
        val custom = track.optBoolean("custom")
        Confirm(
            if (custom) tr("删除本地白噪音？", "Delete custom audio?") else tr("清除音频缓存？", "Delete cached audio?"),
            if (custom) tr("将从 OPods 移除「${track.str("name")}」。", "Remove \"${track.str("name")}\" from OPods.")
            else tr("将清除「${track.str("name")}」的本地缓存，需要时可重新下载。", "Delete local cache for \"${track.str("name")}\". You can re-download it anytime."),
            { delete = null },
            destructiveLabel = if (custom) tr("删除", "Delete") else tr("清除", "Clear"),
        ) {
            command("whiteNoiseDelete", "trackId" to track.str("id"))
        }
    }
}

private val toneLevels = listOf(-120, -88, -55, -52, -49, -45, -41, -38, -35, -30, -25, -22, -19, -15, -11, -8, -5, -1, 3, 5, 7, 10, 13, 15, 17)
private val thresholds = listOf(-55, -49, -41, -35, -25, -19, -11, -5, 3, 7, 13, 17)
internal fun snapGain(value: Int) = thresholds.minBy { abs(it - value) }

internal fun JSONObject.newScan(record: Long, previous: Long): String? =
    str("earScan").takeIf { it.isNotBlank() && optLong("scanSeq") > previous && optLong("scanId") == record }

private val scanErrors = setOf(
    "wear", "checkWear", "goldenMusicErr", "goldenDeviceBusy",
    "taskActive", "rejected", "unsupported", "timeout", "notReady", "busy",
)

@Composable internal fun Screen.GoldenPage() = key(s.session, s.deviceId) { GoldenPageContent() }

@Composable private fun Screen.GoldenPageContent() {
    if (!s.online) {
        kit.Panel {
            EmptyHealth(R.drawable.ic_dash_stars, tr("耳机未连接", "Earbuds disconnected"), tr("连接并佩戴双耳后可进行黄金听感检测。", "Connect and wear both earbuds to run Golden Sound."))
        }
        return
    }
    val g = s.device.obj("golden")
    val capabilities = s.device.arr("capabilities").ints()
    val wearOptional = capabilities.isNotEmpty() && 4 !in capabilities
    val canTest = s.worn || wearOptional
    var profiles by remember { mutableStateOf(emptyList<JSONObject>()) }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var remove by remember { mutableStateOf<JSONObject?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf("idle") }
    var record by remember { mutableLongStateOf(0) }
    var scanSeqBefore by remember { mutableLongStateOf(0) }
    var scan by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var levels by remember { mutableStateOf(List(12) { 9 }) }
    var step by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    val active = g.optLong("recordId", -1)

    fun profile(method: String, obj: JSONObject = JSONObject()) {
        request(method, obj.put("deviceKey", s.deviceId.uppercase())) {
            if (it is String) profiles = JSONArray(it).objects()
        }
    }
    fun applyProfile(id: Long, name: String, gains: JSONArray, blob: String) =
        command("goldenApply", "profileId" to id, "name" to name, "gains" to gains, "earScan" to blob)
    fun stop() {
        val before = stage
        stage = "idle"
        playing = false
        if (before == "tone") {
            command("goldenStopTone")
            command("goldenTest", "start" to false)
        }
        if (before == "scan") command("goldenScan", "start" to false, "scanId" to record)
    }
    fun beginTest() {
        stage = "tone"
        step = 0
        playing = false
        levels = List(12) { 9 }
        command("goldenTest", "start" to true)
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE && stage in listOf("tone", "scan")) stop() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); stop() }
    }
    LaunchedEffect(Unit) { profile("goldenProfiles") }
    LaunchedEffect(stage) {
        if (stage == "scan") {
            delay(22000)
            if (stage == "scan") { stop(); message(failureLabel("timeout")) }
        }
    }
    val captured = g.newScan(record, scanSeqBefore)
    val status = s.device.str("result")
    val goldenPending = s.task == "goldenScan" || s.task == "goldenTest"
    LaunchedEffect(stage, captured, g.optBoolean("scanning"), g.optBoolean("testing"), status, canTest, goldenPending) {
        if (stage == "scan" && captured != null) {
            scan = captured
            beginTest()
        } else if (stage == "scan" && !g.optBoolean("scanning") && s.task != "goldenScan" && status in scanErrors) {
            stage = "idle"
        } else if (stage == "tone" && (!canTest || (!g.optBoolean("testing") && s.task != "goldenTest"))) {
            delay(450)
            if (!canTest || (!g.optBoolean("testing") && s.task != "goldenTest")) stop()
        }
    }
    LaunchedEffect(stage, playing, step, levels, g.optBoolean("testing")) {
        if (stage == "tone" && g.optBoolean("testing") && playing && canTest) {
            command("goldenTone", "side" to (1 + step / 6), "band" to (1 + step % 6), "gain" to toneLevels[levels[step]])
        }
    }

    when (stage) {
        "scan" -> {
            val verifyingWear = !g.optBoolean("scanning") && s.task == "goldenScan"
            kit.Panel {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    GoldenIllustration(
                        mode = if (verifyingWear) GoldenVisualMode.Prepare else GoldenVisualMode.Scan,
                        active = true,
                        leftWorn = s.leftWorn,
                        rightWorn = s.rightWorn,
                        height = 176.dp,
                    )
                    Spacer(Modifier.height(14.dp))
                    kit.Label(
                        if (verifyingWear) tr("正在确认双耳佩戴状态…", "Checking earbud fit…")
                        else tr("正在扫描耳道声学结构…", "Scanning ear canals…"),
                        size = 18,
                        bold = true,
                    )
                    kit.Label(
                        tr("请佩戴好双耳并保持周围安静", "Wear both earbuds and stay quiet"),
                        Modifier.padding(top = 6.dp),
                        13,
                        colors.muted,
                    )
                    Spacer(Modifier.height(18.dp))
                    kit.Action(tr("取消", "Cancel"), Modifier.fillMaxWidth()) { stop() }
                }
            }
        }
        "tone" -> {
            val hz = listOf(250, 500, 1000, 2000, 4000, 8000)[step % 6]
            val ear = if (step < 6) tr("左耳", "Left ear") else tr("右耳", "Right ear")
            kit.Panel {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        kit.Label(
                            ear,
                            Modifier.background(colors.primarySoft, CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
                            size = 12,
                            color = colors.primary,
                            bold = true,
                        )
                        Spacer(Modifier.weight(1f))
                        kit.Label("${step + 1} / 12", size = 13, color = colors.muted, bold = true)
                    }
                    Spacer(Modifier.height(12.dp))
                    kit.Progress(progress = (step + 1) / 12f, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(14.dp))
                    GoldenIllustration(
                        mode = GoldenVisualMode.Tone,
                        active = playing && g.optBoolean("testing"),
                        activeSide = 1 + step / 6,
                        bandIndex = step % 6,
                        loudness = (levels[step].toFloat() / (toneLevels.lastIndex.coerceAtLeast(1))).coerceIn(0f, 1f),
                        height = 154.dp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        kit.Label("$hz Hz", size = 32, color = colors.text, bold = true)
                        kit.Label(
                            tr("调节滑块，直到刚好能听见测试音", "Adjust until the tone is just audible"),
                            Modifier.padding(top = 6.dp),
                            13,
                            colors.muted,
                        )
                    }
                    if (toneLevels[levels[step]] >= 10) {
                        Spacer(Modifier.height(10.dp))
                        kit.Label(
                            tr("当前音量较高，请谨慎调节；如有不适请立即静音。", "High test level. Adjust carefully and mute if uncomfortable."),
                            size = 12,
                            color = Color(0xFFD94D4D),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    kit.Range(tr("测试音强度", "Test tone"), levels[step], toneLevels.map { "$it dB" }, true) { v ->
                        levels = levels.toMutableList().apply { set(step, v) }
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        kit.Action(
                            if (playing) tr("静音", "Mute") else tr("试听", "Listen"),
                            Modifier.weight(1f),
                            enabled = g.optBoolean("testing"),
                        ) {
                            playing = !playing
                            if (!playing) command("goldenStopTone")
                        }
                        kit.Action(tr("上一步", "Back"), Modifier.weight(1f), enabled = step > 0) { step-- }
                        kit.Action(
                            if (step == 11) tr("完成", "Finish") else tr("下一步", "Next"),
                            Modifier.weight(1f),
                            primary = true,
                            enabled = g.optBoolean("testing"),
                        ) {
                            if (step == 11) { stop(); stage = "save" } else step++
                        }
                    }
                }
            }
            kit.Action(tr("退出检测", "Quit test"), Modifier.fillMaxWidth()) { stop() }
        }
        "save" -> {
            val gains = remember(levels) { JSONArray(levels.map { snapGain(toneLevels[it]) }.chunked(6).map { JSONArray(it) }) }
            kit.Panel {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    kit.Label(tr("听感档案已生成", "Profile ready"), size = 18, bold = true)
                    Radar(gains, reveal = true)
                    kit.Input(tr("档案名称", "Profile name"), name) { name = it }
                    kit.Action(
                        tr("保存并应用", "Save and apply"),
                        Modifier.fillMaxWidth(),
                        enabled = name.trim().toByteArray().size in 1..32 && s.task == null,
                        primary = true,
                    ) {
                        profile("goldenProfileSave", json("profileId" to record, "name" to name.trim(), "gains" to gains, "earScan" to scan))
                        applyProfile(record, name.trim(), gains, scan)
                        stage = "idle"
                    }
                }
            }
        }
        else -> {
            kit.Panel {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    GoldenIllustration(
                        mode = if (canTest) GoldenVisualMode.Hero else GoldenVisualMode.Prepare,
                        active = true,
                        leftWorn = s.leftWorn,
                        rightWorn = s.rightWorn,
                        height = 152.dp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            kit.Label(g.str("recordName").ifBlank { Page.Golden.title }, size = 19, bold = true)
                            kit.Label(
                                tr("结合耳道扫描与听阈测试，定制专属补偿曲线", "Combines ear-canal scan & hearing test for custom tuning"),
                                Modifier.padding(top = 3.dp),
                                13,
                                colors.muted,
                            )
                        }
                        kit.Label(
                            if (s.worn) tr("双耳佩戴", "Worn") else tr("请佩戴双耳", "Wear both"),
                            Modifier.background(if (s.worn) colors.primarySoft else colors.text.copy(.07f), CircleShape)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            size = 12,
                            color = if (s.worn) colors.primary else colors.muted,
                            bold = true,
                        )
                    }
                    if (s.device.optJSONArray("hearing") != null) {
                        Spacer(Modifier.height(14.dp))
                        Radar(s.device.arr("hearing"))
                    }
                    if (g.optBoolean("canTest")) {
                        Spacer(Modifier.height(14.dp))
                        kit.Action(
                            tr("开始检测", "Start test"),
                            Modifier.fillMaxWidth(),
                            enabled = s.ready && canTest && s.task == null,
                            primary = true,
                        ) {
                            record = max(record + 1, System.currentTimeMillis() / 1000)
                            scan = ""
                            name = tr("听感档案", "Profile") + " " + (profiles.size + 1)
                            if (g.optBoolean("canScan")) {
                                scanSeqBefore = g.optLong("scanSeq")
                                stage = "scan"
                                command("goldenScan", "start" to true, "scanId" to record)
                            } else beginTest()
                        }
                    }
                }
                if (active >= 0) {
                    kit.Divider(16)
                    kit.CommandRow(tr("清除耳机中的档案", "Clear active profile"), destructive = true, icon = R.drawable.ic_detail_delete) { clearing = true }
                }
            }
            if (profiles.isNotEmpty()) Section(tr("本地档案", "Saved profiles"))
            profiles.forEach { p ->
                val id = p.optLong("id")
                val isCurrent = id == active
                kit.Panel {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            kit.Label(p.str("name"), Modifier.weight(1f), 16, bold = true)
                            if (isCurrent) {
                                kit.Label(
                                    tr("使用中", "Active"),
                                    Modifier.background(colors.primarySoft, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                                    size = 12,
                                    color = colors.primary,
                                    bold = true,
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Radar(p.arr("gains"), compact = true)
                        Spacer(Modifier.height(10.dp))
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            kit.Action(
                                tr("应用", "Apply"),
                                Modifier.weight(1f),
                                enabled = s.ready && s.task == null,
                                primary = !isCurrent,
                            ) { applyProfile(id, p.str("name"), p.arr("gains"), p.str("earScan")) }
                            kit.Action(tr("重命名", "Rename"), Modifier.weight(1f)) { name = p.str("name"); editing = p }
                            kit.Action(tr("删除", "Delete"), Modifier.weight(1f)) { remove = p }
                        }
                    }
                }
            }
            if (clearing) Confirm(tr("清除当前档案？", "Clear active profile?"), s.name, { clearing = false },
                destructiveLabel = tr("清除", "Clear")) { command("goldenClear") }
            remove?.let { p ->
                Confirm(tr("删除本地档案？", "Delete local profile?"), p.str("name"), { remove = null },
                    destructiveLabel = tr("删除", "Delete")) {
                    profile("goldenProfileDelete", json("profileId" to p.optLong("id")))
                }
            }
            editing?.let { p ->
                kit.Dialog(tr("重命名", "Rename"), null, { editing = null }) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        kit.Input(tr("名称", "Name"), name) { name = it }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            kit.Action(tr("取消", "Cancel"), Modifier.weight(1f)) { editing = null }
                            kit.Action(tr("保存", "Save"), Modifier.weight(1f), enabled = name.trim().toByteArray().size in 1..32, primary = true) {
                                profile("goldenProfileRename", json("profileId" to p.optLong("id"), "name" to name.trim()))
                                editing = null
                            }
                        }
                    }
                }
            }
        }
    }
}

private val radarBands = listOf("250Hz", "500Hz", "1kHz", "2kHz", "4kHz", "8kHz")

@Composable internal fun Radar(gains: JSONArray, compact: Boolean = false, reveal: Boolean = false) {
    val palette = listOf(colors.primary, Color(0xFFE0962D))
    val grid = colors.text.copy(.10f)
    // Only the freshly completed test reveals its result. Editing the name keeps this clock.
    val progress = if (reveal) {
        val phase = remember { Animatable(0f) }
        LaunchedEffect(phase) { phase.animateTo(1f, tween(500, easing = LinearEasing)) }
        phase
    } else null
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(if (compact) 150.dp else 188.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.minDimension * .38f
                fun point(i: Int, r: Float) = center + Offset(sin(PI * i / 3).toFloat(), -cos(PI * i / 3).toFloat()) * (radius * r)
                for (ring in listOf(.33f, .66f, 1f)) {
                    val hex = Path().apply {
                        for (i in 0..5) {
                            val p = point(i, ring)
                            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                        }
                        close()
                    }
                    drawPath(hex, grid, style = Stroke(1.dp.toPx()))
                }
                repeat(6) { drawLine(grid, center, point(it, 1f), 1.dp.toPx()) }
                for (side in 0..1) {
                    val phase = progress?.value ?: 1f
                    val scale = FastOutSlowInEasing.transform(((phase - side * .12f) / .88f).coerceIn(0f, 1f))
                    if (scale == 0f) continue
                    val path = Path()
                    for (i in 0..5) {
                        val gain = ((gains.optJSONArray(side)?.optInt(i) ?: 0) + 65).coerceIn(5, 85)
                        val p = point(i, scale * gain / 85f)
                        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                    path.close()
                    drawPath(path, palette[side].copy(.16f))
                    drawPath(path, palette[side], style = Stroke(2.dp.toPx()))
                }
            }
            // Frequency labels positioned cleanly around the hex perimeter
            kit.Label(radarBands[0], Modifier.align(Alignment.TopCenter), size = 11, color = colors.muted)
            kit.Label(radarBands[3], Modifier.align(Alignment.BottomCenter), size = 11, color = colors.muted)
            kit.Label(radarBands[1], Modifier.align(Alignment.TopEnd).padding(top = 34.dp, end = 18.dp), size = 11, color = colors.muted)
            kit.Label(radarBands[2], Modifier.align(Alignment.BottomEnd).padding(bottom = 34.dp, end = 18.dp), size = 11, color = colors.muted)
            kit.Label(radarBands[5], Modifier.align(Alignment.TopStart).padding(top = 34.dp, start = 18.dp), size = 11, color = colors.muted)
            kit.Label(radarBands[4], Modifier.align(Alignment.BottomStart).padding(bottom = 34.dp, start = 18.dp), size = 11, color = colors.muted)
        }
        Row(
            Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LegendDot(palette[0])
                kit.Label(tr("左耳", "Left"), size = 12, color = colors.muted, bold = true)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LegendDot(palette[1])
                kit.Label(tr("右耳", "Right"), size = 12, color = colors.muted, bold = true)
            }
        }
    }
}
