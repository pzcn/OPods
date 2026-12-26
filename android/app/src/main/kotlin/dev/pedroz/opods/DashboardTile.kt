package dev.pedroz.opods

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import org.json.JSONObject

/** Catalog order also defines the layout on a device with no saved customization. */
internal fun PodsState.dashboardCards(keys: Set<String> = this.keys): List<String> = buildList {
    if (product != "06E010" && "anc" in keys) add("anc")
    if ("wear" in keys) add("wear")
    if ("game" in keys || "gaming" in keys) add("game")
    if ("dual" in keys || "peers" in keys || device.arr("peers").length() > 0) add("dual")
    if ("codec" in keys || device.str("firmware").isNotBlank()) add("codec")
    if ("eq" in keys || "bands" in keys || "curves" in keys ||
        device.arr("bands").length() > 0 || device.arr("curves").length() > 0) add("sound")
    for (key in listOf("hires", "wind", "lost", "spatial")) if (key in keys) add(key)
    if ("ring" in keys) add("finder")
    if ("fit" in keys) add("fit")
    if (device.optJSONObject("posture") != null || "posture" in keys || "postureMonitor" in keys) add("posture")
    if (keys.any { it.startsWith("gesture.") || it.startsWith("cycle") }) add("gestures")
    // These use the phone's history and player, independent of the earbud's control keys.
    if (deviceId.isNotBlank()) {
        add("listening")
        add("batteryTrend")
        add("white")
    }
}

internal fun cardTitle(key: String): String = when (key) {
    "dual" -> Page.Peers.title
    "listening" -> tr("今日听音", "Listening today")
    "batteryTrend" -> Page.PowerDay.title
    "white" -> Page.White.title
    "codec" -> tr("编码与固件", "Codec & firmware")
    "sound" -> tr("音效", "Sound")
    "finder" -> controlName("ring")
    "fit" -> tr("贴合度检测", "Fit test")
    else -> controlName(key)
}

internal fun cardIcon(id: String): Int = when (id) {
    "wear" -> R.drawable.ic_card_wear
    "game" -> R.drawable.ic_card_game
    "dual" -> R.drawable.ic_card_dual
    "listening" -> R.drawable.ic_card_listening
    "batteryTrend" -> R.drawable.ic_control_trend
    "white" -> R.drawable.ic_control_lotus
    "codec" -> R.drawable.ic_card_codec
    "sound" -> R.drawable.ic_card_sound
    "hires" -> R.drawable.ic_card_hires
    "wind" -> R.drawable.ic_tile_wind
    "lost" -> R.drawable.ic_card_lost
    "spatial" -> R.drawable.ic_tile_spatial
    "finder" -> R.drawable.ic_live_ring
    "fit" -> R.drawable.ic_card_fit
    "posture" -> R.drawable.ic_card_posture
    "gestures" -> R.drawable.ic_card_gestures
    else -> R.drawable.ic_tile_noise
}

private fun PodsState.cardStatus(id: String, key: String, active: Boolean): String? {
    if (!online) return tr("未连接", "Disconnected")
    if (key in busy && !canStop(key)) return tr("处理中…", "Updating…")
    if (!controlReady(key) && !canStop(key)) return tr("同步中…", "Syncing…")
    return when (id) {
        "codec" -> device.str("firmware").takeIf(String::isNotBlank)
            ?.let { tr("固件 $it", "Firmware $it") }
        "finder" -> when {
            ringSide == "left" -> tr("左耳响铃中", "Left ringing")
            ringSide == "right" -> tr("右耳响铃中", "Right ringing")
            active -> tr("正在响铃", "Ringing")
            else -> null
        }
        "fit" -> when {
            active -> tr("正在检测…", "Testing…")
            value("fitLeft") == null -> tr("未检测", "Not tested")
            else -> {
                fun fit(k: String) = when (value(k)) {
                    1 -> tr("良好", "Good")
                    0 -> tr("一般", "Fair")
                    6 -> tr("需要调整", "Adjust fit")
                    else -> tr("暂无结果", "No result")
                }
                tr("左", "L ") + fit("fitLeft") + tr(" · 右", " · R ") + fit("fitRight")
            }
        }
        "gestures" -> {
            val count = keys.count { it.startsWith("gesture.") }
            val left = value("cycle")
            val right = value("cycleRight")
            if (left != null && right != null && left != right) tr("左右耳独立设置", "Separate settings per ear")
            else (left ?: right)?.let { optionName("cycle", it) }?.takeIf { it.isNotBlank() }
                ?: tr("$count 项手势", "$count gestures")
        }
        "sound" -> effective("eq")?.let { optionName("eq", it) } ?: tr("选择音效", "Choose preset")
        "spatial" -> effective(key)?.let { optionName(key, it) } ?: "—"
        else -> if (options(key).isEmpty()) tr("只读", "Read only") else null
    }
}

@Composable private fun Screen.PostureCard(
    modifier: Modifier, compact: Boolean, enabled: Boolean, editPreview: Boolean,
) {
    val history = if (!editPreview) dashboardHistory("posture") else null
    val posture = s.device.obj("posture")
    val start = dashboardDayStartMillis() / 1000L
    val live = posture.optJSONArray("buckets")
    val segments = remember(history, live, start) {
        // The live bucket supersedes its stored copy. Unclassified time is excluded, as in HealthTrend.
        val now = System.currentTimeMillis() / 1000L
        val today = (history?.buckets.orEmpty() + live?.objects().orEmpty()).associateBy { it.optLong("utc") }
            .filterKeys { it in start..now }.values
        listOf("normal", "mild", "bad").map { key -> today.sumOf { it.optInt(key) } }
    }
    val total = segments.sum()
    val status = when {
        !s.online && s.saved == null -> tr("未连接", "Disconnected")
        posture.optBoolean("calibrating") -> tr("正在校准", "Calibrating")
        (posture.number("activeStep") ?: 0) > 0 -> tr("正在检测活动度", "Measuring mobility")
        posture.opt("calibrated") == false -> tr("待校准", "Not calibrated")
        s.value("postureMonitor") == 0 -> tr("监测已关闭", "Tracking off")
        total > 0 -> {
            val percentage = (100.0 * (segments[1] + segments[2]) / total).roundToInt()
            tr("今日低头 $percentage%", "Head down $percentage% today")
        }
        s.value("postureMonitor") == 1 -> tr("监测已开启", "Tracking on")
        else -> tr("今日暂无记录", "No records today")
    }
    val last = history?.mobility?.firstOrNull()?.takeIf { it.optLong("time") > 0 }?.let(::mobilityDate)
    Box(modifier, propagateMinConstraints = true) {
        CompactCard(cardIcon("posture"), cardTitle("posture"), status, s.value("postureMonitor") == 1, compact,
            onClick = if (enabled && !editPreview) ({ go(Page.Posture) }) else null,
            footer = {
                if (total > 0) {
                    val palette = healthColors()
                    val (normal, mild, severe) = segments.map(::healthDuration)
                    val detail = tr("正常 $normal，轻度低头 $mild，重度低头 $severe",
                        "Normal $normal, mild $mild, severe $severe")
                    Row(Modifier.padding(top = 8.dp).fillMaxWidth().height(5.dp).clip(CircleShape)
                        .semantics { contentDescription = detail }) {
                        segments.forEachIndexed { index, seconds ->
                            if (seconds > 0) Spacer(Modifier.weight(seconds.toFloat()).fillMaxHeight().background(palette[index]))
                        }
                    }
                }
                if (last != null) kit.Label(tr("上次检测 $last", "Last test $last"),
                    Modifier.padding(top = 6.dp), size = 11, color = colors.muted, maxLines = 2)
            },
        ) {
            if (total > 0) Column(Modifier.padding(start = 4.dp), horizontalAlignment = Alignment.End) {
                kit.Label(tr("监测时长", "Tracked"), size = 11, color = colors.muted, maxLines = 1)
                kit.Label(healthDuration(total), size = 13, bold = true, maxLines = 2)
            } else Glyph(R.drawable.ic_card_go, colors.muted, 18.dp)
        }
    }
}

@Composable internal fun Screen.DashboardTile(
    id: String, modifier: Modifier, compact: Boolean, placeholder: Boolean = false, editPreview: Boolean = false,
) {
    if (placeholder) {
        Box(modifier.graphicsLayer { alpha = .48f }, propagateMinConstraints = true) {
            CompactCard(cardIcon(id), cardTitle(id), tr("同步中…", "Syncing…"), false, compact, null) {}
        }
        return
    }
    key(s.deviceId, s.session, id) {
        when (id) {
            "listening" -> ListeningCard(modifier, compact, editPreview)
            "batteryTrend" -> BatteryTrendCard(modifier, editPreview)
            "white" -> DashboardWhiteNoise(modifier, editPreview)
            else -> EarbudTile(id, modifier, compact, editPreview)
        }
    }
}

@Composable private fun Screen.EarbudTile(id: String, modifier: Modifier, compact: Boolean, editPreview: Boolean) {
    val control = when (id) {
        "game" -> if (s.value("game") == null && (s.value("gaming") != null ||
            "gaming" in s.keys && "game" !in s.keys)) "gaming" else "game"
        "finder" -> "ring"
        "posture" -> "postureMonitor"
        "sound" -> "eq"
        else -> id
    }
    val task = id == "finder" || id == "fit"
    val enabled = s.controlReady(control) || id == "posture" && s.saved != null || task && s.canStop(control) ||
        id == "finder" && s.ringSide.isNotEmpty()
    val opacity by animateFloatAsState(if (enabled) 1f else .48f, tween(200), label = "Device readiness")
    val card = modifier.graphicsLayer { alpha = opacity }
    when (id) {
        "dual" -> MultipointCard(card)
        "posture" -> PostureCard(card, compact, enabled, editPreview)
        else -> QuickCard(card, id, control, compact, task, enabled, editPreview)
    }
}

@Composable private fun Screen.QuickCard(
    modifier: Modifier, id: String, control: String, compact: Boolean, task: Boolean, enabled: Boolean, editPreview: Boolean,
) {
    val toggle = id in listOf("wear", "game", "hires", "wind", "lost")
    val picker = id == "sound" || id == "spatial"
    val active = when {
        id == "finder" -> s.canStop(control) || s.ringSide.isNotEmpty()
        task -> s.canStop(control)
        id == "codec" -> codec(s.value("codec")) != "—"
        id == "sound" -> s.effective("eq") != null
        else -> (s.effective(control) ?: 0) > 0
    }
    val title = when (id) {
        "codec" -> if (active) codec(s.value("codec")) else tr("音频编码", "Audio codec")
        "game" -> controlName(control)
        else -> cardTitle(id)
    }
    val status = s.cardStatus(id, control, active)
    val next = if (active) 0 else 1
    val canToggle = toggle && s.value(control) != null && s.accepts(control, next)
    val choices = when (id) {
        "sound" -> (s.options("eq") + s.device.arr("curves").objects().mapNotNull { it.number("id") }).distinct()
        "spatial" -> s.options(control).distinct()
        else -> emptyList()
    }
    var showChoices by remember(choices, s.canEdit(control)) { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Int?>(null) }
    val affected = conflicts[control].orEmpty().filter { (s.effective(it) ?: 0) > 0 }
    val feedback = LocalHapticFeedback.current
    fun requestValue(target: Int) {
        if (target == s.effective(control) || !s.accepts(control, target)) return
        if (target > 0 && (task || affected.isNotEmpty())) confirm = target else {
            if (toggle) feedback.toggle(target > 0)
            write(control, target)
        }
    }
    // Grid recycling during editing must never stop a live task or send a device command.
    if (task && !editPreview) LifecycleResumeEffect(control, s.session) {
        onPauseOrDispose {
            confirm = null
            closeTask(control)
            if (id == "finder") command("stopRingSide")
        }
    }
    if (id == "finder" && !editPreview) {
        LaunchedEffect(s.canStop("ring"), s.anyWorn) {
            if (s.canStop("ring") && s.anyWorn) write("ring", 0)
        }
        LaunchedEffect(s.ringSide, s.canRingSide(s.ringSide)) {
            if (s.ringSide.isNotEmpty() && !s.canRingSide(s.ringSide)) command("stopRingSide")
        }
    }
    if (confirm != null && id == "finder") {
        FinderDialog { confirm = null }
    } else confirm?.let { target ->
        val warning = when (id) {
            "fit" -> tr("请戴好左右耳机并保持安静。", "Wear both earbuds and stay quiet.")
            else -> tr("将同时关闭 ", "This also turns off ") + affected.joinToString("、", transform = ::controlName)
        }
        kit.Dialog(title, warning, { confirm = null }) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                kit.Action(tr("取消", "Cancel"), Modifier.weight(1f)) { confirm = null }
                kit.Action(tr("确认", "Confirm"), Modifier.weight(1f), primary = true) {
                    confirm = null
                    if (s.accepts(control, target) && affected.all { s.accepts(it, 0) }) {
                        if (toggle) feedback.toggle(target > 0)
                        affected.forEach { write(it, 0) }
                        write(control, target)
                    }
                }
            }
        }
    }
    val open: (() -> Unit)? = when {
        !enabled || editPreview -> null
        picker && choices.isEmpty() -> { { go(Page.EQ) } }
        picker && s.canEdit(control) -> { { showChoices = true } }
        id == "codec" -> { { go(Page.Device) } }
        id == "gestures" -> { { go(Page.Gestures) } }
        id == "finder" && s.ringSide.isNotEmpty() -> { { command("stopRingSide") } }
        task && active -> { { write(control, 0) } }
        task && s.accepts(control, 1) -> { { requestValue(1) } }
        canToggle -> { { requestValue(next) } }
        else -> null
    }
    Box(modifier, propagateMinConstraints = true) {
        CompactCard(cardIcon(id), title, status, active, compact, open, prominent = id == "codec" && active) {
            when {
                toggle -> Box(Modifier.semantics(mergeDescendants = true) { contentDescription = title }) {
                    ControlFeedback {
                        kit.Thumb(active, canToggle) { checked -> if (canToggle && checked != active) requestValue(next) }
                    }
                }
                id == "codec" && active -> kit.Label(tr("音频编码", "Codec"), size = 12, color = colors.muted)
                task -> Glyph(if (active) R.drawable.ic_card_stop else R.drawable.ic_card_play,
                    if (active) colors.primary else colors.muted, 20.dp)
                picker -> Glyph(R.drawable.ic_card_choices, colors.muted, 18.dp)
                else -> Glyph(R.drawable.ic_card_go, colors.muted, 18.dp)
            }
        }
        // Keep the transition alive when a write makes the picker temporarily read-only.
        if (picker) {
            TileOptions(control, choices, showChoices, { showChoices = false }, ::requestValue)
        }
    }
}

private object CardMenuPosition : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ): IntOffset {
        val x = if (anchorBounds.center.x > windowSize.width / 2) anchorBounds.right - popupContentSize.width
            else anchorBounds.left
        return IntOffset(
            x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            anchorBounds.top.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}

@Composable private fun Screen.TileOptions(
    control: String, choices: List<Int>, open: Boolean, close: () -> Unit, choose: (Int) -> Unit,
) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = open
    if (!open && visible.isIdle) return
    // Freeze the displayed choices through exit, even if a reply updates the model.
    var lastMenu by remember { mutableStateOf(choices to s.effective(control)) }
    val (menuChoices, menuSelection) = if (open) {
        val current = choices to s.effective(control)
        SideEffect { lastMenu = current }
        current
    } else lastMenu
    val haptics = LocalHapticFeedback.current
    Popup(popupPositionProvider = CardMenuPosition, onDismissRequest = close, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(visibleState = visible,
            enter = fadeIn(tween(160)) + scaleIn(tween(230), initialScale = .87f),
            exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = .92f)) {
            val shape = RoundedCornerShape(20.dp)
            Column(Modifier.padding(8.dp).widthIn(min = 128.dp, max = 236.dp).width(IntrinsicSize.Max).heightIn(max = 308.dp)
                .shadow(10.dp, shape, ambientColor = Color.Black.copy(.14f), spotColor = Color.Black.copy(.16f))
                .background(colors.card, shape)
                .border(.6.dp, colors.divider, shape)
                .verticalScroll(rememberScrollState()).selectableGroup().padding(6.dp)) {
                menuChoices.forEach { value ->
                    val selected = menuSelection == value
                    val tint = if (selected) colors.primary else colors.text
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (selected) tint.copy(.10f) else Color.Transparent)
                        .selectable(selected, enabled = open, role = Role.RadioButton) {
                            close()
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                choose(value)
                            }
                        }.heightIn(min = 48.dp).padding(horizontal = 13.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        kit.Label(s.optionName(control, value), Modifier.weight(1f), 15, tint, selected, maxLines = 2)
                        if (selected) Glyph(R.drawable.ic_card_check, tint, 17.dp)
                        else Spacer(Modifier.width(17.dp))
                    }
                }
            }
        }
    }
}

// A tap inside a scroll container can deliver press and release in the same frame.
// Always play the short release animation, even when the device immediately goes busy.
@Composable internal fun Modifier.tilePress(
    click: (() -> Unit)?, label: String? = null, shape: RoundedCornerShape = RoundedCornerShape(12.dp),
    fill: Color = Color.Transparent,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val press = remember { Animatable(0f) }
    val tint = colors.text
    LaunchedEffect(source) {
        source.interactions.filterIsInstance<PressInteraction>().collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> press.animateTo(1f, tween(105))
                is PressInteraction.Release -> {
                    press.snapTo(1f)
                    press.animateTo(0f, tween(250))
                }
                is PressInteraction.Cancel -> press.animateTo(0f, tween(115))
            }
        }
    }
    val feedback = graphicsLayer { scaleX = 1f - .026f * press.value; scaleY = scaleX }
        .clip(shape).background(fill).drawBehind { drawRect(tint.copy(.075f * press.value)) }
    return if (click == null) feedback else feedback.clickable(
        interactionSource = source, indication = null, role = Role.Button,
        onClickLabel = label, onClick = click)
}

@Composable internal fun CompactCard(
    icon: Int, title: String, status: String?, active: Boolean, compact: Boolean,
    onClick: (() -> Unit)?, prominent: Boolean = false, footer: (@Composable () -> Unit)? = null,
    trailing: @Composable () -> Unit,
) {
    val tint by animateColorAsState(if (active) colors.primary else colors.muted, tween(220), label = "Card accent")
    val shape = RoundedCornerShape(20.dp)
    val scale = remember { Animatable(1f) }
    var last by remember { mutableStateOf(active) }
    LaunchedEffect(active) {
        if (last != active) {
            last = active
            scale.animateTo(if (active) 1.12f else .9f, tween(105))
            scale.animateTo(1f, spring(dampingRatio = .55f, stiffness = 380f))
        }
    }
    val lines = if (compact || NativeLanguage.english) 2 else 1
    Column(Modifier.fillMaxWidth().heightIn(min = 108.dp)
        .tilePress(onClick, shape = shape, fill = colors.card).padding(12.dp),
        verticalArrangement = if (footer != null) Arrangement.Top else Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).graphicsLayer { scaleX = scale.value; scaleY = scaleX }
                .background(tint.copy(.12f), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Glyph(icon, tint, 18.dp)
            }
            Spacer(Modifier.weight(1f))
            trailing()
        }
        Column(Modifier.padding(top = 12.dp)) {
            kit.Label(title, size = if (prominent) 20 else 15, color = colors.text, bold = true, maxLines = lines)
            AnimatedContent(status, transitionSpec = {
                (fadeIn(tween(160)) + slideInVertically { it / 2 }) togetherWith
                    (fadeOut(tween(100)) + slideOutVertically { -it / 2 })
            }, label = "Card value") { value ->
                if (value != null) kit.Label(value, Modifier.padding(top = 2.dp), 12,
                    if (prominent) colors.muted else tint, maxLines = lines)
            }
            footer?.invoke()
        }
    }
}

private fun JSONObject.peerRank(priority: Boolean) = when {
    optBoolean("connected") && optBoolean("local") -> 0
    optBoolean("connected") && optBoolean("playing") -> 1
    optBoolean("connected") -> 2
    priority -> 3
    else -> 4
}

internal fun JSONObject.peerIcon(): Int {
    val name = str("name").lowercase()
    val type = optInt("deviceType")
    return when {
        type == 1 -> R.drawable.ic_card_phone
        type == 2 -> R.drawable.ic_card_laptop
        type == 3 -> R.drawable.ic_card_tablet
        type == 4 -> R.drawable.ic_card_watch
        optBoolean("local") -> R.drawable.ic_card_phone
        Regex("mac|book|pc|win|laptop|desktop|surface|thinkpad|xps|rog|legion|电脑|笔记本").containsMatchIn(name) -> R.drawable.ic_card_laptop
        Regex("pad|tab|平板").containsMatchIn(name) -> R.drawable.ic_card_tablet
        Regex("watch|band|手表|手环").containsMatchIn(name) -> R.drawable.ic_card_watch
        Regex("tv|电视|投影").containsMatchIn(name) -> R.drawable.ic_card_tv
        Regex("phone|oneplus|oppo|realme|find|reno|ace|pixel|galaxy|xiaomi|redmi|huawei|vivo|iqoo|honor|手机").containsMatchIn(name) -> R.drawable.ic_card_phone
        else -> R.drawable.ic_card_dual
    }
}

@Composable private fun Screen.MultipointCard(modifier: Modifier) {
    val peers = s.device.arr("peers")
    val entries = (0 until peers.length()).mapNotNull { i -> peers.optJSONObject(i)?.let { i to it } }
    val count = entries.count { it.second.optBoolean("connected") }
    val off = s.value("dual") == 0
    val status = when {
        !s.online -> null
        off && entries.isEmpty() -> null
        off && count == 0 -> tr("已关闭", "Off")
        off -> tr("已关闭 · 已连接 $count 台", "Off · $count connected")
        entries.isEmpty() -> if (s.value("dual") == 1) tr("已开启", "On") else null
        count == 0 -> tr("未连接", "No devices connected")
        else -> tr("已连接 $count 台", "$count connected")
    }
    fun priority(i: Int, peer: JSONObject) = s.value("priority") == i || peer.optBoolean("priority")
    val visible = entries.sortedBy { (i, p) -> p.peerRank(priority(i, p)) }.take(3)
    val details: (() -> Unit)? = if (s.controlReady("dual")) ({ go(Page.Peers) }) else null
    kit.Panel(modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).tilePress(details),
                    verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_card_dual, if (s.online) colors.primary else colors.muted, 19.dp)
                    Column(Modifier.padding(horizontal = 8.dp)) {
                        kit.Label(Page.Peers.title, size = 16, bold = true)
                        if (status != null) kit.Label(status, size = 13, color = colors.muted, maxLines = 1)
                    }
                }
                if (s.online) kit.Label(tr("详情", "Details"),
                    Modifier.tilePress(details).padding(10.dp),
                    15, colors.primary, true)
                else kit.Label(tr("未连接", "Disconnected"), size = 12, color = colors.muted)
            }
            Spacer(Modifier.height(14.dp))
            when {
                !s.online -> Row(Modifier.fillMaxWidth()) {
                    PeerNode(Modifier.weight(1f), R.drawable.ic_card_phone, tr("手机", "Phone"))
                    PeerNode(Modifier.weight(1f), R.drawable.ic_card_laptop, tr("电脑", "Computer"))
                }
                visible.isEmpty() -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(colors.muted.copy(.14f), CircleShape),
                        contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_card_dual, colors.muted, 21.dp) }
                    kit.Label(if (off) tr("多设备连接已关闭", "Multipoint is off") else tr("暂无配对设备", "No paired devices"),
                        Modifier.weight(1f).padding(horizontal = 12.dp))
                    if (off && s.accepts("dual", 1)) kit.Label(tr("开启", "Turn on"),
                        Modifier.tilePress({ write("dual", 1) }).padding(10.dp),
                        15, colors.primary, true)
                }
                else -> {
                    Row(Modifier.fillMaxWidth()) {
                        visible.forEach { (i, peer) ->
                            val name = peer.str("name").trim().ifBlank { tr("设备", "Device") + " " + (i + 1) }
                            key(i, name) {
                                val icon = remember(name, peer.optInt("deviceType"), peer.optBoolean("local")) { peer.peerIcon() }
                                PeerNode(Modifier.weight(1f), icon, name, peer, i, priority(i, peer))
                            }
                        }
                    }
                    if (entries.size > 3) kit.Label(tr("共 ${entries.size} 台设备", "${entries.size} devices"),
                        Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp), 11, colors.muted)
                }
            }
        }
    }
}

@Composable private fun Screen.PeerNode(
    modifier: Modifier, icon: Int, name: String, peer: JSONObject? = null, index: Int = -1, priority: Boolean = false,
) {
    val local = peer?.optBoolean("local") == true
    val connected = peer?.optBoolean("connected") == true
    val playing = connected && peer.optBoolean("playing")
    val key = "peer.$index"
    val pending = key in s.busy
    val target = if (connected) 0 else 1
    val label = when {
        pending -> tr("处理中…", "Updating…")
        local && playing -> tr("本机 · 播放中", "This device · Playing")
        local -> tr("本机", "This device")
        playing -> tr("播放中", "Playing")
        connected -> tr("已连接", "Connected")
        priority -> tr("优先 · 未连接", "Preferred · Offline")
        else -> tr("未连接", "Disconnected")
    }
    val action = when {
        local -> Page.Peers.title
        connected -> tr("断开 $name", "Disconnect $name")
        else -> tr("连接 $name", "Connect $name")
    }
    val haptics = LocalHapticFeedback.current
    val tap: (() -> Unit)? = when {
        local && s.controlReady("dual") -> { { go(Page.Peers) } }
        !local && peer != null && s.accepts(key, target) -> { {
            // Peer controls use the original protocol index, even when sorted for display.
            val latest = vm.state.value.device.arr("peers").optJSONObject(index)
            if (latest != null && latest.str("name") == peer.str("name") && !latest.optBoolean("local") &&
                latest.optBoolean("connected") == connected) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                write(key, target)
            }
        } }
        else -> null
    }
    val c = colors
    val fill by animateColorAsState(when {
        playing -> c.primary
        connected -> lerp(c.card, c.primary, .14f)
        else -> lerp(c.card, c.muted, .16f)
    },
        tween(240), label = "Peer connection")
    val foreground = when {
        playing -> c.onPrimary
        connected -> c.primary
        else -> c.muted
    }
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.tilePress(tap, action, shape).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(52.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
                Glyph(icon, foreground, 24.dp)
            }
            if (playing) {
                Box(Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(24.dp)
                    .background(c.card, CircleShape), contentAlignment = Alignment.Center) {
                    if (env.optBoolean("playbackEffects", true) && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                        PlayingBars(c.primary)
                    } else Glyph(R.drawable.ic_detail_eq, c.primary, 16.dp)
                }
            }
            if (priority) {
                val description = tr("优先连接", "Preferred device")
                Box(Modifier.align(Alignment.TopEnd).offset(2.dp, (-2).dp).size(20.dp)
                    .background(c.text, CircleShape).semantics { contentDescription = description },
                    contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.ic_card_priority, c.card, 12.dp)
                }
            }
        }
        kit.Label(name, Modifier.padding(top = 7.dp), 13, if (connected) c.text else c.muted, connected, maxLines = 1)
        kit.Label(label, Modifier.padding(top = 2.dp), 11, if (connected) c.primary else c.muted, connected, maxLines = 2)
    }
}
