package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

internal fun codec(n: Int?) = codecLabel(n) ?: "—"

private fun codecLabel(n: Int?) = when (n) {
    1 -> "SBC"; 2 -> "AAC"; 3 -> "LDAC"; 4 -> "aptX"; 5 -> "aptX HD"; 6 -> "aptX Adaptive"
    7 -> "LHDC"; 8 -> "LHDC V5"; else -> null
}

internal fun gameSoundLabel(target: Int): String? = when (target) {
    0 -> tr("关闭", "Off")
    1 -> tr("和平精英音效", "Peacekeeper Elite")
    3 -> tr("射击游戏音效", "FPS shooter")
    else -> null
}

private fun PodsState.eqLabel(target: Int): String? {
    device.arr("curves").objects().firstOrNull { it.number("id") == target }?.let {
        return it.str("name").ifBlank { tr("自定义", "Custom") }
    }
    val modes = device.obj("eqModes")
    modes.number(target.toString())?.let { return presetName(it) }
    // Older profiles supply preset slots without names. Never use a raw slot as a label.
    if (modes.length() != 0) return null
    val slots = options("eq").distinct().filter { it >= 0 }.sorted()
    val letter = ('A'..'Z').elementAtOrNull(slots.indexOf(target)) ?: return null
    return tr("预设 $letter", "Preset $letter")
}

internal fun PodsState.optionName(key: String, target: Int): String {
    optionLabel(key, target)?.let { return it }
    if (key.startsWith("gesture.")) readOnlyActionName(target)?.let { return it }
    return tr("耳机当前设置", "Set on earbuds")
}

// Preserve the protocol snapshot. Only offer targets that we can describe to the user.
internal fun PodsState.visibleOptions(key: String): List<Int> {
    val values = options(key).distinct()
    return when (key) {
        in levels, "dialogDelay" -> values
        "anc" -> values.filter(::isKnownNoiseMode)
        else -> values.filter { optionLabel(key, it) != null }
    }
}

internal fun PodsState.optionLabel(key: String, target: Int): String? {
    return when {
        key == "anc" -> target.takeIf(::isKnownNoiseMode)?.let(::noiseOptionName)
        key == "codec" || key == "earbudCodec" -> codecLabel(target)
        key == "headAction" -> when (target) {
            0 -> tr("点头接听，摇头拒接", "Nod to answer, shake to decline")
            1 -> tr("摇头接听，点头拒接", "Shake to answer, nod to decline")
            else -> null
        }
        key == "dialogDelay" -> if (target == 0) tr("不自动恢复", "Manual") else tr("$target 秒", "$target s")
        key == "prompt" && device.optBoolean("promptVolumePercent") -> "${target * 10}%"
        key == "tapLevel" && target == device.number("tapDefault") -> tr("$target（默认）", "$target (default)")
        key in levels -> target.toString()
        key == "eq" -> eqLabel(target)
        key.startsWith("gesture.") -> actionName(if (target in 4..5 && controls.obj(key).optBoolean("oldTracks")) target + 1 else target)
        key == "spatial" -> when (target) {
            0 -> tr("关闭", "Off")
            1 -> tr("固定声场", "Fixed")
            2 -> tr("头部追踪", "Head tracking")
            else -> null
        }
        key == "gameSound" -> gameSoundLabel(target)
        key == "priority" -> if (target == -1) tr("自动", "Auto")
            else device.arr("peers").optJSONObject(target)?.str("name")?.takeIf { it.isNotBlank() }
        key.startsWith("cycle") -> cycleBits.filter { target and it != 0 }
            .joinToString(" · ", transform = ::cycleLabel).ifEmpty { null }
        target in 0..1 && knownControlName(key) != null -> if (target == 1) tr("开启", "On") else tr("关闭", "Off")
        else -> null
    }
}

internal val cycleBits = listOf(2, 8, 16, 1, 4, 2048)
internal fun cycleLabel(bit: Int) = when (bit) {
    2 -> noiseName(5)
    8 -> tr("强降噪", "Deep ANC")
    16 -> tr("弱降噪", "Light ANC")
    1 -> noiseName(1)
    4 -> tr("通透", "Ambient")
    2048 -> noiseName(10)
    else -> "—"
}

private val levels = listOf("low", "mid", "high", "boost", "prompt", "tapLevel")
internal val audioKeys = listOf("eq", "spatial", "surround", "hires", "bass", "boost", "low", "mid", "high", "voice",
    "autoVolume", "smartVolume", "virtualBass", "hearingAid", "golden", "gameEq", "gameAudio", "gameSound")
private val gameKeys = listOf("gaming", "game", "gameAudio", "gameSound", "gameEq")
private val soundRows = listOf("spatial", "surround", "hires")
internal val equalizerAudioKeys = audioKeys - (soundRows + gameKeys + listOf("eq", "golden")).toSet()
private val noiseKeys = listOf("anc", "wind", "windPlus", "personalized", "conversation", "freeTalk", "dialogDelay", "personal")
internal fun PodsState.defaultControlDetail() = if (noiseKeys.any(keys::contains)) Page.Noise else Page.Device

@Composable internal fun Screen.Controls(page: Page, quick: String) {
    val keys = s.keys
    when (page) {
        Page.Quick -> {
            if (quick.isEmpty() || quick !in keys) Hint(tr("当前不可用", "Unavailable"))
            else if (quick == "anc") NoiseSettings()
            else kit.Panel {
                if (quick == "wind") listOf("wind", "windPlus").filter(keys::contains).forEach { Setting(it, icon = controlIcon(it)) }
                else Setting(quick)
            }
        }
        Page.Noise -> NoiseSettings(standalone = true)
        Page.Gestures -> DeviceGestures()
        Page.Peers -> Peers()
        Page.EQ -> Equalizer()
        Page.Game -> GameModePage()
        Page.Tones -> PromptTonesPage()
        Page.VoiceCommands -> VoiceCommandsPage()
        Page.BluetoothAudio -> BluetoothAudioPage()
        else -> ControlSections()
    }
}

@Composable private fun Screen.NoiseSettings(standalone: Boolean = false) {
    val extras = (noiseKeys - "anc").filter(s.keys::contains)
    val rows: @Composable () -> Unit = { extras.forEach { Setting(it, icon = controlIcon(it)) } }
    when {
        "anc" in s.keys && standalone -> BoxWithConstraints(Modifier.fillMaxWidth()) {
            NoiseCard(compactHeading = false, cardWidth = maxWidth, standalone = true,
                extra = rows.takeIf { extras.isNotEmpty() })
        }
        "anc" in s.keys -> NoiseCard(compactHeading = false, extra = rows.takeIf { extras.isNotEmpty() })
        extras.isNotEmpty() -> kit.Panel { rows() }
    }
}

private val fitRows = listOf("wear", "adaptiveEar", "holdVolume", "tapLevel", "nod", "headAction", "answer", "voiceCall", "callMic",
    "sleep", "fit")
private val toneKeys = listOf("prompt", "toneTheme")
private val connectionRows = listOf("ring", "phone", "lost", "swift")

@Composable private fun Screen.ControlSections() {
    if (s.deviceId.isBlank()) {
        kit.Panel {
            kit.Info(tr("尚未添加耳机", "No earbuds added yet"))
            kit.DetailLink(Page.Lobby, icon = R.drawable.ic_dash_bluetooth) { root(Page.Lobby) }
        }
        return
    }
    Section(tr("设备与健康", "Device & health"))
    ControlOverview()
    val keys = s.keys
    val noise = noiseKeys.any(keys::contains)
    val sound = soundRows.filter(keys::contains)
    val game = gameKeys.filter(keys::contains)
    val equalizer = equalizerAudioKeys.any(keys::contains) || "bands" in keys || "curves" in keys ||
        s.device.arr("bands").length() > 0 || s.device.arr("curves").length() > 0
    val golden = s.device.has("golden") || s.device.optJSONArray("hearing") != null || "hearing" in keys || "golden" in keys
    val showSound = "eq" in keys || equalizer || golden || sound.isNotEmpty() || game.isNotEmpty()
    if (noise || showSound) Section(tr("声音", "Sound"))
    if (noise && LocalSelectedDetail.current != null) kit.Panel {
        kit.DetailLink(Page.Noise, s.effective("anc")?.let { s.optionLabel("anc", it) },
            icon = controlIcon("anc")) { go(Page.Noise) }
    } else NoiseSettings()

    if (showSound) kit.Panel {
        if ("eq" in keys) MasterTuning()
        if (equalizer) {
            val current = s.effective("eq")?.takeIf { it !in s.options("eq") }
            kit.DetailLink(Page.EQ, current?.let { s.optionName("eq", it) }, enabled = s.online, icon = R.drawable.ic_dash_sliders) { go(Page.EQ) }
        }
        if (golden) kit.DetailLink(Page.Golden, icon = R.drawable.ic_dash_stars, enabled = s.online) { go(Page.Golden) }
        sound.forEach { Setting(it, icon = controlIcon(it)) }
        when {
            game.size == 1 && game.first() == "game" -> Setting("game", icon = R.drawable.ic_card_game)
            game.isNotEmpty() -> {
                val summary = buildList {
                    if (s.effective("gaming") == 1) add(tr("已开启", "On"))
                    else if (s.effective("game") == 1) add(tr("低延迟已开启", "Low latency"))
                    val soundType = s.effective("gameSound")?.takeIf { it > 0 }?.let(::gameSoundLabel)
                    if (soundType != null) add(soundType)
                    else if (s.effective("gameAudio") == 1) add(tr("音效强化", "Enhanced audio"))
                }.joinToString(" · ").ifEmpty { null }
                kit.DetailLink(Page.Game, summary, enabled = s.online, icon = R.drawable.ic_card_game) { go(Page.Game) }
            }
        }
    }

    val gestures = s.value("camera") != null || keys.any { it == "cycle" || it == "cycleRight" || it.isGestureKey() }
    val peers = "dual" in keys || "peers" in keys || s.device.arr("peers").length() > 0
    val known = audioKeys + noiseKeys + soundRows + gameKeys + fitRows + toneKeys + connectionRows + listOf("eco", "dual", "priority",
        "camera", "offlineZen", "voiceCommand", "codec", "codecs", "earbudCodec", "fitLeft", "fitRight", "personalSaved", "peers", "bands", "curves", "hearing")
    val other = keys.filter { it !in known && !it.contains('.') && !it.startsWith("posture") &&
        !it.startsWith("cycle") && knownControlName(it) != null }
    val fit = fitRows.filter(keys::contains) + other.sorted()
    val tones = toneKeys.any(keys::contains)
    val voice = "voiceCommand" in keys
    if (gestures || tones || voice || fit.isNotEmpty()) {
        Section(tr("操控与佩戴", "Controls and fit"))
        kit.Panel {
            if (gestures) kit.DetailLink(Page.Gestures, enabled = s.online, icon = R.drawable.ic_card_gestures) { go(Page.Gestures) }
            if (tones) kit.DetailLink(Page.Tones, enabled = s.online && toneKeys.any { s.value(it) != null },
                icon = R.drawable.ic_dash_bell) { go(Page.Tones) }
            if (voice) kit.DetailLink(Page.VoiceCommands, enabled = s.online && s.value("voiceCommand") != null,
                icon = controlIcon("voiceCommand")) { go(Page.VoiceCommands) }
            fit.forEach { Setting(it, icon = controlIcon(it)) }
        }
    }
    val connection = connectionRows.filter(keys::contains)
    Section(tr("连接与查找", "Connect and find"))
    kit.Panel {
        BluetoothAudioLink()
        if (peers) kit.DetailLink(Page.Peers, enabled = s.online, icon = R.drawable.ic_card_dual) { go(Page.Peers) }
        connection.forEach { Setting(it, icon = controlIcon(it)) }
    }
}

@Composable private fun Screen.GameModePage() {
    val keys = s.keys
    val core = listOf("gaming", "game").filter(keys::contains)
    val audio = listOf("gameAudio", "gameSound", "gameEq").filter(keys::contains)
    if (core.isEmpty() && audio.isEmpty()) {
        Hint(tr("当前耳机不支持游戏模式设置", "Game mode settings are unavailable for these earbuds"))
        return
    }
    if (core.isNotEmpty()) {
        Section(tr("模式与延迟", "Mode & latency"))
        kit.Panel {
            if ("gaming" in core) Setting("gaming", tr("游戏模式", "Game mode"), R.drawable.ic_card_game)
            if ("game" in core) Setting("game", tr("低延迟模式", "Low latency mode"), R.drawable.ic_dash_bolt)
        }
    }
    if (audio.isNotEmpty()) {
        Section(tr("游戏音效", "Game audio"))
        kit.Panel {
            if ("gameAudio" in audio) Setting("gameAudio", icon = R.drawable.ic_card_sound)
            if ("gameSound" in audio) Setting("gameSound", icon = R.drawable.ic_detail_eq)
            if ("gameSound" in audio) GameAudioAutomation()
            if ("gameEq" in audio) Setting("gameEq", icon = R.drawable.ic_card_sound)
        }
    }
    if ("game" in core) Hint(tr(
        "低延迟可单独开启。耗电略增，干扰较强时连接可能不稳。",
        "Low latency works independently. It uses more power and may be less stable in areas with interference.",
    ))
}

/** Slot zero is a real preset. Its sound depends on the device profile. */
@Composable private fun Screen.MasterTuning() = key(s.session, s.deviceId) {
    val current = s.effective("eq")
    val presets = s.visibleOptions("eq")
    val title = controlName("eq") + if ("eq" in s.busy) " …" else ""
    val icon = R.drawable.ic_control_tuning
    if (current == null || presets.isEmpty()) {
        kit.Link(title, null, enabled = false, icon = icon) {}
    } else {
        // Keep a current custom curve visible without adding it to the writable preset list.
        val choices = if (current in presets) presets else presets + current
        val labels = choices.map { s.optionName("eq", it) }
        kit.Choice(title, labels, choices.indexOf(current), enabled = s.canEdit("eq") && choices.size > 1,
            icon = icon, style = ChoiceStyle.Menu) {
            val target = choices[it]
            if (target != current && target in presets && s.accepts("eq", target)) {
                write("eq", target)
            }
        }
    }
}

internal fun controlIcon(key: String) = when (key) {
    "eq", "gameEq" -> R.drawable.ic_card_sound
    "game", "gaming" -> R.drawable.ic_card_game
    "windPlus" -> R.drawable.ic_tile_wind
    "conversation", "freeTalk", "dialogDelay" -> R.drawable.ic_control_chat
    "voiceCommand" -> R.drawable.ic_card_sound
    "personal", "personalized" -> R.drawable.ic_dash_stars
    "swift" -> R.drawable.ic_dash_bluetooth
    "phone" -> R.drawable.ic_card_phone
    "spatial", "surround" -> R.drawable.ic_tile_spatial
    "wear", "lost", "hires", "wind", "fit" -> cardIcon(key)
    "ring" -> R.drawable.ic_live_ring
    else -> R.drawable.ic_dash_sliders
}

@Composable internal fun Screen.Setting(
    k: String, title: String = controlName(k), icon: Int? = null, toggleSummary: String? = null,
    enableNotice: String? = null,
) = key(k, s.deviceId, s.session) {
    val actual = s.effective(k)
    val values = s.visibleOptions(k)
    var requested by remember { mutableStateOf<Int?>(null) }
    val editable = s.canEdit(k)
    val label = if (k in s.busy) "$title …" else title
    fun choose(v: Int) {
        if (v == actual) return
        if (v == 1 && enableNotice != null) vm.notify(enableNotice)
        if (v > 0 && s.activeConflicts(k).isNotEmpty()) requested = v
        else write(k, v)
    }
    requested?.let { v ->
        val active = s.activeConflicts(k)
        Confirm(title, tr("将同时关闭", "This also turns off") + " " + active.joinToString(tr("、", ", "), transform = ::controlName),
            { requested = null }) {
            if (s.accepts(k, v) && active.all { s.accepts(it, 0) }) {
                active.forEach { write(it, 0) }
                write(k, v)
            }
        }
    }
    when {
        k in tasks && (actual != null || s.canStop(k)) -> Task(k, icon)
        actual == null -> when {
            k in tasks -> kit.Link(label, null, enabled = false, icon = icon) {}
            k in levels -> kit.Info(label, value = null, icon = icon, enabled = false)
            k == "codec" -> kit.Info(label, value = "—", icon = icon, enabled = false)
            k.startsWith("gesture.") || k.startsWith("cycle") ||
                k in listOf("eq", "priority", "spatial", "anc", "gameSound", "dialogDelay", "headAction") ->
                kit.Link(label, null, enabled = false, icon = icon) {}
            else -> kit.Toggle(label, checked = false, enabled = false, icon = icon) {}
        }
        k == "codec" || values.none { it != actual } ->
            kit.Info(label, value = s.optionName(k, actual), icon = icon, locked = k != "codec" && values.isNotEmpty())
        k in levels && actual in values && values.size >= 2 -> {
            val ordered = values.sorted()
            kit.Range(label, ordered.indexOf(actual), ordered.map { s.optionName(k, it) }, editable) {
                choose(ordered[it])
            }
            if (k == "tapLevel") {
                val light = actual < (s.device.number("tapDefault") ?: actual)
                kit.Info(if (light) tr("力度较轻，触碰耳机时可能误触。", "Light taps may trigger accidental gestures.")
                    else tr("数值越大，双击和三击时需要的力度越大。", "Higher values require firmer double and triple taps."))
            }
        }
        values.toSet() == setOf(0, 1) && actual in values && !k.startsWith("gesture.") &&
            k !in listOf("eq", "priority", "spatial", "anc", "gameSound", "headAction") -> {
            kit.Toggle(label, actual == 1, summary = toggleSummary, enabled = editable, icon = icon) { choose(if (it) 1 else 0) }
        }
        else -> {
            val custom = if (k == "eq") s.device.arr("curves").objects().mapNotNull { it.number("id") } else emptyList()
            val options = (values + custom + actual).distinct()
            val style = when {
                k == "spatial" && options.size in 2..3 -> ChoiceStyle.Inline
                k.startsWith("gesture.") -> ChoiceStyle.CompactMenu
                k == "priority" || options.size > 6 -> ChoiceStyle.List
                else -> ChoiceStyle.Menu
            }
            kit.Choice(label, options.map { s.optionName(k, it) }, options.indexOf(actual), editable, icon, style) {
                choose(options[it])
            }
        }
    }
}

@Composable internal fun Screen.FinderDialog(dismiss: () -> Unit) {
    val active = s.canStop("ring")
    LaunchedEffect(s.session) {
        if (!s.preview && !active) command("refreshWear")
    }
    kit.Dialog(controlName("ring"), null, dismiss, actions = {
        DialogActions(tr("取消", "Cancel"),
            if (active) tr("停止响铃", "Stop ringing") else tr("双耳响铃", "Ring both"), dismiss, {
                write("ring", if (active) 0 else 1)
                dismiss()
            }, enabled = active || (s.ringReady && s.accepts("ring", 1)))
    }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            FinderIllustration(
                ringing = s.finderRinging,
                leftWorn = s.leftWorn,
                rightWorn = s.rightWorn,
                height = if (LocalDensity.current.fontScale > 1.15f) 96.dp else 136.dp,
            )
            Spacer(Modifier.height(12.dp))
            kit.Label(
                when {
                    s.anyWorn -> tr("请先摘下两只耳机", "Remove both earbuds first.")
                    !s.ringReady -> tr("请确认两只耳机都在盒外且未佩戴", "Make sure both earbuds are out of your ears and the case.")
                    else -> tr("响铃时请勿佩戴耳机", "Keep both earbuds out of your ears while ringing.")
                },
                size = 14,
                color = if (s.anyWorn) colors.error else colors.muted,
            )
        }
    }
}

@Composable internal fun Screen.Task(k: String, icon: Int? = null) {
    var asking by remember(s.session, k) { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(s.session, s.deviceId, k) {
        onPauseOrDispose {
            if (k == "postureCalibrate" || k == "ring") asking = false
            closeTask(k)
        }
    }
    val active = s.canStop(k)
    if (k == "ring") {
        LaunchedEffect(active, s.anyWorn) {
            if (active && s.anyWorn) write("ring", 0)
        }
    }
    val title = controlName(k)
    val info = when {
        active -> tr("停止", "Stop")
        k == "ring" || s.worn -> null
        else -> tr("请佩戴双耳", "Wear both earbuds")
    }
    kit.Link(title, info, active || s.canEdit(k), icon = icon) {
        if (active) write(k, 0) else asking = true
    }
    if (asking && k == "ring") {
        FinderDialog { asking = false }
    } else if (asking && k == "postureCalibrate") {
        PostureCalibrationDialog { asking = false }
    } else if (asking) {
        val statusPill = if (s.worn) tr("已佩戴双耳", "Both earbuds in")
        else tr("请佩戴双耳", "Wear both earbuds")
        val guide = when (k) {
            "personal" -> tr("请保持安静，校准时不要说话或调整耳机。", "Stay in a quiet place. Avoid talking or adjusting the earbuds during calibration.")
            else -> tr("轻旋耳塞使其贴合耳道，保持安静。", "Twist the earbuds gently for a snug seal and stay quiet.")
        }
        kit.Dialog(title, null, { asking = false }, actions = {
            DialogActions(tr("取消", "Cancel"), tr("确认", "Confirm"), { asking = false }, {
                asking = false
                write(k, 1)
            })
        }) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                TaskIllustration(task = k, active = false, height = 150.dp)
                Spacer(Modifier.height(12.dp))
                kit.Label(
                    statusPill,
                    Modifier.background(
                        if (s.worn) colors.primarySoft else colors.text.copy(.07f),
                        RoundedCornerShape(14.dp),
                    ).padding(horizontal = 12.dp, vertical = 5.dp),
                    size = 12,
                    color = if (s.worn) colors.primary else colors.muted,
                    bold = true,
                )
                Spacer(Modifier.height(10.dp))
                kit.Label(guide, size = 14, color = colors.muted)
            }
        }
    }
    if (k == "ring" && !asking && s.finderRinging) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            FinderIllustration(ringing = true, leftWorn = false, rightWorn = false, height = 100.dp)
        }
    }
    if (k != "ring" && k != "postureCalibrate" && active) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TaskIllustration(task = k, active = true, height = 142.dp)
            Spacer(Modifier.height(8.dp))
            kit.Label(
                if (k == "personal") tr("正在校准个性化降噪，请保持安静…", "Calibrating personalized ANC. Stay quiet…")
                else tr("正在检测耳塞贴合度，请保持安静…", "Testing ear tip seal. Stay quiet…"),
                size = 13,
                color = colors.primary,
                bold = true,
            )
        }
    }
    if (k == "fit" && s.value("fitLeft") != null) {
        fun fit(key: String) = when (s.value(key)) { 1 -> tr("良好", "Good"); 0 -> tr("一般", "Fair"); 6 -> tr("请调整", "Adjust"); else -> "—" }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("fitLeft" to tr("左耳", "Left"), "fitRight" to tr("右耳", "Right")).forEach { (key, side) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    kit.Label(side, size = 13, color = colors.muted)
                    kit.Label(fit(key), size = 15, bold = true)
                }
            }
        }
    }
}
