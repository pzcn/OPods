package dev.pedroz.opods

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Catalog order also defines the layout on a device with no saved customization. */
internal fun PodsState.dashboardCards(): List<String> = buildList {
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
    if (device.optJSONObject("posture") != null || "posture" in keys) add("posture")
    if (keys.any { it.startsWith("gesture.") || it.startsWith("cycle") }) add("gestures")
}

internal fun cardTitle(key: String): String = when (key) {
    "game" -> tr("低延迟模式", "Low latency")
    "dual" -> Page.Peers.title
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

private fun PodsState.cardStatus(id: String, key: String, active: Boolean): String {
    if (!online) return tr("未连接", "Disconnected")
    if (key in busy) return tr("处理中…", "Updating…")
    if (!ready && !canStop(key)) return tr("同步中…", "Syncing…")
    return when (id) {
        "codec" -> device.str("firmware").takeIf(String::isNotBlank)
            ?.let { tr("固件 $it", "Firmware $it") } ?: tr("固件未上报", "Firmware unavailable")
        "finder" -> if (active) tr("正在响铃", "Ringing") else tr("摘下双耳后响铃", "Remove earbuds first")
        "fit" -> when {
            active -> tr("正在检测…", "Testing…")
            value("fitLeft") == null -> tr("未检测", "Not tested")
            value("fitLeft") == 1 && value("fitRight") == 1 -> tr("贴合良好", "Good fit")
            else -> tr("请调整佩戴", "Adjust fit")
        }
        "gestures" -> {
            val count = keys.count { it.startsWith("gesture.") }
            if (count > 0) tr("$count 项手势", "$count gestures") else controlName("cycle")
        }
        "sound" -> effective("eq")?.let { optionName("eq", it) } ?: Page.EQ.title
        "spatial" -> effective(key)?.let { optionName(key, it) } ?: "—"
        "posture" -> if (active) tr("监测中", "Monitoring") else tr("查看记录", "View history")
        "dual" -> if (value(key) == null) {
            val count = device.arr("peers").objects().count { it.optBoolean("connected") }
            tr("$count 台在线", "$count online")
        } else enabledLabel(active)
        else -> if (value(key) == null) "—" else enabledLabel(active)
    }
}

private fun enabledLabel(active: Boolean) = if (active) tr("已开启", "On") else tr("已关闭", "Off")

@Composable internal fun Screen.DashboardTile(id: String, modifier: Modifier, compact: Boolean) = key(s.deviceId, s.session, id) {
    val control = when (id) {
        "game" -> if ("game" in s.keys) "game" else "gaming"
        "finder" -> "ring"
        "posture" -> "postureMonitor"
        "sound" -> "eq"
        else -> id
    }
    val task = id == "finder" || id == "fit"
    val toggle = id in setOf("wear", "game", "dual", "hires", "wind", "lost") && (id != "dual" || "dual" in s.keys)
    val active = when {
        task -> s.canStop(control)
        id == "codec" -> codec(s.value("codec")) != "—"
        id == "sound" -> s.effective("eq") != null
        else -> (s.effective(control) ?: 0) > 0
    }
    val title = if (id == "codec" && active) codec(s.value("codec")) else cardTitle(id)
    val status = s.cardStatus(id, control, active)
    val next = if (active) 0 else 1
    val canToggle = toggle && s.value(control) != null && s.accepts(control, next)
    var confirm by remember { mutableStateOf(false) }
    val affected = conflicts[control].orEmpty().filter { (s.effective(it) ?: 0) > 0 }
    fun toggleValue(checked: Boolean) {
        if (!canToggle || checked == active) return
        if (checked && affected.isNotEmpty()) confirm = true else write(control, next)
    }
    if (task) LifecycleResumeEffect(control, s.session) {
        onPauseOrDispose {
            confirm = false
            vm.closeTask(s, control)
        }
    }
    if (confirm) {
        val warning = when (id) {
            "finder" -> tr("两只耳机将同时响铃。请先摘下耳机，放到远离耳朵的桌面上。",
                "Both earbuds will ring. Take them out and place them on a table away from your ears.")
            "fit" -> tr("请戴好左右耳机并保持安静。", "Wear both earbuds and stay quiet.")
            else -> tr("将同时关闭 ", "This also turns off ") + affected.joinToString("、", transform = ::controlName)
        }
        Confirm(title, warning, { confirm = false }) {
            if (s.accepts(control, 1) && affected.all { s.accepts(it, 0) }) {
                affected.forEach { write(it, 0) }
                write(control, 1)
            }
        }
    }
    val open: (() -> Unit)? = when {
        id == "dual" -> { { go(Page.Peers) } }
        id == "codec" -> { { go(Page.Device) } }
        id == "sound" || id == "spatial" -> { { go(Page.EQ) } }
        id == "gestures" -> { { go(Page.Gestures) } }
        id == "posture" -> { { go(Page.Posture) } }
        task && active -> { { write(control, 0) } }
        task && s.accepts(control, 1) -> { { confirm = true } }
        canToggle -> { { toggleValue(!active) } }
        else -> null
    }
    CompactCard(modifier.heightIn(min = if (compact) 112.dp else 122.dp), cardIcon(id), title, status, active, open) {
        if (toggle) {
            Box(Modifier.semantics(mergeDescendants = true) { contentDescription = title }) {
                kit.Thumb(active, canToggle, ::toggleValue)
            }
        } else {
            val icon = if (id == "codec") R.drawable.ic_card_chip else R.drawable.ic_card_go
            Glyph(icon, colors.muted, 18.dp)
        }
    }
}

@Composable private fun CompactCard(
    modifier: Modifier, icon: Int, title: String, status: String, active: Boolean,
    onClick: (() -> Unit)?, trailing: @Composable () -> Unit,
) {
    val c = colors
    val dark = c.surface.luminance() < .35f
    val tint by animateColorAsState(if (active) c.primary else c.muted, label = "Card accent")
    val background by animateColorAsState(
        if (active) lerp(c.card, c.primary, if (dark) .13f else .055f) else c.card,
        label = "Card surface"
    )
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.clip(shape).background(background)
            .border(1.dp, tint.copy(alpha = if (active) .20f else .055f), shape)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(13.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).background(tint.copy(alpha = .12f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center) { Glyph(icon, tint, 18.dp) }
            Spacer(Modifier.weight(1f))
            trailing()
        }
        Column(Modifier.padding(top = 12.dp)) {
            kit.Label(title, size = 15, color = c.text, bold = true)
            kit.Label(status, size = 12, color = tint)
        }
    }
}
