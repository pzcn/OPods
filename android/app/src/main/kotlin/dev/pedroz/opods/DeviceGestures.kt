package dev.pedroz.opods

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable internal fun DeviceDivider(inset: Int = 16) = kit.Divider(inset)

@Composable internal fun DeviceIcon(icon: Int, tint: Color = colors.primary) = DetailIcon(icon, tint = tint)

@Composable internal fun Screen.DeviceGestures() {
    val cycles = s.keys.filter { it.startsWith("cycle") && s.effective(it) != null }.sorted()
    val separate = "cycleRight" in cycles || s.controls.obj("cycle").optBoolean("perEar")
    if (cycles.isNotEmpty()) kit.Panel {
        cycles.forEach { k ->
            val title = when {
                k == "cycleRight" -> tr("右耳长按切换模式", "Hold right to switch modes")
                separate -> tr("左耳长按切换模式", "Hold left to switch modes")
                else -> tr("长按切换模式", "Hold to switch modes")
            }
            key(k, s.session, s.deviceId) { CycleOptions(k, title) }
        }
    }

    val ears = mapOf("1" to tr("左耳", "Left"), "2" to tr("右耳", "Right"), "4" to tr("双耳", "Both earbuds"))
    val calls = tr("通话", "Calls")
    val hidden = tr("隐藏手势", "Hidden gestures")
    val groups = mutableMapOf<String, MutableList<Pair<String, String>>>()
    for (k in s.keys.filter { it.startsWith("gesture.") }.sorted()) {
        val parts = k.split(".")
        if (parts.size != 4 || s.effective(k) == null) continue
        val ear = ears[parts[1]] ?: continue
        val call = parts[2] == "6"
        val experimental = s.controls.obj(k).optBoolean("experimental")
        val section = if (experimental) hidden else if (call) calls else ear
        val title = listOfNotNull(
            ear.takeIf { call || experimental },
            calls.takeIf { call && experimental },
            gestureName(parts[3]),
        ).joinToString(" · ")
        groups.getOrPut(section) { mutableListOf() }.add(k to title)
    }
    for (section in ears.values + calls + hidden) {
        val rows = groups[section] ?: continue
        Section(section)
        kit.Panel {
            rows.forEachIndexed { index, (k, title) ->
                if (index > 0) DeviceDivider()
                val actual = s.effective(k)
                if (actual != null && s.options(k).none { it != actual }) {
                    BasicComponent(
                        title = title,
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        endActions = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = s.optionName(k, actual),
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    fontSize = 14.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Glyph(R.drawable.ic_detail_lock, MiuixTheme.colorScheme.onSurfaceVariantActions, 16.dp)
                            }
                        },
                    )
                } else {
                    Setting(k, title)
                }
            }
        }
    }
    if (s.online && s.supportsFocusGesture) {
        val scope = s.deviceId.uppercase()
        LaunchedEffect(s.session, scope) { command("whiteNoiseState") }
        val white = s.frame.obj("whiteNoise")
        val tracks = if (white.str("deviceKey") == scope) white.arr("tracks").objects() else emptyList()
        val defaultId = white.str("selectedTrackId")
        val binding = s.focusGestureBindingLabel()
        Section(tr("耳机专注", "Zen Mode Air"))
        kit.Panel {
            if (tracks.isNotEmpty()) {
                val selectedIdx = tracks.indexOfFirst { it.str("id") == defaultId }.coerceAtLeast(0)
                kit.Choice(
                    tr("默认白噪音", "Default white noise"),
                    defaultWhiteNoiseLabels(tracks),
                    selectedIdx,
                    icon = R.drawable.ic_control_lotus,
                ) { command("whiteNoiseSelect", "trackId" to tracks[it].str("id")) }
                kit.Divider(66)
            }
            kit.Link(
                Page.White.title,
                if (binding != null) tr("已绑定：$binding", "Bound to $binding")
                else tr("管理白噪音与手势联动", "Manage white noise & gesture trigger"),
                icon = R.drawable.ic_card_sound,
            ) { go(Page.White) }
        }
    }
    if (cycles.isEmpty() && groups.isEmpty()) Hint(tr("暂无可用的手势设置", "No gesture settings available"))
}

@Composable private fun Screen.CycleOptions(k: String, title: String) {
    val mask = s.effective(k) ?: return
    val options = s.options(k).distinct()
    val union = options.fold(mask, Int::or)
    val bits = cycleBits.filter { union and it != 0 }
    fun selectedCount(value: Int) = bits.count { (value and it) != 0 }
    val readOnly = options.size < 2
    val minimum = if (readOnly) 0 else options.minOf(::selectedCount)
    val haptic = LocalHapticFeedback.current
    var warning by remember { mutableIntStateOf(0) }
    LaunchedEffect(warning) {
        if (warning > 0) { delay(1400); warning = 0 }
    }
    val tint by animateColorAsState(if (warning > 0) Color(0xFFD94D4D) else colors.muted, tween(180), label = "Cycle minimum")
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        DeviceIcon(R.drawable.ic_detail_cycle)
        Column(Modifier.weight(1f)) {
            kit.Label(if (k in s.busy) "$title …" else title, size = 16, bold = true)
            kit.Label(if (readOnly) tr("只读", "Read only") else tr("至少选择 $minimum 项", "Select at least $minimum"),
                size = 13, color = tint, bold = warning > 0)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, top = 2.dp, end = 16.dp, bottom = 14.dp)) {
        val width = (if (NativeLanguage.english) 111 else if (bits.any { it == 8 || it == 16 || it == 2048 }) 88 else 76)
        val columns = ((maxWidth.value + 8) / (width * LocalDensity.current.fontScale + 8)).toInt()
            .coerceIn(1, bits.size.coerceIn(1, 3))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            bits.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (bit in row) {
                        val checked = mask and bit != 0
                        val next = mask xor bit
                        val allowed = next in options
                        val atMinimum = checked && selectedCount(next) < minimum
                        CycleChip(Modifier.weight(1f).fillMaxHeight(), cycleLabel(bit), checked,
                            s.canEdit(k) && !readOnly && (allowed || atMinimum)) {
                            if (allowed) {
                                warning = 0
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                write(k, next)
                            } else {
                                warning++
                                haptic.performHapticFeedback(HapticFeedbackType.Reject)
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable private fun CycleChip(
    modifier: Modifier, title: String, checked: Boolean, enabled: Boolean, toggle: () -> Unit,
) {
    val fill by animateColorAsState(if (checked) colors.primary.copy(.11f) else colors.text.copy(.045f),
        tween(180), label = "Mode background")
    val scale by animateFloatAsState(if (checked) 1f else 0f, label = "Mode check")
    val box = RoundedCornerShape(5.dp)
    Row(modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else .55f)
        .clip(RoundedCornerShape(14.dp)).background(fill)
        .toggleable(value = checked, enabled = enabled, role = Role.Checkbox) { toggle() }
        .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp).border(1.5.dp, if (checked) colors.primary else colors.muted, box),
            contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().scale(scale).background(colors.primary, box), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_card_check, colors.card, 13.dp)
            }
        }
        kit.Label(title, size = 14, color = colors.text, bold = checked)
    }
}
