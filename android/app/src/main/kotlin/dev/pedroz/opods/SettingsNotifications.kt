package dev.pedroz.opods

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.json.JSONObject

private enum class LiveGlyphKind { Buds, Box, Right, Alert, Charging, Ring }
private enum class DemoScene { Daily, Right, Battery, Game, Charging, Low, Ring, Phone }

private data class LiveDemoScene(
    val label: String,
    val chipText: String?,
    val glyph: LiveGlyphKind,
    val scene: DemoScene,
)

private data class LiveEventItem(val key: String, val title: String, val icon: Int)

private data class LiveEventGroup(
    val id: String,
    val title: String,
    val icon: Int,
    val events: List<LiveEventItem>,
    val hint: String,
)

@Composable internal fun Screen.Notifications(page: Page) {
    fun update(k: String, v: Any) = command("notification", k to v)
    when (page) {
        Page.Actions -> NotificationActions(::update)
        Page.LiveSettings -> LiveNotificationSettings(::update)
        else -> NotificationBarSettings(::update)
    }
}

@Composable private fun Screen.NotificationActions(update: (String, Any) -> Unit) {
    val catalog = listOf("anc", "game", "spatial", "wind")
    val savedOrder = env.arr("notifActions").strings().filter { it in catalog }.distinct()
    var localOrder by remember(savedOrder) { mutableStateOf(savedOrder) }
    val unselected = catalog.filter { it !in localOrder }
    val dark = colors.surface.luminance() < .35f
    val haptic = LocalHapticFeedback.current
    // The preferences use logical IDs. A device may implement "game" as "gaming",
    // and resolve() limits the live notification to three slots.
    val available = QuickActions.available(s.device)
    val ringing = "ring" in available || "silence" in available
    val visibleKeys = if (s.ready) localOrder.filter(available::containsKey).take(3) else localOrder.take(3)
    val previewLabels: List<Pair<String, String>> = when {
        ringing || s.ready -> QuickActions.resolve(s.device, localOrder).map { it.key to it.label }
        else -> localOrder.take(3).map { key ->
            key to when (key) {
                "anc" -> tr("通透", "Ambient")
                "game" -> tr("开启低延迟", "Low latency on")
                "spatial" -> tr("固定声场", "Fixed")
                "wind" -> tr("开启抗风噪", "Wind reduction")
                else -> controlName(key)
            }
        }
    }

    fun toggleAction(key: String) {
        val next = if (key in localOrder) localOrder - key else localOrder + key
        localOrder = next
        update("notifActions", next)
    }

    // Top live action preview card matching Flutter's NotificationActionsPage.
    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph(R.drawable.ic_dash_bell, colors.primary, 20.dp)
                kit.Label(
                    when {
                        "silence" in available -> tr("手机正在响铃", "Phone ringing")
                        ringing -> tr("耳机正在响铃", "Earbuds ringing")
                        else -> tr("操作预览", "Action preview")
                    },
                    Modifier.weight(1f),
                    size = 15,
                    bold = true,
                )
                if (!ringing) {
                    kit.Label(
                        if (s.online) s.name.removePrefix("OPPO ") else tr("示例数据", "Sample data"),
                        size = 12,
                        color = colors.muted,
                        maxLines = 1,
                    )
                }
            }
            if (previewLabels.isNotEmpty()) {
                val pillTint = if (ringing) (if (dark) Color(0xFFFFC77A) else Color(0xFFA85B00)) else colors.primary
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    previewLabels.forEach { (_, label) ->
                        kit.Label(
                            label,
                            Modifier.clip(CircleShape)
                                .background(pillTint.copy(alpha = if (dark) .18f else .11f))
                                .padding(horizontal = 13.dp, vertical = 7.dp),
                            size = 13,
                            color = pillTint,
                            bold = true,
                        )
                    }
                }
            } else {
                kit.Label(
                    if (localOrder.isEmpty()) tr("未选择快捷操作", "No quick actions selected")
                    else tr("暂无可用操作", "No available actions"),
                    size = 14,
                    color = colors.muted,
                )
            }
            kit.Label(
                tr("通知栏与实时通知共用。查找时仅显示「停止响铃」。",
                    "Shared by notifications and Live Updates. Only Stop ringing appears during a search."),
                size = 12,
                color = colors.muted,
            )
        }
    }

    if (localOrder.isNotEmpty()) {
        Section(tr("显示顺序", "Order"))
        var draggedKey by remember(savedOrder) { mutableStateOf<String?>(null) }
        var dragOffsetY by remember(savedOrder) { mutableFloatStateOf(0f) }
        val heights = remember { mutableMapOf<String, Float>() }

        kit.Panel {
            Column(Modifier.fillMaxWidth()) {
                localOrder.forEachIndexed { index, key ->
                    // Move the gesture handler with its row across recompositions.
                    key(key) {
                        val isDragging = draggedKey == key
                        val scale by animateFloatAsState(if (isDragging) 1.02f else 1f, spring(0.75f, 520f), label = "ActionDragScale")
                        val supported = !s.ready || key in available
                        val detail = when {
                            ringing -> null
                            !supported -> tr("暂不可用", "Unavailable")
                            key !in visibleKeys -> tr("备用", "Standby")
                            else -> null
                        }
                        if (index > 0) kit.Divider(if (localOrder.size > 1) 88 else 66)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 2f else 0f)
                                .onSizeChanged { heights[key] = it.height.toFloat() }
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffsetY else 0f
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .then(
                                    if (isDragging) Modifier.shadow(8.dp, RoundedCornerShape(16.dp)).background(colors.cardHigh, RoundedCornerShape(16.dp))
                                    else Modifier
                                )
                                .clickable(enabled = draggedKey == null, role = Role.Switch) { toggleAction(key) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (localOrder.size > 1) {
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .semantics { contentDescription = tr("拖动排序 · ${controlName(key)}", "Drag to reorder ${controlName(key)}") }
                                        .pointerInput(key, savedOrder) {
                                            detectVerticalDragGestures(
                                                onDragStart = {
                                                    draggedKey = key
                                                    dragOffsetY = 0f
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onVerticalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffsetY += dragAmount
                                                    val from = localOrder.indexOf(key)
                                                    val to = from + if (dragOffsetY > 0) 1 else -1
                                                    val step = localOrder.getOrNull(to)?.let(heights::get) ?: return@detectVerticalDragGestures
                                                    if (from >= 0 && step > 0 && kotlin.math.abs(dragOffsetY) > step * .55f) {
                                                        localOrder = localOrder.toMutableList().apply { add(to, removeAt(from)) }
                                                        dragOffsetY -= (to - from) * step
                                                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                    }
                                                },
                                                onDragEnd = {
                                                    draggedKey = null
                                                    dragOffsetY = 0f
                                                    if (localOrder != savedOrder) update("notifActions", localOrder)
                                                },
                                                onDragCancel = {
                                                    draggedKey = null
                                                    dragOffsetY = 0f
                                                    localOrder = savedOrder
                                                },
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val bar = colors.muted.copy(alpha = if (isDragging) 0.9f else 0.55f)
                                    Canvas(Modifier.size(width = 14.dp, height = 12.dp)) {
                                        val h = 1.6.dp.toPx()
                                        val r = CornerRadius(h, h)
                                        drawRoundRect(bar, Offset(0f, 1.dp.toPx()), Size(size.width, h), r)
                                        drawRoundRect(bar, Offset(0f, (size.height - h) / 2f), Size(size.width, h), r)
                                        drawRoundRect(bar, Offset(0f, size.height - h - 1.dp.toPx()), Size(size.width, h), r)
                                    }
                                }
                            }
                            DetailIcon(controlIcon(key))
                            Column(Modifier.weight(1f)) {
                                kit.Label(controlName(key), size = 15, bold = true)
                                if (detail != null) kit.Label(detail, size = 12, color = colors.muted)
                            }
                            kit.Thumb(true, draggedKey == null) { toggleAction(key) }
                        }
                    }
                }
            }
        }
        if (localOrder.size > 1) {
            Hint(tr("按住左侧手柄拖动排序，显示前 3 个可用操作，多选的作为备用。",
                "Drag the handle to reorder. The first three available actions appear; others stay on standby."))
        }
    }

    if (unselected.isNotEmpty()) {
        Section(tr("未选择", "Not selected"))
        kit.Panel {
            unselected.forEachIndexed { idx, key ->
                if (idx > 0) kit.Divider(66)
                val supported = !s.ready || key in available
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(role = Role.Switch) { toggleAction(key) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DetailIcon(controlIcon(key))
                    Column(Modifier.weight(1f)) {
                        kit.Label(controlName(key), size = 15, bold = true)
                        if (!supported && !ringing) kit.Label(tr("暂不可用", "Unavailable"), size = 12, color = colors.muted)
                    }
                    kit.Thumb(false, true) { toggleAction(key) }
                }
            }
        }
    }
}

@Composable private fun Screen.NotificationBarSettings(update: (String, Any) -> Unit) {
    val lowSteps = listOf(10, 15, 20, 25, 30)
    val lowThreshold = env.optInt("lowThreshold", 20)
    val lowIndex = lowSteps.indices.minByOrNull { kotlin.math.abs(lowSteps[it] - lowThreshold) } ?: 2

    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(36.dp).background(colors.primarySoft, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) { Glyph(R.drawable.ic_dash_bell, colors.primary, 20.dp) }
                Column(Modifier.weight(1f)) {
                    kit.Label(tr("通知预览", "Notification preview"), size = 15, bold = true)
                    kit.Label(
                        if (s.online) s.name.removePrefix("OPPO ") else tr("使用示例数据", "Using sample data"),
                        size = 12,
                        color = colors.muted,
                        maxLines = 1,
                    )
                }
            }
            NotificationCardPreview(env = env, state = s, scene = null, glyphOverride = null, onFeedback = null)
        }
    }

    Section(tr("通知内容", "Content"))
    kit.Panel {
        kit.Toggle(tr("降噪控制（标题）", "Noise control in title"), env.optBoolean("notifTitleAnc"), icon = R.drawable.ic_tile_noise) {
            update("notifTitleAnc", it)
        }
        kit.Toggle(tr("降噪控制（正文）", "Noise control in body"), env.optBoolean("notifAnc"), icon = R.drawable.ic_card_sound) {
            update("notifAnc", it)
        }
        kit.Toggle(tr("左右耳电量", "Earbud batteries"), env.optBoolean("notifBuds"), icon = R.drawable.ic_pods_buds) {
            update("notifBuds", it)
        }
        kit.Toggle(tr("充电盒电量", "Case battery"), env.optBoolean("notifCase"), icon = R.drawable.ic_dash_case) {
            update("notifCase", it)
        }
        kit.Toggle(tr("佩戴与充电状态", "Wear and charging status"), env.optBoolean("notifWear"), icon = R.drawable.ic_card_wear) {
            update("notifWear", it)
        }
        kit.Toggle(tr("蓝牙音频编码", "Bluetooth codec"), env.optBoolean("notifCodec"), icon = R.drawable.ic_card_codec) {
            update("notifCodec", it)
        }
        kit.Toggle(tr("电量进度条", "Battery bar"), env.optBoolean("notifProgress"), icon = R.drawable.ic_dash_sliders) {
            update("notifProgress", it)
        }
    }

    Section(tr("提醒与系统设置", "Alerts and system"))
    kit.Panel {
        val lowOn = env.optBoolean("low")
        kit.Toggle(tr("低电量提醒", "Low battery alert"), lowOn, icon = R.drawable.ic_dash_power) { update("low", it) }
        AnimatedVisibility(lowOn) {
            kit.Range(tr("提醒电量", "Alert level"), lowIndex, lowSteps.map { "$it%" }, true) {
                update("lowThreshold", lowSteps[it])
            }
        }
        kit.Divider(66)
        kit.Toggle(tr("耳机掉落提醒", "Earbud drop alert"), env.optBoolean("fallAlert"), icon = R.drawable.ic_card_lost) {
            update("fallAlert", it)
        }
        kit.Divider(66)
        kit.Toggle(tr("颈椎健康提醒", "Cervical posture alerts"), env.optBoolean("postureAlert"), icon = R.drawable.ic_card_posture) {
            update("postureAlert", it)
        }
        kit.Divider(66)
        kit.Link(tr("系统通知设置", "System notifications"), icon = R.drawable.ic_dash_bell) { system("channel") }
    }
}

@Composable private fun Screen.LiveNotificationSettings(update: (String, Any) -> Unit) {
    val options = env.obj("liveOptions")
    val liveOpt = LiveOptions.fromJson(options)
    fun change(k: String, v: Any) = update("liveOptions", options.merged(json(k to v)))

    val supported = env.optBoolean("liveSupported")
    val granted = env.optBoolean("promotable")
    val enabled = supported && env.optBoolean("live")
    val statusDetail = s.frame.str("liveStatus").ifBlank {
        when {
            !supported -> tr("当前系统版本不支持", "Not supported on this Android version")
            !enabled -> tr("关闭后仍保留普通耳机通知", "Regular notifications stay active when off")
            !granted -> tr("需要授予实时通知权限", "Grant Live Updates permission")
            else -> tr("已就绪", "Ready")
        }
    }

    val scenes = rememberLiveScenes(liveOpt, s)
    var showCompat by remember { mutableStateOf(false) }
    var expandedGroup by rememberSaveable { mutableStateOf<String?>(null) }

    kit.Panel {
        LiveStatusBarPreview(env = env, state = s, scenes = scenes)
        kit.Divider(16)
        kit.Toggle(
            tr("启用实时通知", "Enable Live Updates"),
            enabled,
            statusDetail,
            enabled = supported,
            icon = R.drawable.ic_dash_devices,
        ) { update("live", it) }
        if (supported && !granted) {
            kit.Divider(66)
            kit.Link(
                tr("开启系统实时通知权限", "Allow Live Updates"),
                s.frame.str("liveLastStatus").ifBlank { tr("前往系统设置授予权限", "Open system settings") },
                icon = R.drawable.ic_dash_settings,
            ) { system("live") }
        }
    }

    Section(tr("显示偏好", "Display"))
    kit.Panel {
        val pins = listOf("off", "worn", "connected")
        val pinLabels = listOf(tr("关闭", "Off"), tr("佩戴期间", "While worn"), tr("连接期间", "While connected"))
        kit.Choice(tr("常驻显示", "Keep visible"), pinLabels, pins.indexOf(liveOpt.pin).coerceAtLeast(0), icon = R.drawable.ic_dash_devices) {
            change("pin", pins[it])
        }
        AnimatedVisibility(liveOpt.pin != "off") {
            val contents = listOf("battery", "anc", "icon")
            val contentLabels = listOf(tr("智能电量", "Smart battery"), controlName("anc"), tr("仅图标", "Icon only"))
            kit.Choice(tr("常驻内容", "Always show"), contentLabels, contents.indexOf(liveOpt.content).coerceAtLeast(0), icon = R.drawable.ic_dash_grid) {
                change("content", contents[it])
            }
        }
        val durations = listOf(3, 5, 10)
        kit.Choice(tr("提示时长", "Duration"), durations.map { tr("$it 秒", "$it s") }, durations.indexOf(liveOpt.duration).coerceAtLeast(0), icon = R.drawable.ic_dash_history) {
            change("duration", durations[it])
        }
        kit.Toggle(tr("仅亮屏提示", "Screen on only"), liveOpt.enabled("screenOnly"), icon = R.drawable.ic_dash_stars) {
            change("screenOnly", it)
        }
        kit.Toggle(tr("应用内隐藏", "Hide in app"), liveOpt.enabled("hideInApp"), icon = R.drawable.ic_card_phone) {
            change("hideInApp", it)
        }
    }

    val groups = rememberLiveGroups(s)
    Section(tr("智能提醒", "Smart alerts"))
    kit.Panel {
        groups.forEachIndexed { idx, group ->
            if (idx > 0) kit.Divider(66)
            val isOpen = expandedGroup == group.id
            val summary = liveGroupSummary(group, liveOpt)
            Row(
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { expandedGroup = if (isOpen) null else group.id }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DetailIcon(group.icon)
                Column(Modifier.weight(1f)) {
                    kit.Label(group.title, size = 15, bold = true)
                    kit.Label(summary, size = 12, color = colors.muted)
                }
                kit.Label(if (isOpen) "⌃" else "⌄", size = 16, color = colors.muted, bold = true)
            }
            AnimatedVisibility(isOpen) {
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    if (group.id == "battery") {
                        val steps = listOf(0, 1, 5, 10, 20)
                        val stepLabels = listOf(
                            tr("关闭", "Off"),
                            tr("每次变化", "Every change"),
                            tr("每下降 5%", "Every 5% drop"),
                            tr("每下降 10%", "Every 10% drop"),
                            tr("每下降 20%", "Every 20% drop"),
                        )
                        kit.Choice(tr("电量变化", "Battery change"), stepLabels, steps.indexOf(liveOpt.step).coerceAtLeast(0)) {
                            change("step", steps[it])
                        }
                        val gaps = listOf(0, 10, 20, 30)
                        val gapLabels = listOf(
                            tr("关闭", "Off"),
                            tr("相差 10%", "10% gap"),
                            tr("相差 20%", "20% gap"),
                            tr("相差 30%", "30% gap"),
                        )
                        kit.Choice(tr("双耳电量差异", "Battery difference"), gapLabels, gaps.indexOf(liveOpt.gap).coerceAtLeast(0)) {
                            change("gap", gaps[it])
                        }
                    }
                    group.events.forEach { ev ->
                        kit.Toggle(ev.title, liveOpt.enabled(ev.key), icon = ev.icon) { change(ev.key, it) }
                    }
                    Hint(group.hint)
                }
            }
        }
    }

    Section(tr("系统权限与兼容", "Permissions & compatibility"))
    kit.Panel {
        if (supported && granted) {
            kit.Link(tr("实时通知权限", "Live Updates permission"), tr("已开启", "Allowed"), icon = R.drawable.ic_dash_settings) {
                system("live")
            }
            kit.Divider(66)
        }
        kit.Link(
            tr("各品牌系统兼容说明", "Device compatibility"),
            tr("查看小米、华为、荣耀、OPPO、vivo、三星等适配差异", "Xiaomi, Huawei, Honor, OPPO, vivo, Samsung & Pixel notes"),
            icon = R.drawable.ic_card_phone,
        ) { showCompat = true }
    }
    Hint(tr("实际胶囊展示由系统决定，关闭后仍保留普通耳机通知。", "Your system controls whether a status-bar chip appears. Turning this off keeps regular notifications."))

    if (showCompat) {
        val brand = env.str("brand")
        val entries = listOf(
            Triple("pixel", "Google Pixel / AOSP", tr("原生支持 Android 16 实时更新胶囊。", "Native Android 16 Live Updates chip support.")),
            Triple("samsung", "三星 One UI 8+", tr("原生支持实时通知胶囊与锁屏 Now Bar。", "Supports standard Live Updates and Now Bar.")),
            Triple("honor", "荣耀 MagicOS", tr("支持灵动胶囊/实时通知，需在系统通知管理中允许。", "Supported when permitted in system notification settings.")),
            Triple("oppo", "OPPO / 一加 ColorOS", tr("支持流体云/实时通知，视系统版本与白名单策略而定。", "Supported depending on ColorOS version and system policy.")),
            Triple("vivo", "vivo / iQOO OriginOS", tr("部分版本支持原生实时更新，默认回退普通通知。", "Partial native support; falls back cleanly to standard notifications.")),
            Triple("xiaomi", "小米 / 红米澎湃 OS", tr("澎湃 OS 默认限制第三方焦点通知胶囊，不影响普通通知栏卡片。", "HyperOS restricts third-party live chips by default; regular notifications still work.")),
        )
        val sorted = entries.sortedByDescending { (key, _, _) ->
            brand.contains(key) || (key == "oppo" && brand.contains("oneplus")) || (key == "xiaomi" && brand.contains("redmi"))
        }
        kit.Dialog(tr("各品牌系统兼容说明", "Device compatibility"), null, { showCompat = false }) {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                kit.Label(
                    tr("OPods 使用 Android 16 原生「实时通知」接口，能否显示为状态栏胶囊由手机系统决定。",
                        "OPods uses Android 16's native Live Updates API. Status-bar chip display is controlled by the OS."),
                    size = 12,
                    color = colors.muted,
                )
                sorted.forEach { (key, name, note) ->
                    val current = brand.contains(key) || (key == "oppo" && brand.contains("oneplus")) || (key == "xiaomi" && brand.contains("redmi"))
                    Column(
                        Modifier.fillMaxWidth()
                            .background(if (current) colors.primarySoft else colors.surface, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        kit.Label(
                            if (current) "$name · " + tr("当前设备", "This phone") else name,
                            size = 14,
                            color = if (current) colors.primary else colors.text,
                            bold = true,
                        )
                        kit.Label(note, size = 12, color = colors.muted)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) {
                kit.Action(tr("知道了", "Got it"), primary = true) { showCompat = false }
            }
        }
    }
}

private fun liveEventAvailable(s: PodsState, key: String): Boolean {
    if (!s.online || s.preview || !s.device.optBoolean("verified")) return true
    return when (key) {
        "strength" -> s.options("anc").count { it in setOf(3, 4, 5, 7, 8) } >= 2
        "game" -> "game" in s.keys || "gaming" in s.keys
        "spatial" -> "spatial" in s.keys || "surround" in s.keys
        "anc", "wind", "eq", "codec" -> key in s.keys
        "peers" -> "dual" in s.keys || s.device.arr("peers").length() > 0
        "drop" -> "lost" in s.keys
        "findBuds" -> "ring" in s.keys
        "findPhone" -> s.device.has("findPhone")
        else -> true
    }
}

@Composable private fun rememberLiveGroups(s: PodsState): List<LiveEventGroup> {
    val all = listOf(
        LiveEventGroup(
            "battery",
            tr("电量与充电", "Battery and charging"),
            R.drawable.ic_dash_power,
            listOf(
                LiveEventItem("low", tr("耳机低电量", "Low earbud battery"), R.drawable.ic_dash_power),
                LiveEventItem("caseLow", tr("充电盒低电量", "Low case battery"), R.drawable.ic_dash_case),
                LiveEventItem("chargeStart", tr("开始充电", "Charging started"), R.drawable.ic_dash_bolt),
                LiveEventItem("chargeFull", tr("充电完成", "Charging complete"), R.drawable.ic_card_check),
            ),
            tr("只戴一只耳机时，优先显示佩戴侧的电量。", "When wearing one earbud, its battery takes priority."),
        ),
        LiveEventGroup(
            "connection",
            tr("连接与佩戴", "Connection and wear"),
            R.drawable.ic_dash_bluetooth,
            listOf(
                LiveEventItem("connect", tr("连接成功", "Connected"), R.drawable.ic_dash_bluetooth),
                LiveEventItem("caseBattery", tr("充电盒电量", "Case battery"), R.drawable.ic_dash_case),
                LiveEventItem("wear", tr("佩戴状态变化", "Wear status changed"), R.drawable.ic_card_wear),
                LiveEventItem("dock", tr("双耳入盒", "Both earbuds in case"), R.drawable.ic_pods_buds),
                LiveEventItem("disconnect", tr("意外断连", "Unexpected disconnect"), R.drawable.ic_dash_close),
                LiveEventItem("reconnect", tr("重新连接", "Reconnected"), R.drawable.ic_dash_refresh),
            ),
            tr("双耳正常入盒后断开连接，不会触发意外断连提醒。", "Returning both earbuds to the case will not trigger an unexpected disconnect alert."),
        ),
        LiveEventGroup(
            "control",
            tr("操作反馈", "Control feedback"),
            R.drawable.ic_dash_sliders,
            listOf(
                LiveEventItem("anc", controlName("anc"), R.drawable.ic_tile_noise),
                LiveEventItem("strength", tr("降噪强度", "ANC level"), R.drawable.ic_dash_sliders),
                LiveEventItem("game", tr("低延迟", "Low latency"), R.drawable.ic_card_game),
                LiveEventItem("spatial", tr("空间音频", "Spatial audio"), R.drawable.ic_tile_spatial),
                LiveEventItem("wind", tr("抗风噪", "Wind reduction"), R.drawable.ic_tile_wind),
                LiveEventItem("eq", tr("音效切换", "Sound effect changed"), R.drawable.ic_card_sound),
                LiveEventItem("codec", tr("音频编码变化", "Codec changed"), R.drawable.ic_card_codec),
                LiveEventItem("peers", tr("多设备连接变化", "Multipoint changes"), R.drawable.ic_card_dual),
            ),
            tr("耳机确认切换后才会提示，首次连接同步设置保持静默。", "Alerts appear after confirmation; initial sync stays silent."),
        ),
        LiveEventGroup(
            "special",
            tr("特殊提醒", "Special alerts"),
            R.drawable.ic_dash_bell,
            listOf(
                LiveEventItem("drop", tr("耳机掉落", "Earbud drop"), R.drawable.ic_card_lost),
                LiveEventItem("findBuds", tr("查找耳机", "Find earbuds"), R.drawable.ic_live_ring),
                LiveEventItem("findPhone", tr("查找手机", "Find phone"), R.drawable.ic_card_phone),
            ),
            tr("这里仅设置实时通知提示，普通通知请在「通知栏」中调整。", "These options only affect Live Updates. Adjust regular alerts in Notifications."),
        ),
    )
    return all.mapNotNull { group ->
        val filtered = group.events.filter { liveEventAvailable(s, it.key) }
        if (filtered.isEmpty()) null else group.copy(events = filtered)
    }
}

private fun liveGroupSummary(group: LiveEventGroup, opt: LiveOptions): String {
    if (group.id == "battery" && opt.step != 0) {
        return when (opt.step) {
            1 -> tr("每次变化", "Every change")
            else -> tr("每下降 ${opt.step}%", "Every ${opt.step}% drop")
        }
    }
    val count = group.events.count { opt.enabled(it.key) } + if (group.id == "battery" && opt.gap > 0) 1 else 0
    return if (count == 0) tr("关闭", "Off") else tr("$count 项已开启", "$count selected")
}

private fun demoNoiseMode(s: PodsState): Int? {
    if (!s.online) return 7
    val modes = s.options("anc")
    return listOf(7, 5, 4, 8, 3, 10, 2, 6, 1).firstOrNull(modes::contains) ?: s.value("anc")
}

private fun rememberLiveScenes(opt: LiveOptions, s: PodsState): List<LiveDemoScene> {
    fun show(k: String) = opt.enabled(k) && liveEventAvailable(s, k)
    val level = if (opt.step == 0) 76 else (76 - opt.step).coerceAtLeast(10)
    val noise = demoNoiseMode(s)?.let(::noiseName)
    val idle = when {
        opt.content == "icon" -> ""
        opt.content == "anc" && noise != null -> noise
        else -> "$level%"
    }
    val pinName = when (opt.pin) {
        "worn" -> tr("佩戴期间常驻", "Pinned · While worn")
        "connected" -> tr("连接期间常驻", "Pinned · While connected")
        else -> tr("无提醒时自动隐藏", "Hide between alerts")
    }
    return buildList {
        if (show("connect")) add(LiveDemoScene(tr("连接成功", "Connected"), "76%", LiveGlyphKind.Buds, DemoScene.Daily))
        if (show("caseBattery")) add(LiveDemoScene(tr("充电盒电量", "Case battery"), "60%", LiveGlyphKind.Box, DemoScene.Daily))
        if (show("wear")) add(LiveDemoScene(tr("仅佩戴右耳", "Right earbud only"), "76%", LiveGlyphKind.Right, DemoScene.Right))
        if (show("anc") && noise != null) add(LiveDemoScene(controlName("anc"), noise, LiveGlyphKind.Buds, DemoScene.Daily))
        else if (show("game")) add(LiveDemoScene(tr("切换低延迟", "Toggle low latency"), tr("低延迟", "Low lag"), LiveGlyphKind.Buds, DemoScene.Game))
        if (opt.step != 0) add(LiveDemoScene(tr("电量变化", "Battery change"), "$level%", LiveGlyphKind.Buds, DemoScene.Battery))
        if (show("low")) add(LiveDemoScene(tr("耳机低电量", "Low earbud battery"), tr("右耳10%", "R 10%"), LiveGlyphKind.Alert, DemoScene.Low))
        if (show("chargeStart")) add(LiveDemoScene(tr("开始充电", "Charging started"), tr("双耳充电", "Charging"), LiveGlyphKind.Charging, DemoScene.Charging))
        if (show("findBuds")) add(LiveDemoScene(tr("查找耳机", "Find earbuds"), tr("耳机响铃", "Ringing"), LiveGlyphKind.Ring, DemoScene.Ring))
        if (show("findPhone")) add(LiveDemoScene(tr("查找手机", "Find phone"), tr("手机响铃", "Phone"), LiveGlyphKind.Ring, DemoScene.Phone))
        add(LiveDemoScene(pinName, if (opt.pin == "off") null else idle, LiveGlyphKind.Buds, DemoScene.Battery))
    }
}

@Composable private fun Screen.LiveStatusBarPreview(env: JSONObject, state: PodsState, scenes: List<LiveDemoScene>) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val safeIndex = index.coerceIn(0, scenes.lastIndex.coerceAtLeast(0))
    val current = scenes[safeIndex]
    val last = safeIndex == scenes.lastIndex
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    LaunchedEffect(expanded, safeIndex, scenes.size, lifecycle) {
        if (!expanded && !last && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(2200)
                feedback = null
                index = if (safeIndex >= scenes.lastIndex) 0 else safeIndex + 1
            }
        }
    }

    val chipGlyph = if (feedback == null) current.glyph else LiveGlyphKind.Buds
    val chipText = feedback ?: current.chipText
    val toggleLabel = if (expanded) tr("收起预览", "Collapse preview") else tr("展开预览", "Expand preview")

    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Dark status bar with animated Live Updates pill chip.
        Box(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF12151A))
                .clickable(role = Role.Button) { expanded = !expanded; feedback = null }
                .semantics { contentDescription = toggleLabel }
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                kit.Label("09:41", size = 13, color = Color.White, bold = true)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f).height(26.dp), contentAlignment = Alignment.CenterStart) {
                    AnimatedContent(
                        targetState = chipText to chipGlyph,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
                        label = "LiveChip",
                    ) { (text, glyph) ->
                        if (text != null) {
                            val chipBg = when (glyph) {
                                LiveGlyphKind.Alert -> Color(0xFFBA342D)
                                LiveGlyphKind.Ring -> Color(0xFFA85B00)
                                LiveGlyphKind.Charging -> Color(0xFF167444)
                                else -> colors.primary
                            }
                            val chipInk = if (glyph in setOf(LiveGlyphKind.Alert, LiveGlyphKind.Ring, LiveGlyphKind.Charging)) {
                                Color.White
                            } else colors.onPrimary
                            val iconRes = when (glyph) {
                                LiveGlyphKind.Box -> R.drawable.ic_dash_case
                                LiveGlyphKind.Charging -> R.drawable.ic_dash_bolt
                                LiveGlyphKind.Ring -> R.drawable.ic_live_ring
                                else -> R.drawable.ic_pods_buds
                            }
                            Row(
                                Modifier.background(chipBg, CircleShape).padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Glyph(iconRes, chipInk, 14.dp)
                                if (text.isNotEmpty()) {
                                    kit.Label(text, size = 12, color = chipInk, bold = true, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                // Minimalist signal & battery icons on the right edge of the status bar.
                Canvas(Modifier.size(width = 38.dp, height = 12.dp)) {
                    val white = Color.White.copy(alpha = 0.85f)
                    for (i in 0..3) {
                        val h = size.height * (0.35f + i * 0.2f)
                        drawRoundRect(white, Offset(i * 3.8.dp.toPx(), size.height - h), Size(2.2.dp.toPx(), h), CornerRadius(2f, 2f))
                    }
                    val bx = 19.dp.toPx()
                    val bw = 16.dp.toPx()
                    val bh = 9.dp.toPx()
                    val by = (size.height - bh) / 2f
                    drawRoundRect(white.copy(alpha = 0.35f), Offset(bx, by), Size(bw, bh), CornerRadius(3f, 3f))
                    drawRoundRect(white, Offset(bx + 1.5.dp.toPx(), by + 1.5.dp.toPx()), Size(bw * 0.68f, bh - 3.dp.toPx()), CornerRadius(2f, 2f))
                    drawRoundRect(white, Offset(bx + bw + 1.dp.toPx(), by + bh * 0.28f), Size(1.8.dp.toPx(), bh * 0.44f), CornerRadius(1f, 1f))
                }
            }
        }

        // Demo caption + Expand + Next/Replay controls.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            kit.Label(
                if (feedback == null) tr("演示 · ${current.label}", "Demo · ${current.label}")
                else tr("演示 · 操作反馈", "Demo · Controls"),
                Modifier.weight(1f),
                size = 13,
                color = colors.muted,
                maxLines = 1,
            )
            kit.Label(
                if (expanded) tr("收起", "Hide") else tr("展开", "Expand"),
                Modifier.clip(CircleShape).background(colors.text.copy(.06f))
                    .clickable(role = Role.Button) { expanded = !expanded; feedback = null }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                size = 12,
                color = colors.text,
                bold = true,
            )
            if (scenes.size > 1) {
                kit.Label(
                    if (last) tr("重播", "Replay") else tr("下一个", "Next"),
                    Modifier.clip(CircleShape).background(colors.primarySoft)
                        .clickable(role = Role.Button) {
                            feedback = null
                            index = if (last) 0 else safeIndex + 1
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    size = 12,
                    color = colors.primary,
                    bold = true,
                )
            }
        }

        AnimatedVisibility(expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NotificationCardPreview(
                    env = env,
                    state = state,
                    scene = current.scene,
                    glyphOverride = current.glyph,
                    onFeedback = { feedback = it },
                )
                kit.Label(
                    tr("点按仅演示，不会控制耳机。", "Preview only. Taps do not control your earbuds."),
                    size = 12,
                    color = colors.muted,
                )
            }
        }
    }
}

@Composable private fun Screen.NotificationCardPreview(
    env: JSONObject,
    state: PodsState,
    scene: DemoScene?,
    glyphOverride: LiveGlyphKind?,
    onFeedback: ((String) -> Unit)?,
) {
    val actual = scene == null && state.online
    val dark = colors.surface.luminance() < .35f
    val model = if (state.online) state.name.removePrefix("OPPO ") else "Enco X3"
    val lowDemo = scene == DemoScene.Low
    val chargingDemo = scene == DemoScene.Charging
    val rightOnly = scene == DemoScene.Right
    val liveOpt = LiveOptions.fromJson(env.obj("liveOptions"))

    var demoAnc by remember(scene) { mutableStateOf(demoNoiseMode(state)) }
    var demoGame by remember(scene) { mutableIntStateOf(if (scene == DemoScene.Game) 1 else 0) }
    var demoWind by remember(scene) { mutableIntStateOf(0) }
    var demoSpatial by remember(scene) { mutableIntStateOf(0) }
    var stopped by remember(scene) { mutableStateOf(false) }

    val left = if (actual) state.parts.optJSONObject(0)?.number("percent")
    else if (lowDemo) 32 else if (scene == DemoScene.Battery) (82 - liveOpt.step).coerceAtLeast(10) else 82
    val right = if (actual) state.parts.optJSONObject(1)?.number("percent")
    else if (lowDemo) 10 else if (scene == DemoScene.Battery) (76 - liveOpt.step).coerceAtLeast(10) else 76
    val box = if (actual) state.parts.optJSONObject(2)?.number("percent") else 60
    val leftWear = if (actual) state.parts.optJSONObject(0)?.number("wear") else if (chargingDemo || rightOnly) 0 else 7
    val rightWear = if (actual) state.parts.optJSONObject(1)?.number("wear") else if (chargingDemo) 0 else 7
    val leftCharge = if (actual) state.parts.optJSONObject(0)?.optBoolean("charging") == true else (chargingDemo || rightOnly)
    val rightCharge = if (actual) state.parts.optJSONObject(1)?.optBoolean("charging") == true else chargingDemo
    val caseCharge = actual && state.parts.optJSONObject(2)?.optBoolean("charging") == true
    val anc = if (actual) state.value("anc") else demoAnc
    val codecText = if (env.optBoolean("notifCodec")) {
        codec(if (actual) state.value("codec") else 8).takeUnless { it == "—" }
    } else null

    val finder = when {
        scene == null && state.device.optBoolean("findPhone") -> tr("手机正在响铃", "Phone ringing")
        scene == null -> if (state.canStop("ring")) tr("耳机正在响铃", "Earbuds ringing") else null
        stopped -> null
        scene == DemoScene.Ring -> tr("耳机正在响铃", "Earbuds ringing")
        scene == DemoScene.Phone -> tr("手机正在响铃", "Phone ringing")
        else -> null
    }
    val lowThreshold = env.optInt("lowThreshold", 20)
    val lowAlert = lowDemo || env.optBoolean("low")
    val lowLeft = lowAlert && !leftCharge && left != null && left <= lowThreshold
    val lowRight = lowAlert && !rightCharge && right != null && right <= lowThreshold
    val warning = when {
        lowLeft && lowRight -> tr("双耳电量不足", "Both batteries low")
        lowLeft -> tr("左耳电量不足", "Left battery low")
        lowRight -> tr("右耳电量不足", "Right battery low")
        lowAlert && env.optBoolean("notifCase") && !caseCharge && box != null && box <= lowThreshold ->
            tr("充电盒电量不足", "Case battery low")
        else -> null
    }

    val glyph = if (stopped) LiveGlyphKind.Buds else glyphOverride ?: when {
        finder != null -> LiveGlyphKind.Ring
        warning != null -> LiveGlyphKind.Alert
        leftCharge && rightCharge -> LiveGlyphKind.Charging
        else -> LiveGlyphKind.Buds
    }
    val accent = when (glyph) {
        LiveGlyphKind.Alert -> Color(0xFFD94D4D)
        LiveGlyphKind.Charging -> if (dark) Color(0xFF89DBA7) else Color(0xFF167444)
        LiveGlyphKind.Ring -> if (dark) Color(0xFFFFC77A) else Color(0xFFA85B00)
        else -> colors.primary
    }
    val title = finder ?: warning ?: if (env.optBoolean("notifTitleAnc") && anc != null) "$model · ${noiseName(anc)}" else model
    val subtitle = listOfNotNull("OPods", model.takeIf { finder == null && warning != null }, codecText.takeIf { finder == null }).joinToString(" · ")
    val showBuds = env.optBoolean("notifBuds", true)
    val showCase = env.optBoolean("notifCase", true)
    val showWear = env.optBoolean("notifWear", true)
    val showAnc = env.optBoolean("notifAnc", true)

    fun partLine(label: String, pct: Int?, wear: Int?, charging: Boolean): String {
        val stateText = when {
            !showWear -> ""
            charging -> tr(" · 充电中", " · Charging")
            wear == null -> ""
            (wear and 2) != 0 -> tr(" · 佩戴中", " · Worn")
            (wear and 1) != 0 -> tr(" · 未佩戴", " · Not worn")
            else -> tr(" · 盒内", " · In case")
        }
        return "$label ${pct?.let { "$it%" } ?: "—"}$stateText"
    }

    val batteryLines = buildList {
        if (showBuds) {
            add(partLine(tr("左耳", "Left"), left, leftWear, leftCharge))
            add(partLine(tr("右耳", "Right"), right, rightWear, rightCharge))
        }
        if (showCase) add(partLine(tr("充电盒", "Case"), box, null, box != null && caseCharge))
    }
    val minBud = listOfNotNull(left, right).minOrNull()
    val progress = if (finder == null && env.optBoolean("notifProgress", true)) minBud else null

    val order = env.arr("notifActions").strings()
    val actionButtons: List<Pair<String, String>> = when {
        finder != null && scene != null -> listOf("stop" to tr("停止响铃", "Stop ringing"))
        scene == null && state.ready -> QuickActions.resolve(state.device, order).take(3).map { it.key to it.label }
        else -> order.take(3).map { key ->
            key to when (key) {
                "anc" -> if (anc == 1) noiseName(7) else if (anc == 2) tr("关闭通透", "Ambient off") else noiseName(2)
                "game" -> if (demoGame == 0) tr("开启低延迟", "Low latency on") else tr("关闭低延迟", "Low latency off")
                "wind" -> if (demoWind == 0) tr("开启抗风噪", "Wind on") else tr("关闭抗风噪", "Wind off")
                "spatial" -> if (demoSpatial == 0) tr("固定声场", "Fixed") else tr("关闭空间音频", "Spatial off")
                else -> controlName(key)
            }
        }
    }

    val cardBg = colors.cardHigh.copy(alpha = if (dark) 0.72f else 0.90f)
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(cardBg)
            .border(.6.dp, colors.divider, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val markIcon = when (glyph) {
                LiveGlyphKind.Box -> R.drawable.ic_dash_case
                LiveGlyphKind.Charging -> R.drawable.ic_dash_bolt
                LiveGlyphKind.Ring -> R.drawable.ic_live_ring
                else -> R.drawable.ic_pods_buds
            }
            Glyph(markIcon, accent, 16.dp)
            kit.Label(subtitle, size = 12, color = accent, bold = true, maxLines = 1)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                kit.Label(title, size = 15, bold = true, maxLines = 1)
                if (finder != null) {
                    kit.Label(model, size = 13, color = colors.muted)
                } else if (batteryLines.isEmpty()) {
                    kit.Label(if (showAnc && anc != null) noiseName(anc) else tr("已连接", "Connected"), size = 13, color = colors.muted)
                } else {
                    if (showWear) {
                        batteryLines.forEach { kit.Label(it, size = 13, color = colors.muted) }
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            batteryLines.forEach { kit.Label(it, size = 13, color = colors.muted) }
                        }
                    }
                    if (showAnc && anc != null) kit.Label(noiseName(anc), size = 13, color = colors.muted)
                }
            }
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                ProductPhoto(fullBleed = true)
            }
        }
        if (progress != null) {
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((progress / 100f).coerceIn(0f, 1f)).background(accent, CircleShape))
            }
        }
        if (actionButtons.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                actionButtons.forEach { (key, label) ->
                    kit.Label(
                        label,
                        Modifier.clip(CircleShape)
                            .background(if (finder != null) accent.copy(alpha = 0.14f) else colors.card)
                            .clickable(enabled = scene != null) {
                                when (key) {
                                    "stop" -> { stopped = true; onFeedback?.invoke(tr("已停止响铃", "Stopped")) }
                                    "anc" -> {
                                        val next = when (anc) { 7, 4, 5 -> 2; 2 -> 1; else -> 7 }
                                        demoAnc = next
                                        onFeedback?.invoke(noiseName(next))
                                    }
                                    "game" -> {
                                        demoGame = 1 - demoGame
                                        onFeedback?.invoke(if (demoGame == 1) tr("低延迟开启", "Low lag on") else tr("低延迟关闭", "Low lag off"))
                                    }
                                    "wind" -> {
                                        demoWind = 1 - demoWind
                                        onFeedback?.invoke(if (demoWind == 1) tr("抗风噪开启", "Wind on") else tr("抗风噪关闭", "Wind off"))
                                    }
                                    "spatial" -> {
                                        demoSpatial = 1 - demoSpatial
                                        onFeedback?.invoke(if (demoSpatial == 1) tr("固定声场", "Fixed") else tr("空间音频关闭", "Spatial off"))
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        size = 12,
                        color = if (finder != null) accent else colors.primary,
                        bold = true,
                    )
                }
            }
        }
    }
}
