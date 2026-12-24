package dev.pedroz.opods

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal fun codec(n: Int?) = when (n) {
    1 -> "SBC"; 2 -> "AAC"; 3 -> "LDAC"; 7 -> "LHDC"; 8 -> "LHDC V5"; else -> "—"
}

internal fun PodsState.optionName(key: String, target: Int): String {
    val c = controls.obj(key)
    return when {
        key == "anc" -> noiseName(target)
        key == "codec" -> codec(target)
        key == "eq" -> device.arr("curves").objects().firstOrNull { it.number("id") == target }?.str("name")
            ?: device.obj("eqModes").number(target.toString())?.let(::presetName)
            ?: tr("预设", "Preset") + " " + (options(key).indexOf(target) + 1)
        key.startsWith("gesture.") -> actionName(if (c.optBoolean("oldTracks") && target in 4..5) target + 1 else target)
        key == "spatial" -> when (target) {
            0 -> tr("关闭", "Off"); 1 -> tr("固定声场", "Fixed"); 2 -> tr("头部追踪", "Head tracking"); else -> "$target"
        }
        key == "priority" -> device.arr("peers").optJSONObject(target)?.str("name") ?: tr("自动", "Auto")
        options(key).toSet() == setOf(0, 1) -> if (target == 1) tr("开启", "On") else tr("关闭", "Off")
        key.startsWith("cycle") -> cycleBits.filterKeys { target and it != 0 }.values.joinToString(" · ") { noiseName(it) }
        else -> target.toString()
    }
}

private val cycleBits = mapOf(2 to 5, 8 to 4, 16 to 3, 1 to 1, 4 to 2, 2048 to 10)
private val levels = listOf("low", "mid", "high", "boost", "prompt")
private val audioKeys = listOf("eq", "spatial", "surround", "hires", "bass", "boost", "low", "mid", "high", "voice",
    "autoVolume", "smartVolume", "virtualBass", "hearingAid", "golden", "gameEq", "gameAudio")
private val noiseKeys = listOf("anc", "wind", "windPlus", "personalized", "conversation", "freeTalk", "personal")

@Composable internal fun Screen.Controls(page: Page, quick: String) {
    val keys = s.keys
    when (page) {
        Page.Quick -> {
            if (quick.isEmpty() || quick !in keys) Hint(tr("当前不可用", "Unavailable"))
            else kit.Panel {
                when (quick) {
                    "anc" -> noiseKeys.filter(keys::contains).forEach { Setting(it) }
                    "wind" -> listOf("wind", "windPlus").filter(keys::contains).forEach { Setting(it) }
                    else -> Setting(quick)
                }
            }
        }
        Page.Noise -> kit.Panel { noiseKeys.filter(keys::contains).forEach { Setting(it) } }
        Page.Gestures -> {
            val gestures = keys.filter { it.startsWith("gesture.") }.sorted()
            val cycles = keys.filter { it.startsWith("cycle") }
            if (cycles.isNotEmpty()) kit.Panel { cycles.forEach { Setting(it) } }
            gestures.groupBy { it.split(".").getOrNull(1) }.forEach { (ear, entries) ->
                Section(when (ear) { "1" -> tr("左耳", "Left"); "2" -> tr("右耳", "Right"); else -> tr("双耳", "Both") })
                kit.Panel {
                    entries.forEach { k ->
                        val parts = k.split(".")
                        val prefix = if (parts.getOrNull(2) == "6") tr("通话 · ", "Calls · ") else ""
                        Setting(k, prefix + gestureName(parts.last()))
                    }
                }
            }
        }
        Page.Peers -> Peers()
        Page.EQ -> Equalizer()
        else -> ControlSections()
    }
}

@Composable private fun Screen.NoiseExtras(keys: List<String>) {
    keys.forEach { Setting(it, icon = controlIcon(it)) }
}

private val soundRows = listOf("spatial", "surround", "hires", "game", "gaming", "gameAudio", "gameEq")
private val fitRows = listOf("wear", "adaptiveEar", "holdVolume", "nod", "answer", "voiceCall", "callMic",
    "camera", "sleep", "prompt", "fit")
private val connectionRows = listOf("ring", "phone", "lost", "swift")

@Composable private fun Screen.ControlSections() {
    if (s.deviceId.isBlank()) {
        kit.Panel {
            kit.Info(tr("尚未添加耳机", "No earbuds added yet"))
            kit.Link(Page.Lobby.title, icon = R.drawable.ic_dash_bluetooth) { root(Page.Lobby) }
        }
        return
    }
    ControlOverview()
    val keys = s.keys
    val noise = (noiseKeys - "anc").filter(keys::contains)
    val sound = soundRows.filter(keys::contains)
    val equalizer = audioKeys.any(keys::contains) || "bands" in keys || "curves" in keys ||
        s.device.arr("bands").length() > 0 || s.device.arr("curves").length() > 0
    val golden = s.device.has("golden") || s.device.optJSONArray("hearing") != null || "hearing" in keys || "golden" in keys
    val showSound = equalizer || golden || sound.isNotEmpty()
    if ("anc" in keys || noise.isNotEmpty() || showSound) Section(tr("声音", "Sound"))
    when {
        "anc" in keys && noise.isNotEmpty() -> NoiseCard(compactHeading = false) { NoiseExtras(noise) }
        "anc" in keys -> NoiseCard(compactHeading = false)
        noise.isNotEmpty() -> kit.Panel { NoiseExtras(noise) }
    }

    if (showSound) kit.Panel {
        if ("eq" in keys) MasterTuning()
        if (equalizer) {
            val current = s.effective("eq")?.takeIf { it !in s.options("eq") }
            kit.Link(Page.EQ.title, current?.let { s.optionName("eq", it) }, icon = R.drawable.ic_dash_sliders) { go(Page.EQ) }
        }
        if (golden) kit.Link(Page.Golden.title, icon = R.drawable.ic_dash_stars, enabled = s.online) { go(Page.Golden) }
        sound.forEach { Setting(it, icon = controlIcon(it)) }
    }

    val gestures = keys.any { it.startsWith("gesture.") || it.startsWith("cycle") }
    val peers = "dual" in keys || "peers" in keys || s.device.arr("peers").length() > 0
    val known = audioKeys + noiseKeys + soundRows + fitRows + connectionRows + listOf("eco", "dual", "priority",
        "codec", "codecs", "fitLeft", "fitRight", "personalSaved", "peers", "bands", "curves", "hearing")
    // Keep new controls accessible even before they are assigned a dedicated position.
    val other = keys.filter { it !in known && !it.contains('.') && !it.startsWith("posture") && !it.startsWith("cycle") }
    val fit = fitRows.filter(keys::contains) + other.sorted()
    if (gestures || fit.isNotEmpty()) {
        Section(tr("操控与佩戴", "Controls and fit"))
        kit.Panel {
            if (gestures) kit.Link(Page.Gestures.title, icon = R.drawable.ic_card_gestures) { go(Page.Gestures) }
            fit.forEach { Setting(it, icon = controlIcon(it)) }
        }
    }
    val connection = connectionRows.filter(keys::contains)
    if (peers || connection.isNotEmpty()) {
        Section(tr("连接与查找", "Connect and find"))
        kit.Panel {
            if (peers) kit.Link(Page.Peers.title, icon = R.drawable.ic_card_dual) { go(Page.Peers) }
            connection.forEach { Setting(it, icon = controlIcon(it)) }
        }
    }
}

/** Slot zero disables master tuning. Custom curves remain available under EQ & sound effects. */
@Composable private fun Screen.MasterTuning() = key(s.session, s.deviceId) {
    val current = s.effective("eq")
    val presets = s.options("eq").distinct().sortedBy { it != 0 }
    val title = controlName("eq") + if ("eq" in s.busy) " …" else ""
    val icon = R.drawable.ic_control_tuning
    if (current == null || presets.isEmpty()) {
        kit.Link(title, enabled = false, icon = icon) {}
    } else {
        // A custom curve is not slot 0. An explicit final entry keeps Off selectable.
        val choices = if (current in presets) presets else presets + current
        val labels = choices.map { if (it == 0) tr("关闭", "Off") else s.optionName("eq", it) }
        val haptics = LocalHapticFeedback.current
        kit.Choice(title, labels, choices.indexOf(current), enabled = s.canEdit("eq") && choices.size > 1, icon = icon) {
            val target = choices[it]
            if (target != current && target in presets && s.accepts("eq", target)) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                write("eq", target)
            }
        }
    }
}

private fun controlIcon(key: String) = when (key) {
    "eq", "gameEq" -> R.drawable.ic_card_sound
    "game", "gaming" -> R.drawable.ic_card_game
    "windPlus" -> R.drawable.ic_tile_wind
    "conversation", "freeTalk" -> R.drawable.ic_control_chat
    "personal", "personalized" -> R.drawable.ic_dash_stars
    "swift" -> R.drawable.ic_dash_bluetooth
    "phone" -> R.drawable.ic_card_phone
    "spatial", "surround" -> R.drawable.ic_tile_spatial
    "wear", "lost", "hires", "wind", "fit" -> cardIcon(key)
    "ring" -> R.drawable.ic_live_ring
    else -> R.drawable.ic_dash_sliders
}

@Composable internal fun Screen.Setting(k: String, title: String = controlName(k), icon: Int? = null) = key(k, s.deviceId, s.session) {
    val actual = s.effective(k)
    val values = s.options(k)
    var requested by remember { mutableStateOf<Int?>(null) }
    val editable = s.canEdit(k)
    val label = if (k in s.busy) "$title …" else title
    fun choose(v: Int) {
        if (v == actual) return
        if (v > 0 && conflicts[k].orEmpty().any { (s.effective(it) ?: 0) > 0 }) requested = v
        else write(k, v)
    }
    requested?.let { v ->
        val active = conflicts[k].orEmpty().filter { (s.effective(it) ?: 0) > 0 }
        Confirm(title, tr("将同时关闭", "This also turns off") + " " + active.joinToString("、", transform = ::controlName),
            { requested = null }) {
            if (s.accepts(k, v) && active.all { s.accepts(it, 0) }) {
                active.forEach { write(it, 0) }
                write(k, v)
            }
        }
    }
    when {
        k in tasks && (actual != null || s.canStop(k)) -> Task(k, icon)
        actual == null -> kit.Info(label, value = "—")
        k == "anc" -> Noise(actual, values)
        k == "codec" || values.isEmpty() -> kit.Info(label, value = s.optionName(k, actual))
        k in levels -> kit.Range(label, values.sorted().indexOf(actual), values.sorted().map(Int::toString), editable) {
            choose(values.sorted()[it])
        }
        k.startsWith("cycle") -> {
            kit.Info(title, s.optionName(k, actual))
            val union = values.fold(actual) { a, b -> a or b }
            cycleBits.forEach { (bit, mode) ->
                if (bit and union != 0) kit.Toggle(noiseName(mode), bit and actual != 0, enabled = editable && values.size > 1) {
                    val mask = actual xor bit
                    if (mask in values) choose(mask) else message(tr("请保留要求的循环模式数量", "Select the required number of modes"))
                }
            }
        }
        values.toSet() == setOf(0, 1) && !k.startsWith("gesture.") && k != "eq" -> {
            val detail = if (k == "hires" && actual == 1) codec(s.value("codec")).takeUnless { it == "—" } else null
            kit.Toggle(label, actual == 1, detail, enabled = editable, icon = icon) { choose(if (it) 1 else 0) }
        }
        else -> {
            val custom = if (k == "eq") s.device.arr("curves").objects().mapNotNull { it.number("id") } else emptyList()
            val options = (values + custom + actual).distinct()
            kit.Choice(label, options.map { s.optionName(k, it) }, options.indexOf(actual), editable && options.size > 1, icon = icon) {
                choose(options[it])
            }
        }
    }
}

@Composable private fun Screen.Noise(mode: Int, options: List<Int>) {
    val levels = listOf(3, 8, 4, 7).filter(options::contains)
    var last by remember(s.deviceId) { mutableIntStateOf(7) }
    LaunchedEffect(s.value("anc")) { s.value("anc")?.takeIf(levels::contains)?.let { last = it } }
    val anc = listOf(5, last, 7, 4, 8, 3).firstOrNull(options::contains)
    val trans = listOf(2, 6).firstOrNull(options::contains)
    kit.Info(controlName("anc"), value = noiseName(mode))
    val groups = listOf(1 to 1, 2 to trans, 5 to anc, 10 to 10).filter { it.second in options }
    val current = when (mode) { 3, 4, 7, 8 -> 5; 6 -> 2; else -> mode }
    val can = s.canEdit("anc")
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for ((group, target) in groups) {
            kit.Action(noiseName(group), Modifier.weight(1f), enabled = can, primary = group == current) {
                if (group != current && target != null) write("anc", target)
            }
        }
    }
    val sub = when (current) { 5 -> levels; 2 -> listOf(2, 6).filter(options::contains); else -> emptyList() }
    if (sub.size > 1) {
        val items = (sub + mode).distinct()
        kit.Choice(tr("强度", "Level"), items.map(::noiseName), items.indexOf(mode), can) { write("anc", items[it]) }
    }
}

@Composable internal fun Screen.Task(k: String, icon: Int? = null) {
    var asking by remember(s.session, k) { mutableStateOf(false) }
    var countdown by remember(s.session, k) { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(s.session, s.deviceId, k) {
        onPauseOrDispose {
            countdown = 0
            vm.closeTask(s, k)
        }
    }
    val active = s.canStop(k)
    val title = controlName(k)
    val stop = tr("停止", "Stop")
    val info = when {
        active -> stop
        countdown > 0 -> "$countdown"
        k == "ring" -> tr("摘下双耳后响铃", "Remove both earbuds first")
        else -> tr("请佩戴双耳", "Wear both earbuds")
    }
    kit.Link(title, info, active || s.canEdit(k), icon = icon) {
        when {
            active -> write(k, 0)
            countdown > 0 -> countdown = 0
            else -> asking = true
        }
    }
    if (asking) Confirm(title, when (k) {
        "ring" -> tr("两只耳机将同时响铃。请先摘下耳机，放到远离耳朵的桌面上。", "Both earbuds will ring. Take them out and place them on a table away from your ears.")
        "postureCalibrate" -> tr("请戴好两只耳机，坐直并平视前方。3 秒后开始校准。", "Wear both earbuds and look ahead. Calibration starts in 3 seconds.")
        else -> tr("请戴好左右耳机并保持安静。", "Wear both earbuds and stay quiet.")
    }, { asking = false }) {
        if (k == "postureCalibrate" && s.worn) countdown = 3
        else if (k == "postureCalibrate") message(failureLabel("wear"))
        else write(k, 1)
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(countdown, s.worn) {
        if (countdown > 0) {
            delay(1000)
            if (!s.worn || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) countdown = 0
            else if (--countdown == 0) write(k, 1)
        }
    }
    if (k == "fit" && s.value("fitLeft") != null) {
        fun fit(key: String) = when (s.value(key)) { 1 -> tr("良好", "Good"); 0 -> tr("一般", "Fair"); 6 -> tr("请调整", "Adjust"); else -> "—" }
        Hint(tr("左耳", "Left") + " " + fit("fitLeft") + "     " + tr("右耳", "Right") + " " + fit("fitRight"))
    }
}

@Composable private fun Screen.Peers() {
    kit.Panel {
        if ("dual" in s.keys) Setting("dual")
        if ("priority" in s.keys) Setting("priority")
    }
    val peers = s.device.arr("peers").objects()
    if (peers.isEmpty()) Hint(tr("暂无配对设备", "No paired devices"))
    peers.forEachIndexed { i, peer ->
        val name = peer.str("name").ifBlank { tr("设备", "Device") + " " + (i + 1) }
        key(s.session, i, name) {
            var remove by remember { mutableStateOf(false) }
            kit.Panel {
                if (s.controls.has("peer.$i") && !peer.optBoolean("local")) Setting("peer.$i", name)
                else kit.Info(name, if (peer.optBoolean("local")) tr("本机", "This phone") else null)
                if (s.controls.has("forget.$i") && !peer.optBoolean("connected") && !peer.optBoolean("local"))
                    kit.Link(tr("移除配对", "Forget device"), enabled = s.canEdit("forget.$i")) { remove = true }
            }
            if (remove) Confirm(tr("移除配对？", "Forget device?"), name, { remove = false }) { write("forget.$i", 1) }
        }
    }
}

@Composable private fun Screen.Equalizer() = key(s.session, s.deviceId) { EqualizerContent() }

@Composable private fun Screen.EqualizerContent() {
    val curves = s.device.arr("curves").objects()
    var editing by remember { mutableStateOf<Int?>(null) }
    kit.Panel { audioKeys.filter(s.keys::contains).forEach { Setting(it) } }
    if (curves.isEmpty() && s.device.arr("bands").length() == 0) return
    Section(controlName("curve"))
    kit.Panel {
        curves.forEach { curve ->
            kit.Link(curve.str("name"), curve.arr("gains").ints().joinToString("  "), s.canEdit("curve")) { editing = curve.number("id") }
        }
        if (curves.size >= 3) Hint(failureLabel("full"))
        else if (s.device.arr("bands").length() > 0) kit.Link(
            tr("新建预设", "Create preset"), enabled = s.accepts("curve", -1)
        ) { editing = -1 }
    }
    editing?.let { id ->
        val curve = curves.firstOrNull { it.number("id") == id }
        if (id != -1 && curve == null) return@let
        val bands = (curve?.arr("frequencies") ?: s.device.arr("bands")).ints()
        val range = (curve?.number("low") ?: -6)..(curve?.number("high") ?: 6)
        var gains by remember(id) { mutableStateOf(curve?.arr("gains")?.ints() ?: List(bands.size) { 0 }) }
        var name by remember(id) { mutableStateOf(curve?.str("name") ?: tr("自定义", "Custom") + " " + (curves.size + 1)) }
        var remove by remember(id) { mutableStateOf(false) }
        val valid = name.trim().toByteArray().size in 1..32 && name.none { it.isISOControl() } &&
            curves.none { it.number("id") != id && it.str("name") == name.trim() }
        kit.Panel {
            kit.Input(tr("预设名称", "Name"), name) { name = it }
            if (!valid) Hint(tr("请输入不重复的名称，最多 32 字节", "Use a unique name up to 32 bytes"))
            if (gains.size == bands.size) bands.forEachIndexed { i, hz ->
                kit.Range("$hz Hz", gains[i] - range.first, range.map { "$it dB" }, s.canEdit("curve")) {
                    gains = gains.toMutableList().apply { set(i, it + range.first) }
                }
            }
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (id >= 0) kit.Action(tr("删除", "Delete"), enabled = s.accepts("deleteCurve", id)) { remove = true }
                kit.Action(tr("取消", "Cancel")) { editing = null }
                kit.Action(tr("保存", "Save"), enabled = valid && s.accepts("curve", id) && bands.isNotEmpty() && bands.size == gains.size, primary = true) {
                    write("curve", id, json("name" to name.trim(), "gains" to gains))
                    editing = null
                }
            }
        }
        if (remove) Confirm(tr("删除预设？", "Delete preset?"), name, { remove = false }) { write("deleteCurve", id); editing = null }
    }
}
