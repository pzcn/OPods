package dev.pedroz.opods

data class NotifConfig(
    val titleAnc: Boolean = true,
    val showBuds: Boolean = true,
    val showCase: Boolean = true,
    val showWear: Boolean = false,
    val showAnc: Boolean = false,
    val showCodec: Boolean = false,
    val showProgress: Boolean = false,
    val actions: List<String> = QuickActions.defaults,
    val lowThreshold: Int = 15,
    val lowAlert: Boolean = true,
    val fallAlert: Boolean = true,
    val postureAlert: Boolean = true,
)

internal data class CardContent(
    val title: String, val body: String, val subText: String?, val icon: LiveIcon, val progress: Int?,
    val summary: String = body,
)

internal fun LiveIcon.accent(seed: Int): Int = when (this) {
    LiveIcon.ALERT -> 0xffba342d.toInt()
    LiveIcon.RING -> 0xffa85b00.toInt()
    LiveIcon.CHARGING -> 0xff167444.toInt()
    else -> seed
}

object CardLogic {
    internal fun content(
        model: String, readings: LiveReadings, config: NotifConfig,
        lastCase: Int? = null, chip: LiveChip? = null,
    ): CardContent {
        val power = readings.power
        val (left, right, box) = power
        val codec = if (config.showCodec) codecName(readings.codec) else null
        val ringing = when {
            readings.findPhone && readings.findBuds -> tr("双端响铃中", "Phone and earbuds ringing")
            readings.findPhone -> tr("手机响铃中", "Phone ringing")
            readings.findBuds -> tr("耳机响铃中", "Earbuds ringing")
            else -> null
        }
        if (ringing != null) return CardContent(ringing, model, null, LiveIcon.RING, null)

        val threshold = config.lowThreshold
        val low = config.lowAlert || chip?.icon == LiveIcon.ALERT
        val lowLeft = low && power.sides and 1 != 0 && !left.charging && (left.percent ?: 101) <= threshold
        val lowRight = low && power.sides and 2 != 0 && !right.charging && (right.percent ?: 101) <= threshold
        val warning = when {
            chip == LiveChip.DROP -> tr("耳机疑似掉落", "An earbud may have fallen out")
            lowLeft && lowRight -> tr("双耳低电量", "Both batteries low")
            lowLeft -> tr("左耳低电量", "Left battery low")
            lowRight -> tr("右耳低电量", "Right battery low")
            low && config.showCase && !box.charging && (box.percent ?: 101) <= threshold -> tr("充电盒低电量", "Case battery low")
            else -> null
        }
        val icon = when {
            warning != null -> LiveIcon.ALERT
            left.charging && right.charging -> LiveIcon.CHARGING
            else -> LiveIcon.BUDS
        }
        val progress = if (config.showProgress) listOfNotNull(
            left.percent.takeIf { power.sides and 1 != 0 },
            right.percent.takeIf { power.sides and 2 != 0 },
        ).minOrNull() else null
        fun text(compact: Boolean) = body(
            left.percent, right.percent, box.percent, left.wear, right.wear,
            left.charging, right.charging, box.charging, readings.anc, config, lastCase,
            compact = compact,
        )
        return CardContent(
            warning ?: title(model, readings.anc, config), text(compact = false),
            if (warning == null) codec else listOfNotNull(model, codec).joinToString(" · "),
            icon, progress, summary = text(compact = true),
        )
    }
    fun title(model: String, ancMode: Int?, config: NotifConfig): String {
        val mode = ancMode?.takeIf { config.titleAnc }?.let(::noise)
        return if (mode == null) model else "$model · $mode"
    }

    fun body(
        left: Int?,
        right: Int?,
        casePercent: Int?,
        leftWear: Int?,
        rightWear: Int?,
        leftCharge: Boolean,
        rightCharge: Boolean,
        caseCharge: Boolean,
        ancMode: Int?,
        config: NotifConfig,
        lastCasePercent: Int? = null,
        compact: Boolean = false,
    ): String {
        // The collapsed notification keeps the readings together. Expanded
        // rows have room for the earbud name and the full wear state.
        fun part(name: String, percent: Int?, wear: Int?, charging: Boolean): String {
            val value = percent?.let { "$it%" } ?: "—"
            val state = when {
                !config.showWear -> null
                charging -> if (compact) tr("充电", "⚡") else tr("充电中", "Charging")
                wear == null -> null
                wear and 2 != 0 -> if (compact) tr("已戴", "in") else tr("佩戴中", "Worn")
                wear and 1 != 0 -> if (compact) tr("未戴", "out") else tr("未佩戴", "Not worn")
                else -> tr("盒内", "In case")
            }
            if (state == null) return "$name $value"
            return if (compact) tr("$name$value $state", "$name $value $state") else "$name $value · $state"
        }
        val battery = buildList {
            if (config.showBuds) {
                add(part(if (compact) tr("左", "L") else tr("左耳", "Left"), left, leftWear, leftCharge))
                add(part(if (compact) tr("右", "R") else tr("右耳", "Right"), right, rightWear, rightCharge))
            }
            if (config.showCase) {
                val name = if (compact) tr("盒", "Case") else tr("充电盒", "Case")
                if (casePercent == null && lastCasePercent != null) {
                    add(if (compact) tr("盒 上次 $lastCasePercent%", "Case last $lastCasePercent%") else tr("充电盒 $lastCasePercent%（上次）", "Case $lastCasePercent% (last seen)"))
                } else {
                    add(part(name, casePercent, null, casePercent != null && caseCharge))
                }
            }
        }
        val power = battery.joinToString(if (config.showWear && !compact) "\n" else "  ")
        val mode = ancMode?.takeIf { config.showAnc }?.let(::noise)
        if (power.isEmpty()) return mode ?: tr("已连接", "Connected")
        if (mode == null) return power
        return if (compact) "$power · $mode" else "$power\n$mode"
    }

    fun nextNoise(current: Int, allowed: List<Int>): Int? {
        if (!isKnownNoiseMode(current)) return null
        // A headset may expose specific strengths but no generic ANC command.
        val index = noiseGroups.indexOf(noiseFamily(current))
        if (index < 0) return null
        for (offset in 1 until noiseGroups.size) {
            val group = noiseGroups[(index + offset) % noiseGroups.size]
            noiseTarget(group, allowed)?.let { return it }
        }
        return null
    }

    private val noiseGroups = listOf(1, 5, 10, 2)

    fun noise(mode: Int): String? = when (mode) {
        1 -> tr("降噪关", "ANC off")
        2 -> tr("通透", "Transparency")
        6 -> tr("人声增强", "Voice boost")
        3 -> tr("轻度降噪", "Light ANC")
        4 -> tr("深度降噪", "Deep ANC")
        5 -> tr("降噪开", "ANC")
        7 -> tr("智能降噪", "Smart ANC")
        8 -> tr("中度降噪", "Moderate ANC")
        10, in adaptiveLevels -> noiseName(10)
        else -> null
    }

    fun codecName(code: Int?): String? = when (code) {
        1 -> "SBC"
        2 -> "AAC"
        3 -> "LDAC"
        7 -> "LHDC"
        8 -> "LHDC V5"
        else -> null
    }
}
