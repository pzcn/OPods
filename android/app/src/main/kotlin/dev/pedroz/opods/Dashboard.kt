package dev.pedroz.opods

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal fun remaining(s: PodsState): String? {
    if (!s.online) return null
    val estimate = s.frame.obj("endurance")
    val active = (0..1).filter { estimate.arr("active").optBoolean(it) }
    val mins = active.map { (estimate.arr("minutes").opt(it) as? Number)?.toInt() ?: return null }.minOrNull() ?: return null
    return tr("预计可播放 $mins 分钟", "Estimated playback · $mins min")
}

@Composable internal fun Screen.Dashboard(page: Page) {
    val liveCards = s.dashboardCards()
    // The controller becomes usable before gestures and other optional reads finish.
    // Preserve cached slots only for this device and only for display, never for writes.
    val available = if (page == Page.Home && s.ready && !s.device.optBoolean("initialReadsComplete", true) &&
        s.savedControls != null) {
        s.dashboardCards(s.keys + s.savedControls.strings())
    } else liveCards
    val placeholders = available - liveCards.toSet()
    val layouts = env.obj("dashboards")
    val stored = layouts.optJSONArray(s.deviceId.ifBlank { "default" })?.strings()
    val cold = !s.ready && s.savedControls == null
    val default = if (cold) {
        val common = listOf("hires", "game", "codec")
        if (s.product == "06E010") listOf("dual") + common + "wear"
        else listOf("anc", "dual", "spatial") + common
    } else defaultDashboard(available)
    val layout = dashboardLayout(stored ?: default)
    val shown = layout.filter { it in available || cold && !(s.product == "06E010" && it == "anc") }
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val columns = if (width < 300.dp || LocalDensity.current.fontScale > 1.45f) 1 else 2
    when (page) {
        Page.Board -> {
            key(s.deviceId, s.session, s.ready) {
                DashboardEditor(layout, available, default, columns)
            }
            return
        }
        Page.Device -> { EarbudInfo(); return }
        else -> Unit
    }
    if (!s.preview && s.product.isNotBlank()) LaunchedEffect(s.product, s.color) {
        command("artworkFetch", "product" to s.product, "color" to s.color)
    }
    if (s.deviceId.isBlank()) {
        Lobby()
        return
    }
    Column(Modifier.fillMaxWidth()) {
        EarbudOverview()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SessionBar(showStatus = false)
            DashboardDay(enabled = !s.preview && shown.any { it == "listening" || it == "posture" || it == "batteryTrend" }) {
                dashboardRows(shown, columns).forEach { ids ->
                    key(ids) { DashboardRow(ids, placeholders, columns) }
                }
            }
            if (shown.isEmpty() && s.ready) kit.Panel { kit.Link(Page.Board.title) { go(Page.Board) } }
        }
    }
}

@Composable private fun Screen.EarbudInfo() {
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
        kit.Info(tr("音频编码", "Audio codec"), value = codec(s.value("codec")), icon = R.drawable.ic_card_codec)
        if (!s.preview && s.selected.isNotBlank()) {
            kit.Divider(66)
            kit.Info(tr("蓝牙地址", "Bluetooth address"), summary = s.selected, icon = R.drawable.ic_dash_bluetooth)
        }
    }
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

private val defaultWideCards = listOf("anc", "dual")
private val wideCards = defaultWideCards + "white"
private val priority = listOf("spatial", "hires", "game", "codec", "wear", "posture", "gestures", "lost", "wind", "finder", "fit")
private val dashboardIds = wideCards + priority + listOf("sound", "listening", "batteryTrend")

internal fun defaultDashboard(available: List<String>): List<String> {
    val small = priority.filter(available::contains)
    val count = when {
        small.size >= 4 -> 4
        small.size >= 2 -> 2
        else -> small.size
    }
    return defaultWideCards.filter(available::contains) + small.take(count)
}

// Keep the small battery chart in one grid cell even when it is the last card.
internal fun dashboardRowIsWide(ids: List<String>, columns: Int) =
    ids.size == 1 && (columns == 1 || ids.first() != "batteryTrend")

@Composable private fun Screen.DashboardRow(ids: List<String>, placeholders: List<String>, columns: Int) {
    if (dashboardRowIsWide(ids, columns)) {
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
        .filter { it in dashboardIds }.distinct()

/** A partial device snapshot should never erase or move currently unsupported cards. */
internal fun reorderDashboard(order: List<String>, available: List<String>, from: Int, to: Int): List<String> {
    val visible = order.filter { it in available }.toMutableList()
    if (from !in visible.indices || to !in visible.indices) return order
    visible.add(to, visible.removeAt(from))
    val moved = visible.iterator()
    return order.map { if (it in available) moved.next() else it }
}
