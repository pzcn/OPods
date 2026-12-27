package dev.pedroz.opods

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal fun remaining(s: PodsState): String? {
    if (!s.online) return null
    val estimate = s.frame.obj("endurance")
    val active = (0..1).filter { estimate.arr("active").optBoolean(it) }
    val mins = active.map { (estimate.arr("minutes").opt(it) as? Number)?.toInt() ?: return null }.minOrNull() ?: return null
    return tr("预计可播放 $mins 分钟", "Estimated playback · $mins min")
}

private data class DashboardPlan(
    val layout: List<String>, val available: List<String>, val defaults: List<String>,
    val placeholders: List<String>, val syncing: Boolean,
)

private fun PodsState.dashboardPlan(): DashboardPlan {
    val liveCards = dashboardCards()
    // Plan the default rows once from a complete inventory. A returning headset keeps
    // its previous slots while it syncs. New devices start with the common cards.
    val syncing = online && (!ready || !device.optBoolean("initialReadsComplete", true))
    val inventory = if (syncing) dashboardCards(savedControls?.strings().orEmpty().toSet(),
        includeLive = false) else liveCards
    val available = if (syncing) dashboardIds.filter { it in inventory || it in liveCards } else liveCards
    val placeholders = inventory - liveCards.toSet()
    val layouts = env.obj("dashboards")
    val stored = layouts.optJSONArray(deviceId.ifBlank { "default" })?.strings()
    val default = defaultDashboard(inventory)
    return DashboardPlan(resolveDashboard(stored, default), available, default, placeholders, syncing)
}

@Composable internal fun Screen.DashboardEditor() {
    val plan = s.dashboardPlan()
    key(s.deviceId, s.session, s.ready, plan.syncing) {
        DashboardEditor(plan.layout, plan.available, plan.defaults, DASHBOARD_COLUMNS)
    }
}

@Composable internal fun Screen.Dashboard(scroll: ScrollState, bottom: Dp) {
    val plan = s.dashboardPlan()
    val cold = !s.ready && s.savedControls == null
    val available = dashboardOptions(plan.available, plan.layout)
    val shown = plan.layout.filter { it in available || cold && !(s.product == "06E010" && it == "anc") }
    if (!s.preview && s.product.isNotBlank()) LaunchedEffect(s.product, s.color) {
        command("artworkFetch", "product" to s.product, "color" to s.color)
    }
    DashboardFeed(scroll, bottom, overview = { EarbudOverview() }) {
        SessionBar(showStatus = false)
        DashboardDay(enabled = !s.preview && shown.any { it == "usage" || it == "posture" || it in separateHistoryCards }) {
            dashboardRows(shown, DASHBOARD_COLUMNS).forEach { ids ->
                key(ids) { DashboardRow(ids, plan.placeholders) }
            }
        }
        if (shown.isEmpty() && s.ready) kit.Panel { kit.Link(Page.Board.title) { go(Page.Board) } }
    }
}

@Composable internal fun DashboardFeed(
    scroll: ScrollState, bottom: Dp, overview: @Composable () -> Unit, cards: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
        // Use the actual viewport even on the first frame of a predictive back gesture.
        // A newly restored ScrollState has no viewportSize until after measurement.
        val viewport = constraints.maxHeight
        val insets = WindowInsets.statusBars
        val surface = colors.surface
        val gap = 12.dp
        Layout(
            modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = bottom),
            content = {
                Box(Modifier.fillMaxWidth()) { overview() }
                Column(
                    Modifier.fillMaxWidth()
                        .background(surface, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        // Cover gaps between cards as well. The parent still owns vertical drags.
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                        .padding(horizontal = 16.dp).padding(top = gap),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { cards() }
            },
        ) { items, limits ->
            val status = insets.getTop(this)
            val available = viewport - status - bottom.roundToPx()
            val childLimits = limits.copy(minHeight = 0)
            val header = items[0].measure(childLimits)
            val stack = items[1].measure(childLimits)
            // Measure before adding any space below the last row. Short lists scroll normally.
            val span = header.height - status
            val pin = span in 1 until available && stack.height - gap.roundToPx() >= available * .75f
            val height = header.height + if (pin) maxOf(stack.height, available) else stack.height
            layout(limits.maxWidth, maxOf(height, limits.minHeight)) {
                val y = scroll.value
                if (pin && y < span) {
                    // Cancel only the parent's translation. The model retains its size and pose.
                    header.placeRelativeWithLayer(0, y) {
                        val fade = ((y.toFloat() / span - .22f) / .78f).coerceIn(0f, 1f)
                        alpha = 1f - fade * fade * (3f - 2f * fade)
                    }
                } else {
                    // Move a fully covered hero out of view so its texture and mist stop updating.
                    header.placeRelative(0, if (pin) -status else 0)
                }
                stack.placeRelative(0, header.height)
            }
        }
        // Keep cards passing behind the system clock legible up to the status bar edge.
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(insets).drawWithCache {
            val end = size.height + 12.dp.toPx()
            val shade = Brush.verticalGradient(
                0f to surface, size.height / end to surface.copy(alpha = .92f),
                1f to surface.copy(alpha = 0f), endY = end,
            )
            onDrawBehind {
                if (size.height > 0f && scroll.value > 0) {
                    drawRect(shade, size = Size(size.width, end), alpha = (scroll.value / size.height).coerceAtMost(1f))
                }
            }
        })
    }
}

@Composable internal fun Screen.EarbudInfo() {
    val art = s.artwork
    kit.Panel {
        kit.Info(tr("型号", "Model"), value = s.name.removePrefix("OPPO "), icon = R.drawable.ic_control_phones)
        kit.Divider(66)
        kit.Info(tr("产品 ID", "Product ID"), value = s.product.ifBlank { "—" }, icon = R.drawable.ic_card_chip)
        s.color?.let { id ->
            kit.Divider(66)
            kit.Info(
                tr("耳机配色", "Earbud color"),
                value = art.str("colorName").ifBlank { tr("配色编号 $id", "Color $id") },
                icon = R.drawable.ic_dash_theme,
            )
        }
        kit.Divider(66)
        kit.Info(
            tr("固件版本", "Firmware"),
            value = s.device.str("firmware").ifBlank { tr("未上报", "Not reported") },
            icon = R.drawable.ic_dash_info,
        )
        kit.Divider(66)
        kit.Info(tr("音频编码", "Audio codec"), value = currentCodecLabel(), icon = R.drawable.ic_card_codec)
        if (!s.preview && s.selected.isNotBlank()) {
            kit.Divider(66)
            kit.Info(tr("蓝牙地址", "Bluetooth address"), summary = s.selected, icon = R.drawable.ic_dash_bluetooth)
        }
    }
    EarbudDetails()
    val choices = art.arr("choices").objects()
    if (choices.isNotEmpty()) {
        Section(tr("选择耳机配色", "Choose earbud color"))
        kit.Panel {
            choices.forEachIndexed { i, choice ->
                if (i > 0) kit.Divider(66)
                val image = choice.str("image")
                val selected = image.isNotBlank() && image == art.str("selectedImage")
                kit.Radio(
                    title = choice.str("name").ifBlank { tr("配色", "Color") + " " + (i + 1) },
                    selected = selected,
                    enabled = image.isNotBlank() && s.color != null,
                    icon = R.drawable.ic_dash_theme,
                ) {
                    command("artworkSelect", "product" to s.product, "color" to s.color, "image" to image)
                }
            }
        }
    }
    Section(tr("进阶配置", "Advanced"))
    kit.Panel {
        val saved = s.saved
        val address = saved?.str("address").orEmpty()
        if (env.optBoolean("companionSupported") && saved != null && address.isNotBlank()) {
            key(address) { CompanionAccess(address, saved.optBoolean("companion")) }
            kit.Divider(66)
        }
        val count = s.device.obj("discovery").arr("enabled").length()
        val status = when {
            !s.online -> tr("需连接耳机", "Connect earbuds")
            s.syncingControls -> tr("正在同步…", "Syncing…")
            !s.ready -> tr("暂不支持", "Unavailable")
            count > 0 -> tr("已启用 $count 项", "$count enabled")
            else -> tr("默认", "Default")
        }
        kit.Link(Page.Unlock.title, status, enabled = s.ready, icon = R.drawable.ic_dash_sliders) { go(Page.Unlock) }
    }
}

@Composable private fun Screen.CompanionAccess(address: String, associated: Boolean) {
    val allowed = env.optBoolean("allowed")
    val bluetooth = env.optBoolean("enabled")
    val autoConnect = env.optBoolean("autoConnect", true)
    val granted = allowed && associated && autoConnect
    val summary = when {
        !allowed -> tr("请先允许 OPods 访问附近设备", "Allow access to nearby devices first")
        associated && !autoConnect -> tr("已授权 · 自动连接已关闭", "Access granted · Auto-connect is off")
        associated -> tr("已授权，耳机连接时可唤醒 OPods", "Access granted. These earbuds can wake OPods when they connect")
        !bluetooth -> tr("请先打开蓝牙，再授权后台伴随", "Turn on Bluetooth to grant companion access")
        autoConnect -> tr("耳机连接时，允许系统唤醒 OPods", "Let these earbuds wake OPods when they connect")
        else -> tr("授权后需开启自动连接，才能在后台同步", "After granting access, turn on auto-connect to sync in the background")
    }
    // Only animate labels and the trailing glyph. The entire row always acts on current system state.
    val action = if (granted) Modifier else Modifier.clickable(role = Role.Button) {
        when {
            !allowed -> command("authorize")
            associated -> go(Page.Connect)
            !bluetooth -> system("bluetooth")
            else -> command("companionAssociate", "address" to address)
        }
    }
    Row(
        Modifier.fillMaxWidth().then(action).heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        DetailIcon(R.drawable.ic_dash_devices)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            kit.Label(tr("后台伴随", "Companion access"), size = if (kit === MiuixKit) 16 else 15)
            AnimatedContent(
                targetState = summary,
                transitionSpec = { fadeIn(tween(150, 65)) togetherWith fadeOut(tween(85)) },
                label = "Companion status",
            ) { text -> kit.Label(text, size = 13, color = colors.muted) }
        }
        AnimatedContent(
            targetState = granted, contentAlignment = Alignment.Center,
            transitionSpec = {
                (fadeIn(tween(150, 50)) + scaleIn(tween(190), initialScale = .72f)) togetherWith fadeOut(tween(90))
            },
            label = "Companion access",
        ) { checked ->
            if (checked) Glyph(R.drawable.ic_card_check, colors.primary, 18.dp)
            else Glyph(R.drawable.ic_card_go, colors.muted, 16.dp)
        }
    }
}

// Width is a property of the card, independent of its neighbours and of the editor section.
private const val DASHBOARD_COLUMNS = 2
internal val wideDashboardCards = listOf("anc", "dual", "usage")
private val commonCards = listOf("codec", "white")
private val separateHistoryCards = listOf("listening", "batteryTrend")
private val extraCards = listOf("posture", "spatial", "game", "hires", "sound", "wind", "finder")
internal val dashboardIds = wideDashboardCards + commonCards + extraCards

internal fun defaultDashboard(available: List<String>): List<String> {
    val extra = extraCards.filter(available::contains)
    val rows = minOf(3, extra.size / DASHBOARD_COLUMNS)
    return wideDashboardCards.filter(available::contains) + commonCards.filter(available::contains) +
        extra.take(rows * DASHBOARD_COLUMNS)
}

@Composable private fun Screen.DashboardRow(ids: List<String>, placeholders: List<String>) {
    if (ids.first() in wideDashboardCards) {
        val id = ids.first()
        if (id == "anc" && id !in placeholders) NoiseCard()
        else DashboardTile(id, Modifier.fillMaxWidth(), false, id in placeholders)
    } else {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ids.forEach { id -> DashboardTile(id, Modifier.weight(1f).fillMaxHeight(), true, id in placeholders) }
            if (ids.size == 1) Spacer(Modifier.weight(1f))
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
        if (id in wideDashboardCards) {
            flush()
            add(listOf(id))
        } else {
            row.add(id)
            if (row.size == columns) flush()
        }
    }
    flush()
}

// Existing layouts may have just one history tile, or place the two in different rows.
// Offer one representation at a time, including while resetting or hiding cards in the editor.
internal fun dashboardOptions(available: List<String>, order: List<String>): List<String> {
    if ("usage" !in available || order.none { it in separateHistoryCards }) return available
    return available.flatMap { if (it == "usage") separateHistoryCards else listOf(it) }
}

internal fun dashboardLayout(saved: List<String>): List<String> {
    val allowed = if ("usage" in saved) dashboardIds else dashboardIds + separateHistoryCards
    return saved.map { if (it == "peers") "dual" else it }.filter { it in allowed }.distinct()
}

internal fun resolveDashboard(saved: List<String>?, defaults: List<String>): List<String> {
    // An empty saved list deliberately hides every card. An obsolete layout should recover.
    if (saved == null) return defaults
    val retained = dashboardLayout(saved)
    return if (saved.isNotEmpty() && retained.isEmpty()) defaults else retained
}

/** A partial device snapshot should never erase or move currently unsupported cards. */
internal fun reorderDashboard(order: List<String>, available: List<String>, from: Int, to: Int): List<String> {
    val visible = order.filter { it in available }.toMutableList()
    if (from !in visible.indices || to !in visible.indices) return order
    visible.add(to, visible.removeAt(from))
    val moved = visible.iterator()
    return order.map { if (it in available) moved.next() else it }
}
