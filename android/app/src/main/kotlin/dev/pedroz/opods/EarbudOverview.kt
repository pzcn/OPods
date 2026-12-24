package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable private fun DevicePanel(content: @Composable BoxScope.() -> Unit) {
    val c = colors
    val dark = c.surface.luminance() < .35f
    val shape = RoundedCornerShape(26.dp)
    val fill = Brush.linearGradient(listOf(
        lerp(c.card, c.primary, if (dark) .19f else .12f),
        c.card,
        lerp(c.card, c.primary, if (dark) .075f else .06f),
    ))
    Box(Modifier.fillMaxWidth().clip(shape).background(fill)
        .border(1.dp, c.text.copy(.05f), shape), content = content)
}

@Composable internal fun Screen.EarbudOverview(compact: Boolean) {
    DevicePanel {
        if (s.online && s.frame.optBoolean("playing") && env.optBoolean("playbackEffects", true)) {
            Box(Modifier.matchParentSize()) { Mist(env, false, s.address) }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compact) 12.dp else 14.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ConnectionChip()
                ModeChip()
            }
            val detail = listOfNotNull(
                codec(s.value("codec")).takeUnless { it == "—" },
                s.device.str("firmware").takeIf { it.isNotBlank() }?.let { "FW $it" },
                s.product.takeIf { it.isNotBlank() }?.let { "ID $it" },
            )
            Column(Modifier.fillMaxWidth().clickable { go(Page.Device) }.padding(top = 13.dp)) {
                kit.Label(s.name, size = 24, bold = true)
                if (detail.isNotEmpty()) kit.Label(detail.joinToString("  ·  "), size = 12, color = colors.muted)
            }
            Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                BatteryRing(0, Modifier.weight(1f))
                Box(Modifier.weight(2.15f).height(if (compact) 146.dp else 158.dp).clickable {
                    go(if (s.color != null) Page.Model else Page.Device)
                }, contentAlignment = Alignment.Center) { ProductPhoto() }
                BatteryRing(1, Modifier.weight(1f))
            }
            CaseCharge()
        }
    }
}

@Composable private fun Screen.ConnectionChip() {
    val c = colors
    val label = when {
        s.preview -> tr("模拟耳机", "Demo earbuds")
        s.device.optBoolean("refreshing") || s.online && !s.ready -> tr("同步中", "Syncing")
        s.online && s.frame.optBoolean("playing") -> tr("播放中", "Playing")
        s.online -> tr("已连接", "Connected")
        s.phase in listOf("connecting", "identifying", "reconnecting") -> tr("连接中", "Connecting")
        s.saved != null -> tr("重新连接", "Reconnect")
        else -> tr("耳机离线", "Offline")
    }
    val action = when {
        s.preview -> tr("退出演示", "Exit demo")
        !s.online && s.saved != null -> tr("重新连接", "Reconnect")
        else -> null
    }
    val tap = if (action == null) Modifier else Modifier.semantics { contentDescription = action }
        .clickable(role = Role.Button) {
            if (s.preview) {
                command("endPreview")
                root(Page.Lobby)
            } else command("selectDevice", "address" to s.selected)
        }
    Row(Modifier.clip(CircleShape).background(c.card.copy(.79f)).then(tap)
        .padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(if (s.online) c.primary else c.muted, CircleShape))
        kit.Label(label, size = 12, bold = true)
        if (s.preview) Glyph(R.drawable.ic_dash_close, c.muted, 12.dp)
    }
}

@Composable private fun Screen.ModeChip() {
    val mode = s.effective("anc")?.takeIf { s.product != "06E010" }
    val label = when (mode) {
        null -> codec(s.value("codec")).takeUnless { it == "—" } ?: return
        7 -> tr("智能降噪", "Smart ANC")
        1 -> tr("降噪关闭", "ANC off")
        3, 4, 8, 10 -> noiseName(mode) + tr("降噪", " ANC")
        else -> noiseName(mode)
    }
    val tint = colors.primary
    Row(Modifier.clip(CircleShape).background(tint.copy(.12f))
        .clickable { go(if (mode != null) Page.Noise else Page.Device) }
        .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Glyph(if (mode == null) R.drawable.ic_card_hires else R.drawable.ic_dash_stars, tint, 14.dp)
        kit.Label(label, size = 12, color = tint, bold = true)
    }
}

@Composable private fun Screen.BatteryRing(index: Int, modifier: Modifier) {
    val part = s.parts.optJSONObject(index)
    val state = LivePart.read(part)
    val percent = part?.number("percent")?.takeIf { it in 0..100 }
    val c = colors
    val tint = when {
        percent == null -> c.muted
        state.charging -> if (c.surface.luminance() < .35f) Color(0xFFFFC453) else Color(0xFFA06000)
        percent <= 15 -> if (c.surface.luminance() < .35f) Color(0xFFFF8783) else Color(0xFFC82E28)
        else -> c.primary
    }
    val status = when {
        state.charging -> tr("充电中", "Charging")
        state.worn -> tr("佩戴", "Worn")
        state.docked -> tr("入盒", "In case")
        state.wear != null -> tr("取出", "Out")
        else -> ""
    }
    val side = if (index == 0) tr("左耳", "Left") else tr("右耳", "Right")
    Column(modifier.clip(RoundedCornerShape(16.dp)).clickable { go(Page.Power) }
        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(1.5.dp)) {
                val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(tint.copy(.13f), style = stroke)
                if (percent != null) drawArc(tint, -90f, percent * 3.6f, false, style = stroke)
            }
            kit.Label(if (index == 0) "L" else "R", Modifier.semantics { contentDescription = side }, 14, bold = true)
        }
        kit.Label(percent?.let { "$it%" } ?: "—", Modifier.padding(top = 9.dp), 14, bold = true)
        if (status.isNotEmpty()) kit.Label(status, size = 11, color = tint, bold = true)
    }
}

@Composable private fun Screen.CaseCharge() {
    val part = s.parts.optJSONObject(2)
    val current = part?.number("percent")?.takeIf { it in 0..100 }
    var lastCase by remember(s.deviceId) { mutableStateOf<Int?>(null) }
    if (current != null && current > 0) SideEffect { lastCase = current }
    val percent = current ?: lastCase ?: s.saved?.number("lastCasePercent")?.takeIf { it in 1..100 }
    Row(Modifier.fillMaxWidth().clickable { go(Page.Power) }.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.ic_dash_case, colors.muted, 16.dp)
        kit.Label(tr("充电盒", "Case"), size = 12, color = colors.muted)
        if (current == null && percent != null) kit.Label(tr("上次", "Last known"), size = 12, color = colors.muted)
        kit.Label(percent?.let { "$it%" } ?: "—", size = 12, bold = true)
        if (current != null && part.optBoolean("charging")) Glyph(R.drawable.ic_dash_bolt, colors.primary, 13.dp)
    }
}

@Composable internal fun Screen.ControlOverview() {
    DevicePanel {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConnectionChip()
                    kit.Label(s.name, Modifier.clickable { go(Page.Device) }, 20, bold = true)
                }
                Row(Modifier.clickable { go(Page.Device) }, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) { ProductPhoto() }
                    Glyph(R.drawable.ic_card_go, colors.muted, 16.dp)
                }
            }
            FlowRow(Modifier.fillMaxWidth().clickable { go(Page.Power) },
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((index, label) in listOf(0 to tr("左", "L"), 2 to tr("盒", "Case"), 1 to tr("右", "R"))) {
                    val part = s.parts.optJSONObject(index)
                    val percent = part?.number("percent")?.takeIf { it in 0..100 }
                    Row(Modifier.background(colors.card.copy(.8f), CircleShape)
                        .padding(horizontal = 11.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        kit.Label(label, size = 12, color = colors.muted)
                        kit.Label(percent?.let { "$it%" } ?: "—", size = 13, bold = true)
                        if (percent != null && part.optBoolean("charging")) Glyph(R.drawable.ic_dash_bolt, colors.primary, 13.dp)
                    }
                }
            }
            remaining(s)?.let { kit.Label(it, size = 13, color = colors.muted) }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ControlButton(Page.Power.title, R.drawable.ic_dash_power) { go(Page.Power) }
                ControlButton(tr("刷新耳机设置", "Refresh settings"), R.drawable.ic_dash_refresh,
                    s.ready && !s.device.optBoolean("refreshing")) { command("refresh") }
            }
        }
    }
}

@Composable private fun RowScope.ControlButton(label: String, icon: Int, enabled: Boolean = true, click: () -> Unit) {
    val tint = if (enabled) colors.primary else colors.muted
    Row(Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp).clip(RoundedCornerShape(15.dp))
        .background(tint.copy(.105f)).clickable(enabled = enabled, role = Role.Button, onClick = click)
        .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, tint, 18.dp)
        kit.Label(label, size = 13, color = tint, bold = true)
    }
}
