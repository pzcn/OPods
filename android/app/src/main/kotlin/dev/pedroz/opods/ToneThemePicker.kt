package dev.pedroz.opods

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pedroz.opods.OfficialTones.Tone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class ToneDialog { Picker, Progress }

@Composable internal fun Screen.ToneThemePicker(title: String, current: Int, name: String, product: String, color: Int) {
    val context = LocalContext.current
    val install by vm.toneInstall.collectAsStateWithLifecycle()
    val active = install?.takeIf { it.session == s.session }
    val canEdit = !readOnly && install == null && s.canEdit("toneTheme")
    var dialog by remember { mutableStateOf<ToneDialog?>(null) }
    val close = { dialog = null }
    val status = when (val percent = active?.percent) {
        null -> if (active == null) name else tr("正在下载并校验", "Downloading and verifying")
        100 -> tr("正在确认提示音", "Checking the applied theme")
        else -> tr("正在传输 · $percent%", "Transferring · $percent%")
    }
    kit.Link(title, status, enabled = canEdit || (!readOnly && active != null), icon = R.drawable.ic_card_sound) {
        dialog = if (active != null) ToneDialog.Progress else ToneDialog.Picker
    }
    if (readOnly || dialog == null) return
    if (active != null) {
        kit.Dialog(title, null, close, actions = {
            kit.Action(tr("收起", "Minimize"), Modifier.fillMaxWidth(), click = close)
        }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                kit.Label(status, bold = true)
                kit.Progress(active.percent?.takeIf { it < 100 }?.let { it / 100f }, Modifier.fillMaxWidth())
                kit.Label(tr("请保持耳机连接，完成前不要放回充电盒。",
                    "Keep the earbuds connected and out of the case until the transfer finishes."),
                    size = 14, color = colors.muted)
            }
        }
    } else if (dialog == ToneDialog.Picker) {
        val language = tr("zh-CN", "en-US")
        key(current) {
            ToneChoices(title, current, name, canEdit, restore = s.accepts("toneTheme", 1),
                load = { OfficialTones.catalog(product, color, language) },
                close = close,
                restoreDefault = {
                    close()
                    if (s.accepts("toneTheme", 1)) write("toneTheme", 1)
                },
                install = { tone ->
                    dialog = ToneDialog.Progress
                    vm.applyTone(context, s, tone)
                },
            )
        }
    }
}

@Composable internal fun ToneChoices(
    title: String, current: Int, name: String, canEdit: Boolean, restore: Boolean,
    load: () -> List<Tone>, close: () -> Unit, restoreDefault: () -> Unit, install: (Tone) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var tones by remember { mutableStateOf<List<Tone>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(current) }
    var preview by remember { mutableStateOf<Tone?>(null) }
    var previewError by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(attempt) {
        failed = false
        try {
            tones = withContext(Dispatchers.IO) { load() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val catalog = tones.orEmpty()
    val target = catalog.firstOrNull { it.id == selected }
    val reset = selected == 1 && current != 1 && restore
    val hasChoices = restore || catalog.any { it.id != current }
    fun choose(id: Int) {
        preview = null
        previewError = null
        selected = id
    }
    val playing = preview?.let { tone ->
        TonePreview(tone) { error ->
            if (preview === tone) {
                preview = null
                if (error) previewError = tone.id
            }
        }
    } == true
    kit.Dialog(title, null, close, actions = {
        if (hasChoices) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (reset && catalog.none { it.id == current }) {
                    kit.Label(tr("恢复默认后，当前主题可能无法重新下载。",
                        "You may not be able to download the current theme again."), size = 13, color = colors.muted)
                }
                DialogActions(tr("取消", "Cancel"),
                    if (reset) tr("恢复默认", "Restore default") else tr("应用到耳机", "Apply to earbuds"),
                    close, {
                        preview = null
                        if (reset) restoreDefault() else if (target != null) install(target)
                    }, enabled = canEdit && selected != current && (reset || target != null))
            }
        } else DialogDone(close)
    }) {
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (current == 1 || restore) {
                ToneChoiceRow(tr("默认", "Default"), current == 1, selected == 1, { choose(1) })
            }
            if (current != 1 && catalog.none { it.id == current }) {
                ToneChoiceRow(name, true, current == selected, { choose(current) })
            }
            when {
                failed -> {
                    kit.Label(tr("提示音列表加载失败", "Could not load themes"), Modifier.padding(vertical = 8.dp),
                        size = 14, color = colors.muted)
                    kit.Action(tr("重试", "Retry"), Modifier.fillMaxWidth()) { attempt++ }
                }
                tones == null -> kit.Progress(modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp))
                catalog.isEmpty() -> kit.Label(
                    tr("这款耳机暂无可下载的提示音", "No downloadable themes for these earbuds"),
                    Modifier.padding(vertical = 8.dp), size = 14, color = colors.muted)
                else -> catalog.forEach { tone ->
                    val active = preview?.id == tone.id
                    ToneChoiceRow(tone.title, current == tone.id, selected == tone.id, { choose(tone.id) },
                        active = active, preparing = active && !playing, unavailable = previewError == tone.id,
                        preview = if (tone.hasPreview) ({
                            choose(tone.id)
                            if (!active) preview = tone
                        }) else null,
                    )
                }
            }
        }
    }
}

@Composable private fun ToneChoiceRow(
    label: String, current: Boolean, selected: Boolean, select: () -> Unit,
    active: Boolean = false, preparing: Boolean = false, unavailable: Boolean = false, preview: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(if (selected) colors.primarySoft else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 56.dp).radioChoice(selected, select)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                if (selected) Glyph(R.drawable.ic_card_check, colors.primary, 18.dp)
            }
            Column(Modifier.weight(1f)) {
                kit.Label(label, bold = selected)
                if (preparing) kit.Progress(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                else if (unavailable) kit.Label(tr("试听失败，轻触播放键重试", "Tap play to retry"), size = 12, color = colors.error)
                else if (current) kit.Label(tr("使用中", "In use"), size = 12, color = colors.muted)
            }
        }
        if (preview != null) {
            val action = if (active) tr("停止试听", "Stop preview") else tr("试听", "Preview")
            Box(Modifier.padding(end = 4.dp).size(48.dp).clip(CircleShape)
                .clickable(role = Role.Button, onClick = preview)
                .semantics { contentDescription = "$action $label" }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp).background(if (active) colors.primary else colors.card, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Glyph(if (active) R.drawable.ic_card_stop else R.drawable.ic_card_play,
                        if (active) colors.onPrimary else colors.primary, 18.dp)
                }
            }
        }
    }
}
