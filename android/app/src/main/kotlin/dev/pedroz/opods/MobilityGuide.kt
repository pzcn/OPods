package dev.pedroz.opods

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

private val MobilityDirection.interval: String
    get() = referenceRange.let { "${it.first}–${it.last}°" }

@Composable internal fun MobilityBandLabel(item: MobilityDirection, value: Int) {
    val note = when (item.band(value)) {
        MobilityBand.Below -> tr("低于参考", "Below range")
        MobilityBand.Within -> tr("参考范围内", "In range")
        MobilityBand.Above -> tr("高于参考", "Above range")
        null -> return
    }
    kit.Label("$note · ${item.interval}", Modifier.padding(top = 4.dp), 12, colors.muted)
}

private fun symmetryNotes(values: Map<String, Int>): List<String> = MobilityPair.entries.mapNotNull { pair ->
    val left = values[pair.left.key] ?: return@mapNotNull null
    val right = values[pair.right.key] ?: return@mapNotNull null
    val symmetric = pair.symmetric(left, right) ?: return@mapNotNull null
    val move = if (pair == MobilityPair.Rotation) tr("转头", "Rotation") else tr("侧屈", "Side bend")
    val difference = abs(left - right)
    val label = if (symmetric) tr("对称性良好", "Similar sides") else tr("轻微不对称", "Slight asymmetry")
    tr("${move}左右相差 $difference° · $label", "$move · $difference° apart · $label")
}

@Composable internal fun Screen.MobilityGuide(values: Map<String, Int>, history: Boolean = false) {
    var open by remember(values) { mutableStateOf(false) }
    val notes = symmetryNotes(values)
    val summary = if (!history && notes.isNotEmpty()) notes.joinToString("\n") else null
    kit.Link(tr("成人活动度参考", "Adult range of motion"), summary, icon = R.drawable.ic_health_ruler) { open = true }
    if (open) {
        val browser = LocalUriHandler.current
        val close = { open = false }
        kit.Dialog(tr("活动度解读", "Understanding your results"), null, close, actions = { DialogDone(close) }) {
            var index by remember { mutableIntStateOf(0) }
            val age = MobilityAge.entries[index]
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    kit.Label(tr("研究年龄组（岁）", "Study age group (years)"), bold = true)
                    SegmentedTabs(MobilityAge.entries.map { it.years }, index) { index = it }
                    kit.Label(tr("切换年龄组只影响组均值。", "Only the mean changes with the age group."),
                        size = 13, color = colors.muted)
                }
                ComparisonTable(values, age)
                kit.Label(
                    mobilityAdvice(values),
                    Modifier.fillMaxWidth().background(colors.primarySoft, RoundedCornerShape(14.dp)).padding(12.dp),
                    size = 14, color = colors.text,
                )
                if (notes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        kit.Label(tr("左右对称性", "Left and right"), bold = true)
                        notes.forEach { kit.Label(it, size = 14) }
                        kit.Label(
                            tr("以较小一侧的角度为基准，左右转头相差不超过 15%、左右侧屈相差不超过 10% 时，显示对称性良好。",
                                "The sides are rated similar if the difference is at most 15% of the smaller angle for rotation or 10% for side bending."),
                            size = 13, color = colors.muted,
                        )
                    }
                }
                kit.Divider(0)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    kit.Label(tr("组均值来源", "Source of group means"), bold = true)
                    kit.Label(
                        tr("2014 年的研究用颈部量角仪测量了 400 名无颈部不适的成年人，每组 100 人。耳机测量方式不同，结果仅供参考。",
                            "A 2014 study used a CROM instrument to measure 400 adults without neck symptoms, 100 per group. Earbuds measure differently, so use these figures as a guide."),
                        size = 13, color = colors.muted,
                    )
                    kit.Link(
                        tr("查看研究", "View study"),
                        "Swinkels & Swinkels-Meewisse",
                        icon = R.drawable.ic_dash_guide,
                    ) {
                        try {
                            browser.openUri("https://pubmed.ncbi.nlm.nih.gov/24573069/")
                        } catch (_: IllegalArgumentException) {
                            message(tr("无法打开浏览器，请搜索 PMID 24573069", "Could not open a browser. Search for PMID 24573069."))
                        }
                    }
                }
            }
        }
    }
}

internal fun mobilityAdvice(values: Map<String, Int>): String {
    val advice = when {
        values[MobilityDirection.Forward.key] == 90 ->
            tr("前屈 90° 读数已保留，暂不评价这一项。请检查耳机佩戴和水平校准，无需追求这个角度。",
                "The 90° flexion reading is kept without a rating. Check fit and calibration. Do not try to reach this angle.")
        values.values.any { it !in 1..180 } -> tr("部分角度无法比较。下次检测前，请检查耳机佩戴和水平校准。",
            "Some readings cannot be compared. Check earbud fit and calibration before your next assessment.")
        MobilityPair.entries.any { it.symmetric(values[it.left.key], values[it.right.key]) == false } ->
            tr("左右有差异时，不必强求两侧角度相同。下次检测时放松双肩，从正中开始。",
                "Do not force both sides to match. Next time, relax your shoulders and start facing forward.")
        MobilityDirection.entries.any { it.band(values[it.key]) == MobilityBand.Below } ->
            tr("一次读数偏低不能说明颈椎异常。可在相同佩戴和坐姿下对比自己的记录。",
                "One low reading cannot diagnose a neck problem. Compare your records using the same fit and seated posture.")
        else -> tr("在舒适范围内活动即可，无需追求更大角度。", "Stay within a comfortable range. There is no need to aim for a larger angle.")
    }
    return advice + tr("如有疼痛或头晕，请停止检测。", " Stop if you feel pain or dizziness.")
}

@Composable private fun ComparisonTable(values: Map<String, Int>, age: MobilityAge) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // On narrow dialogs keep all three numeric columns aligned and give the motion its own line.
        val stacked = maxWidth < with(LocalDensity.current) { 14.sp.toDp() * (if (NativeLanguage.english) 18 else 15) }
        @Composable fun line(name: String, result: String, range: String, mean: String, header: Boolean = false) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (stacked && !header) kit.Label(name, size = 14, bold = true)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val size = if (header) 12 else 14
                    if (!stacked) kit.Label(name, Modifier.weight(1.4f), size, if (header) colors.muted else colors.text)
                    kit.Label(result, Modifier.weight(.86f), size, if (header || result == "—") colors.muted else colors.primary, bold = !header)
                    kit.Label(range, Modifier.weight(1.2f), size, colors.muted)
                    kit.Label(mean, Modifier.weight(.88f), size, if (header) colors.muted else colors.text)
                }
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            line(tr("方向", "Motion"), tr("本次", "Yours"), tr("参考区间", "Range"), tr("组均值", "Mean"), header = true)
            kit.Divider(0)
            assessmentOrder.forEach { item ->
                line(item.label, values[item.key]?.let { "$it°" } ?: "—", item.interval, "${age.mean(item)}°")
            }
        }
    }
}
