package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal fun remaining(s: PodsState): String? {
    if (!s.online) return null
    val estimate = s.frame.obj("endurance")
    val active = (0..1).filter { estimate.arr("active").optBoolean(it) }
    val mins = active.map { (estimate.arr("minutes").opt(it) as? Number)?.toInt() ?: return null }.minOrNull() ?: return null
    return tr("预计可播放 $mins 分钟", "Estimated playback · $mins min")
}

private fun PodsState.cards() = buildList {
    if ("anc" in keys && product != "06E010") add("anc")
    if ("dual" in keys || device.arr("peers").length() > 0) add("dual")
    for (key in listOf("spatial", "hires", "game", "codec", "wear", "posture", "gestures", "lost", "wind", "finder", "fit", "sound")) {
        if (when (key) {
            "game" -> "game" in keys || "gaming" in keys
            "finder" -> "ring" in keys
            "sound" -> "eq" in keys || "bands" in keys
            "posture" -> device.has("posture") || "posture" in keys
            "gestures" -> keys.any { it.startsWith("gesture.") || it.startsWith("cycle") }
            else -> key in keys
        }) add(key)
    }
}
private fun cardTitle(key: String) = when (key) {
    "finder" -> controlName("ring")
    "sound" -> Page.EQ.title
    "dual" -> Page.Peers.title
    else -> controlName(key)
}

@Composable internal fun Screen.Dashboard(page: Page) {
    val available = s.cards()
    val layouts = env.obj("dashboards")
    val stored = layouts.optJSONArray(s.deviceId.ifBlank { "default" })?.strings()
    val default = available.take(6)
    val shown = (stored ?: default).filter { it in available }.distinct()
    when (page) {
        Page.Board -> {
            var order by remember(s.deviceId, s.ready) { mutableStateOf(shown) }
            Hint(tr("长按拖动卡片排序，或点按移除与添加。", "Hold to reorder. Tap to add or remove."))
            val rowHeight = with(LocalDensity.current) { 63.dp.toPx() }
            kit.Panel {
                order.forEach { k ->
                    key(k) {
                        var offset by remember { mutableFloatStateOf(0f) }
                        Row(Modifier.fillMaxWidth().height(63.dp).pointerInput(k) {
                            var original = order
                            detectDragGesturesAfterLongPress(
                                onDragStart = { original = order },
                                onDragCancel = { order = original; offset = 0f }, onDragEnd = { offset = 0f },
                                onDrag = { change, distance ->
                                    change.consume()
                                    offset += distance.y
                                    val i = order.indexOf(k)
                                    val target = (i + (offset / rowHeight).roundToInt()).coerceIn(order.indices)
                                    if (i != target) {
                                        order = order.toMutableList().apply { add(target, removeAt(i)) }
                                        offset -= (target - i) * rowHeight
                                    }
                                })
                        }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            kit.Label("≡   " + cardTitle(k), Modifier.weight(1f))
                            kit.Action(tr("移除", "Remove")) { order = order - k }
                        }
                    }
                }
            }
            val hidden = available - order.toSet()
            if (hidden.isNotEmpty()) kit.Panel {
                hidden.forEach { k -> kit.Link("+   " + cardTitle(k)) { order = order + k } }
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
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        kit.Label(s.name, Modifier.clickable { go(Page.Device) }.padding(top = 10.dp), 25, bold = true)
        val detail = listOfNotNull(s.device.str("firmware").ifBlank { null }, codec(s.value("codec")).takeUnless { it == "—" })
        if (detail.isNotEmpty()) kit.Label(detail.joinToString("  ·  "), size = 13, color = colors.muted)
        Box(Modifier.fillMaxWidth().height(222.dp).clickable { go(if (s.color != null) Page.Model else Page.Device) },
            contentAlignment = Alignment.Center) {
            if (s.online && s.frame.optBoolean("playing") && env.optBoolean("playbackEffects", true)) Mist(env, false, s.address)
            ProductPhoto()
        }
        Row(Modifier.fillMaxWidth().clickable { go(Page.Power) }.padding(bottom = 12.dp)) {
            listOf(tr("左耳", "Left"), tr("充电盒", "Case"), tr("右耳", "Right")).forEachIndexed { i, title ->
                val part = s.parts.optJSONObject(listOf(0, 2, 1)[i])
                val current = part?.number("percent")?.takeIf { it in 0..100 }
                var lastCase by remember(s.deviceId) { mutableStateOf<Int?>(null) }
                if (i == 1 && current != null && current > 0) SideEffect { lastCase = current }
                val previous = if (i == 1) lastCase ?: s.saved?.number("lastCasePercent")?.takeIf { it in 1..100 } else null
                val n = current ?: previous
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    kit.Label(if (n == null) "—" else "$n%", size = 22, bold = true)
                    val status = when {
                        current == null && previous != null -> tr("上次", "Last known")
                        part?.optBoolean("charging") == true -> tr("充电中", "Charging")
                        part != null && part.optInt("wear") and 2 != 0 -> tr("已戴", "Worn")
                        else -> ""
                    }
                    kit.Label("$title  $status".trim(), size = 12, color = colors.muted)
                }
            }
        }
    }
    if (s.deviceId.isBlank()) kit.Action(Page.Lobby.title, Modifier.fillMaxWidth(), primary = true) { root(Page.Lobby) }
    if ("anc" in shown) kit.Panel { Setting("anc") }
    val columns = if (NativeLanguage.english || LocalDensity.current.fontScale > 1.12f) 1 else 2
    shown.filter { it != "anc" }.chunked(columns).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { id ->
                val k = when (id) { "finder" -> "ring"; "game" -> if ("game" in s.keys) "game" else "gaming"; else -> id }
                kit.Panel(Modifier.weight(1f)) {
                    when (id) {
                        "spatial", "hires" -> kit.Link(controlName(k), s.value(k)?.let { s.optionName(k, it) }) { go(Page.EQ) }
                        "sound" -> kit.Link(Page.EQ.title, s.value("eq")?.let { s.optionName("eq", it) }) { go(Page.EQ) }
                        "posture" -> kit.Link(Page.Posture.title) { go(Page.Posture) }
                        "gestures" -> kit.Link(Page.Gestures.title) { go(Page.Gestures) }
                        "dual" -> kit.Link(Page.Peers.title, s.device.arr("peers").objects().count { it.optBoolean("connected") }.toString() + tr(" 台在线", " online")) { go(Page.Peers) }
                        "codec" -> kit.Link(controlName(k), codec(s.value(k))) { go(Page.Device) }
                        else -> Setting(k)
                    }
                }
            }
        }
    }
}
