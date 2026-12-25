package dev.pedroz.opods

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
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
                val id = curve.number("id")
                val active = id != null && s.effective("eq") == id
                val busy = s.pending.any { it.str("key") in listOf("curve", "deleteCurve") && it.number("value") == id }
                val name = curve.str("name").ifBlank { tr("自定义", "Custom") + " " + (i + 1) }
                val curveGains = curve.arr("gains").ints()
                val curveRange = (curve.number("low") ?: -6)..(curve.number("high") ?: 6)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(
                            enabled = id != null && s.canEdit("curve"),
                            role = Role.Button,
                            onClickLabel = tr("编辑曲线", "Edit curve"),
                        ) { editing = id }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (curveGains.size >= 2) {
                        MiniCurveBadge(curveGains, curveRange, active)
                    } else {
                        DetailIcon(R.drawable.ic_detail_eq)
                    }
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            kit.Label(name, Modifier.weight(1f, fill = false), size = 16, bold = true, maxLines = 1)
                            if (active) {
                                kit.Label(
                                    tr("使用中", "Active"),
                                    Modifier.background(colors.primarySoft, CircleShape)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                    size = 11,
                                    color = colors.primary,
                                    bold = true,
                                )
                            }
                        }
                        if (curveGains.isNotEmpty()) {
                            kit.Label(
                                tr("${curveGains.size} 段自定义 · 点击编辑", "${curveGains.size}-band custom · Tap to edit"),
                                Modifier.padding(top = 2.dp),
                                size = 12,
                                color = colors.muted,
                                maxLines = 1,
                            )
                        }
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
            if (curves.size >= 3) {
                kit.Label(
                    failureLabel("full"),
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    size = 12,
                    color = colors.muted,
                )
            } else if (s.device.arr("bands").length() > 0) {
                val creating = s.pending.any { it.str("key") == "curve" && it.number("value") == -1 }
                kit.Link(
                    tr("新建自定义曲线", "Create custom EQ") + if (creating) " …" else "",
                    tr("直接拖动曲线节点调节各频段增益", "Drag curve nodes directly to tune each band"),
                    enabled = s.accepts("curve", -1),
                    icon = R.drawable.ic_detail_add,
                ) { editing = -1 }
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

@Composable private fun MiniCurveBadge(gains: List<Int>, range: IntRange, active: Boolean) {
    val accent = if (active) colors.primary else colors.muted
    val bg = if (active) colors.primarySoft else colors.text.copy(.06f)
    Canvas(
        Modifier
            .size(width = 44.dp, height = 36.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 7.dp),
    ) {
        val span = (range.last - range.first).coerceAtLeast(1).toFloat()
        fun y(g: Int) = size.height * (range.last - g) / span
        val pts = gains.mapIndexed { idx, g ->
            val x = if (gains.size == 1) center.x else size.width * idx / gains.lastIndex
            Offset(x, y(g))
        }
        val path = smoothCurvePath(pts)
        drawPath(path, accent, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable private fun Screen.CurveEditor(id: Int, curve: JSONObject?, curves: List<JSONObject>, dismiss: () -> Unit) {
    val bands = (curve?.arr("frequencies") ?: s.device.arr("bands")).ints()
    val range = (curve?.number("low") ?: -6)..(curve?.number("high") ?: 6)
    var gains by remember(bands) { mutableStateOf(curve?.arr("gains")?.ints() ?: List(bands.size) { 0 }) }
    var activeBand by remember { mutableIntStateOf(-1) }
    var name by remember {
        val suggested = (1..(curves.size + 1)).map { tr("自定义", "Custom") + " " + it }.first { suggestion ->
            curves.none { it.str("name") == suggestion }
        }
        mutableStateOf(curve?.str("name") ?: suggested)
    }
    var remove by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val trimmed = name.trim()
    val bytes = trimmed.toByteArray().size
    val duplicate = curves.any { it.number("id") != id && it.str("name") == trimmed }
    val valid = bytes in 1..32 && name.none { it.isISOControl() } && !duplicate
    val editable = s.accepts("curve", id) && bands.isNotEmpty() && gains.size == bands.size &&
        range.first < range.last && gains.all { it in range }
    val isFlat = gains.all { it == 0 }
    if (remove) {
        Confirm(
            tr("删除预设？", "Delete preset?"),
            tr("将从耳机中移除「${curve?.str("name") ?: name}」。", "Remove \"${curve?.str("name") ?: name}\" from earbuds."),
            { remove = false },
        ) {
            if (s.accepts("deleteCurve", id)) {
                write("deleteCurve", id)
                dismiss()
            }
        }
        return
    }
    val sheetTitle = if (id < 0) tr("新建自定义均衡器", "New custom EQ") else tr("编辑自定义均衡器", "Edit custom EQ")
    kit.Sheet(sheetTitle, dismiss) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                kit.Input(tr("预设名称", "Preset name"), name) { name = it }
                if (!valid) {
                    val err = when {
                        duplicate -> tr("已存在同名的自定义预设", "A preset with this name already exists")
                        bytes == 0 -> tr("请输入预设名称", "Enter a preset name")
                        bytes > 32 -> tr("名称过长（最多 32 字节）", "Name is too long (max 32 bytes)")
                        else -> tr("名称包含不支持的字符", "Name contains unsupported characters")
                    }
                    kit.Label(err, Modifier.padding(horizontal = 4.dp), size = 12, color = Color(0xFFD94D4D))
                }
            }

            if (editable) {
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
                    kit.Label(
                        tr("归零", "Flatten"),
                        Modifier
                            .clip(CircleShape)
                            .background(if (isFlat) colors.text.copy(.04f) else colors.primarySoft)
                            .clickable(enabled = !isFlat, role = Role.Button) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                activeBand = -1
                                gains = List(bands.size) { 0 }
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        size = 12,
                        color = if (isFlat) colors.muted.copy(.55f) else colors.primary,
                        bold = true,
                    )
                }

                InteractiveCurveEditor(
                    bands = bands,
                    gains = gains,
                    range = range,
                    activeBand = activeBand,
                    onActiveBandChange = { activeBand = it },
                    onGainChange = { index, value ->
                        if (index in gains.indices && gains[index] != value) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            gains = gains.toMutableList().apply { set(index, value) }
                        }
                    },
                )
            } else {
                Hint(tr("暂无可编辑的均衡器频段", "No editable EQ bands"))
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (id >= 0) {
                    kit.Action(
                        tr("删除", "Delete"),
                        enabled = s.accepts("deleteCurve", id),
                    ) { remove = true }
                }
                kit.Action(tr("取消", "Cancel"), Modifier.weight(1f), click = dismiss)
                kit.Action(
                    tr("保存", "Save"),
                    Modifier.weight(1f),
                    enabled = valid && editable,
                    primary = true,
                ) {
                    write("curve", id, json("name" to trimmed, "gains" to gains))
                    dismiss()
                }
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

@Composable private fun InteractiveCurveEditor(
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
    val latestGains by rememberUpdatedState(gains)
    val latestOnActive by rememberUpdatedState(onActiveBandChange)
    val latestOnGain by rememberUpdatedState(onGainChange)
    val compactBands = bands.size > 6

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(if (dark) tint.copy(.09f) else tint.copy(.055f))
            .padding(start = 10.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
    ) {
        // Per-band live dB readouts centered directly over each band column
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            gains.forEachIndexed { idx, db ->
                val focused = idx == activeBand
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    kit.Label(
                        formatCompactDb(db),
                        size = if (compactBands) 10 else 12,
                        color = if (focused || db != 0) tint else muted.copy(.72f),
                        bold = focused || db != 0,
                        maxLines = 1,
                    )
                }
            }
        }

        // Main interactive graphic EQ canvas: tap or drag vertically & across columns
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.width(24.dp).height(196.dp).padding(end = 4.dp, top = 12.dp, bottom = 12.dp),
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
                fun yFor(gain: Int) = padY + usableH * (range.last - gain) / span
                val zeroY = yFor(0.coerceIn(range))
                val count = latestGains.size.coerceAtLeast(1)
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

                val pts = latestGains.mapIndexed { idx, value ->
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
                    if (latestGains[idx] != 0) {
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
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            bands.forEachIndexed { idx, hz ->
                val focused = idx == activeBand
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    kit.Label(
                        formatBandShort(hz),
                        size = if (compactBands) 10 else 11,
                        color = if (focused) tint else muted.copy(.82f),
                        bold = focused,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
