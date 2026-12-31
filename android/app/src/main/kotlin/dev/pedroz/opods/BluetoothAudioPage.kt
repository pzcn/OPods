package dev.pedroz.opods

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

// The live service can outlast the selected device or a switch into demo mode.
internal fun PodsState.audioForDevice(state: AudioPanelState) = state.takeIf {
    online && !preview && deviceId.equals(it.address, ignoreCase = true)
}

@Composable internal fun Screen.audioState(): AudioPanelState? {
    val live by BluetoothAudio.state.collectAsStateWithLifecycle()
    return s.audioForDevice(live)
}

@Composable internal fun Screen.currentCodecLabel(): String {
    val audio = audioState()
    return when {
        audio?.le == true -> "LE Audio"
        audio?.connected == true && audio.current != null -> audio.current.name
        else -> codec(s.value("codec"))
    }
}

@Composable internal fun Screen.AudioRefreshAction() {
    if (readOnly || Build.VERSION.SDK_INT < 33) return
    val state = audioState() ?: return
    Box(Modifier.padding(end = 6.dp)) {
        DetailAction(R.drawable.ic_dash_refresh, tr("刷新音频参数", "Refresh audio details")) {
            if (state.result != AudioResult.APPLYING) BluetoothAudio.refresh(state.address)
        }
    }
}

@Composable private fun Screen.EarbudCodecPicker(current: Int, options: List<Int>, available: Boolean) {
    val k = "earbudCodec"
    var requested by remember(s.deviceId, s.session, current, options) { mutableStateOf<Int?>(null) }
    val spatial = listOf("spatial", "surround").any { (s.effective(it) ?: 0) > 0 }
    val enabled = !readOnly && available && !spatial && s.canEdit(k)
    kit.Choice(controlName(k), options.map(::codec), options.indexOf(current),
        enabled, R.drawable.ic_control_phones, ChoiceStyle.Menu) { requested = options[it].takeUnless { it == current } }
    if (spatial) Hint(tr("请先关闭空间音频，再切换耳机编码。", "Turn off spatial audio before changing the earbud codec."))
    requested?.let { target ->
        val name = codec(target)
        Confirm(tr("将耳机切换到 $name？", "Switch earbuds to $name?"),
            tr("耳机可能重启并重新连接，部分编码会关闭双设备连接。手机也需支持该编码，实际结果以重连后的音频参数为准。",
                "The earbuds may restart and reconnect. Some codecs disable dual connections. Your phone must also support this codec. Check the active format after reconnecting."),
            { requested = null }) {
            if (enabled && s.accepts(k, target)) write(k, target)
        }
    }
}

@Composable internal fun Screen.BluetoothAudioSection(state: AudioPanelState?) {
    Section(tr("蓝牙协议", "Bluetooth audio"))
    if (!s.online) {
        Hint(tr("耳机未连接", "Disconnected"))
        return
    }
    val active = !readOnly && !LocalPageLeaving.current && state != null
    if (active && Build.VERSION.SDK_INT >= 33) key(s.session, s.deviceId) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { BluetoothAudio.refresh(s.deviceId) }
    }

    val options = if (!s.preview && state?.le != true) s.visibleOptions("earbudCodec") else emptyList()
    val earbudCodec = s.value("earbudCodec")?.takeIf { options.size >= 2 && it in options }
    val systemAudio = !s.preview && Build.VERSION.SDK_INT >= 33 && state?.le != true
    val phone = state?.takeIf { systemAudio && it.connected && it.canWrite && it.choices.isNotEmpty() }

    AudioFormatCard(state, codec(s.value("codec"))) {
        if (systemAudio && state?.connected != true) {
            kit.Divider()
            kit.Link(tr("系统蓝牙设置", "Bluetooth settings"),
                tr("请确认已连接媒体音频", "Check that media audio is connected"),
                enabled = !readOnly, icon = R.drawable.ic_dash_bluetooth) { system("bluetooth") }
        } else if (systemAudio && state != null && phone == null) {
            if (state.choices.isNotEmpty()) {
                kit.Divider()
                key(s.session, state.address) { AvailableCodecs(state.choices, active) }
            }
            if (!state.waitingForRoute && state.access != AudioAccess.SHIZUKU) {
                kit.Divider(if (state.choices.isEmpty()) 16 else 66)
                kit.Link("Shizuku", tr("管理手机端音频权限", "Manage phone audio access"),
                    enabled = active, icon = R.drawable.ic_dash_sliders) { go(Page.Advanced) }
            }
        }
    }
    val hint = when {
        s.preview -> tr("连接真实耳机后可查看系统音频参数。", "Connect your earbuds to view system audio details.")
        Build.VERSION.SDK_INT < 33 -> tr("查看系统音频参数需要 Android 13 或更高版本。",
            "System audio details require Android 13 or later.")
        state?.le == true -> tr("使用 LE Audio 时暂停应用 A2DP 偏好。", "A2DP preferences are paused while LE Audio is in use.")
        state == null || !state.connected || phone != null -> null
        state.waitingForRoute -> tr("请通过这副耳机播放音频，再刷新参数。", "Play audio through these earbuds, then refresh.")
        state.access == AudioAccess.BASIC -> audioResultHint(state.result)
        else -> audioResultHint(state.result) ?: tr("当前仅可查看手机端音频参数。", "Phone audio settings are currently read-only.")
    }
    if (hint != null) Hint(hint)

    if (earbudCodec != null || phone != null) {
        Section(tr("自定义蓝牙协议", "Codec preferences"))
        kit.Panel {
            if (earbudCodec != null) {
                EarbudCodecPicker(earbudCodec, options, state?.result != AudioResult.APPLYING)
            }
            if (phone != null) key(s.session, phone.address) {
                if (earbudCodec != null) kit.Divider(66)
                AudioPreferenceEditor(phone, active,
                    apply = { if (active) BluetoothAudio.apply(phone.address, it) },
                    reset = { if (active) BluetoothAudio.reset(phone.address) })
            }
        }
    }
    if (state != null && phone == null && state.preference.codec.isNotBlank()) {
        kit.Panel {
            kit.CommandRow(tr("清除音频偏好", "Clear audio preferences"),
                enabled = active && state.result != AudioResult.APPLYING) {
                if (active) BluetoothAudio.reset(state.address)
            }
        }
    }
}

@Composable private fun AvailableCodecs(choices: List<AudioFormatInfo>, enabled: Boolean) {
    val title = tr("可选编码", "Available codecs")
    val formats = choices.groupBy { it.key }
    var open by remember { mutableStateOf(false) }
    kit.Link(title, formats.values.joinToString(" · ") { it.first().name },
        enabled = enabled, icon = R.drawable.ic_card_choices) { open = true }
    if (open && enabled) {
        val close = { open = false }
        kit.Dialog(title, null, close, actions = { DialogDone(close) }) {
            formats.values.forEachIndexed { index, records ->
                if (index > 0) kit.Divider(0)
                Column(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    kit.Label(records.first().name, bold = true)
                    records.mapNotNull { it.capabilitySummary() }.distinct().forEach { parameters ->
                        kit.Label(parameters, size = 13, color = colors.muted)
                    }
                }
            }
        }
    }
}

// Each selectable record advertises one group of compatible parameters. Keep those groups separate.
internal fun AudioFormatInfo.capabilitySummary(): String? = with(AudioParameters) {
    val group = listOf(this@capabilitySummary)
    val pref = AudioPreference(codec = key)
    listOf(
        rates(group, pref).joinToString(" / ", transform = ::rateLabel),
        depths(group, pref).joinToString(" / ", transform = ::bitsLabel),
        channels(group, pref).joinToString(" / ", transform = ::channelLabel),
    ).filter(String::isNotEmpty).joinToString(" · ").ifEmpty { null }
}

@Composable internal fun AudioFormatCard(
    state: AudioPanelState?, reported: String, actions: @Composable ColumnScope.() -> Unit = {},
) {
    val le = state?.le == true
    val current = if (!le && state?.connected == true) state.current else null
    val title = when {
        le -> tr("媒体输出", "Media output")
        current != null -> tr("当前编码 · A2DP", "Current codec · A2DP")
        reported != "—" -> tr("耳机上报", "Reported by earbuds")
        else -> tr("尚未获取编码", "Codec unavailable")
    }
    val details = if (current == null) emptyList() else with(AudioParameters) {
        listOf(rateLabel(current.rate), bitsLabel(current.bits), channelLabel(current.channel),
            qualityLabel(current.quality)).filterNot { it == "—" }
    }
    val access = if (le || state?.connected != true) null else when (state.access) {
        AudioAccess.SHIZUKU -> "Shizuku"
        AudioAccess.COMPANION -> tr("后台伴随", "Companion")
        AudioAccess.BASIC -> tr("只读", "Read-only")
    }
    val accessTitle = tr("访问方式", "Access")
    kit.Panel {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
            // Leave room for the icon and both text columns. Stack the access row on narrow panes.
            val showAccessInline = maxWidth >= 58.dp + 210.dp * LocalDensity.current.fontScale
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(46.dp).background(colors.primarySoft, RoundedCornerShape(15.dp)),
                        contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ic_card_codec, colors.primary, 25.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        kit.Label(title, size = 13, color = colors.muted)
                        kit.Label(if (le) "LE Audio" else current?.name ?: reported,
                            size = 23, color = colors.primary, bold = true)
                    }
                    if (showAccessInline && access != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            kit.Label(accessTitle, size = 13, color = colors.muted)
                            kit.Label(access, size = 15)
                        }
                    }
                }
                if (details.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        details.forEach {
                            kit.Label(it, Modifier.background(colors.primarySoft, RoundedCornerShape(9.dp))
                                .padding(horizontal = 9.dp, vertical = 5.dp), size = 13, color = colors.primary, bold = true)
                        }
                    }
                }
                if (!showAccessInline && access != null) DeviceValue(accessTitle, access)
            }
        }
        actions()
    }
}

@Composable internal fun AudioPreferenceEditor(
    state: AudioPanelState, active: Boolean, apply: (AudioPreference) -> Unit, reset: () -> Unit,
) {
    val choices = state.choices
    val supported = AudioParameters.supports(choices, state.preference)
    val saved = state.preference.codec.isNotEmpty()
    val editable = active && state.result != AudioResult.APPLYING
    // Parameter changes are staged together. A different codec starts with its own negotiated defaults.
    var draft by remember(state.address, state.preference, choices) {
        mutableStateOf(if (supported) state.preference else AudioPreference())
    }
    val formats = choices.distinctBy { it.key }
    val index = formats.indexOfFirst { it.key == draft.codec }
    val selected = formats.getOrNull(index)
    kit.Choice(tr("手机端编码", "Phone codec"), listOf(tr("跟随系统", "System default")) + formats.map { it.name },
        index + 1, enabled = editable, icon = R.drawable.ic_card_phone, style = ChoiceStyle.CompactMenu) { choice ->
        draft = if (choice == 0) AudioPreference() else AudioPreference(codec = formats[choice - 1].key, auto = draft.auto)
    }
    if (selected != null) {
        with(AudioParameters) {
            AudioOption(tr("采样率", "Sample rate"), rates(choices, draft), draft.rate, editable, ::rateLabel) {
                draft = draft.copy(rate = it)
            }
            AudioOption(tr("位深", "Bit depth"), depths(choices, draft), draft.bits, editable, ::bitsLabel) {
                draft = draft.copy(bits = it)
            }
            AudioOption(tr("声道", "Channels"), channels(choices, draft), draft.channel, editable, ::channelLabel) {
                draft = draft.copy(channel = it)
            }
            if (selected.ldac) AudioOption(tr("LDAC 音质", "LDAC quality"), (1000..1003).toList(),
                draft.quality, editable, ::qualityLabel) { draft = draft.copy(quality = it) }
        }
        kit.Toggle(tr("重连时自动应用", "Apply on reconnect"), draft.auto, enabled = editable) {
            draft = draft.copy(auto = it)
        }
    }
    val button = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 8.dp)
    if (selected != null) {
        val applied = draft == state.preference && AudioParameters.matches(state.current, draft)
        val action = when {
            state.result == AudioResult.APPLYING -> tr("正在应用…", "Applying…")
            applied -> tr("已应用", "Applied")
            else -> tr("应用", "Apply")
        }
        kit.Action(action, button, enabled = editable && !applied && AudioParameters.supports(choices, draft), primary = true) {
            apply(draft)
        }
    } else if (saved) {
        kit.Action(tr("清除偏好", "Clear preferences"), button, enabled = editable, click = reset)
    }
    val hint = when {
        saved && !supported && selected == null -> tr("已保存的组合当前不可用，请重新选择或清除偏好。",
            "The saved combination is unavailable. Choose a new one or clear it.")
        saved && selected == null -> tr("清除偏好后，下次连接将由系统选择。", "After clearing, the system chooses on the next connection.")
        draft != state.preference && state.result in listOf(AudioResult.FALLBACK, AudioResult.RESET, AudioResult.UNCONFIRMED) -> null
        else -> audioResultHint(state.result)
    }
    if (hint != null) Hint(hint)
}

@Composable private fun AudioOption(
    title: String, values: List<Int>, value: Int, enabled: Boolean, label: (Int) -> String, choose: (Int) -> Unit,
) {
    if (values.isEmpty()) return
    val options = listOf(0) + values
    kit.Choice(title, listOf(tr("自动", "Auto")) + values.map(label), options.indexOf(value), enabled,
        style = ChoiceStyle.CompactMenu) { choose(options[it]) }
}

private fun audioResultHint(result: AudioResult) = when (result) {
    AudioResult.FALLBACK -> tr("系统采用了其他参数，实际值见上方。", "The system chose different settings, shown above.")
    AudioResult.UNAVAILABLE -> tr("暂时无法修改参数，请检查连接和授权。", "Check the connection and access to change settings.")
    AudioResult.UNSUPPORTED -> tr("此参数组合当前不可用。", "This combination is unavailable.")
    AudioResult.UNCONFIRMED -> tr("已请求更改，尚未收到系统确认。", "Change requested. Awaiting confirmation from the system.")
    AudioResult.BUSY -> tr("当前无法切换音频参数，请稍后重试。", "Audio settings are busy. Try again later.")
    AudioResult.RESET -> tr("已清除偏好，下次连接将由系统选择。", "Preferences cleared. The system will choose on the next connection.")
    AudioResult.IDLE, AudioResult.APPLYING, AudioResult.APPLIED -> null
}
