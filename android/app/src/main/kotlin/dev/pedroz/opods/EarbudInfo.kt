package dev.pedroz.opods

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable internal fun Screen.EarbudInfo(audio: AudioPanelState? = audioState()) {
    key(s.deviceId) { DeviceSummary() }
    BluetoothAudioSection(audio)
    EarbudDetails()
    AdvancedDeviceSettings()
}

@Composable private fun Screen.DeviceSummary() {
    val art = s.artwork
    val color = s.color
    val colorName = art.str("colorName").trim().takeIf { color != null && !art.optBoolean("defaultImage") }
    val choices = if (s.preview || color == null) emptyList() else art.arr("choices").objects()
        .filter { it.str("image").isNotBlank() }
    kit.Panel {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The persistent dashboard pane already shows the live model.
            if (!LocalDashboardDetail.current) {
                val image = art.str("modelPath").ifBlank { art.str("path") }
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    ProductImage(null, s.product, if (s.preview) "" else image, bundled = s.preview, scaleIcon = true)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                kit.Label(tr("型号", "Model"), size = 13, color = colors.muted)
                kit.Label(s.name.removePrefix("OPPO "), size = 21, bold = true)
            }
        }
        kit.Divider()
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DeviceValue(tr("固件版本", "Firmware"), s.device.str("firmware").ifBlank { tr("未上报", "Not reported") })
            if (!s.preview && s.selected.isNotBlank()) DeviceValue(tr("蓝牙地址", "Bluetooth address"), s.selected)
            if (choices.isEmpty() && !colorName.isNullOrBlank()) DeviceValue(tr("耳机配色", "Earbud color"), colorName)
        }
        if (choices.isNotEmpty() && color != null) key(s.product, color) {
            val names = choices.mapIndexed { i, item ->
                item.str("name").ifBlank { tr("配色", "Color") + " " + (i + 1) }
            }
            val image = art.str("selectedImage")
            val selected = if (image.isNotBlank()) choices.indexOfFirst { it.str("image") == image }
                else names.indices.singleOrNull { names[it] == colorName } ?: -1
            val title = if (selected < 0) tr("选择耳机配色", "Choose earbud color") else tr("耳机配色", "Earbud color")
            kit.Divider()
            kit.Choice(title, names, selected, enabled = !readOnly, style = ChoiceStyle.List) { index ->
                command("artworkSelect", "product" to s.product, "color" to color, "image" to choices[index].str("image"))
            }
        }
    }
}

// Long names and addresses can use the whole next line on a narrow pane or at larger text scales.
@Composable internal fun DeviceValue(label: String, value: String) {
    FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        kit.Label(label, Modifier.padding(end = 12.dp), size = 14, color = colors.muted)
        kit.Label(value, size = 14)
    }
}

@Composable private fun Screen.AdvancedDeviceSettings() {
    Section(tr("进阶配置", "Advanced"))
    kit.Panel {
        val saved = s.saved
        val address = saved?.str("address").orEmpty()
        if (env.optBoolean("companionSupported") && saved != null && address.isNotBlank()) {
            key(address) { CompanionAccess(address, saved.optBoolean("companion")) }
            kit.Divider(66)
        }
        val count = s.device.obj("discovery").arr("enabled").length()
        val status = when {
            !s.online -> tr("需连接耳机", "Connect earbuds")
            s.syncingControls -> tr("正在同步…", "Syncing…")
            !s.ready -> tr("暂不支持", "Unavailable")
            count > 0 -> tr("已启用 $count 项", "$count enabled")
            else -> null
        }
        kit.Link(Page.Unlock.title, status, enabled = s.ready, icon = R.drawable.ic_dash_sliders) { go(Page.Unlock) }
    }
}

@Composable private fun Screen.CompanionAccess(address: String, associated: Boolean) {
    val allowed = env.optBoolean("allowed")
    val bluetooth = env.optBoolean("enabled")
    val autoConnect = env.optBoolean("autoConnect", true)
    val granted = allowed && associated && autoConnect
    val summary = when {
        !allowed -> tr("请先允许 OPods 访问附近设备", "Allow access to nearby devices first")
        associated && !autoConnect -> tr("已授权 · 自动连接已关闭", "Access granted · Auto-connect is off")
        associated -> tr("已授权", "Access granted")
        !bluetooth -> tr("请先打开蓝牙，再授权后台伴随", "Turn on Bluetooth to grant companion access")
        autoConnect -> tr("未授权", "Not authorized")
        else -> tr("授权后需开启自动连接，才能在后台同步", "After granting access, turn on auto-connect to sync in the background")
    }
    // Only animate labels and the trailing glyph. The entire row always acts on current system state.
    val action = if (granted) Modifier else Modifier.clickable(role = Role.Button) {
        when {
            !allowed -> command("authorize")
            associated -> go(Page.Connect)
            !bluetooth -> system("bluetooth")
            else -> command("companionAssociate", "address" to address)
        }
    }
    Row(
        Modifier.fillMaxWidth().then(action).heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        DetailIcon(R.drawable.ic_dash_devices)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            kit.Label(tr("后台伴随", "Companion access"), size = if (kit === MiuixKit) 16 else 15)
            AnimatedContent(
                targetState = summary,
                transitionSpec = { fadeIn(tween(150, 65)) togetherWith fadeOut(tween(85)) },
                label = "Companion status",
            ) { text -> kit.Label(text, size = 13, color = colors.muted) }
        }
        AnimatedContent(
            targetState = granted, contentAlignment = Alignment.Center,
            transitionSpec = {
                (fadeIn(tween(150, 50)) + scaleIn(tween(190), initialScale = .72f)) togetherWith fadeOut(tween(90))
            },
            label = "Companion access",
        ) { checked ->
            if (checked) Glyph(R.drawable.ic_card_check, colors.primary, 18.dp)
            else Glyph(R.drawable.ic_card_go, colors.muted, 16.dp)
        }
    }
}
