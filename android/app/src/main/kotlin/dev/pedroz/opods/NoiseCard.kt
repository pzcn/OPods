package dev.pedroz.opods

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/** The device's numeric modes are not ordered by attenuation. */
internal fun noiseStops(options: List<Int>): List<Int> = buildList {
    listOf(2, 6).firstOrNull(options::contains)?.let(::add)
    if (1 in options) add(1)
    val levels = listOf(3, 8, 4).filter(options::contains)
    if (levels.isEmpty() && 5 in options) add(5) else addAll(levels)
}

private fun positionFor(mode: Int?, stops: List<Int>): Int {
    if (mode != null && mode in stops) return stops.indexOf(mode)
    if (mode == 6) return stops.indexOf(2)
    // Smart and adaptive ANC do not report a manual level. Place the idle
    // thumb in the ANC range without selecting or sending a manual setting.
    if (mode == 7 || mode == 10 || mode == 5) {
        val levels = stops.filter { it in listOf(3, 8, 4, 5) }
        if (levels.isNotEmpty()) return stops.indexOf(levels[levels.size / 2])
    }
    return -1
}

@Composable internal fun Screen.NoiseCard() {
    val mode = s.effective("anc")
    val options = s.options("anc").distinct()
    val stops = noiseStops(options)
    val enabled = mode != null && s.canEdit("anc")
    val primary = colors.primary
    val muted = colors.muted
    val title = controlName("anc")
    var choose by remember(s.session, s.deviceId, enabled) { mutableStateOf(false) }
    var draft by remember(s.session, s.deviceId, mode, options, enabled) { mutableStateOf<Int?>(null) }
    val status = when {
        draft != null -> noiseName(draft!!)
        !s.online -> tr("未连接", "Disconnected")
        mode == null -> "—"
        "anc" in s.busy -> noiseName(mode) + " …"
        else -> noiseName(mode)
    }
    fun commit(target: Int) {
        if (enabled && target != mode && target in options) write("anc", target)
    }
    kit.Panel {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(enabled = enabled && options.isNotEmpty(),
                onClickLabel = tr("全部模式", "All modes")) { choose = true },
                verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(19.dp)) {
                    listOf(.25f, .55f, .85f, .55f, .25f).forEachIndexed { index, height ->
                        val x = size.width * (.1f + index * .2f)
                        val y = size.height * height / 2
                        drawLine(if (enabled) primary else muted, Offset(x, center.y - y),
                            Offset(x, center.y + y), 1.7.dp.toPx(), StrokeCap.Round)
                    }
                }
                Column(Modifier.padding(horizontal = 8.dp)) {
                    kit.Label(title, size = 16, bold = true)
                    kit.Label(status, size = 12, color = if (enabled) primary else muted, bold = true)
                }
            }
            if (7 in options) {
                val active = mode == 7 && draft == null
                val ink = if (active) {
                    if (primary.luminance() > .4f) Color.Black else Color.White
                } else primary
                Box(Modifier.heightIn(min = 42.dp).clickable(enabled && !active, role = Role.Button) { commit(7) }
                    .semantics { selected = active }, contentAlignment = Alignment.Center) {
                    Row(Modifier.clip(CircleShape).background(primary.copy(alpha = if (active) 1f else .12f))
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_dash_stars, ink, 15.dp)
                        Spacer(Modifier.width(4.dp))
                        kit.Label(noiseName(7), size = 13, color = ink, bold = true)
                    }
                }
            }
        }
        if (stops.size >= 2) {
            val index = positionFor(draft ?: mode, stops)
            key(s.session, s.deviceId, options, mode, enabled) {
                NoiseRail(stops, index, enabled, status, { draft = it }, ::commit)
            }
        }
        val tip = when {
            !s.online -> tr("连接耳机后可调节降噪", "Connect your earbuds to adjust noise control")
            !enabled -> tr("正在同步耳机设置…", "Syncing settings…")
            stops.size < 2 -> tr("点按标题查看可用模式", "Tap the title for available modes")
            mode == 7 -> tr("智能模式自动调节降噪深度，拖动或点按档位可切回手动",
                "Smart adjusts ANC automatically. Tap or drag to switch to manual.")
            mode in listOf(2, 6) && 6 in options -> tr("点按标题可切换通透模式和人声增强", "Tap the title to switch between ambient and voice boost.")
            else -> tr("拖动或点按切换档位，点按标题查看全部模式", "Tap or drag to adjust. Tap the title for all modes.")
        }
        kit.Label(tip, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 13.dp), 12, muted)
    }
    if (choose && enabled) kit.Dialog(title, null, { choose = false }) {
        Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
            options.forEach { option ->
                kit.Link(noiseName(option), if (mode == option) tr("当前模式", "Current") else null) {
                    choose = false
                    commit(option)
                }
            }
        }
    }
}

@Composable private fun NoiseRail(
    stops: List<Int>, index: Int, enabled: Boolean, status: String,
    preview: (Int?) -> Unit, commit: (Int) -> Unit,
) {
    val primary = if (enabled) colors.primary else colors.muted
    val edge = colors.text
    val title = tr("降噪档位", "Noise level")
    Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp).semantics(mergeDescendants = true) {
        contentDescription = title
        stateDescription = status
        progressBarRangeInfo = ProgressBarRangeInfo(index.coerceAtLeast(0).toFloat(),
            0f..stops.lastIndex.toFloat(), stops.size - 2)
        if (enabled) setProgress { value ->
            commit(stops[value.roundToInt().coerceIn(stops.indices)])
            true
        } else disabled()
    }.pointerInput(stops, enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val start = awaitFirstDown()
            var dragging = false
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != start.id || change.isConsumed) break
                    val delta = change.position - start.position
                    if (!dragging && abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) >= abs(delta.x)) break
                    val slot = (change.position.x * stops.size / size.width).toInt().coerceIn(stops.indices)
                    if (change.changedToUp()) {
                        change.consume()
                        commit(stops[slot])
                        break
                    }
                    if (!change.pressed) break
                    if (dragging || abs(delta.x) > viewConfiguration.touchSlop) {
                        dragging = true
                        change.consume()
                        preview(stops[slot])
                    }
                }
            } finally {
                preview(null)
            }
        }
    }) {
        Canvas(Modifier.fillMaxWidth().height(40.dp)) {
            val step = size.width / stops.size
            fun at(i: Int) = Offset((i + .5f) * step, center.y)
            val stroke = 5.dp.toPx()
            drawLine(primary.copy(alpha = .14f), at(0), at(stops.lastIndex), stroke, StrokeCap.Round)
            if (index > 0) drawLine(primary.copy(alpha = .38f), at(0), at(index), stroke, StrokeCap.Round)
            stops.indices.forEach { drawCircle(primary.copy(alpha = .38f), 1.3.dp.toPx(), at(it)) }
            if (index >= 0) {
                drawCircle(primary, 10.dp.toPx(), at(index))
                drawCircle(edge, 10.dp.toPx(), at(index), style = Stroke(1.7.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            stops.forEach { value ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    val label = when (value) {
                        2 -> tr("通透", "Ambient")
                        6 -> tr("人声", "Voice")
                        8 -> tr("中度", "Med")
                        else -> noiseName(value)
                    }
                    kit.Label(label, size = 12, color = colors.muted)
                }
            }
        }
    }
}
