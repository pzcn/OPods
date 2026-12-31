package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.isActive
import org.json.JSONObject

internal data class SetupDevice(val item: JSONObject, val connected: Boolean, val known: Boolean) {
    val address = item.str("address")
    val name = item.str("name")
}

// The regular lobby watches saved devices only. During setup watch the paired candidates
// while this screen is in the foreground, without invoking the auto-connect policy.
@Composable internal fun Screen.setupDevices(active: Boolean): List<SetupDevice> {
    if (!active || readOnly || LocalPageLeaving.current || !env.optBoolean("allowed")) return emptyList()
    val enabled = env.optBoolean("enabled")
    val paired = env.arr("devices").objects().filter { it.str("address").isNotBlank() }
    val addresses = paired.mapTo(mutableSetOf()) { it.str("address") }
    val app = LocalContext.current.applicationContext
    var connected by remember(addresses, enabled) { mutableStateOf(emptySet<String>()) }
    LifecycleResumeEffect(app, addresses, enabled) {
        lateinit var watcher: HeadsetWatcher
        fun refresh() {
            val routes = watcher.read(addresses)
            connected = routes.connected
            if (!routes.allowed || routes.enabled != enabled) command("status")
        }
        watcher = HeadsetWatcher(app, ::refresh)
        watcher.start()
        refresh()
        onPauseOrDispose { watcher.close() }
    }
    if (!enabled) return emptyList()
    val online = connected + env.arr("connectedAddresses").strings()
    val saved = env.arr("savedDevices").objects().associateBy { it.str("address") }
    return paired.map {
        val addr = it.str("address")
        SetupDevice(saved[addr] ?: it, addr in online || (s.online && s.deviceId == addr), addr in saved)
    }.sortedWith(compareByDescending<SetupDevice> { it.connected }.thenByDescending { it.item.optBoolean("suggested") })
}

@Composable internal fun Screen.SetupArtwork(device: JSONObject?) {
    // A Bluetooth name can only suggest a bundled illustration. Never save a product ID
    // inferred this way, or use a partial match for variants with a different design.
    val product = device?.str("product").orEmpty().ifEmpty {
        when (device?.str("name")?.lowercase()?.replace(" ", "")?.removePrefix("oppo")) {
            "encoclip2" -> "06E010"
            "encox3" -> "067410"
            else -> ""
        }
    }
    val file = if (device == null || device.str("product").isBlank()) "" else s.lobbyThumbnail(device)
    ProductImage(null, product, file, scaleIcon = true)
}

@Composable internal fun Screen.SetupEarbuds(
    visualHeight: Dp, devices: List<SetupDevice>, selected: SetupDevice?,
    audioFallback: Boolean, added: String, saved: JSONObject?,
    onBack: () -> Unit, onLater: () -> Unit, onSelect: (String) -> Unit, onAdded: (String) -> Unit,
) {
    if (added.isNotEmpty()) {
        SetupPage(tr("已添加耳机", "Earbuds added"), visualHeight, onBack = null,
            action = { SetupButton(tr("进入仪表盘", "Open dashboard")) { root(Page.Home) } }) {
            saved?.let { SetupHeading(it.str("name")) }
            OptionalAccess(added, saved?.optBoolean("companion") == true)
        }
        return
    }
    val allowed = env.optBoolean("allowed")
    val enabled = env.optBoolean("enabled")
    val scope = rememberCoroutineScope()
    var denied by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val button = when {
        !allowed -> tr("允许访问附近的设备", "Allow nearby devices")
        !enabled || selected == null -> tr("前往系统蓝牙设置", "Open Bluetooth settings")
        selected.known -> tr("使用 ${selected.name}", "Use ${selected.name}")
        else -> tr("添加 ${selected.name}", "Add ${selected.name}")
    }
    fun proceed() {
        if (busy) return
        when {
            !allowed -> {
                busy = true
                request("authorize") { result ->
                    if (!scope.isActive) return@request
                    busy = false
                    denied = (result as? JSONObject)?.optBoolean("allowed") == false || result == false
                }
            }
            !enabled || selected == null -> system("bluetooth")
            else -> {
                busy = true
                val method = if (selected.known) "selectDevice" else "addDevice"
                request(method, json("address" to selected.address, "name" to selected.name)) { result ->
                    if (!scope.isActive) return@request
                    busy = false
                    if (result != null && result != false) onAdded(selected.address)
                }
            }
        }
    }
    SetupPage(tr("添加耳机", "Add earbuds"), visualHeight, onBack,
        skip = tr("稍后添加", "Add later"), onSkip = onLater,
        action = { SetupButton(button, !busy, ::proceed) },
    ) {
        if (audioFallback && !env.optBoolean("audioAllowed")) {
            Hint(tr("未获录音权限，已使用「自由流动」。可返回重新选择「随声波动」。",
                "Microphone access wasn't granted. Ambient is active. Go back to try Sound waves again."))
        }
        when {
            !allowed -> {
                SetupHeading(tr("访问附近的设备", "Nearby devices"))
                Hint(tr("允许后，OPods 可以列出系统蓝牙中已配对的耳机，并连接你选择的设备。",
                    "Allow OPods to list paired Bluetooth earbuds and connect to the device you choose."))
                if (denied) kit.Panel {
                    kit.Link(tr("应用权限详情", "App permissions"), tr("也可以稍后在设置中允许访问。", "You can allow access later in Settings."),
                        icon = R.drawable.ic_dash_settings) { system("app") }
                }
            }
            !enabled -> {
                SetupHeading(tr("蓝牙已关闭", "Bluetooth is off"))
                Hint(tr("请在系统设置中打开蓝牙，连接耳机后返回。", "Turn on Bluetooth in Settings, connect your earbuds and return here."))
            }
            devices.isEmpty() -> {
                SetupHeading(tr("没有已配对的耳机", "No paired earbuds"))
                Hint(tr("请先在系统蓝牙设置中配对耳机，再回到这里添加。", "Pair your earbuds in Bluetooth settings, then come back to add them."))
            }
            else -> {
                SetupHeading(tr("选择你的耳机", "Choose your earbuds"))
                kit.Panel(Modifier.selectableGroup()) {
                    devices.forEachIndexed { index, device ->
                        if (index > 0) kit.Divider(76)
                        DeviceChoice(device, selected?.address == device.address) { onSelect(device.address) }
                    }
                }
                kit.Panel {
                    kit.Link(tr("前往系统蓝牙设置", "Open Bluetooth settings"),
                        tr("没找到耳机？先在系统中配对。", "Missing earbuds? Pair them in Bluetooth settings."),
                        icon = R.drawable.ic_dash_bluetooth) { system("bluetooth") }
                }
            }
        }
    }
}

@Composable private fun SetupHeading(text: String) {
    kit.Label(text, Modifier.padding(start = 12.dp, top = 8.dp), 21, colors.text, bold = true)
}

@Composable private fun Screen.DeviceChoice(device: SetupDevice, active: Boolean, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().radioChoice(active, choose).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { SetupArtwork(device.item) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            kit.Label(device.name, size = 16, color = colors.text, bold = true)
            kit.Label(if (device.connected) tr("系统蓝牙已连接", "Connected via Bluetooth") else tr("已配对", "Paired"),
                size = 13, color = if (device.connected) colors.primary else colors.muted)
        }
        kit.CheckMark(active, true)
    }
}

@Composable private fun Screen.OptionalAccess(address: String, companion: Boolean) {
    val notices = env.optBoolean("notices")
    val supported = env.optBoolean("companionSupported")
    if (notices && (!supported || companion)) return
    Hint(tr("以下功能可选，稍后也能在设置中开启。", "These features are optional. You can enable them later in Settings."))
    kit.Panel {
        if (!notices) {
            kit.Link(tr("通知权限", "Notifications"), tr("在通知栏显示耳机电量和快捷控制", "See battery levels and controls in notifications"),
                icon = R.drawable.ic_dash_bell) {
                if (env.optInt("api") >= 33) command("authorizeNotifications") else system("channel")
            }
        }
        if (supported && !companion) {
            if (!notices) kit.Divider(66)
            kit.Link(tr("关联伴随设备", "Associate companion device"), tr("让系统在耳机连接时唤醒 OPods", "Let Android wake OPods when your earbuds connect"),
                icon = R.drawable.ic_dash_devices) { command("companionAssociate", "address" to address) }
        }
    }
}
