package dev.pedroz.opods

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private val toneKeys = listOf("low", "mid", "high")

@Composable internal fun Screen.Equalizer() = key(s.session, s.deviceId) {
    val curves = s.device.arr("curves").objects()
    val tones = toneKeys.filter(s.keys::contains)
    val effects = (equalizerAudioKeys - toneKeys.toSet()).filter(s.keys::contains)
    val custom = curves.isNotEmpty() || s.device.arr("bands").length() > 0 || tones.isNotEmpty()
    var editing by remember { mutableStateOf<Int?>(null) }
    if (custom) {
        Section(tr("均衡器", "Equalizer"))
        kit.Panel {
            curves.forEachIndexed { i, curve ->
                if (i > 0) DeviceDivider(66)
                val id = curve.number("id")
                val active = id != null && s.effective("eq") == id
                val busy = s.pending.any { it.str("key") in listOf("curve", "deleteCurve") && it.number("value") == id }
                val name = curve.str("name").ifBlank { tr("自定义", "Custom") + " " + (i + 1) }
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(
                    enabled = id != null && s.canEdit("curve"), role = Role.Button,
                    onClickLabel = tr("编辑曲线", "Edit curve"),
                ) { editing = id }.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    DetailIcon(R.drawable.ic_detail_eq)
                    Column(Modifier.weight(1f)) {
                        kit.Label(name, size = 16, bold = true, maxLines = 2)
                        if (active) kit.Label(tr("当前预设", "Current preset"), size = 13, color = colors.primary)
                    }
                    when {
                        busy -> kit.Label("…")
                        !active && id != null -> kit.Action(tr("启用", "Apply"), enabled = s.accepts("eq", id)) {
                            write("eq", id)
                        }
                        else -> Glyph(R.drawable.ic_dash_edit, colors.muted)
                    }
                }
            }
            if (curves.size >= 3) Hint(failureLabel("full"))
            else if (s.device.arr("bands").length() > 0) {
                if (curves.isNotEmpty()) DeviceDivider(66)
                val creating = s.pending.any { it.str("key") == "curve" && it.number("value") == -1 }
                kit.Link(tr("新建自定义曲线", "Create custom EQ") + if (creating) " …" else "",
                    enabled = s.accepts("curve", -1), icon = R.drawable.ic_detail_add) { editing = -1 }
            }
            tones.forEach { Setting(it, icon = controlIcon(it)) }
        }
    }
    if (effects.isNotEmpty()) {
        Section(tr("更多音效", "More sound settings"))
        kit.Panel {
            effects.forEach { k ->
                if (k == "boost" && "bass" in effects) {
                    AnimatedVisibility(visible = s.effective("bass") == 1) { Setting(k, tr("低音强度", "Bass level")) }
                } else Setting(k, icon = when (k) {
                    "bass", "virtualBass", "voice", "smartVolume", "autoVolume" -> R.drawable.ic_detail_eq
                    "hearingAid" -> R.drawable.ic_card_wear
                    else -> controlIcon(k)
                })
            }
        }
    }
    if (!custom && effects.isEmpty()) {
        Hint(tr("暂无可用的音效设置", "No sound settings available"))
    }
    editing?.let { id ->
        val curve = curves.firstOrNull { it.number("id") == id }
        if (id == -1 || curve != null) key(id) { CurveEditor(id, curve, curves) { editing = null } }
        else LaunchedEffect(id) { editing = null }
    }
}

@Composable private fun Screen.CurveEditor(id: Int, curve: JSONObject?, curves: List<JSONObject>, dismiss: () -> Unit) {
    val bands = (curve?.arr("frequencies") ?: s.device.arr("bands")).ints()
    val range = (curve?.number("low") ?: -6)..(curve?.number("high") ?: 6)
    var gains by remember(bands) { mutableStateOf(curve?.arr("gains")?.ints() ?: List(bands.size) { 0 }) }
    var name by remember {
        val suggested = (1..4).map { tr("自定义", "Custom") + " " + it }.first { suggestion ->
            curves.none { it.str("name") == suggestion }
        }
        mutableStateOf(curve?.str("name") ?: suggested)
    }
    var remove by remember { mutableStateOf(false) }
    val bytes = name.trim().toByteArray().size
    val valid = bytes in 1..32 && name.none { it.isISOControl() } &&
        curves.none { it.number("id") != id && it.str("name") == name.trim() }
    val editable = s.accepts("curve", id) && bands.isNotEmpty() && gains.size == bands.size &&
        range.first < range.last && gains.all { it in range }
    if (remove) {
        Confirm(tr("删除预设？", "Delete preset?"), curve?.str("name") ?: name, { remove = false }) {
            if (s.accepts("deleteCurve", id)) { write("deleteCurve", id); dismiss() }
        }
        return
    }
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    kit.Dialog(controlName("curve"), null, dismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = height * .52f).verticalScroll(rememberScrollState())) {
            kit.Input(tr("预设名称", "Preset name"), name) { name = it }
            if (!valid) Hint(tr("请输入不重复的名称，最多 32 字节", "Use a unique name up to 32 bytes"))
            else Hint(tr("已用 $bytes / 32 字节", "$bytes / 32 bytes"))
            if (editable) {
                Section(tr("频段增益", "Band gains"))
                CurvePreview(gains, range)
                val labels = range.map { "$it dB" }
                bands.forEachIndexed { i, hz ->
                    kit.Range("$hz Hz", gains[i] - range.first, labels, true) {
                        gains = gains.toMutableList().apply { set(i, it + range.first) }
                    }
                }
            } else Hint(tr("暂无可编辑的均衡器频段", "No editable EQ bands"))
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (id >= 0) kit.Action(tr("删除", "Delete"), enabled = s.accepts("deleteCurve", id)) { remove = true }
            kit.Action(tr("取消", "Cancel"), Modifier.weight(1f), click = dismiss)
            kit.Action(tr("保存", "Save"), Modifier.weight(1f), enabled = valid && editable, primary = true) {
                write("curve", id, json("name" to name.trim(), "gains" to gains))
                dismiss()
            }
        }
    }
}

@Composable private fun CurvePreview(gains: List<Int>, range: IntRange) {
    val tint = colors.primary
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).height(76.dp)
        .background(tint.copy(.055f), RoundedCornerShape(12.dp)).padding(10.dp)) {
        fun y(gain: Int) = size.height * (range.last - gain) / (range.last - range.first)
        if (0 in range) drawLine(tint.copy(.23f), Offset(0f, y(0)), Offset(size.width, y(0)), 1.dp.toPx())
        var last: Offset? = null
        gains.forEachIndexed { index, value ->
            val x = if (gains.size == 1) center.x else size.width * index / gains.lastIndex
            val point = Offset(x, y(value))
            last?.let { drawLine(tint, it, point, 2.dp.toPx()) }
            drawCircle(tint, 3.dp.toPx(), point)
            last = point
        }
    }
}
