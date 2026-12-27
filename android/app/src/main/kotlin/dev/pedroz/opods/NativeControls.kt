package dev.pedroz.opods

import org.json.JSONObject

/** Settings identifies a choice by its position. Keep the confirmed source and
 * exact protocol targets with the row, including when several modes share an icon. */
internal data class NativeControl(
    val id: String,
    val title: String,
    val options: List<String>,
    val index: Int,
    val enabled: Boolean,
    val key: String,
    val source: Int,
    val targets: List<Int>,
    val offOnly: Boolean,
    val summary: String? = null,
)

internal object NativeControls {
    private val binary = listOf(0, 1)
    private val noiseModes = listOf(5, 1, 2, 10)
    private val spatialModes = listOf(0, 1, 2)

    fun rows(snapshot: JSONObject): List<NativeControl> {
        if (!snapshot.optBoolean("ready") || !snapshot.optBoolean("verified") ||
            !snapshot.optBoolean("controlsReady")) return emptyList()
        val controls = snapshot.optJSONObject("controls") ?: return emptyList()
        val pending = QuickActions.pendingKeys(snapshot)
        val available = !snapshot.optBoolean("findPhone") && QuickActions.activeTask(snapshot) == null
        fun value(key: String) = controls.optJSONObject(key)?.number("value")

        fun row(id: String, title: String, vararg keys: String): NativeControl? {
            val key = keys.firstOrNull { value(it) != null } ?: return null
            val source = value(key) ?: return null
            val values = controls.obj(key).arr("options")
            val allowed = List(values.length()) { values.optInt(it, -1) }
            if (source !in allowed) return null
            val targets: List<Int>
            val options: List<String>
            val index: Int
            when (key) {
                "anc" -> {
                    val group = when (source) {
                        3, 4, 7, 8 -> 5
                        6 -> 2
                        else -> source
                    }
                    val groups = noiseModes.filter { noiseTarget(it, allowed, null) != null }
                    targets = groups.map { requireNotNull(noiseTarget(it, allowed, null)) }
                    options = groups.map(::noiseName)
                    index = groups.indexOf(group)
                }
                "spatial" -> {
                    targets = spatialModes.filter(allowed::contains)
                    options = targets.map {
                        when (it) {
                            0 -> tr("关闭", "Off")
                            1 -> tr("固定", "Fixed")
                            else -> tr("头部追踪", "Head tracking")
                        }
                    }
                    index = targets.indexOf(source)
                }
                else -> {
                    if (source !in binary || !allowed.containsAll(binary)) return null
                    targets = binary
                    options = emptyList()
                    index = source
                }
            }
            if (index < 0 || targets.size < 2) return null

            // Settings cannot ask permission to turn off another feature. A
            // conflicting feature may still be switched off explicitly.
            val conflict = controlConflicts(snapshot, key).firstOrNull { it in pending || (value(it) ?: 0) > 0 }
            // Match the engine's Hi-Res write gate when the earbud reports a codec mask.
            val codecBlocked = key == "hires" && value("codecs") != null && when (value("codec")) {
                3, 7, 8 -> false
                else -> true
            }
            val offOnly = conflict != null || codecBlocked
            val enabled = available && keys.none(pending::contains) &&
                (!offOnly || source != 0 && 0 in targets)
            val summary = when {
                enabled || options.isNotEmpty() -> null
                codecBlocked -> tr("当前蓝牙编码不支持 Hi-Res", "Unavailable with the current Bluetooth codec")
                conflict != null && conflict !in pending ->
                    tr("请先关闭${controlName(conflict)}", "Turn off ${controlName(conflict)} first")
                else -> null
            }
            return NativeControl(id, title, options, index, enabled, key, source, targets, offOnly, summary)
        }

        return listOfNotNull(
            row("anc", tr("降噪模式", "Noise control"), "anc"),
            row("spatial", controlName("spatial"), "spatial", "surround"),
            row("game", tr("低延迟", "Low latency"), "game", "gaming"),
            row("wind", tr("智能抗风噪", "Smart wind noise reduction"), "windPlus", "wind"),
            row("hires", "Hi-Res", "hires"),
        )
    }

    fun command(snapshot: JSONObject, shown: NativeControl, index: Int): JSONObject? {
        if (!shown.enabled || index == shown.index) return null
        val target = shown.targets.getOrNull(index) ?: return null
        if (shown.offOnly && target != 0 || shown !in rows(snapshot)) return null
        return json("op" to "change", "key" to shown.key, "value" to target)
    }
}
