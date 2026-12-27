package dev.pedroz.opods

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pedroz.opods.OfficialTones.Tone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sin

private fun PodsState.toneName() = value("toneTheme")?.let { id ->
    if (id == 1) tr("默认", "Default") else device.str("toneName").ifBlank { tr("自定义", "Custom") }
}

private fun ToneInstall.status() = when (percent) {
    null -> tr("正在下载并校验", "Downloading and verifying")
    100 -> tr("正在确认提示音", "Checking the applied theme")
    else -> tr("正在传输 · $percent%", "Transferring · $percent%")
}

@Composable internal fun Screen.PromptTonesLink() {
    val job by vm.toneInstall.collectAsStateWithLifecycle()
    val status = job?.takeIf { it.session == s.session }?.status()
    val volume = s.effective("prompt")?.let { tr("音量 ", "Volume ") + s.optionName("prompt", it) }
    val summary = status ?: listOfNotNull(s.toneName(), volume).joinToString(" · ").ifBlank { null }
    kit.Link(Page.Tones.title, summary, enabled = s.online && summary != null, icon = R.drawable.ic_dash_bell) {
        go(Page.Tones)
    }
}

@Composable internal fun Screen.PromptTonesPage(
    catalog: (String, Int, String) -> List<Tone> = { product, color, language ->
        OfficialTones.catalog(product, color, language)
    },
) {
    val current = s.value("toneTheme")
    val hasVolume = s.value("prompt") != null
    if (!hasVolume && current == null) {
        Hint(when {
            !s.online -> tr("耳机已断开", "Earbuds disconnected")
            !s.ready -> tr("正在读取提示音设置…", "Reading tone settings…")
            else -> tr("当前耳机不支持提示音设置", "Tone settings are unavailable for these earbuds")
        })
        return
    }
    val context = LocalContext.current
    val install by vm.toneInstall.collectAsStateWithLifecycle()
    val active = install?.takeIf { it.session == s.session }
    val leaving = LocalPageLeaving.current || readOnly
    // Only live device details can identify a package. Never fall back to the saved SKU.
    val product = s.device.str("product")
    val color = s.device.number("color")
    val language = tr("zh-CN", "en-US")
    val load: (() -> List<Tone>)? = if (current != null && s.ready && !s.preview && !readOnly &&
        product.isNotBlank() && color != null) {
        { catalog(product, color, language) }
    } else null
    key(s.session, s.deviceId, product, color, language) {
        ToneContent(
            current = current, name = s.toneName().orEmpty(), load = load,
            canEdit = install == null && s.canEdit("toneTheme") && s.pending.isEmpty(),
            restore = 1 in s.options("toneTheme"), active = active, leaving = leaving,
            volume = if (hasVolume) ({
                Setting("prompt", tr("提示音音量", "Tone volume"))
            }) else null,
            restoreDefault = {
                if (s.accepts("toneTheme", 1)) write("toneTheme", 1)
            },
            install = { vm.applyTone(context, s, it) },
        )
    }
}

@Composable internal fun ToneContent(
    current: Int?, name: String, load: (() -> List<Tone>)?, canEdit: Boolean, restore: Boolean,
    active: ToneInstall? = null, leaving: Boolean = false, volume: (@Composable () -> Unit)? = null,
    restoreDefault: () -> Unit, install: (Tone) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var tones by remember { mutableStateOf<List<Tone>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var selected by remember(current) { mutableStateOf(current) }
    var preview by remember(current, leaving, active != null, load != null) { mutableStateOf<Tone?>(null) }
    var previewError by remember(current) { mutableStateOf<Int?>(null) }
    LaunchedEffect(attempt, load != null) {
        failed = false
        if (load == null) {
            tones = null
            return@LaunchedEffect
        }
        try {
            tones = withContext(Dispatchers.IO) { load() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val catalog = tones.orEmpty()
    val editable = canEdit && active == null && !leaving
    val playing = preview?.let { tone ->
        TonePreview(tone) { error ->
            if (preview === tone) {
                preview = null
                if (error) previewError = tone.id
            }
        }
    } == true
    fun choose(id: Int) {
        preview = null
        previewError = null
        selected = id
    }

    kit.Panel {
        ToneIllustration(playing, large = current == null)
        // A volume write would compete with the package transfer on the earbud channel.
        if (active != null) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                kit.Label(active.status(), color = colors.primary, bold = true)
                kit.Progress(active.percent?.takeIf { it < 100 }?.let { it / 100f }, Modifier.fillMaxWidth())
                kit.Label(tr("请保持耳机连接，完成前不要放回充电盒。",
                    "Keep the earbuds connected and out of the case until the transfer finishes."),
                    size = 13, color = colors.muted)
            }
        } else if (volume != null) volume()
        else if (current != null) kit.Info(tr("当前主题", "Current theme"), value = name)
    }
    if (current == null) return

    Section(tr("提示音主题", "Tone themes"))
    kit.Panel(Modifier.selectableGroup()) {
        // A missing catalog must not hide the installed theme or the earbud's own reset command.
        val rows = buildList {
            if (current == 1 || restore) add(1)
            if (current != 1 && catalog.none { it.id == current }) add(current)
            addAll(catalog.map { it.id })
        }
        val byId = catalog.associateBy { it.id }
        rows.forEachIndexed { index, id ->
            val tone = byId[id]
            val label = if (id == 1) tr("默认", "Default") else tone?.title ?: name
            val chosen = (active?.id ?: selected) == id
            val listening = preview?.id == id
            if (index > 0) DeviceDivider(68)
            key(id) {
                ToneChoiceRow(
                    label = label, current = current == id, selected = chosen, enabled = editable,
                    select = { choose(id) }, listening = listening, preparing = listening && !playing,
                    unavailable = previewError == id,
                    preview = if (tone != null && tone.hasPreview) ({
                        choose(tone.id)
                        if (!listening) preview = tone
                    }) else null,
                    action = when {
                        !chosen || id == current || active != null -> null
                        id == 1 -> tr("恢复默认", "Restore default")
                        else -> tr("应用到耳机", "Apply to earbuds")
                    },
                    warnReset = id == 1 && current !in byId,
                    apply = {
                        preview = null
                        if (id == 1 && restore) restoreDefault() else if (tone != null) install(tone)
                    },
                )
            }
        }
        when {
            failed -> Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                kit.Label(tr("提示音列表加载失败", "Could not load themes"), Modifier.weight(1f),
                    size = 14, color = colors.muted)
                ToneAction(tr("重试", "Retry"), true) { attempt++ }
            }
            load != null && tones == null -> kit.Progress(modifier = Modifier.fillMaxWidth().padding(16.dp))
            tones?.isEmpty() == true -> kit.Label(
                tr("这款耳机暂无可下载的提示音", "No downloadable themes for these earbuds"),
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp), size = 13, color = colors.muted)
        }
    }
}

@Composable private fun ToneChoiceRow(
    label: String, current: Boolean, selected: Boolean, enabled: Boolean, select: () -> Unit,
    listening: Boolean, preparing: Boolean, unavailable: Boolean, preview: (() -> Unit)?,
    action: String?, warnReset: Boolean, apply: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val tint by animateColorAsState(
        if (selected && !current) colors.primary.copy(alpha = .08f) else Color.Transparent, label = "Chosen tone",
    )
    val density = LocalDensity.current
    val width = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    // Keep the preview buttons in place as the user samples successive themes.
    val inline = action != null && !warnReset && width >=
        104.dp + (if (NativeLanguage.english) 270.dp else 212.dp) * density.fontScale
    Column(Modifier.fillMaxWidth().background(tint)) {
        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 64.dp)
                .selectable(selected, enabled, role = Role.RadioButton) {
                    if (!selected) haptics.tick()
                    select()
                }.padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TonePreviewButton(label, listening, enabled, preview)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    kit.Label(label, bold = current || selected, color = if (selected && !current) colors.primary else colors.text)
                    when {
                        preparing -> kit.Progress(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                        unavailable -> kit.Label(tr("试听失败，轻触播放键重试", "Tap play to retry"), size = 12, color = colors.error)
                        listening -> kit.Label(tr("试听使用手机媒体音量", "Preview uses media volume"), size = 12, color = colors.muted)
                        current -> kit.Label(tr("使用中", "In use"), size = 12, color = colors.primary)
                    }
                }
                if (selected && !inline) Glyph(R.drawable.ic_card_check, colors.primary, 20.dp)
            }
            if (inline) ToneAction(action, enabled, apply)
        }
        if (action != null && !inline) {
            if (warnReset) kit.Label(tr("恢复默认后，当前主题可能无法重新下载。",
                "You may not be able to download the current theme again."),
                Modifier.padding(horizontal = 16.dp), size = 13, color = colors.muted)
            Box(Modifier.align(Alignment.End).padding(end = 12.dp, bottom = 4.dp)) {
                ToneAction(action, enabled, apply)
            }
        }
    }
}

@Composable private fun TonePreviewButton(label: String, listening: Boolean, enabled: Boolean, preview: (() -> Unit)?) {
    val symbol = when {
        listening -> R.drawable.ic_card_stop
        preview != null -> R.drawable.ic_card_play
        else -> R.drawable.ic_dash_bell
    }
    val description = if (listening) tr("停止试听", "Stop preview") else tr("试听", "Preview")
    Box(Modifier.size(48.dp).clip(CircleShape).then(
        if (preview != null) Modifier.clickable(enabled || listening, role = Role.Button, onClick = preview)
            .semantics { contentDescription = "$description $label" }
        else Modifier
    ), contentAlignment = Alignment.Center) {
        val fill = when {
            listening -> colors.primary
            preview != null && enabled -> colors.primarySoft
            else -> colors.muted.copy(alpha = .11f)
        }
        Box(Modifier.size(36.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(symbol, when {
                listening -> colors.onPrimary
                preview != null && enabled -> colors.primary
                else -> colors.muted
            }, 18.dp)
        }
    }
}

@Composable private fun ToneAction(title: String, enabled: Boolean, click: () -> Unit) {
    Box(Modifier.clip(CircleShape).clickable(enabled, role = Role.Button, onClick = click)
        .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        kit.Label(title, Modifier.background(if (enabled) colors.primary else colors.cardHigh, CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
            size = 13, color = if (enabled) colors.onPrimary else colors.muted, bold = true)
    }
}

@Composable private fun ToneIllustration(playing: Boolean, large: Boolean) {
    val primary = colors.primary
    val phase = if (playing) {
        rememberInfiniteTransition(label = "Tone preview").animateFloat(0f, 6.2831855f,
            infiniteRepeatable(tween(900, easing = LinearEasing)), label = "Sound pulse")
    } else null
    val diameter = if (large) 70.dp else 54.dp
    Box(Modifier.fillMaxWidth().height(if (large) 146.dp else 100.dp)
        .background(Brush.verticalGradient(listOf(primary.copy(alpha = .12f), primary.copy(alpha = 0f)))),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = diameter.toPx() / 2
            val step = 7.dp.toPx()
            val count = ((center.x - radius - 24.dp.toPx()) / step).toInt().coerceAtLeast(1)
            drawCircle(primary.copy(alpha = .09f), radius + 7.dp.toPx())
            for (i in 0 until count) {
                val distance = i.toFloat() / count
                val x = radius + 16.dp.toPx() + i * step
                val ripple = sin(i * .80f - (phase?.value ?: 0f))
                val envelope = (1f - distance) * (.76f + .24f * sin(i * .44f + 1f))
                val amplitude = 1.dp.toPx() + radius * (.43f + .33f * ripple) * envelope
                val ink = primary.copy(alpha = .15f + .66f * (1f - distance))
                for (side in -1..1 step 2) {
                    val bar = center.x + x * side
                    drawLine(ink, Offset(bar, center.y - amplitude), Offset(bar, center.y + amplitude),
                        strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                }
            }
        }
        Box(Modifier.size(diameter).background(primary, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_dash_bell, colors.onPrimary, if (large) 34.dp else 27.dp)
        }
    }
}
