package dev.pedroz.opods

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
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
        key == "gameSound" -> when (target) {
            0 -> tr("关闭", "Off")
            1 -> tr("和平精英音效", "Peacekeeper Elite")
            3 -> tr("射击游戏音效", "FPS shooter")
            else -> tr("游戏音效 $target", "Game sound $target")
        }
        key == "priority" -> device.arr("peers").optJSONObject(target)?.str("name") ?: tr("自动", "Auto")
        options(key).toSet() == setOf(0, 1) -> if (target == 1) tr("开启", "On") else tr("关闭", "Off")
        key.startsWith("cycle") -> cycleBits.filter { target and it != 0 }.joinToString(" · ", transform = ::cycleLabel)
        else -> target.toString()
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
    else -> bit.toString()
}

private val levels = listOf("low", "mid", "high", "boost", "prompt")
internal val audioKeys = listOf("eq", "spatial", "surround", "hires", "bass", "boost", "low", "mid", "high", "voice",
    "autoVolume", "smartVolume", "virtualBass", "hearingAid", "golden", "gameEq", "gameAudio", "gameSound")
private val gameKeys = listOf("gaming", "game", "gameAudio", "gameSound", "gameEq")
private val soundRows = listOf("spatial", "surround", "hires")
internal val equalizerAudioKeys = audioKeys - (soundRows + gameKeys + listOf("eq", "golden")).toSet()
private val noiseKeys = listOf("anc", "wind", "windPlus", "personalized", "conversation", "freeTalk", "personal")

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
        Page.Noise -> NoiseSettings()
        Page.Gestures -> DeviceGestures()
        Page.Peers -> Peers()
        Page.EQ -> Equalizer()
        Page.Game -> GameModePage()
        else -> ControlSections()
    }
}

@Composable private fun Screen.NoiseSettings() {
    val extras = (noiseKeys - "anc").filter(s.keys::contains)
    val rows: @Composable () -> Unit = { extras.forEach { Setting(it, icon = controlIcon(it)) } }
    when {
        "anc" in s.keys -> NoiseCard(compactHeading = false, extra = rows.takeIf { extras.isNotEmpty() })
        extras.isNotEmpty() -> kit.Panel { rows() }
    }
}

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
    val noise = noiseKeys.any(keys::contains)
    val sound = soundRows.filter(keys::contains)
    val game = gameKeys.filter(keys::contains)
    val equalizer = equalizerAudioKeys.any(keys::contains) || "bands" in keys || "curves" in keys ||
        s.device.arr("bands").length() > 0 || s.device.arr("curves").length() > 0
    val golden = s.device.has("golden") || s.device.optJSONArray("hearing") != null || "hearing" in keys || "golden" in keys
    val showSound = "eq" in keys || equalizer || golden || sound.isNotEmpty() || game.isNotEmpty()
    if (noise || showSound) Section(tr("声音", "Sound"))
    NoiseSettings()

    if (showSound) kit.Panel {
        if ("eq" in keys) MasterTuning()
        if (equalizer) {
            val current = s.effective("eq")?.takeIf { it !in s.options("eq") }
            kit.Link(Page.EQ.title, current?.let { s.optionName("eq", it) }, enabled = s.online, icon = R.drawable.ic_dash_sliders) { go(Page.EQ) }
        }
        if (golden) kit.Link(Page.Golden.title, icon = R.drawable.ic_dash_stars, enabled = s.online) { go(Page.Golden) }
        sound.forEach { Setting(it, icon = controlIcon(it)) }
        when {
            game.size == 1 && game.first() == "game" -> Setting("game", icon = R.drawable.ic_card_game)
            game.isNotEmpty() -> {
                val summary = buildList {
                    if (s.effective("gaming") == 1) add(tr("已开启", "On"))
                    else if (s.effective("game") == 1) add(tr("低延迟已开启", "Low latency"))
                    val soundType = s.effective("gameSound")?.takeIf { it > 0 }
                    if (soundType != null) add(s.optionName("gameSound", soundType))
                    else if (s.effective("gameAudio") == 1) add(tr("音效强化", "Enhanced audio"))
                }.joinToString(" · ").ifEmpty { null }
                kit.Link(Page.Game.title, summary, enabled = s.online, icon = R.drawable.ic_card_game) { go(Page.Game) }
            }
        }
    }

    val gestures = keys.any { it.startsWith("gesture.") || it.startsWith("cycle") }
    val peers = "dual" in keys || "peers" in keys || s.device.arr("peers").length() > 0
    val known = audioKeys + noiseKeys + soundRows + gameKeys + fitRows + connectionRows + listOf("eco", "dual", "priority",
        "codec", "codecs", "fitLeft", "fitRight", "personalSaved", "peers", "bands", "curves", "hearing")
    // Keep new controls accessible even before they are assigned a dedicated position.
    val other = keys.filter { it !in known && !it.contains('.') && !it.startsWith("posture") && !it.startsWith("cycle") }
    val fit = fitRows.filter(keys::contains) + other.sorted()
    if (gestures || fit.isNotEmpty()) {
        Section(tr("操控与佩戴", "Controls and fit"))
        kit.Panel {
            if (gestures) kit.Link(Page.Gestures.title, enabled = s.online, icon = R.drawable.ic_card_gestures) { go(Page.Gestures) }
            fit.forEach { Setting(it, icon = controlIcon(it)) }
        }
    }
    val connection = connectionRows.filter(keys::contains)
    if (peers || connection.isNotEmpty()) {
        Section(tr("连接与查找", "Connect and find"))
        kit.Panel {
            if (peers) kit.Link(Page.Peers.title, enabled = s.online, icon = R.drawable.ic_card_dual) { go(Page.Peers) }
            connection.forEach { Setting(it, icon = controlIcon(it)) }
        }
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
            if ("gameEq" in audio) Setting("gameEq", icon = R.drawable.ic_card_sound)
        }
    }
    if ("game" in core) Hint(tr(
        "低延迟模式可单独开启以降低游戏和影音延迟，但会略微增加功耗并降低复杂环境抗干扰能力，日常听歌建议关闭。",
        "Low latency can be toggled independently for gaming and video, with slightly higher power use and less interference margin.",
    ))
}

/** Slot zero disables master tuning. Custom curves remain available under EQ & sound effects. */
@Composable private fun Screen.MasterTuning() = key(s.session, s.deviceId) {
    val current = s.effective("eq")
    val presets = s.options("eq").distinct().sortedBy { it != 0 }
    val title = controlName("eq") + if ("eq" in s.busy) " …" else ""
    val icon = R.drawable.ic_control_tuning
    if (current == null || presets.isEmpty()) {
        kit.Link(title, null, enabled = false, icon = icon) {}
    } else {
        // A custom curve is not slot 0. An explicit final entry keeps Off selectable.
        val choices = if (current in presets) presets else presets + current
        val labels = choices.map { if (it == 0) tr("关闭", "Off") else s.optionName("eq", it) }
        val haptics = LocalHapticFeedback.current
        kit.Choice(title, labels, choices.indexOf(current), enabled = s.canEdit("eq") && choices.size > 1,
            icon = icon, style = ChoiceStyle.Menu) {
            val target = choices[it]
            if (target != current && target in presets && s.accepts("eq", target)) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                write("eq", target)
            }
        }
    }
}

internal fun controlIcon(key: String) = when (key) {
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
    val values = s.options(k).distinct()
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
                k in listOf("eq", "priority", "spatial", "anc", "gameSound") ->
                kit.Link(label, null, enabled = false, icon = icon) {}
            else -> kit.Toggle(label, checked = false, enabled = false, icon = icon) {}
        }
        k == "codec" || values.none { it != actual } ->
            kit.Info(label, value = s.optionName(k, actual), icon = icon, locked = k != "codec" && values.isNotEmpty())
        k in levels && actual in values && values.size >= 2 -> {
            val ordered = values.sorted()
            kit.Range(label, ordered.indexOf(actual), ordered.map(Int::toString), editable) {
                choose(ordered[it])
            }
        }
        values.toSet() == setOf(0, 1) && actual in values && !k.startsWith("gesture.") &&
            k !in listOf("eq", "priority", "spatial", "anc", "gameSound") -> {
            kit.Toggle(label, actual == 1, enabled = editable, icon = icon) { choose(if (it) 1 else 0) }
        }
        else -> {
            val custom = if (k == "eq") s.device.arr("curves").objects().mapNotNull { it.number("id") } else emptyList()
            val options = (values + custom + actual).distinct()
            val style = when {
                k == "spatial" && options.size in 2..3 -> ChoiceStyle.Inline
                k.startsWith("gesture.") || k == "priority" || options.size > 6 -> ChoiceStyle.List
                else -> ChoiceStyle.Menu
            }
            kit.Choice(label, options.map { s.optionName(k, it) }, options.indexOf(actual), editable, icon, style) {
                choose(options[it])
            }
        }
    }
}

@Composable internal fun Screen.FinderDialog(dismiss: () -> Unit) {
    val hardwareActive = s.canStop("ring")
    val ringSide = s.ringSide
    val danger = colors.error
    val canRoute = s.preview || android.os.Build.VERSION.SDK_INT >= 28
    LaunchedEffect(s.session) {
        if (canRoute && !s.preview && !hardwareActive && ringSide.isEmpty()) command("refreshWear")
    }
    val wearBanner = when {
        !canRoute -> tr("当前系统仅支持双耳响铃，请先摘下耳机", "Only dual ringing is supported. Remove both earbuds first.")
        s.leftWorn && s.rightWorn -> tr("佩戴中不可查找，请先摘下耳机", "Cannot ring while worn. Remove earbuds first.")
        s.leftWorn && s.canRingSide("right") -> tr("左耳佩戴中不可查找，可单独查找右耳", "Left earbud is worn and cannot ring. You can still ring the right earbud.")
        s.rightWorn && s.canRingSide("left") -> tr("右耳佩戴中不可查找，可单独查找左耳", "Right earbud is worn and cannot ring. You can still ring the left earbud.")
        s.leftWorn -> tr("左耳佩戴中不可查找", "Left earbud is worn and cannot ring.")
        s.rightWorn -> tr("右耳佩戴中不可查找", "Right earbud is worn and cannot ring.")
        else -> null
    }
    fun cancelFinder() {
        if (ringSide.isNotEmpty()) command("stopRingSide")
        dismiss()
    }
    kit.Dialog(controlName("ring"), null, ::cancelFinder) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            FinderIllustration(
                signal = s.finderSignal,
                leftWorn = s.leftWorn,
                rightWorn = s.rightWorn,
                height = if (wearBanner != null || LocalDensity.current.fontScale > 1.15f) 96.dp else 136.dp,
            )
            Spacer(Modifier.height(12.dp))
            if (wearBanner != null) {
                kit.Label(
                    wearBanner,
                    Modifier.fillMaxWidth()
                        .background(danger.copy(.11f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    size = 13,
                    color = danger,
                    bold = true,
                )
                Spacer(Modifier.height(12.dp))
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    Triple("left", tr("左耳", "Left"), R.drawable.ic_live_left to s.leftWorn),
                    Triple("right", tr("右耳", "Right"), R.drawable.ic_live_right to s.rightWorn),
                ).forEach { (side, name, meta) ->
                    val (budIcon, worn) = meta
                    val ringing = ringSide == side
                    val enabled = ringing || (canRoute && s.canRingSide(side))
                    val bg by animateColorAsState(
                        when {
                            ringing -> colors.primarySoft
                            else -> colors.text.copy(.045f)
                        },
                        tween(180),
                        label = "FinderSideBg",
                    )
                    val border by animateColorAsState(
                        if (ringing) colors.primary else Color.Transparent,
                        tween(180),
                        label = "FinderSideBorder",
                    )
                    Column(
                        Modifier.weight(1f).fillMaxHeight()
                            .alpha(if (enabled) 1f else .55f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(bg)
                            .border(1.5.dp, border, RoundedCornerShape(18.dp))
                            .clickable(enabled = enabled, role = Role.Button) {
                                if (ringing) {
                                    command("stopRingSide")
                                } else {
                                    request("ringSide", json("side" to side)) { started ->
                                        when (started) {
                                            "checkWear" -> message(tr("尚未确认佩戴状态，请稍后再试",
                                                "Wear status is unconfirmed. Try again shortly."))
                                            false -> message(tr("无法单耳响铃，请检查耳机状态和蓝牙音频输出",
                                                "Cannot ring this earbud. Check its status and Bluetooth audio output."))
                                        }
                                    }
                                }
                            }
                            .padding(vertical = 12.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(44.dp).background(
                                if (ringing) colors.primary else if (worn) danger.copy(.14f) else colors.primarySoft,
                                CircleShape,
                            ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Glyph(budIcon, if (ringing) colors.onPrimary else if (worn) danger else colors.primary, 22.dp)
                        }
                        Spacer(Modifier.height(10.dp))
                        kit.Label(name, size = 15, color = colors.text, bold = true)
                        Spacer(Modifier.height(3.dp))
                        kit.Label(
                            when {
                                ringing -> tr("停止响铃", "Stop ringing")
                                worn -> tr("佩戴中", "Worn")
                                !enabled -> tr("暂不可用", "Unavailable")
                                else -> tr("点击响铃", "Tap to ring")
                            },
                            size = 12,
                            color = when {
                                ringing -> colors.primary
                                worn -> danger
                                else -> colors.muted
                            },
                            bold = ringing || worn,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                kit.Action(tr("取消", "Cancel"), Modifier.weight(1f), click = ::cancelFinder)
                val canBoth = hardwareActive || (s.ringReady && s.accepts("ring", 1))
                kit.Action(
                    if (hardwareActive) tr("停止响铃", "Stop ringing") else tr("双耳响铃", "Ring both"),
                    Modifier.weight(1f),
                    enabled = canBoth,
                    primary = true,
                ) {
                    if (hardwareActive) {
                        write("ring", 0)
                    } else {
                        if (ringSide.isNotEmpty()) command("stopRingSide")
                        write("ring", 1)
                        dismiss()
                    }
                }
            }
        }
    }
}

@Composable internal fun Screen.Task(k: String, icon: Int? = null) {
    var asking by remember(s.session, k) { mutableStateOf(false) }
    var countdown by remember(s.session, k) { mutableIntStateOf(0) }
    val ringSide = if (k == "ring") s.ringSide else ""
    androidx.lifecycle.compose.LifecycleResumeEffect(s.session, s.deviceId, k) {
        onPauseOrDispose {
            countdown = 0
            closeTask(k)
            if (k == "ring") command("stopRingSide")
        }
    }
    val active = s.canStop(k)
    if (k == "ring") {
        LaunchedEffect(active, s.anyWorn) {
            if (active && s.anyWorn) write("ring", 0)
        }
        LaunchedEffect(ringSide, s.canRingSide(ringSide)) {
            if (ringSide.isNotEmpty() && !s.canRingSide(ringSide)) command("stopRingSide")
        }
    }
    val title = controlName(k)
    val stop = tr("停止", "Stop")
    val info = when {
        k == "ring" && ringSide == "left" -> tr("左耳响铃中 · 点击停止", "Left ringing · Tap to stop")
        k == "ring" && ringSide == "right" -> tr("右耳响铃中 · 点击停止", "Right ringing · Tap to stop")
        active -> stop
        countdown > 0 -> "$countdown"
        k == "ring" -> null
        else -> tr("请佩戴双耳", "Wear both earbuds")
    }
    kit.Link(title, info, active || ringSide.isNotEmpty() || s.canEdit(k), icon = icon) {
        when {
            k == "ring" && ringSide.isNotEmpty() -> command("stopRingSide")
            active -> write(k, 0)
            countdown > 0 -> countdown = 0
            else -> asking = true
        }
    }
    if (asking && k == "ring") {
        FinderDialog { asking = false }
    } else if (asking) {
        val statusPill = if (s.worn) tr("双耳已佩戴 · 准备就绪", "Both earbuds worn · Ready")
        else tr("未检测到双耳佩戴", "Wear both earbuds to continue")
        val guide = when (k) {
            "postureCalibrate" -> tr("请戴好两只耳机，坐直并平视前方。确认后 3 秒自动开始校准。", "Wear both earbuds and look ahead. Calibration starts in 3 seconds.")
            "personal" -> tr("在安静环境中戴好双耳，校准时不要说话或调整耳机。", "Wear both earbuds in a quiet place. Avoid talking or adjusting them.")
            else -> tr("请戴好左右耳机，轻轻旋转耳塞使其贴合耳道并保持安静。", "Wear both earbuds, twist gently for a snug seal and stay quiet.")
        }
        kit.Dialog(title, null, { asking = false }) {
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
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    kit.Action(tr("取消", "Cancel"), Modifier.weight(1f)) { asking = false }
                    kit.Action(tr("确认", "Confirm"), Modifier.weight(1f), enabled = true, primary = true) {
                        asking = false
                        if (k == "postureCalibrate" && s.worn) countdown = 3
                        else if (k == "postureCalibrate") message(failureLabel("wear"))
                        else write(k, 1)
                    }
                }
            }
        }
    }
    if (k == "ring" && !asking && s.finderSignal == FinderSignal.Both) {
        // Both-ear playback dismisses the dialog. Keep its stop row in place above the signal.
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            FinderIllustration(FinderSignal.Both, leftWorn = false, rightWorn = false, height = 100.dp)
        }
    }
    if (k != "ring" && (active || countdown > 0)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TaskIllustration(task = k, active = true, height = 142.dp)
            Spacer(Modifier.height(8.dp))
            kit.Label(
                if (countdown > 0) tr("$countdown 秒后开始校准，请坐直平视前方…", "Starting in $countdown s. Look straight ahead…")
                else if (k == "postureCalibrate") tr("正在校准姿态，请保持头部静止…", "Calibrating posture. Keep your head still…")
                else if (k == "personal") tr("正在校准个性化降噪，请保持安静…", "Calibrating personalized ANC. Stay quiet…")
                else tr("正在检测耳塞贴合度，请保持安静…", "Testing ear tip seal. Stay quiet…"),
                size = 13,
                color = colors.primary,
                bold = true,
            )
        }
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
