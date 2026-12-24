package dev.pedroz.opods

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable internal fun Screen.SettingsPage(page: Page) {
    when (page) {
        Page.Settings -> {
            Section(tr("外观", "Appearance"))
            kit.Panel {
                kit.Link(Page.Effects.title, icon = R.drawable.ic_dash_stars) { go(Page.Effects) }
                kit.Link(tr("主题", "Theme"), icon = R.drawable.ic_dash_theme) { go(Page.Theme) }
                kit.Link(Page.Icons.title, icon = R.drawable.ic_dash_grid) { go(Page.Icons) }
                val langs = listOf("system", "zh", "en")
                kit.Choice(tr("语言", "Language"), listOf(tr("跟随系统", "System"), "简体中文", "English"),
                    langs.indexOf(env.str("language")), icon = R.drawable.ic_dash_language) { command("language", "value" to langs[it]) }
            }
            Section(tr("通知与提醒", "Notifications & alerts"))
            kit.Panel {
                if (env.optBoolean("liveSupported")) kit.Link(Page.LiveSettings.title, icon = R.drawable.ic_dash_devices) { go(Page.LiveSettings) }
                kit.Link(tr("通知栏", "Notifications"), icon = R.drawable.ic_dash_bell) { go(Page.Notices) }
                kit.Link(Page.Actions.title, icon = R.drawable.ic_dash_bolt) { go(Page.Actions) }
            }
            Section(tr("通用", "General"))
            kit.Panel {
                kit.Link(Page.Connect.title, icon = R.drawable.ic_dash_bluetooth) { go(Page.Connect) }
                kit.Link(Page.Backup.title, icon = R.drawable.ic_dash_backup) { go(Page.Backup) }
                kit.Link(Page.Guide.title, icon = R.drawable.ic_dash_guide) { go(Page.Guide) }
                kit.Link(Page.About.title, icon = R.drawable.ic_dash_info) { go(Page.About) }
            }
        }
        Page.Theme -> ThemeSettings()
        Page.Icons -> Icons()
        Page.Effects -> {
            var confirm by remember { mutableStateOf(false) }
            if (confirm) Confirm(tr("启用随声波动？", "Enable music reactive animation?"),
                tr("Android 需要录音权限才能读取播放频谱。OPods 仅在本机通过当前耳机播放时读取，不保存音频。",
                    "Android needs audio permission to read playback levels. OPods reads them only during local playback through these earbuds and does not store audio."),
                { confirm = false }) {
                request("requestMusicAccess") { granted ->
                    if (granted == true) command("playbackEffect", "playbackEffects" to true, "musicReactive" to true)
                    else message(tr("需要录音权限读取频谱", "Audio permission is required for spectrum capture"))
                }
            }
            Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
                if (env.optBoolean("playbackEffects")) Mist(env, true)
                ProductPhoto()
            }
            kit.Panel {
                val mode = when { !env.optBoolean("playbackEffects") -> 0; env.optBoolean("musicReactive") -> 2; else -> 1 }
                kit.Choice(tr("播放动效", "Animation"), listOf(tr("关闭","Off"), tr("自由流动","Ambient"), tr("随声波动","Music reactive")), mode) {
                    if (it == 2) confirm = true
                    else command("playbackEffect", "playbackEffects" to (it == 1), "musicReactive" to false)
                }
                kit.Choice(tr("风格","Style"), listOf(tr("漫雾","Mist"), tr("潮汐","Tide"), tr("旋流","Swirl")), env.optInt("mistStyle")) {
                    command("playbackEffect", "mistStyle" to it)
                }
            }
            Hint(tr("预览使用示例节奏。随声波动仅在本机通过当前耳机播放时读取频谱。","The preview uses a sample rhythm. Music mode reads the spectrum only during local playback on these earbuds."))
        }
        Page.Backup -> {
            var inspect by remember { mutableStateOf(false) }
            kit.Panel {
                kit.Link(tr("导出设置", "Export settings")) { request("backupExport") { if (it == true) message(tr("已导出", "Exported")) } }
                kit.Link(tr("恢复备份", "Restore backup")) { request("backupInspect") { inspect = it == true } }
            }
            Hint(tr("只保存外观、语言、连接和通知等偏好，不包含配对记录或健康数据。","Only app preferences are included. Pairings and health data stay on this phone."))
            if (inspect) kit.Dialog(tr("覆盖当前设置？", "Replace settings?"), tr("将保留设备和历史记录。", "Devices and history will be kept."),
                { inspect = false; command("backupCancel") }) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    kit.Action(tr("取消","Cancel")) { inspect = false; command("backupCancel") }
                    kit.Action(tr("恢复","Restore"), primary = true) {
                        inspect = false
                        request("backupRestore") { if (it == true) message(tr("已恢复设置", "Settings restored")) }
                    }
                }
            }
            DisposableEffect(Unit) { onDispose { if (inspect) command("backupCancel") } }
        }
        Page.Notices, Page.LiveSettings, Page.Actions -> Notifications(page)
        Page.About -> {
            var taps by remember { mutableIntStateOf(0) }
            kit.Panel {
                kit.Link(tr("版本号", "Version"), "OPods  " + env.str("appVersion")) { if (++taps >= 7) { taps = 0; go(Page.Debug) } }
                kit.Link("GitHub", "pzcn/OPods") { command("openGitHub", "url" to "https://github.com/pzcn/OPods") }
                kit.Link(Page.Licenses.title, "GPL-3.0-only") { go(Page.Licenses) }
            }
            Hint(tr("独立开发的 OPPO 和一加耳机管理应用。与设备厂商无隶属关系。","An independent companion for OPPO and OnePlus earbuds. Unaffiliated with the manufacturers."))
        }
        Page.Licenses -> {
            val context = LocalContext.current
            val names = remember { context.assets.list("licenses").orEmpty().sorted() }
            var name by remember { mutableStateOf("") }
            kit.Panel {
                names.forEach { file ->
                    val label = when (file) {
                        "LICENSE" -> "OPods · GPL-3.0"
                        "android.txt" -> "Android · Compose · Miuix"
                        "filament.txt" -> "Filament"
                        "rust.txt" -> "Rust"
                        else -> file
                    }
                    kit.Link(label) { name = file }
                }
            }
            if (name.isNotEmpty()) {
                val body by produceState("", name) { value = withContext(Dispatchers.IO) { context.assets.open("licenses/$name").bufferedReader().use { it.readText() } } }
                SelectionContainer {
                    Column { body.chunked(3000).forEach { kit.Label(it, size = 12) } }
                }
            }
        }
        else -> Unit
    }
}

@Composable private fun Screen.ThemeSettings() {
    fun theme(k: String, v: Any) = command("theme", k to v)
    kit.Panel {
        val modes = listOf("system", "light", "dark")
        kit.Choice(tr("主题","Theme"), listOf(tr("跟随系统","System"), tr("浅色","Light"), tr("深色","Dark")), modes.indexOf(env.str("theme"))) {
            theme("value", modes[it])
        }
        val styles = listOf("vivid","tinted","soft","monochrome")
        kit.Choice(tr("色彩风格","Palette"), listOf(tr("鲜明","Vivid"),tr("着色","Tinted"),tr("柔和","Soft"),tr("单色","Neutral")), styles.indexOf(env.str("colorStyle"))) {
            theme("style", styles[it])
        }
        kit.Toggle(tr("纯黑背景","Black background"), env.optBoolean("pureBlack")) { theme("pureBlack", it) }
        if (env.optInt("accent") != 0) kit.Toggle(tr("系统取色","Dynamic color"),env.optBoolean("dynamic")) { theme("dynamic", it) }
        val seeds = listOf(0xff006d61,0xff1870dc,0xff7b52c7,0xffb94d85,0xffd25333,0xffb57b15)
        Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement = Arrangement.SpaceBetween) {
            seeds.forEach { seed ->
                Box(Modifier.size(36.dp).background(Color(seed.toInt()), RoundedCornerShape(50))
                    .clickable { command("theme","seed" to seed, "dynamic" to false) }, contentAlignment = Alignment.Center) {
                    if (seed == env.optLong("seedColor")) kit.Label("✓", color = Color.White)
                }
            }
        }
        var hex by remember(env.optLong("seedColor")) { mutableStateOf("%06X".format(env.optInt("seedColor") and 0xffffff)) }
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { kit.Input(tr("自定义色值","Custom color"), hex) { hex = it.trim().removePrefix("#") } }
            kit.Action(tr("应用","Apply"),enabled = hex.matches(Regex("[a-fA-F0-9]{6}"))) {
                command("theme","seed" to (0xff000000L or hex.toLong(16)), "dynamic" to false)
            }
        }
    }
    kit.Panel {
        kit.Toggle(tr("悬浮底栏","Floating navigation"), env.optBoolean("floatingBar")) { theme("floatingBar", it) }
        val fonts = listOf("") + env.arr("fonts").strings()
        kit.Choice(tr("字体","Font"), fonts.map { it.ifBlank { tr("默认","Default") } }, fonts.indexOf(env.str("fontFamily"))) { theme("fontFamily",fonts[it]) }
        kit.Toggle(tr("自定义字号","Custom text size"),env.optBoolean("textScaleEnabled")) { theme("textScaleEnabled", it) }
        if (env.optBoolean("textScaleEnabled")) kit.Range(tr("缩放","Scale"), ((env.optDouble("textScale") * 100 - 85) / 5).roundToInt(),
            (85..135 step 5).map { "$it%" }, true) { theme("textScale", .85 + it * .05) }
    }
}

@Composable private fun Screen.Icons() {
    var icons by remember { mutableStateOf(emptyList<Map<*, *>>()) }
    LaunchedEffect(Unit) { request("appIcons") { icons = (it as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty() } }
    icons.chunked(4).forEach { group ->
        Row(Modifier.fillMaxWidth()) {
            group.forEach { item ->
                val id = item["id"] as String
                val data = item["preview"] as ByteArray
                val image = remember(id) { BitmapFactory.decodeByteArray(data, 0, data.size).asImageBitmap() }
                Column(Modifier.weight(1f).clickable {
                    request("setAppIcon",json("icon" to id)) { command("status") }
                }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(image,null,Modifier.size(62.dp).clip(RoundedCornerShape(16.dp)))
                    kit.Label(item[tr("zh","en")].toString(), size = 13, color = if (id == env.str("appIcon")) colors.primary else colors.text)
                }
            }
        }
    }
}

@Composable private fun Screen.Notifications(page: Page) {
    fun update(k: String, v: Any) = command("notification", k to v)
    if (page == Page.Actions) {
        val order = env.arr("notifActions").strings()
        fun move(i: Int, delta: Int) = update("notifActions", order.toMutableList().apply { add(i + delta, removeAt(i)) })
        kit.Panel {
            (order + listOf("anc","game","spatial","wind")).distinct().forEachIndexed { i, k ->
                kit.Toggle(controlName(k), k in order, s.frame.obj("notifActionLabels").str(k).ifBlank { null }) {
                    update("notifActions", if (it) order + k else order - k)
                }
                if (k in order) Row(Modifier.padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    kit.Action(tr("上移","Up"), enabled = i > 0) { move(i, -1) }
                    kit.Action(tr("下移","Down"), enabled = i < order.lastIndex) { move(i, 1) }
                }
            }
        }
        Hint(tr("按顺序展示耳机支持的前三项。", "Shows the first three supported actions in order."))
        return
    }
    NotificationPreview(env, s, live = page == Page.LiveSettings)
    if (page == Page.LiveSettings) {
        val options = env.obj("liveOptions")
        fun change(k: String, v: Any) = update("liveOptions", options.merged(json(k to v)))
        kit.Panel {
            kit.Toggle(Page.LiveSettings.title, env.optBoolean("live"), s.frame.str("liveStatus")) { update("live",it) }
            kit.Link(tr("系统权限","System access"),s.frame.str("liveLastStatus")) { system("live") }
            val pins = listOf("off","worn","connected")
            kit.Choice(tr("常驻","Pin"),listOf(tr("关闭","Off"),tr("佩戴期间","While worn"),tr("连接期间","While connected")),pins.indexOf(options.str("pin"))) { change("pin",pins[it]) }
            val content = listOf("battery","anc","icon")
            kit.Choice(tr("胶囊内容","Chip"),listOf(tr("电量","Battery"),controlName("anc"),tr("图标","Icon")),content.indexOf(options.str("content"))) { change("content",content[it]) }
            for ((k, nums) in mapOf("duration" to listOf(3,5,10), "step" to listOf(0,1,5,10,20),"gap" to listOf(0,10,20,30))) {
                kit.Choice(liveLabel(k),nums.map { "$it" + if (k == "step") "%" else "s" },nums.indexOf(options.optInt(k))) { change(k,nums[it]) }
            }
        }
        Section(tr("提醒项目","Events"))
        kit.Panel {
            for (k in options.keys().asSequence().sorted()) if (options.opt(k) is Boolean) kit.Toggle(liveLabel(k), options.optBoolean(k)) { change(k,it) }
        }
        return
    }
    kit.Panel {
        kit.Link(tr("系统通知设置","System notifications")) { system("channel") }
        kit.Link(Page.Actions.title) { go(Page.Actions) }
        if (env.optBoolean("liveSupported")) kit.Link(Page.LiveSettings.title) { go(Page.LiveSettings) }
    }
    kit.Panel {
        for (k in listOf("notifTitleAnc","notifBuds","notifCase","notifWear","notifAnc","notifCodec","notifProgress","low","fallAlert","postureAlert"))
            kit.Toggle(liveLabel(k),env.optBoolean(k)) { update(k,it) }
        kit.Range(tr("低电量阈值","Low battery threshold"),env.optInt("lowThreshold") - 10,(10..30).map { "$it%" },env.optBoolean("low")) {
            update("lowThreshold",it + 10)
        }
    }
}

/** Sample values only. No command or service reference is available in this preview. */
@Composable private fun NotificationPreview(env: JSONObject, state: PodsState, live: Boolean) {
    val scenes = listOf(tr("已连接", "Connected"), tr("深度降噪", "Deep ANC"), tr("低电量", "Low battery"))
    var scene by rememberSaveable { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(!live) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(expanded, lifecycle) {
        if (!expanded) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(4000)
                scene = (scene + 1) % scenes.size
            }
        }
    }
    val battery = if (scene == 2) "12%" else "82%"
    val mode = if (scene == 1) noiseName(4) else noiseName(2)
    val label = when (env.obj("liveOptions").str("content")) {
        "anc" -> mode
        "icon" -> "OPods"
        else -> battery
    }
    kit.Panel {
        if (live) kit.Link(tr("状态栏预览", "Chip preview"), "$label  ·  " + scenes[scene]) { expanded = !expanded }
        if (expanded) {
            var sample by remember(scene) { mutableStateOf("") }
            val detail = listOfNotNull(
                battery.takeIf { env.optBoolean("notifBuds", true) },
                mode.takeIf { env.optBoolean("notifAnc", true) },
                codec(state.value("codec")).takeIf { env.optBoolean("notifCodec") && it != "—" },
            )
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_shortcut_buds), null, Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    kit.Label(if (state.online) state.name else "OPods", bold = true)
                    kit.Label(sample.ifEmpty { detail.joinToString("  ·  ") }, size = 13, color = colors.muted)
                }
            }
            val order = env.arr("notifActions").strings()
            val actions = if (state.ready) QuickActions.resolve(state.device, order).map { it.label } else order.take(3).map(::controlName)
            if (actions.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
                actions.forEach { name ->
                    kit.Action(name) { sample = tr("预览", "Preview") + " · " + name }
                }
            }
            if (live) kit.Choice(tr("演示场景", "Scene"), scenes, scene) { scene = it }
        }
    }
    Hint(tr("仅供预览，操作不会发送到耳机。实际显示由系统决定。", "Preview only. No commands are sent. Actual layout depends on Android."))
}

private fun liveLabel(key: String) = when (key) {
    "notifTitleAnc" -> tr("标题显示降噪","Noise mode in title")
    "notifBuds" -> tr("耳机电量","Earbud batteries")
    "notifCase","caseBattery" -> tr("充电盒电量","Case battery")
    "notifWear","wear" -> tr("佩戴状态","Wear state")
    "notifAnc","anc" -> controlName("anc")
    "notifCodec","codec" -> controlName("codec")
    "notifProgress" -> tr("电量进度条","Battery bar")
    "low" -> tr("低电量提醒","Low battery")
    "caseLow" -> tr("充电盒低电量","Low case battery")
    "fallAlert","drop" -> tr("掉落提醒","Fall alert")
    "postureAlert" -> tr("姿态提醒","Posture alerts")
    "duration" -> tr("显示时长","Duration")
    "step" -> tr("电量变化","Battery change")
    "gap" -> tr("最短间隔","Minimum interval")
    "screenOnly" -> tr("仅亮屏","When screen is on")
    "hideInApp" -> tr("应用内隐藏","Hide in app")
    "chargeStart" -> tr("开始充电","Charging")
    "chargeFull" -> tr("充满电","Charged")
    "connect" -> tr("连接","Connected")
    "disconnect" -> tr("断开","Disconnected")
    "reconnect" -> tr("重新连接","Reconnected")
    "dock" -> tr("入盒","In case")
    "strength" -> tr("降噪强度","ANC level")
    "findBuds" -> controlName("ring")
    "findPhone" -> tr("查找手机","Find phone")
    else -> controlName(key)
}
