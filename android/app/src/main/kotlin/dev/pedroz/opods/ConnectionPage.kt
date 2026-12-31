package dev.pedroz.opods

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

@Composable internal fun Screen.ConnectionPage(page: Page) {
    when (page) {
        Page.Lobby -> Lobby()
        Page.Connect -> ConnectionSettings()
        Page.Welcome -> Welcome()
        else -> Unit
    }
}

@Composable private fun Screen.ConnectionSettings() {
    Section(tr("连接行为", "Connection"))
    kit.Panel {
        kit.Toggle(
            tr("自动连接", "Auto-connect"),
            env.optBoolean("autoConnect"),
            icon = R.drawable.ic_dash_bluetooth,
        ) { command("companionSync", "autoConnect" to it) }
        kit.Divider(66)
        kit.Toggle(
            tr("系统蓝牙电量补充", "Supplement battery readings"),
            env.optBoolean("fast"),
            icon = R.drawable.ic_dash_power,
        ) { command("fastPair", "value" to it) }
    }
    Section(tr("权限与后台保活", "Permissions & background"))
    kit.Panel {
        PermissionLinks(includeAudio = true)
        kit.Divider(66)
        BluetoothLink()
        kit.Divider(66)
        kit.Link(tr("电池优化设置", "Battery optimization"), icon = R.drawable.ic_dash_power) {
            system("battery")
        }
        kit.Divider(66)
        kit.Link(tr("应用权限详情", "App permissions"), icon = R.drawable.ic_dash_settings) { system("app") }
    }
}

@Composable private fun Screen.PermissionLinks(includeAudio: Boolean = false) {
    val allowed = env.optBoolean("allowed")
    val notices = env.optBoolean("notices")
    val audioAllowed = env.optBoolean("audioAllowed")
    kit.Link(
        tr("附近设备权限", "Nearby devices"),
        if (allowed) tr("已允许", "Allowed") else tr("未授权", "Not allowed"),
        icon = R.drawable.ic_dash_devices,
    ) { command("authorize") }
    kit.Divider(66)
    kit.Link(
        tr("通知权限", "Notifications"),
        if (notices) tr("已允许", "Allowed") else tr("未开启", "Off"),
        icon = R.drawable.ic_dash_bell,
    ) {
        if (!notices && env.optInt("api") >= 33) command("authorizeNotifications") else system("channel")
    }
    if (includeAudio) {
        kit.Divider(66)
        kit.Link(
            tr("录音权限", "Microphone"),
            if (audioAllowed) tr("已允许", "Allowed") else tr("未授权", "Not allowed"),
            icon = R.drawable.ic_card_sound,
        ) {
            if (audioAllowed) system("app") else request("requestMusicAccess") { granted ->
                if (granted == false) message(tr("录音权限未授予，可在应用权限详情中开启",
                    "Microphone access denied. You can enable it in App permissions."))
            }
        }
    }
}

@Composable private fun Screen.BluetoothLink() {
    val radio = env.optBoolean("enabled")
    kit.Link(
        tr("系统蓝牙设置", "Bluetooth settings"),
        if (radio) tr("已开启", "On") else tr("未开启", "Off"),
        icon = R.drawable.ic_dash_bluetooth,
    ) { system("bluetooth") }
}

internal fun PodsState.lobbyThumbnail(item: JSONObject): String {
    val art = env.obj("artwork").obj(ArtworkResolver.cacheKey(item.str("product"), item.number("color")))
    return art.str("modelPath").ifBlank { art.str("path") }
}

@Composable internal fun Screen.Lobby(
    scroll: ScrollState? = null,
    top: Dp = 0.dp,
    bottom: Dp = 0.dp,
    hasDock: Boolean = false,
) {
    val saved = env.arr("savedDevices").objects()
    val connected = env.arr("connectedAddresses").strings()
    // The picker can receive a new selection before the live session switches.
    val inUse = if (s.phase == "connected" && s.session != 0L && s.address.isNotBlank()) {
        saved.firstOrNull { it.str("address").equals(s.address, true) }
    } else null
    val allowed = env.optBoolean("allowed")
    var removing by remember(saved.map { it.str("address") }.toSet()) { mutableStateOf<String?>(null) }
    var pairing by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable(saved.isEmpty()) { mutableStateOf(false) }
    val edit = remember { Animatable(if (editing) 1f else 0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(editing) {
        if (editing) edit.animateTo(1f, tween(270, easing = EaseOutCubic))
        else edit.animateTo(0f, tween((220 * edit.value).roundToInt().coerceAtLeast(95), easing = EaseOutCubic))
    }
    PredictiveBackHandler(enabled = editing && removing == null && !readOnly && !LocalPageLeaving.current) { events ->
        val start = edit.value
        val animate = android.animation.ValueAnimator.areAnimatorsEnabled()
        try {
            events.collect { event ->
                if (animate && editing) edit.snapTo(start * (1f - .8f * event.progress.coerceIn(0f, 1f)))
            }
            if (removing == null) editing = false
        } catch (_: CancellationException) {
            if (editing) scope.launch { edit.animateTo(1f, tween(160, easing = EaseOutCubic)) }
        }
    }
    val list: @Composable () -> Unit = {
        LobbyHeader(saved.isNotEmpty(), editing) {
            pairing = false
            editing = !editing
        }
        if (saved.isEmpty()) {
            EmptyLobby()
        } else {
            kit.Label(tr("我的耳机", "My earbuds"), Modifier.padding(start = 4.dp, top = 4.dp), 19, colors.text, bold = true)
            SavedEarbuds(saved, connected, inUse, editing, edit.value) { removing = it }
        }
    }
    val actions: @Composable () -> Unit = {
        LobbyPairing(saved, pairing, editing, edit.value, showBluetooth = scroll != null && saved.isEmpty()) {
            pairing = !pairing
            if (pairing) command(if (allowed) "status" else "authorize")
        }
    }
    val layout = LocalPodsLayout.current
    if (scroll == null || !(layout.split || layout.tabletop)) {
        list()
        actions()
    } else {
        val current = inUse ?: s.saved ?: saved.firstOrNull { device ->
            connected.any { it.equals(device.str("address"), true) }
        } ?: saved.firstOrNull()
        val dockSpace = if (hasDock) 84.dp else 0.dp
        IntroPanels(leading = {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxSize().padding(top = top).verticalScroll(scroll)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = if (layout.tabletop) 12.dp else bottom + dockSpace),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) { list() }
        }) {
            val insetTop = if (layout.tabletop) 12.dp else top
            val insetBottom = if (layout.tabletop) bottom + dockSpace else bottom
            val previewSize = minOf(maxWidth * .65f, (maxHeight - insetTop - insetBottom) * .48f)
                .coerceIn(112.dp, 248.dp)
            Column(
                Modifier.align(Alignment.Center).widthIn(max = 520.dp).fillMaxWidth()
                    .padding(top = insetTop, bottom = insetBottom)
                    .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (current != null && !pairing) {
                    SavedEarbud(
                        current, connected, edit.value, live = current === inUse,
                        canOpen = !editing && edit.value == 0f, previewSize = previewSize,
                    )
                }
                actions()
            }
        }
    }
    saved.firstOrNull { it.str("address") == removing }?.let { item ->
        Confirm(
            tr("移除耳机？", "Remove earbuds?"),
            item.str("name") + "\n" + item.str("address") + "\n\n" +
                tr("这副耳机的本地记录和档案也会被删除。", "This also deletes local history and profiles for these earbuds."),
            { removing = null },
            destructiveLabel = tr("移除", "Remove"),
        ) { command("removeDevice", "address" to item.str("address")) }
    }
}

@Composable private fun Screen.LobbyHeader(canEdit: Boolean, editing: Boolean, toggleEdit: () -> Unit) {
    val headerBackdrop = if (LocalGlassMode.current != GlassMode.Off && glassAvailable) {
        rememberLayerBackdrop(backgroundColor = colors.surface)
    } else null
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        val bgMod = if (headerBackdrop != null) Modifier.matchParentSize().layerBackdrop(headerBackdrop) else Modifier.matchParentSize()
        Box(bgMod.background(colors.surface))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(
                painterResource(R.drawable.ic_opods),
                contentDescription = null,
                modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
            )
            kit.Label("OPods", Modifier.weight(1f), size = 24, bold = true)
            HeaderIcon(R.drawable.ic_dash_settings, Page.Settings.title, headerBackdrop) { go(Page.Settings) }
            if (canEdit) {
                HeaderIcon(
                    if (editing) R.drawable.ic_card_check else R.drawable.ic_dash_edit,
                    if (editing) tr("完成编辑", "Done editing") else tr("编辑耳机列表", "Edit earbuds"),
                    headerBackdrop,
                ) { toggleEdit() }
            }
        }
    }
}

@Composable private fun EmptyLobby() {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(88.dp).background(colors.primarySoft, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_control_phones, colors.primary, 42.dp)
        }
        Spacer(Modifier.height(22.dp))
        kit.Label(tr("添加你的第一副耳机", "Add your first earbuds"), size = 21, bold = true)
        kit.Label(
            tr("从系统蓝牙已配对的设备中选择", "Choose a device paired in Bluetooth settings"),
            Modifier.padding(top = 8.dp),
            14,
            colors.muted,
        )
    }
}

@Composable private fun Screen.LobbyPairing(
    saved: List<JSONObject>, pairing: Boolean, editing: Boolean, progress: Float,
    showBluetooth: Boolean, toggle: () -> Unit,
) {
    val allowed = env.optBoolean("allowed")
    val radio = env.optBoolean("enabled")
    if (progress < 1f) {
        val canAdd = !editing && progress == 0f
        val add = Modifier.fillMaxWidth().padding(vertical = 8.dp).graphicsLayer {
            alpha = 1f - progress
            scaleX = 1f - .08f * progress
            scaleY = scaleX
        }
        Box(if (canAdd) add else add.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            Row(
                Modifier.clip(CircleShape).background(colors.primary)
                    .clickable(enabled = canAdd, role = Role.Button, onClick = toggle)
                    .heightIn(min = 48.dp).padding(horizontal = 22.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(if (pairing) R.drawable.ic_dash_close else R.drawable.ic_detail_add, colors.onPrimary, 18.dp)
                kit.Label(
                    if (pairing) tr("收起列表", "Close list") else tr("添加耳机", "Add earbuds"),
                    Modifier.padding(start = 8.dp),
                    15,
                    colors.onPrimary,
                    true,
                )
            }
        }
    }
    AnimatedVisibility(
        visible = !editing && (pairing || !radio || !allowed || showBluetooth),
        enter = fadeIn(tween(180)) + expandVertically(tween(220, easing = EaseOutCubic), expandFrom = Alignment.Top),
        exit = fadeOut(tween(140)) + shrinkVertically(tween(180, easing = EaseInCubic), shrinkTowards = Alignment.Top),
    ) {
        kit.Panel {
            if (pairing && radio && allowed) {
                val available = env.arr("devices").objects().filter { item -> saved.none { it.str("address") == item.str("address") } }
                if (available.isEmpty()) Hint(tr("没有其他已配对的耳机", "No other paired earbuds"))
                available.sortedByDescending { it.optBoolean("suggested") }.forEachIndexed { idx, d ->
                    if (idx > 0) kit.Divider(66)
                    kit.Link(d.str("name"), d.str("address"), icon = R.drawable.ic_control_phones) {
                        command("addDevice", "address" to d.str("address"), "name" to d.str("name"))
                        root(Page.Home)
                    }
                }
            }
            if (!allowed) kit.Link(tr("允许访问附近的设备", "Allow nearby devices"), icon = R.drawable.ic_dash_devices) { command("authorize") }
            BluetoothLink()
        }
    }
}

// Drive both pieces of the row from the same fraction. Independent child transitions
// can retain their last measured height after a partially reversed seek.
private fun Modifier.editExpansion(progress: Float) = clipToBounds().layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    layout(child.width, (child.height * progress).roundToInt()) { child.placeRelative(0, 0) }
}.alpha(progress)

// Keep a single shared image per address, even when editing is reversed halfway through.
@Composable private fun Screen.SavedEarbuds(
    saved: List<JSONObject>, connected: List<String>, inUse: JSONObject?, editing: Boolean, progress: Float,
    remove: (String) -> Unit,
) {
    val radius = kit.panelRadius
    val settled = progress == if (editing) 1f else 0f
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp * progress)) {
        saved.forEachIndexed { index, item ->
            val address = item.str("address")
            key(address) {
                val top = if (index == 0) radius else radius * progress
                val bottom = if (index == saved.lastIndex) radius else radius * progress
                val live = item === inUse
                val shape = RoundedCornerShape(top, top, bottom, bottom)
                val outline = if (live) Modifier.border(1.dp, colors.primary.copy(alpha = .42f), shape) else Modifier
                kit.Panel(modifier = outline, shape = shape) {
                    if (index > 0 && progress < 1f) Box(Modifier.alpha(1f - progress)) { kit.Divider(100) }
                    SavedEarbud(item, connected, progress, live, canOpen = !editing && settled)
                    if (progress > 0f) {
                        val interactive = editing && settled
                        val actions = Modifier.editExpansion(progress)
                        Column(if (interactive) actions else actions.clearAndSetSemantics {}) {
                            kit.Divider()
                            EarbudActions(item, env.optBoolean("allowed"), interactive) { remove(address) }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Screen.SavedEarbud(
    item: JSONObject, connected: List<String>, progress: Float, live: Boolean, canOpen: Boolean, previewSize: Dp? = null,
) {
    val addr = item.str("address")
    val linked = connected.any { it.equals(addr, true) }
    val needsPairing = !live && !linked && !item.optBoolean("paired", true)
    val summary = when {
        live -> tr("使用中", "In use")
        linked -> tr("蓝牙已连接", "Bluetooth connected")
        needsPairing -> tr("需在系统蓝牙配对", "Pair in Bluetooth settings")
        else -> tr("未连接", "Disconnected")
    }
    val path = s.lobbyThumbnail(item)
    val open = if (!canOpen) Modifier else Modifier.clickable(role = Role.Button) {
        if (needsPairing) {
            system("bluetooth")
        } else {
            if (!live || !s.online) command("selectDevice", "address" to addr)
            root(Page.Home)
        }
    }
    val tint = if (live || linked) colors.primary else colors.muted
    if (previewSize != null) {
        // Only the list thumbnail is a shared element when entering the dashboard.
        Column(
            Modifier.clip(RoundedCornerShape(kit.panelRadius)).then(open).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(previewSize).background(colors.primarySoft.copy(alpha = .46f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                key(addr, path) { ProductImage(null, item.str("product"), path, bundled = false, scaleIcon = true) }
            }
            kit.Label(item.str("name"), Modifier.padding(top = 16.dp), size = 22, bold = true)
            kit.Label(summary, Modifier.padding(top = 4.dp), size = 14, color = tint)
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().then(open).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(lerp(72.dp, 60.dp, progress)).earbudHero(addr.lowercase()), contentAlignment = Alignment.Center) {
            key(path) { ProductImage(null, item.str("product"), path, bundled = false, scaleIcon = true) }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp * (1f - progress))) {
            kit.Label(item.str("name").removePrefix("OPPO "), size = 17, bold = true)
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(tint, CircleShape))
                kit.Label(summary, Modifier.padding(start = 6.dp), 13, tint)
            }
            if (progress > 0f) kit.Label(addr, Modifier.editExpansion(progress).padding(top = 2.dp), 12, colors.muted)
        }
        if (progress < 1f) Box(Modifier.width(16.dp * (1f - progress)).alpha(1f - progress)) {
            Glyph(R.drawable.ic_card_go, colors.muted, 16.dp)
        }
    }
}

@Composable private fun Screen.EarbudActions(item: JSONObject, allowed: Boolean, interactive: Boolean, remove: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val iconOnly = env.optBoolean("companionSupported") && maxWidth < 270.dp * LocalDensity.current.fontScale
        EarbudActionRow(item, allowed, iconOnly, interactive, remove)
    }
}

@Composable private fun Screen.EarbudActionRow(
    item: JSONObject, allowed: Boolean, iconOnly: Boolean, interactive: Boolean, remove: () -> Unit,
) {
    val name = item.str("name")
    val addr = item.str("address")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
    ) {
        if (env.optBoolean("companionSupported")) {
            val needsPairing = !item.optBoolean("paired", true)
            val authorized = !needsPairing && item.optBoolean("companion")
            val label = when {
                needsPairing -> tr("前往配对", "Pair earbuds")
                authorized -> tr("已授权后台", "Background allowed")
                !allowed -> tr("允许附近设备", "Allow nearby devices")
                else -> tr("后台授权", "Allow background")
            }
            val grant = if (authorized) Modifier else Modifier.clip(RoundedCornerShape(14.dp))
                .clickable(enabled = interactive, role = Role.Button, onClickLabel = "$label · $name") {
                    when {
                        needsPairing -> system("bluetooth")
                        allowed -> command("companionAssociate", "address" to addr)
                        else -> command("authorize")
                    }
                }
            Row(
                Modifier.weight(1f).then(grant).heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Glyph(if (authorized) R.drawable.ic_card_check else R.drawable.ic_dash_bluetooth, colors.primary, 18.dp)
                kit.Label(label, size = 14, color = if (authorized) colors.muted else colors.primary, bold = !authorized)
            }
        }
        val label = tr("移除", "Remove")
        Row(
            Modifier.clip(RoundedCornerShape(14.dp))
                .clickable(enabled = interactive, role = Role.Button, onClick = remove)
                .semantics { contentDescription = "$label $name" }
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Glyph(R.drawable.ic_detail_delete, colors.error, if (iconOnly) 21.dp else 18.dp)
            if (!iconOnly) kit.Label(label, size = 14, color = colors.error, bold = true)
        }
    }
}
