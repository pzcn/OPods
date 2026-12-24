package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal fun remaining(s: PodsState): String? {
    if (!s.online) return null
    val estimate = s.frame.obj("endurance")
    val active = (0..1).filter { estimate.arr("active").optBoolean(it) }
    val mins = active.map { (estimate.arr("minutes").opt(it) as? Number)?.toInt() ?: return null }.minOrNull() ?: return null
    return tr("预计可播放 $mins 分钟", "Estimated playback · $mins min")
}

@Composable internal fun Screen.Dashboard(page: Page) {
    val available = s.dashboardCards()
    val layouts = env.obj("dashboards")
    val stored = layouts.optJSONArray(s.deviceId.ifBlank { "default" })?.strings()
    val default = available.take(if ("anc" in available) 5 else 4)
    val layout = dashboardLayout(stored ?: default)
    val shown = layout.filter { it in available }
    when (page) {
        Page.Board -> {
            var order by remember(s.deviceId, s.ready) { mutableStateOf(layout) }
            val visible = order.filter { it in available }
            Hint(tr("长按拖动卡片排序，或点按移除与添加。", "Hold to reorder. Tap to add or remove."))
            val rowHeight = with(LocalDensity.current) { 63.dp.toPx() }
            if (visible.isNotEmpty()) kit.Panel {
                visible.forEach { k ->
                    key(k) {
                        var offset by remember { mutableFloatStateOf(0f) }
                        Row(Modifier.fillMaxWidth().height(63.dp).pointerInput(k, available, rowHeight) {
                            var original = order
                            detectDragGesturesAfterLongPress(
                                onDragStart = { original = order },
                                onDragCancel = { order = original; offset = 0f }, onDragEnd = { offset = 0f },
                                onDrag = { change, distance ->
                                    change.consume()
                                    offset += distance.y
                                    val current = order.filter { it in available }
                                    val i = current.indexOf(k)
                                    val target = (i + (offset / rowHeight).roundToInt()).coerceIn(current.indices)
                                    if (i != target) {
                                        order = reorderDashboard(order, available, i, target)
                                        offset -= (target - i) * rowHeight
                                    }
                                })
                        }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph(R.drawable.ic_dash_drag, colors.muted)
                            Spacer(Modifier.width(12.dp))
                            Glyph(cardIcon(k), colors.primary)
                            kit.Label(cardTitle(k), Modifier.weight(1f).padding(horizontal = 10.dp))
                            kit.Action(tr("移除", "Remove")) { order = order - k }
                        }
                    }
                }
            }
            val hidden = available - order.toSet()
            if (hidden.isNotEmpty()) {
                Section(tr("添加卡片", "Add cards"))
                kit.Panel {
                    hidden.forEach { k -> kit.Link(cardTitle(k), icon = cardIcon(k)) { order = order + k } }
                }
            }
            kit.Action(tr("保存布局", "Save layout"), Modifier.fillMaxWidth(), enabled = s.ready, primary = true) {
                command("dashboard", "deviceId" to s.deviceId, "cards" to order)
                back()
            }
            kit.Action(tr("恢复默认", "Restore defaults"), Modifier.fillMaxWidth()) { order = default }
            return
        }
        Page.Device -> {
            kit.Panel {
                kit.Info(s.name, s.product)
                kit.Info(tr("固件版本", "Firmware"), value = s.device.str("firmware", "—"))
                kit.Info(controlName("codec"), value = codec(s.value("codec")))
                if (!s.preview) kit.Info(tr("蓝牙地址", "Bluetooth address"), s.selected)
                kit.Link(Page.Model.title, enabled = s.color != null) { go(Page.Model) }
                kit.Link(Page.Unlock.title, enabled = s.ready) { go(Page.Unlock) }
            }
            val choices = s.artwork.arr("choices").objects()
            if (choices.isNotEmpty()) kit.Panel {
                choices.forEachIndexed { i, c ->
                    kit.Link(c.str("name").ifBlank { tr("配色", "Color") + " " + (i + 1) }) {
                        command("artworkSelect", "product" to s.product, "color" to s.color, "image" to c.str("image"))
                    }
                }
            }
            return
        }
        Page.Model -> { ModelViewer(); return }
        else -> Unit
    }
    if (!s.preview && s.product.isNotBlank()) LaunchedEffect(s.product, s.color) {
        command("artworkFetch", "product" to s.product, "color" to s.color)
    }
    if (s.deviceId.isBlank()) {
        kit.Panel {
            kit.Info(tr("尚未选择耳机", "Choose your earbuds"), tr("添加耳机或选择一款演示机型。", "Add earbuds or try a demo."))
            kit.Link(Page.Lobby.title) { root(Page.Lobby) }
        }
        return
    }
    val size = LocalWindowInfo.current.containerSize
    val width = with(LocalDensity.current) { size.width.toDp() }
    val compact = "anc" in shown && with(LocalDensity.current) { size.height.toDp() } < 900.dp
    EarbudOverview(compact)
    val columns = if (width < 300.dp || LocalDensity.current.fontScale > 1.45f) 1 else 2
    dashboardRows(shown, columns).forEach { ids ->
        if (ids.first() == "anc") NoiseCard()
        else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ids.forEach { id ->
                DashboardTile(id, Modifier.weight(1f).fillMaxHeight(), compact)
            }
        }
    }
    if (shown.isEmpty() && s.ready) kit.Panel { kit.Link(Page.Board.title) { go(Page.Board) } }
}

/** Wide controls break the grid at their saved position, including after reordering. */
internal fun dashboardRows(cards: List<String>, columns: Int): List<List<String>> = buildList {
    val row = mutableListOf<String>()
    fun flush() {
        if (row.isNotEmpty()) add(row.toList())
        row.clear()
    }
    for (id in cards) {
        if (id == "anc") {
            flush()
            add(listOf(id))
        } else {
            row.add(id)
            if (row.size == columns) flush()
        }
    }
    flush()
}

internal fun dashboardLayout(saved: List<String>): List<String> =
    saved.map { if (it == "peers") "dual" else it }
        .filterNot { it == "device" || it == "battery" }.distinct()

/** A partial device snapshot should never erase or move currently unsupported cards. */
internal fun reorderDashboard(order: List<String>, available: List<String>, from: Int, to: Int): List<String> {
    val visible = order.filter { it in available }.toMutableList()
    if (from !in visible.indices || to !in visible.indices) return order
    visible.add(to, visible.removeAt(from))
    val moved = visible.iterator()
    return order.map { if (it in available) moved.next() else it }
}
