package dev.pedroz.opods

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
                if (env.optBoolean("liveSupported")) {
                    val liveSummary = if (env.optBoolean("live") && !env.optBoolean("promotable")) {
                        tr("需要权限", "Permission needed")
                    } else null
                    kit.Link(Page.LiveSettings.title, liveSummary, icon = R.drawable.ic_dash_devices) { go(Page.LiveSettings) }
                }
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
            val mode = when {
                !env.optBoolean("playbackEffects", true) -> 0
                env.optBoolean("musicReactive") -> 2
                else -> 1
            }
            val caption = when {
                !android.animation.ValueAnimator.areAnimatorsEnabled() -> tr("系统已关闭动画", "System animations are off")
                mode == 0 -> tr("动效已关闭", "Effects off")
                mode == 2 -> tr("示例节奏", "Sample rhythm")
                else -> tr("预览", "Preview")
            }
            kit.Panel {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().height((maxWidth * .79f).coerceIn(210.dp, 312.dp)), contentAlignment = Alignment.Center) {
                        if (mode != 0) Mist(env, true)
                        Box(Modifier.fillMaxSize(.83f), contentAlignment = Alignment.Center) { ProductPhoto() }
                        kit.Label(caption, Modifier.align(Alignment.TopStart).padding(14.dp)
                            .background(colors.card.copy(.84f), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                            size = 12, color = colors.muted, bold = true)
                    }
                }
            }
            Section(tr("模式", "Mode"))
            SegmentedTabs(listOf(tr("关闭", "Off"), tr("自由流动", "Ambient"), tr("随声波动", "Sound waves")), mode) {
                if (it == 2) confirm = true
                else command("playbackEffect", "playbackEffects" to (it == 1), "musicReactive" to false)
            }
            Hint(tr("仅「随声波动」需录音权限。只分析频谱，不保存音频。",
                "Only Sound waves requires audio permission. OPods analyzes the playback spectrum without saving audio."))
            AnimatedVisibility(mode != 0) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Section(tr("样式", "Style"))
                    val styles = listOf(R.drawable.ic_dash_stars to tr("漫雾", "Drift"),
                        R.drawable.ic_tile_noise to tr("潮汐", "Tide"), R.drawable.ic_tile_wind to tr("旋流", "Swirl"))
                    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        styles.forEachIndexed { index, (icon, label) ->
                            val active = env.optInt("mistStyle") == index
                            val fill by animateColorAsState(if (active) colors.primary.copy(.13f) else colors.card)
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(fill)
                                .selectable(active, role = Role.RadioButton) {
                                    if (!active) command("playbackEffect", "mistStyle" to index)
                                }
                                .padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Glyph(icon, if (active) colors.primary else colors.muted, 30.dp)
                                kit.Label(label, color = if (active) colors.primary else colors.text, bold = true)
                            }
                        }
                    }
                }
            }
        }
        Page.Backup -> {
            var inspect by remember { mutableStateOf(false) }
            kit.Panel {
                kit.CommandRow(tr("备份设置", "Back up settings"), tr("保存为 JSON 文件", "Save as JSON"),
                    icon = R.drawable.ic_dash_backup) {
                    request("backupExport") { if (it == true) message(tr("已保存备份", "Backup saved")) }
                }
                kit.CommandRow(tr("恢复设置", "Restore settings"), tr("选择备份文件", "Choose a file"),
                    icon = R.drawable.ic_dash_history) {
                    request("backupInspect") { inspect = it == true }
                }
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
            fun open(path: String) = command("openGitHub", "url" to "https://github.com/$path")
            Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.ic_opods), null, Modifier.size(88.dp).clip(RoundedCornerShape(23.dp)))
                kit.Label("OPods", Modifier.padding(top = 14.dp), size = 26, bold = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    Row(Modifier.clickable {
                        taps++
                        if (taps >= 7) {
                            taps = 0
                            go(Page.Debug)
                        } else if (taps >= 4) {
                            val n = 7 - taps
                            message(tr("再点击 $n 次打开调试设置", "$n more taps for debug settings"))
                        }
                    }.padding(vertical = 8.dp).background(colors.primary, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        kit.Label(tr("版本号", "Version"), size = 13, color = colors.card, bold = true)
                        kit.Label(env.str("appVersion", BuildConfig.VERSION_NAME), size = 13, color = colors.card, bold = true)
                    }
                    kit.Label("GPL-3.0 ↗", Modifier.clickable { open("pzcn/OPods/blob/main/LICENSE") }
                        .padding(vertical = 8.dp).background(colors.card, CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp), size = 13, color = colors.muted, bold = true)
                }
                kit.Label(tr("OPPO 与一加耳机伴侣", "Companion for OPPO and OnePlus earbuds"), color = colors.muted)
            }
            kit.Panel {
                kit.Link(tr("项目主页", "Project homepage"), "pzcn/OPods", icon = R.drawable.ic_dash_grid) { open("pzcn/OPods") }
                kit.Link(tr("问题反馈", "Report an issue"), icon = R.drawable.ic_control_chat) { open("pzcn/OPods/issues") }
                kit.Link(Page.Licenses.title, icon = R.drawable.ic_dash_guide) { go(Page.Licenses) }
            }
            Section(tr("致谢", "Credits"))
            kit.Panel {
                kit.Link("HeyMelody for Windows", icon = R.drawable.ic_card_laptop) { open("swift-lee/heymelody-windows") }
                kit.Link("Miuix", icon = R.drawable.ic_dash_theme) { open("compose-miuix-ui/miuix") }
            }
            Hint(tr("独立开发，与设备厂商无隶属关系。", "Independently developed. Unaffiliated with the manufacturers."))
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
                    kit.Link(label, icon = R.drawable.ic_dash_guide) { name = file }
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
