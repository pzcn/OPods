package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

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
    val cold = !s.ready && s.saved?.has("controlKeys") != true
    val default = if (cold) {
        val common = listOf("hires", "game", "codec")
        if (s.product == "06E010") listOf("dual") + common + "wear"
        else listOf("anc", "dual", "spatial") + common
    } else defaultDashboard(available)
    val layout = dashboardLayout(stored ?: default)
    val shown = layout.filter { it in available || cold && it in dashboardPriority && !(s.product == "06E010" && it == "anc") }
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val columns = if (width < 300.dp || LocalDensity.current.fontScale > 1.45f) 1 else 2
    when (page) {
        Page.Board -> {
            DashboardEditor(layout, available, default, columns)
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
    Column(Modifier.fillMaxWidth()) {
        EarbudOverview()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SessionBar(showStatus = false)
            dashboardRows(shown, columns).forEach { ids ->
                key(ids) { DashboardRow(ids) }
            }
            if (shown.isEmpty() && s.ready) kit.Panel { kit.Link(Page.Board.title) { go(Page.Board) } }
        }
    }
}

private val wideCards = listOf("anc", "dual")
private val priority = listOf("spatial", "hires", "game", "codec", "wear", "posture", "gestures", "lost", "wind", "finder", "fit")
private val dashboardPriority = wideCards + priority + "sound"

internal fun defaultDashboard(available: List<String>): List<String> {
    val small = priority.filter(available::contains)
    val count = when {
        small.size >= 4 -> 4
        small.size >= 2 -> 2
        else -> small.size
    }
    return wideCards.filter(available::contains) + small.take(count)
}

@Composable private fun Screen.DashboardRow(ids: List<String>) {
    if (ids.size == 1) {
        if (ids.first() == "anc") NoiseCard() else DashboardTile(ids.first(), Modifier.fillMaxWidth(), false)
    } else {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ids.forEach { id -> DashboardTile(id, Modifier.weight(1f).fillMaxHeight(), true) }
        }
    }
}

/** Wide controls break the grid at their saved position, including after reordering. */
internal fun dashboardRows(cards: List<String>, columns: Int): List<List<String>> = buildList {
    val row = mutableListOf<String>()
    fun flush() {
        if (row.isNotEmpty()) add(row.toList())
        row.clear()
    }
    for (id in cards) {
        if (id in wideCards) {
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
        .filter { it in dashboardPriority }.distinct()

/** A partial device snapshot should never erase or move currently unsupported cards. */
internal fun reorderDashboard(order: List<String>, available: List<String>, from: Int, to: Int): List<String> {
    val visible = order.filter { it in available }.toMutableList()
    if (from !in visible.indices || to !in visible.indices) return order
    visible.add(to, visible.removeAt(from))
    val moved = visible.iterator()
    return order.map { if (it in available) moved.next() else it }
}
