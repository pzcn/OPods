package dev.pedroz.opods

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.json.JSONObject

private val toneKeys = listOf("low", "mid", "high")

private fun formatBandHz(hz: Int): String = when {
    hz >= 1000 && hz % 1000 == 0 -> "${hz / 1000} kHz"
    hz >= 1000 -> String.format(java.util.Locale.US, "%.1f kHz", hz / 1000f)
    else -> "$hz Hz"
}

private fun formatBandShort(hz: Int): String = when {
    hz >= 1000 && hz % 1000 == 0 -> "${hz / 1000}k"
    hz >= 1000 -> String.format(java.util.Locale.US, "%.1fk", hz / 1000f)
    else -> "$hz"
}

private fun formatSignedDb(db: Int): String = if (db > 0) "+$db dB" else "$db dB"
private fun formatCompactDb(db: Int): String = if (db > 0) "+$db" else "$db"

// Only user-editable values and the original device/grid travel between destinations.
// The device's current limits, available slots and permissions are read again on the editor page.
internal data class CurveDraft(
    val session: Long, val deviceId: String, val id: Int, val bands: List<Int>,
    val imported: Boolean, val name: String, val gains: List<Int>,
) : java.io.Serializable {
    fun matches(s: PodsState, curve: JSONObject?): Boolean =
        s.online && session == s.session && deviceId == s.deviceId &&
            (if (id < 0) s.device.arr("bands") else curve?.takeIf { it.number("id") == id }?.arr("frequencies"))?.ints() == bands
}

internal class EqEditorState(state: MutableState<CurveDraft?> = mutableStateOf(null)) {
    var draft by state
    val title get() = when {
        draft?.imported == true -> tr("预览导入曲线", "Preview imported EQ")
        draft?.id == -1 -> tr("新建自定义均衡器", "New custom EQ")
        else -> tr("编辑自定义均衡器", "Edit custom EQ")
    }
}

@Composable internal fun rememberEqEditorState(): EqEditorState {
    val state = rememberSaveable { mutableStateOf<CurveDraft?>(null) }
    return remember(state) { EqEditorState(state) }
}

private fun Screen.editCurve(curve: JSONObject? = null, imported: List<Int>? = null) {
    if (readOnly) return
    val id = if (curve == null) -1 else curve.number("id") ?: return
    if (!s.accepts("curve", id)) return
    val bands = (curve?.arr("frequencies") ?: s.device.arr("bands")).ints()
    val name = curve?.str("name") ?: run {
        val names = s.device.arr("curves").objects().map { it.str("name") }
        (1..(names.size + 1)).map { tr("自定义", "Custom") + " " + it }.first { it !in names }
    }
    val gains = imported ?: curve?.arr("gains")?.ints() ?: List(bands.size) { 0 }
    eqEditor.draft = CurveDraft(s.session, s.deviceId, id, bands, imported != null, name, gains)
    go(Page.EqEditor)
}

@Composable internal fun Screen.Equalizer() = key(s.session, s.deviceId) {
    val curves = s.device.arr("curves").objects()
    val frequencies = s.device.arr("bands").ints()
    val tones = toneKeys.filter(s.keys::contains)
    val effects = (equalizerAudioKeys - toneKeys.toSet()).filter(s.keys::contains)
    val custom = curves.isNotEmpty() || frequencies.isNotEmpty() || tones.isNotEmpty()
    var importing by remember(frequencies) { mutableStateOf(false) }
    if (custom) {
        // Built-in tuning modes report IDs only. Interpolate only between actual custom curves.
        val activeId = s.effective("eq")
        val selected = curves.firstOrNull { activeId != null && it.number("id") == activeId }
        val preview = selected?.let {
            val bands = it.arr("frequencies").ints()
            val gains = it.arr("gains").ints()
            val range = it.gainRange()
            if (bands.size == gains.size && bands.size >= 2 && bands.all { hz -> hz > 0 } &&
                range.first < range.last && gains.all { gain -> gain in range }
            ) animatedEqGains(bands, gains, range) else null
        }
        Section(tr("均衡器", "Equalizer"))
        kit.Panel {
            curves.forEachIndexed { i, curve ->
                if (i > 0) DeviceDivider(72)
                val id = curve.number("id")
                val active = curve === selected
                val busy = s.pending.any { it.str("key") in listOf("curve", "deleteCurve") && it.number("value") == id }
                val name = curve.str("name").ifBlank { tr("自定义", "Custom") + " " + (i + 1) }
                val curveGains = curve.arr("gains").ints()
                val curveRange = curve.gainRange()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(
                            enabled = id != null && s.canEdit("curve"),
                            role = Role.Button,
                            onClickLabel = tr("编辑曲线", "Edit curve"),
                        ) { editCurve(curve) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (curveGains.size >= 2) {
                        key(id) { MiniCurveBadge(curveGains, curveRange, active, if (active) preview else null) }
                    } else {
                        DetailIcon(R.drawable.ic_detail_eq)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        kit.Label(name, size = 16, bold = true, maxLines = 2)
                        val summary = buildList {
                            if (active) add(tr("使用中", "Active"))
                            if (curveGains.isNotEmpty()) add(tr("${curveGains.size} 段自定义", "${curveGains.size}-band custom"))
                        }
                        if (summary.isNotEmpty()) kit.Label(summary.joinToString(" · "),
                            size = 13, color = if (active) colors.primary else colors.muted)
                    }
                    when {
                        busy -> kit.Label("…", size = 14, color = colors.muted)
                        !active && id != null -> kit.Action(tr("启用", "Apply"), enabled = s.accepts("eq", id)) {
                            write("eq", id)
                        }
                        else -> Glyph(R.drawable.ic_dash_edit, colors.muted, 18.dp)
                    }
                }
            }
            if (curves.isNotEmpty() && frequencies.isNotEmpty()) DeviceDivider(72)
            if (curves.size >= s.device.optInt("customEqMax", 3)) {
                kit.Label(
                    failureLabel("full"),
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    size = 12,
                    color = colors.muted,
                )
            } else if (frequencies.isNotEmpty()) {
                val creating = s.pending.any { it.str("key") == "curve" && it.number("value") == -1 }
                kit.Link(
                    tr("新建自定义曲线", "Create custom EQ") + if (creating) " …" else "",
                    enabled = s.accepts("curve", -1),
                    icon = R.drawable.ic_detail_add,
                ) { editCurve() }
                if (EqShare.supports(frequencies)) {
                    kit.Link(tr("从分享码导入", "Import from share code"), enabled = s.accepts("curve", -1),
                        icon = R.drawable.ic_detail_eq) { importing = true }
                }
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
    if (importing && !readOnly) {
        EqCodeInput(frequencies, s.accepts("curve", -1), { importing = false }) { gains ->
            importing = false
            editCurve(imported = gains)
        }
    }
}

private fun JSONObject?.gainRange() = (this?.number("low") ?: -6)..(this?.number("high") ?: 6)

// One clock for all bands. Retarget from the displayed curve, never from a different frequency grid.
@Composable internal fun animatedEqGains(
    bands: List<Int>, gains: List<Int>, range: IntRange, direct: Boolean = false,
): State<FloatArray> {
    val target = remember(gains) { FloatArray(gains.size) { gains[it].toFloat() } }
    val displayed = remember(bands, range, gains.size) { mutableStateOf(target) }
    if (direct) {
        SideEffect { displayed.value = target }
    } else {
        LaunchedEffect(displayed, target) {
            val start = displayed.value
            if (start.contentEquals(target)) return@LaunchedEffect
            animate(0f, 1f, animationSpec = tween(250)) { t, _ ->
                displayed.value = FloatArray(target.size) { start[it] + (target[it] - start[it]) * t }
            }
            displayed.value = target
        }
    }
    return displayed
}

@Composable private fun MiniCurveBadge(
    gains: List<Int>, range: IntRange, active: Boolean, preview: State<FloatArray>?,
) {
    val accent by animateColorAsState(if (active) colors.primary else colors.muted, tween(180), label = "EQ stroke")
    val bg by animateColorAsState(if (active) colors.primarySoft else colors.text.copy(.06f), tween(180), label = "EQ tint")
    Canvas(
        Modifier
            .size(width = 44.dp, height = 36.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 7.dp),
    ) {
        val span = (range.last - range.first).coerceAtLeast(1).toFloat()
        val levels = preview?.value
        val pts = gains.mapIndexed { idx, g ->
            val x = if (gains.size == 1) center.x else size.width * idx / gains.lastIndex
            val level = levels?.get(idx) ?: g.toFloat()
            Offset(x, size.height * (range.last - level) / span)
        }
        val path = smoothCurvePath(pts)
        drawPath(path, accent, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable internal fun Screen.EqEditorPage() {
    val draft = eqEditor.draft
    val curves = s.device.arr("curves").objects()
    val curve = curves.firstOrNull { it.number("id") == draft?.id }
    if (draft == null || !draft.matches(s, curve)) {
        Hint(tr("耳机或预设已变化，请返回均衡器重新选择。", "The earbuds or preset changed. Go back to the equalizer and select it again."))
        return
    }
    val id = draft.id
    val bands = draft.bands
    val range = curve.gainRange()
    val gains = draft.gains
    val name = draft.name
    var activeBand by remember { mutableIntStateOf(-1) }
    var remove by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    val interactive = !readOnly && !LocalPageLeaving.current
    val trimmed = name.trim()
    val bytes = trimmed.toByteArray().size
    val duplicate = curves.any { it.number("id") != id && it.str("name") == trimmed }
    val valid = bytes in 1..32 && name.none { it.isISOControl() } && !duplicate
    val editable = bands.isNotEmpty() && gains.size == bands.size &&
        range.first < range.last && gains.all { it in range }
    val isFlat = gains.all { it == 0 }
    val full = id < 0 && curves.size >= s.device.optInt("customEqMax", 3)
    if (remove && interactive) {
        Confirm(
            tr("删除预设？", "Delete preset?"),
            tr("将从耳机中移除「${curve?.str("name") ?: name}」。", "Remove \"${curve?.str("name") ?: name}\" from earbuds."),
            { remove = false },
            destructiveLabel = tr("删除", "Delete"),
        ) {
            if (s.accepts("deleteCurve", id)) {
                write("deleteCurve", id)
                back()
            }
        }
    }
    if (editable) {
        kit.Panel {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val readout = if (activeBand in bands.indices) {
                        "${formatBandHz(bands[activeBand])} · ${formatSignedDb(gains[activeBand])}"
                    } else {
                        tr("直接拖动曲线节点调节频段", "Drag curve nodes to tune bands")
                    }
                    kit.Label(
                        readout,
                        Modifier.weight(1f),
                        size = 13,
                        color = if (activeBand in bands.indices) colors.primary else colors.muted,
                        bold = true,
                    )
                    kit.Action(tr("重置", "Reset"), enabled = !isFlat && 0 in range && interactive) {
                        focus.clearFocus()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        activeBand = -1
                        eqEditor.draft = draft.copy(gains = List(bands.size) { 0 })
                    }
                }

                InteractiveCurveEditor(
                    bands = bands,
                    gains = gains,
                    range = range,
                    activeBand = activeBand,
                    onActiveBandChange = {
                        if (activeBand != it) focus.clearFocus()
                        activeBand = it
                    },
                    onGainChange = { index, value ->
                        // A swipe can cross several bands between frames.
                        val latest = eqEditor.draft
                        if (interactive && latest != null && index in latest.gains.indices && latest.gains[index] != value) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            eqEditor.draft = latest.copy(gains = latest.gains.toMutableList().apply { set(index, value) })
                        }
                    },
                )
            }
        }
    } else {
        Hint(tr("暂无可编辑的均衡器频段", "No editable EQ bands"))
    }
    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            kit.Input(tr("预设名称", "Preset name"), name) {
                if (interactive) eqEditor.draft = draft.copy(name = it)
            }
            if (!valid || full) {
                val err = when {
                    full -> failureLabel("full")
                    duplicate -> tr("已存在同名的自定义预设", "A preset with this name already exists")
                    bytes == 0 -> tr("请输入预设名称", "Enter a preset name")
                    bytes > 32 -> tr("名称过长（最多 32 字节）", "Name is too long (max 32 bytes)")
                    else -> tr("名称包含不支持的字符", "Name contains unsupported characters")
                }
                kit.Label(err, Modifier.padding(horizontal = 4.dp), size = 13, color = colors.error)
            }
            if (editable) EqShare.encode(bands, gains)?.let { EqCodeRow(it) }
        }
    }
    DialogActions(
        tr("取消", "Cancel"),
        if (draft.imported) tr("另存为新预设", "Save as new") else tr("保存", "Save"),
        onCancel = { focus.clearFocus(); back() },
        onConfirm = {
            focus.clearFocus()
            write("curve", id, json("name" to trimmed, "gains" to gains))
            back()
        },
        enabled = interactive && valid && editable && s.accepts("curve", id),
    )
    if (id >= 0) {
        kit.Panel {
            kit.CommandRow(
                tr("删除预设", "Delete preset"),
                enabled = interactive && s.accepts("deleteCurve", id),
                destructive = true,
            ) {
                focus.clearFocus()
                remove = true
            }
        }
    }
}

private fun smoothCurvePath(points: List<Offset>): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points.first().x, points.first().y)
    if (points.size == 1) return path
    for (i in 0 until points.lastIndex) {
        val p0 = points[i]
        val p1 = points[i + 1]
        val cx = (p0.x + p1.x) / 2f
        path.cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
    }
    return path
}

// Keep labels centered on their handles. Stagger them only when the measured
// text would collide, instead of truncating a frequency or the sign of a gain.
@Composable private fun BandLabelRow(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { children, constraints ->
        val labels = children.map { it.measure(constraints.copy(minWidth = 0)) }
        val width = constraints.maxWidth
        val height = labels.maxOfOrNull { it.height } ?: 0
        val x = labels.mapIndexed { i, label ->
            (width * (i + .5f) / labels.size - label.width / 2f).roundToInt().coerceIn(0, width - label.width)
        }
        val ends = mutableListOf<Int>()
        val rows = labels.mapIndexed { i, label ->
            val next = ends.indexOfFirst { it + 2.dp.roundToPx() <= x[i] }
            val end = x[i] + label.width
            if (next < 0) { ends.add(end); ends.lastIndex } else { ends[next] = end; next }
        }
        layout(width, height * ends.size) {
            labels.forEachIndexed { i, label -> label.place(x[i], height * rows[i]) }
        }
    }
}

@Composable internal fun InteractiveCurveEditor(
    bands: List<Int>,
    gains: List<Int>,
    range: IntRange,
    activeBand: Int,
    onActiveBandChange: (Int) -> Unit,
    onGainChange: (Int, Int) -> Unit,
) {
    val tint = colors.primary
    val muted = colors.muted
    val dark = colors.surface.luminance() < .35f
    val displayed by animatedEqGains(bands, gains, range, direct = activeBand >= 0)
    val latestOnActive by rememberUpdatedState(onActiveBandChange)
    val latestOnGain by rememberUpdatedState(onGainChange)
    val compactBands = bands.size > 6
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val gainWidth = (if (range.first <= -10 || range.last >= 10) 24.dp else 17.dp) * scale
    val axisWidth = gainWidth + 7.dp

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (dark) tint.copy(.09f) else tint.copy(.055f))
            .padding(start = 10.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
    ) {
        // Per-band live dB readouts centered directly over each band column
        BandLabelRow(Modifier.fillMaxWidth().padding(start = axisWidth, bottom = 6.dp)) {
            gains.forEachIndexed { idx, db ->
                val focused = idx == activeBand
                // Reserve room for the sign so dragging across zero cannot move the canvas.
                Box(Modifier.widthIn(min = gainWidth), contentAlignment = Alignment.Center) {
                    kit.Label(
                        formatCompactDb(db),
                        size = if (compactBands) 11 else 12,
                        color = if (focused || db != 0) tint else muted,
                        bold = focused || db != 0,
                        maxLines = 1,
                    )
                }
            }
        }

        // Main interactive graphic EQ canvas: tap or drag vertically & across columns
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.width(axisWidth).height(196.dp).padding(end = 4.dp, top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                kit.Label("+${range.last}", size = 10, color = muted.copy(.72f))
                kit.Label("0", size = 10, color = muted)
                kit.Label("${range.first}", size = 10, color = muted.copy(.72f))
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .height(196.dp)
                    .semantics { contentDescription = tr("均衡器曲线画布", "Equalizer curve canvas") }
                    .pointerInput(bands, range) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val padY = 16.dp.toPx()
                            val usableH = (size.height - padY * 2).coerceAtLeast(1f)
                            val count = bands.size.coerceAtLeast(1)
                            val colW = size.width.toFloat() / count
                            fun bandAt(x: Float): Int = (x / colW).toInt().coerceIn(0, count - 1)
                            fun gainAt(y: Float): Int {
                                val frac = ((y - padY) / usableH).coerceIn(0f, 1f)
                                return (range.last - frac * (range.last - range.first)).roundToInt().coerceIn(range)
                            }
                            down.consume()
                            val startBand = bandAt(down.position.x)
                            latestOnActive(startBand)
                            latestOnGain(startBand, gainAt(down.position.y))
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                change.consume()
                                val band = bandAt(change.position.x)
                                latestOnActive(band)
                                latestOnGain(band, gainAt(change.position.y))
                            }
                        }
                    },
            ) {
                val padY = 16.dp.toPx()
                val usableH = (size.height - padY * 2).coerceAtLeast(1f)
                val span = (range.last - range.first).coerceAtLeast(1).toFloat()
                fun yFor(gain: Number) = padY + usableH * (range.last - gain.toFloat()) / span
                val zeroY = yFor(0.coerceIn(range))
                val levels = displayed
                val count = levels.size.coerceAtLeast(1)
                val colW = size.width / count

                // Subtle horizontal reference grid
                drawLine(muted.copy(.13f), Offset(0f, yFor(range.last)), Offset(size.width, yFor(range.last)), 1.dp.toPx())
                if (range.last >= 4 && range.first <= -4) {
                    val mid = range.last / 2
                    drawLine(muted.copy(.08f), Offset(0f, yFor(mid)), Offset(size.width, yFor(mid)), 1.dp.toPx())
                    drawLine(muted.copy(.08f), Offset(0f, yFor(-mid)), Offset(size.width, yFor(-mid)), 1.dp.toPx())
                }
                drawLine(muted.copy(.30f), Offset(0f, zeroY), Offset(size.width, zeroY), 1.2.dp.toPx())
                drawLine(muted.copy(.13f), Offset(0f, yFor(range.first)), Offset(size.width, yFor(range.first)), 1.dp.toPx())

                val pts = levels.mapIndexed { idx, value ->
                    Offset(colW * (idx + 0.5f), yFor(value))
                }

                // Vertical band tracks + active gain stems
                val trackW = (if (compactBands) 3.dp else 4.dp).toPx()
                pts.forEachIndexed { idx, pt ->
                    val focused = idx == activeBand
                    drawLine(
                        color = muted.copy(if (focused) .24f else .12f),
                        start = Offset(pt.x, padY),
                        end = Offset(pt.x, size.height - padY),
                        strokeWidth = trackW,
                        cap = StrokeCap.Round,
                    )
                    if (levels[idx] != 0f) {
                        drawLine(
                            color = tint.copy(if (focused) .72f else .42f),
                            start = Offset(pt.x, zeroY),
                            end = pt,
                            strokeWidth = trackW,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // Smooth Bezier curve + soft gradient fill to 0 dB baseline
                if (pts.size >= 2) {
                    val strokePath = smoothCurvePath(pts)
                    val fillPath = Path().apply {
                        addPath(strokePath)
                        lineTo(pts.last().x, zeroY)
                        lineTo(pts.first().x, zeroY)
                        close()
                    }
                    drawPath(
                        fillPath,
                        Brush.verticalGradient(
                            listOf(tint.copy(if (dark) .28f else .22f), tint.copy(.02f)),
                            startY = padY,
                            endY = size.height - padY,
                        ),
                    )
                    drawPath(
                        strokePath,
                        tint,
                        style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                // Draggable circular handles on each band
                val outerR = (if (compactBands) 7.5.dp else 9.dp).toPx()
                val innerR = (if (compactBands) 4.8.dp else 5.8.dp).toPx()
                val haloR = (if (compactBands) 14.dp else 17.dp).toPx()
                pts.forEachIndexed { idx, pt ->
                    val focused = idx == activeBand
                    if (focused) {
                        drawCircle(tint.copy(.20f), haloR, pt)
                    }
                    drawCircle(
                        color = if (dark) Color(0xFF1A1E1E) else Color.White,
                        radius = if (focused) outerR * 1.15f else outerR,
                        center = pt,
                    )
                    drawCircle(
                        color = tint,
                        radius = if (focused) innerR * 1.15f else innerR,
                        center = pt,
                    )
                }
            }
        }

        // Frequency labels centered directly under each band column
        BandLabelRow(Modifier.fillMaxWidth().padding(start = axisWidth, top = 6.dp)) {
            bands.forEachIndexed { idx, hz ->
                val focused = idx == activeBand
                kit.Label(formatBandShort(hz), size = 11, color = if (focused) tint else muted,
                    bold = focused, maxLines = 1)
            }
        }
    }
}
