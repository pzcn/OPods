package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONObject

private fun productDate(raw: String): String? {
    val digits = raw.filterNot { it == '-' || it == '/' || it == '.' }
    if (!digits.all { it in '0'..'9' } || digits.length !in setOf(6, 8)) return null
    val year = digits.take(4).toInt()
    return runCatching {
        if (year in 2000..2099) {
            val month = YearMonth.of(year, digits.substring(4, 6).toInt())
            if (digits.length == 8) month.atDay(digits.takeLast(2).toInt()).toString() else month.toString()
        } else if (digits.length == 6) {
            LocalDate.of(2000 + digits.take(2).toInt(), digits.substring(2, 4).toInt(), digits.takeLast(2).toInt())
                .toString()
        } else null
    }.getOrNull()
}

@Composable internal fun Screen.EarbudDetails() {
    val canRead = s.ready && !s.preview && s.task == null
    if (canRead && !readOnly) LifecycleResumeEffect(s.session) {
        command("earbudInfo", "active" to true)
        onPauseOrDispose { command("earbudInfo", "active" to false) }
    }
    val details = if (canRead) s.device.optJSONObject("earbudInfo") else null
    key(s.session) {
        HardwareIdentity(details?.optJSONObject("identity") ?: JSONObject())
        details?.optJSONObject("readings")?.let { HardwareReadings(it) }
    }
}

@Composable private fun Screen.HardwareIdentity(id: JSONObject) {
    val rows = listOfNotNull(
        s.product.takeIf { it.isNotBlank() }?.let { tr("产品 ID", "Product ID") to it },
        s.artwork.str("colorName").trim().takeIf { s.color != null && it.isNotEmpty() }
            ?.let { tr("耳机配色", "Earbud color") to it },
        id.str("model").takeIf { it.isNotBlank() && it != s.name }?.let { tr("硬件型号", "Hardware model") to it },
        id.number("brand")?.takeIf { it in 0..254 }?.let { tr("品牌编号", "Brand ID") to it.toString() },
        productDate(id.str("productDate"))?.let { tr("生产日期", "Manufactured") to it },
    )
    val serials = listOf(
        Triple(tr("左耳", "Left earbud"), id.str("leftSn"), R.drawable.ic_live_left),
        Triple(tr("右耳", "Right earbud"), id.str("rightSn"), R.drawable.ic_live_right),
        Triple(tr("充电盒", "Case"), id.str("boxSn"), R.drawable.ic_live_case),
    ).filter { it.second.isNotBlank() }
    if (rows.isEmpty() && serials.isEmpty()) return
    val title = tr("序列号", "Serial numbers")
    var reveal by remember { mutableStateOf(false) }
    Section(tr("硬件信息", "Hardware"))
    kit.Panel {
        rows.forEachIndexed { index, (label, value) ->
            if (index > 0) kit.Divider()
            kit.Info(label, value = value)
        }
        if (serials.isNotEmpty()) {
            if (rows.isNotEmpty()) kit.Divider()
            kit.Link(title) { reveal = true }
        }
    }
    if (!readOnly && reveal && serials.isNotEmpty()) {
        val close = { reveal = false }
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { close() }
        kit.Dialog(title, null, close, actions = { DialogDone(close) }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                serials.forEachIndexed { index, (label, serial, icon) ->
                    if (index > 0) kit.Divider(0)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Glyph(icon, colors.primary, 17.dp)
                            kit.Label(label, size = 14, color = colors.muted)
                        }
                        SelectionContainer { kit.Label(serial, size = 16, bold = true) }
                    }
                }
            }
        }
    }
}

private fun temperature(value: Any?): String? =
    (value as? Number)?.toDouble()?.takeIf { it in -40.0..100.0 }?.toString()?.removeSuffix(".0")

private fun readingSummary(part: JSONObject): String? {
    val values = listOfNotNull(
        part.number("percent")?.takeIf { it in 1..100 }?.let { "$it%" },
        part.number("voltageMv")?.takeIf { it in 2000..5000 }?.let { "$it mV" },
        temperature(part.opt("temperatureC"))?.let { "$it °C" },
        part.number("rssi")?.takeIf { it in -126..-1 }?.let { tr("耳间信号 $it dBm", "Inter-earbud signal $it dBm") },
    )
    val range = part.optJSONArray("temperatureRangeC")?.let {
        val low = temperature(it.opt(0)) ?: return@let null
        val high = temperature(it.opt(1)) ?: return@let null
        val text = if (low == high) "$low °C" else "$low–$high °C"
        tr("历史温度 $text", "Temperature history $text")
    }
    return listOfNotNull(values.joinToString(" · ").ifEmpty { null }, range)
        .joinToString("\n").ifEmpty { null }
}

@Composable private fun HardwareReadings(readings: JSONObject) {
    val rows = listOf(
        "left" to tr("左耳", "Left earbud"),
        "right" to tr("右耳", "Right earbud"),
        "buds" to tr("耳机", "Earbuds"),
        "box" to tr("充电盒", "Case"),
        "usb" to tr("USB 接口", "USB port"),
    ).mapNotNull { (key, title) ->
        readings.optJSONObject(key)?.let(::readingSummary)?.let { title to it }
    }
    if (rows.isEmpty()) return
    Section(tr("设备读数", "Device readings"))
    kit.Panel {
        rows.forEachIndexed { index, (title, summary) ->
            if (index > 0) kit.Divider()
            kit.Info(title, summary = summary)
        }
    }
}
