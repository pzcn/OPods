package dev.pedroz.opods

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInCubic
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectableGroup

@Composable internal fun Screen.SettingsPage(page: Page) {
    when (page) {
        Page.Settings -> {
            Section(tr("外观", "Appearance"))
            kit.Panel {
                kit.DetailLink(Page.Effects, icon = R.drawable.ic_dash_stars) { go(Page.Effects) }
                kit.DetailLink(Page.Theme, icon = R.drawable.ic_dash_theme) { go(Page.Theme) }
                val langs = listOf("system", "zh", "en")
                kit.Choice(tr("语言", "Language"), listOf(tr("跟随系统", "System"), "简体中文", "English"),
                    langs.indexOf(env.str("language", "system")), icon = R.drawable.ic_dash_language) { command("language", "value" to langs[it]) }
            }
            Section(tr("通知与提醒", "Notifications & alerts"))
            kit.Panel {
                if (env.optBoolean("liveSupported")) {
                    val liveSummary = if (env.optBoolean("live") && !env.optBoolean("promotable")) {
                        tr("需要权限", "Permission needed")
                    } else null
                    kit.DetailLink(Page.LiveSettings, liveSummary, icon = R.drawable.ic_dash_devices) { go(Page.LiveSettings) }
                }
                kit.DetailLink(Page.Notices, title = tr("通知栏", "Notifications"), icon = R.drawable.ic_dash_bell) { go(Page.Notices) }
                kit.DetailLink(Page.Actions, icon = R.drawable.ic_dash_bolt) { go(Page.Actions) }
            }
            Section(tr("通用", "General"))
            kit.Panel {
                kit.DetailLink(Page.Connect, icon = R.drawable.ic_dash_bluetooth) { go(Page.Connect) }
                kit.DetailLink(Page.Backup, icon = R.drawable.ic_dash_backup) { go(Page.Backup) }
                kit.DetailLink(Page.Advanced, icon = R.drawable.ic_dash_sliders) { go(Page.Advanced) }
                kit.DetailLink(Page.Guide, icon = R.drawable.ic_dash_guide) { go(Page.Guide) }
                kit.DetailLink(Page.About, icon = R.drawable.ic_dash_info) { go(Page.About) }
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
                if (it == 2) {
                    if (env.optBoolean("audioAllowed")) {
                        command("playbackEffect", "playbackEffects" to true, "musicReactive" to true)
                    } else {
                        confirm = true
                    }
                } else command("playbackEffect", "playbackEffects" to (it == 1), "musicReactive" to false)
            }
            Hint(tr("仅「随声波动」需录音权限。只分析频谱，不保存音频。",
                "Only Sound waves requires audio permission. OPods analyzes the playback spectrum without saving audio."))
            AnimatedVisibility(
                visible = mode != 0,
                enter = fadeIn(tween(180)) + expandVertically(tween(220, easing = EaseOutCubic), expandFrom = Alignment.Top),
                exit = fadeOut(tween(140)) + shrinkVertically(tween(180, easing = EaseInCubic), shrinkTowards = Alignment.Top),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Section(tr("样式", "Style"))
                    MistStylePicker(reactive = mode == 2)
                }
            }
        }
        Page.Backup -> BackupPage()
        Page.Advanced -> AdvancedSettings()
        Page.Privacy -> PrivacyPage()
        Page.Notices, Page.LiveSettings, Page.Actions -> Notifications(page)
        Page.Licenses -> {
            val context = LocalContext.current
            val files = remember(context) { context.assets.list("licenses").orEmpty().sorted() }
            kit.Panel {
                files.forEachIndexed { i, file ->
                    if (i > 0) kit.Divider(56)
                    kit.Link(licenseTitle(file), icon = R.drawable.ic_dash_guide) {
                        licenseFile.value = file
                        go(Page.LicenseText)
                    }
                }
            }
        }
        else -> Unit
    }
}

internal fun MistStyle.label() = when (this) {
    MistStyle.Drift -> tr("漫雾", "Drift")
    MistStyle.Tide -> tr("潮汐", "Tide")
    MistStyle.Aurora -> tr("极光", "Aurora")
    MistStyle.Nebula -> tr("星云", "Nebula")
}

@Composable internal fun Screen.MistStyleCards(selected: MistStyle, reactive: Boolean, select: (MistStyle) -> Unit) {
    val shape = RoundedCornerShape(kit.panelRadius)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MistStyle.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (style in pair) {
                    val active = style == selected
                    val fill by animateColorAsState(if (active) colors.primarySoft else colors.card)
                    Column(
                        Modifier.weight(1f).clip(shape).background(fill)
                            .border(1.5.dp, if (active) colors.primary else Color.Transparent, shape)
                            .radioChoice(active) { select(style) }
                            .padding(bottom = 12.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().height(78.dp)) {
                            MistLayer(style, tuning = env.tuning(style), sample = reactive, thumbnail = true)
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                            kit.Label(style.label(), Modifier.weight(1f), size = 14,
                                color = if (active) colors.primary else colors.text, bold = active)
                            if (active) Glyph(R.drawable.ic_card_check, colors.primary, 18.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Screen.MistStylePicker(reactive: Boolean) {
    val selected = env.mistStyle()
    MistStyleCards(selected, reactive) { command("playbackEffect", "mistStyle" to it.id) }
    if (reactive) key(selected) {
        val tuning = env.tuning(selected)
        val labels = MistTuning.steps.map { if (it == MistTuning.DEFAULT) tr("标准", "Default") else "${it * 10}%" }
        Section(tr("${selected.label()} · 随声波动", "${selected.label()} · Sound waves"))
        kit.Panel {
            kit.Range(tr("响应强度", "Response strength"), tuning.strength, labels, true) {
                command("playbackEffect", selected.strengthKey to it)
            }
            kit.Divider()
            kit.Range(tr("惯性", "Inertia"), tuning.inertia, labels, true) {
                command("playbackEffect", selected.inertiaKey to it)
            }
        }
    }
}
