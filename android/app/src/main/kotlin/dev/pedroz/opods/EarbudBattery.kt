package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONObject

// These records come directly from the connected earbuds. The local chart's range
// and connection-time axis do not apply to them.
@Composable internal fun Screen.EarbudBatteryHistory() {
    if (!s.ready || s.preview) return
    if (!readOnly && s.task == null) LaunchedEffect(s.session) {
        command("earbudBatteryHistory")
    }
    val history = s.device.optJSONObject("earbudBattery") ?: return
    val groups = remember(history, NativeLanguage.english) {
        listOf("health", "fastDrop", "charge").mapNotNull { type ->
            val rows = history.arr(type).objects().mapNotNull { batteryRecord(type, it) }
            if (rows.isEmpty()) null else type to rows
        }
    }
    if (groups.isEmpty()) return
    Section(tr("耳机电池记录", "Earbud battery records"))
    for ((type, rows) in groups) key(s.session, type) {
        val title = batteryRecordTitle(type)
        val icon = when (type) {
            "health" -> R.drawable.ic_dash_power
            "fastDrop" -> R.drawable.ic_dash_history
            else -> R.drawable.ic_dash_bolt
        }
        kit.Panel {
            Row(Modifier.padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph(icon, colors.primary)
                kit.Label(title, size = 16, bold = true)
            }
            BatteryRecords(rows.take(2))
            if (rows.size > 2) {
                kit.Divider()
                kit.Link(tr("查看全部 ${rows.size} 条", "View all ${rows.size} records")) {
                    batteryRecordType.value = type
                    go(Page.BatteryRecords)
                }
            }
        }
    }
}

internal fun batteryRecordTitle(type: String) = when (type) {
    "health" -> tr("电池健康", "Battery health")
    "fastDrop" -> tr("异常掉电", "Rapid drain")
    "charge" -> tr("充电记录", "Charging history")
    else -> Page.BatteryRecords.title
}

@Composable internal fun Screen.EarbudBatteryRecords() {
    val type = batteryRecordType.value
    if (!s.ready || s.preview || type.isEmpty()) {
        Hint(tr("耳机连接已变化", "Earbuds changed"))
        return
    }
    val history = s.device.optJSONObject("earbudBattery")
    val rows = remember(type, history, NativeLanguage.english) {
        history?.arr(type)?.objects()?.mapNotNull { batteryRecord(type, it) }.orEmpty()
    }
    if (rows.isEmpty()) Hint(tr("暂无记录", "No records yet"))
    else kit.Panel { BatteryRecords(rows) }
}

private data class BatteryRecord(val value: String, val detail: String)

private val recordDate = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun batteryRecord(type: String, row: JSONObject): BatteryRecord? {
    fun percent(key: String) = row.number(key)?.takeIf { it in 0..100 }
    val start = percent("startPercent")
    val end = percent("endPercent")
    val value = when (type) {
        "health" -> listOfNotNull(
            percent("healthPercent")?.let { "$it%" },
            row.number("cycles")?.takeIf { it >= 0 }?.let {
                tr("循环 $it 次", if (it == 1) "1 cycle" else "$it cycles")
            },
        ).joinToString(" · ").ifEmpty { return null }
        "fastDrop" -> if (start != null && end != null && start > end) "$start% → $end%"
            else percent("dropPercent")?.takeIf { it > 0 }?.let { tr("下降 $it%", "$it% drop") } ?: return null
        "charge" -> if (start != null && end != null && start < end) "$start% → $end%" else return null
        else -> return null
    }
    val detail = listOfNotNull(
        when (row.str("side")) {
            "left" -> tr("左耳", "Left")
            "right" -> tr("右耳", "Right")
            else -> null
        },
        row.optLong("timestampSeconds").takeIf { it in 1..253_402_300_799L }
            ?.let { Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).format(recordDate) },
        row.number("durationSeconds")?.takeIf { it > 0 }?.let(::healthDuration),
    ).joinToString(" · ")
    return BatteryRecord(value, detail)
}

@Composable private fun BatteryRecords(rows: List<BatteryRecord>) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        rows.forEachIndexed { i, row ->
            if (i > 0) HealthDivider()
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                if (row.detail.isNotEmpty()) kit.Label(row.detail, Modifier.padding(end = 8.dp), 13, colors.muted)
                kit.Label(row.value, size = 15, bold = true)
            }
        }
    }
}
