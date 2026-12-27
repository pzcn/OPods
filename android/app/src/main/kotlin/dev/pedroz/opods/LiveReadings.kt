package dev.pedroz.opods

import org.json.JSONObject
import kotlin.math.abs

internal enum class LiveIcon { BUDS, LEFT, RIGHT, CASE, CHARGING, ALERT, RING }
internal data class LiveChip(val text: String, val icon: LiveIcon = LiveIcon.BUDS) {
    companion object {
        val DROP get() = LiveChip(tr("疑似掉落", "Dropped"), LiveIcon.ALERT)
    }
}

internal val JSONObject.dropSeq: Long get() = optLong("dropSeq", 0L)

internal data class LivePart(val percent: Int?, val wear: Int?, val charging: Boolean) {
    val worn get() = !charging && wear != null && wear and 2 != 0
    val docked get() = charging || (wear != null && wear and 3 == 0)

    companion object {
        fun read(part: JSONObject?): LivePart {
            val percent = part?.optInt("percent", -1)?.takeIf { it in 1..100 }
            return LivePart(
                percent,
                part?.optInt("wear", -1)?.takeIf { it in 0..7 },
                percent != null && part.optBoolean("charging"),
            )
        }
    }
}

internal data class LivePower(val left: LivePart, val right: LivePart, val box: LivePart) {
    val worn get() = (if (left.worn) 1 else 0) + (if (right.worn) 2 else 0)
    val docked get() = left.docked && right.docked
    // A missing reading alone does not imply that the other ear is being worn.
    val sides get() = when {
        worn != 0 -> worn
        left.docked && !right.docked -> 2
        right.docked && !left.docked -> 1
        else -> 3
    }
    val gap get() = if (sides == 3 && left.percent != null && right.percent != null)
        abs(left.percent - right.percent) else null
    val caseChip get() = box.percent?.let { LiveChip("$it%", LiveIcon.CASE) }

    // Alert icons replace the case silhouette, so keep the subject in this label.
    fun lowCaseChip(threshold: Int) = box.percent
        ?.takeIf { !box.charging && it <= threshold }
        ?.let { LiveChip(tr("盒$it%", "Case$it%"), LiveIcon.ALERT) }

    fun battery(showBoth: Boolean): LiveChip? {
        val l = left.percent.takeIf { sides and 1 != 0 }
        val r = right.percent.takeIf { sides and 2 != 0 }
        return when {
            l != null && r != null -> {
                val text = if (showBoth) "$l·$r" else "${minOf(l, r)}%"
                LiveChip(text, if (left.charging && right.charging) LiveIcon.CHARGING else LiveIcon.BUDS)
            }
            l != null -> LiveChip("$l%", LiveIcon.LEFT)
            r != null -> LiveChip("$r%", LiveIcon.RIGHT)
            else -> null
        }
    }

    fun lowChip(threshold: Int): LiveChip? {
        val l = left.percent.takeIf { sides and 1 != 0 && !left.charging }
        val r = right.percent.takeIf { sides and 2 != 0 && !right.charging }
        val low = minOf(l ?: 101, r ?: 101)
        if (low > threshold) return null
        val side = when {
            l == r -> tr("双耳", "LR ")
            low == l -> tr("左耳", "L ")
            else -> tr("右耳", "R ")
        }
        return LiveChip("$side$low%", LiveIcon.ALERT)
    }
}

internal data class LiveReadings(
    val power: LivePower,
    val anc: Int?,
    val game: Int?,
    val spatial: Int?,
    val surround: Int?,
    val wind: Int?,
    val eq: Int?,
    val codec: Int?,
    val peers: Int?,
    val findPhone: Boolean,
    val findBuds: Boolean,
    val dropSeq: Long,
) {
    companion object {
        fun read(data: JSONObject): LiveReadings {
            val parts = data.optJSONArray("parts")
            fun part(index: Int) = LivePart.read(parts?.optJSONObject(index))
            val controls = data.optJSONObject("controls")
            fun value(key: String) = controls?.optJSONObject(key)?.optInt("value", -1)?.takeIf { it >= 0 }
            fun binary(value: Int?) = value?.takeIf { it in 0..1 }
            val spatial = value("spatial")
            val peers = data.optJSONArray("peers")?.takeIf { it.length() > 0 }
            return LiveReadings(
                LivePower(part(0), part(1), part(2)),
                value("anc")?.takeIf(::isKnownNoiseMode), binary(value("game") ?: value("gaming")),
                spatial?.takeIf { it in 0..2 }, if (spatial == null) binary(value("surround")) else null,
                binary(value("wind")), value("eq"), value("codec"),
                peers?.let { list ->
                    (0 until list.length()).count {
                        val peer = list.optJSONObject(it)
                        peer != null && !peer.optBoolean("local") && peer.optBoolean("connected")
                    }
                },
                data.optBoolean("findPhone"), value("ring") == 1,
                data.dropSeq,
            )
        }

        // Compact names indexed by vendor mode ID, independent of each model's EQ slot.
        private val eqNames = listOf(
            null, "经典" to "Classic", "动感低音" to "Bass", "清澈人声" to "Vocal",
            "明亮通透" to "Bright", "默认音效" to "Default", "淳朴悠然" to "Natural",
            "温暖轻柔" to "Warm", "澎湃爽朗" to "Bold", "纯粹原音" to "Pure", "久石让" to "Hisaishi",
            "均衡" to "Balance", "深海低音" to "Deep", "明快清亮" to "Clear", "纯净人声" to "Vocal",
            "微醺柔音" to "Soft", "怀旧经典" to "Retro", "均衡" to "Balance", "破晓曙光" to "Dawn",
            "汉斯季默" to "Zimmer", "自然竹韵" to "Bamboo", "灿烂朝霞" to "Sunrise",
            "纯粹原音" to "Pure", "澎湃爽朗" to "Bold", "悠扬开阔" to "Open", "幻紫星河" to "Galaxy",
            "至臻原音" to "Pure", "高清解析" to "Hi-Res", "纯享人声" to "Vocal", "澎湃低音" to "Bass",
            "丹拿特调" to "Dynaudio", "脉冲低音" to "Pulse", "悠扬人声" to "Vocal",
            "星河独白" to "Galaxy", "活力动感" to "Dynamic", "默认音效" to "Default",
            "淳朴悠然" to "Natural", "温暖轻柔" to "Warm", "澎湃爽朗" to "Bold", "纯粹原音" to "Pure",
            "丹拿人声" to "Vocal", "清晰通透" to "Clear", "丹拿原声" to "Pure", "高解析" to "Hi-Res",
            "丹拿低音" to "Bass", "丹拿经典" to "Classic", "清亮高音" to "Treble",
        )

        private fun eqLabel(data: JSONObject, slot: Int): String {
            val mode = data.optJSONObject("eqModes")?.optInt(slot.toString(), -1) ?: -1
            eqNames.getOrNull(mode)?.let { (zh, en) -> return tr(zh, en) }
            val curves = data.optJSONArray("curves")
            if (curves != null && (0 until curves.length()).any { curves.optJSONObject(it)?.optInt("id", -1) == slot })
                return tr("自定义", "Custom")
            return tr("音效切换", "EQ")
        }
    }

    fun noise(): String? = when (anc) {
        2 -> tr("通透", "Aware")
        3 -> tr("轻度降噪", "ANC low")
        4 -> tr("深度降噪", "ANC max")
        6 -> tr("人声增强", "Voice")
        7 -> tr("智能降噪", "Smart")
        8 -> tr("中度降噪", "ANC mid")
        10, in adaptiveLevels -> tr("自适应", "Auto")
        1, 5 -> CardLogic.noise(anc)
        else -> null
    }

    // Capability queries complete independently after the first battery packet.
    // A first reading is a baseline, never evidence of a user action.
    fun change(old: LiveReadings, data: JSONObject, options: LiveOptions): String? {
        fun changed(before: Int?, after: Int?) = before != null && after != null && before != after
        if (old.anc != null && anc != null && old.anc != anc) {
            val before = noiseFamily(old.anc)
            val after = noiseFamily(anc)
            val levelChange = before == after && (after == 5 || after == 10)
            val key = if (levelChange) "strength" else "anc"
            if (options.enabled(key)) {
                if (anc == 1 && before == 2) return tr("通透关", "Off")
                if (anc == 1 && before == 10) return tr("自适应关", "Off")
                if (levelChange && anc in adaptiveLevels) return noiseName(anc)
                noise()?.let { return it }
            }
        }
        if (options.enabled("game") && changed(old.game, game) && game in 0..1)
            return if (game == 1) tr("低延迟开", "Low lag") else tr("低延迟关", "Lag off")
        if (options.enabled("spatial")) {
            if (changed(old.spatial, spatial)) return when (spatial) {
                0 -> tr("空间关", "3D off")
                1 -> tr("固定声场", "Fixed")
                2 -> tr("头部追踪", "Tracked")
                else -> null
            }
            if (old.spatial == null && spatial == null && changed(old.surround, surround))
                return if (surround == 1) tr("空间开", "3D on") else tr("空间关", "3D off")
        }
        if (options.enabled("wind") && changed(old.wind, wind) && wind in 0..1)
            return if (wind == 1) tr("抗风噪开", "Wind on") else tr("抗风噪关", "Wind off")
        if (options.enabled("eq") && eq != null && changed(old.eq, eq)) return eqLabel(data, eq)
        if (options.enabled("codec") && changed(old.codec, codec)) return CardLogic.codecName(codec)
        if (options.enabled("peers") && peers != null && old.peers != null && peers != old.peers)
            return if (peers > old.peers) tr("设备接入", "Added") else tr("设备断开", "Removed")
        return null
    }
}
