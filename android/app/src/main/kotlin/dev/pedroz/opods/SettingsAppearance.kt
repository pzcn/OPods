package dev.pedroz.opods

import android.graphics.Bitmap
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val presets get() = linkedMapOf(
    DEFAULT_SEED_COLOR to tr("晴空蓝", "Sky blue"), 0xFF006D61L to tr("翠青", "Teal"),
    0xFF6750A4L to tr("鸢尾紫", "Iris"), 0xFF1A73E8L to tr("钴蓝", "Cobalt"),
    0xFF2E7D32L to tr("森绿", "Forest"), 0xFFD95D1EL to tr("琥珀橙", "Amber"),
    0xFFC8324BL to tr("绯红", "Crimson"), 0xFF546E7AL to tr("岩灰", "Slate"),
)
private fun hexColor(argb: Long) = "%06X".format(argb and 0xFFFFFFL)

@Composable internal fun Screen.ThemeSettings() {
    fun theme(k: String, v: Any) = command("theme", k to v)
    val uiStyles = listOf("miuix", "md3e", "prism")
    val uiShortLabels = listOf("Miuix", "MD3E", "Prism")
    val currentUi = uiStyles.indexOf(env.str("uiStyle", "miuix")).coerceAtLeast(0)

    val modes = listOf("system", "light", "dark")
    val styles = listOf("vivid", "tinted", "soft", "monochrome")
    val names = listOf(tr("鲜明", "Vivid"), tr("着色", "Tinted"), tr("轻柔", "Soft"), tr("单色", "Mono"))
    val style = styles.indexOf(env.str("colorStyle")).coerceAtLeast(0)
    val floating = env.optBoolean("floatingBar", true)
    val seed = env.optLong("seedColor", DEFAULT_SEED_COLOR) and 0xFFFFFFFFL
    val dynamic = env.optBoolean("dynamic") && env.optInt("accent") != 0
    val active = Color(if (dynamic) env.optInt("accent") else seed.toInt())

    ThemePreview(uiShortLabels[currentUi], names[style], floating)

    Section(tr("界面风格", "Interface style"))
    kit.Panel {
        Box(Modifier.padding(16.dp)) {
            SegmentedTabs(uiShortLabels, currentUi) { theme("uiStyle", uiStyles[it]) }
        }
        kit.Divider()
        val icon = currentIcon()
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { go(Page.Icons) }
                .heightIn(min = 62.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandIcon(34.dp)
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                kit.Label(Page.Icons.title, Modifier.padding(end = 8.dp), size = 16, bold = true)
                kit.Label(tr(icon.zh, icon.en), size = 14, color = colors.muted)
            }
            Glyph(R.drawable.ic_card_go, colors.muted, 16.dp)
        }
        kit.Divider(64)
        kit.Toggle(
            tr("震动反馈", "Haptic feedback"), env.optBoolean("haptics", true),
            icon = R.drawable.ic_card_gestures,
        ) { theme("haptics", it) }
    }

    Section(tr("外观模式", "Appearance"))
    kit.Panel {
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 6.dp)) {
            SegmentedTabs(
                listOf(tr("跟随系统", "System"), tr("浅色", "Light"), tr("深色", "Dark")),
                modes.indexOf(env.str("theme")).coerceAtLeast(0),
            ) { theme("value", modes[it]) }
        }
        kit.Toggle(tr("纯黑模式", "Pure black"), env.optBoolean("pureBlack"), icon = R.drawable.ic_dash_theme) {
            theme("pureBlack", it)
        }
        if (kit.supportsGlass) {
            kit.Divider()
            val glassModes = listOf("off", "standard", "ultra")
            val selected = glassModes.indexOf(env.str("liquidGlass")).takeIf { it >= 0 } ?: glassModes.lastIndex
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                kit.Label(tr("液态玻璃", "Liquid glass"), size = 16, bold = true)
                SegmentedTabs(
                    listOf(tr("关闭", "Off"), tr("轻量", "Light"), tr("极致", "Ultra")),
                    selected,
                ) { theme("liquidGlass", glassModes[it]) }
            }
        }
    }

    Section(tr("主题色", "Accent color"))
    kit.Panel {
        if (env.optInt("accent") != 0) {
            kit.Toggle(tr("跟随系统配色", "Use system colors"), dynamic, icon = R.drawable.ic_dash_theme) {
                theme("dynamic", it)
            }
        }
        AccentGrid(seed, dynamic)
    }

    Section(tr("色彩风格", "Color style"))
    val dark = colors.surface.luminance() < .5f
    val compactColors = LocalDensity.current.fontScale > 1.2f
    styles.indices.chunked(if (compactColors) 1 else 2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { i ->
                val checked = style == i
                val shape = RoundedCornerShape(20.dp)
                val edge by animateColorAsState(if (checked) colors.primary else Color.Transparent)
                kit.Panel(Modifier.weight(1f).clip(shape).border(1.5.dp, edge, shape)
                    .radioChoice(checked) { theme("style", styles[i]) }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        kit.Theme(Appearance(dark, active, styles[i], false)) {
                            Swatch(colors.primary, checked, Modifier.size(36.dp))
                        }
                        kit.Label(names[i], size = 14, bold = checked)
                    }
                }
            }
        }
    }

    Section(tr("界面与排版", "Layout & scale"))
    kit.Panel {
        kit.Toggle(tr("悬浮底栏", "Floating navigation"), floating, icon = R.drawable.ic_card_phone) { theme("floatingBar", it) }
        kit.Divider(66)
        kit.Toggle(tr("列表图标底色", "Tint icon backgrounds"), env.optBoolean("filledIcons", true),
            icon = R.drawable.ic_dash_grid) { theme("filledIcons", it) }
        kit.Divider(16)
        val scaleSteps = (85..135 step 5).toList()
        val scaleLabels = scaleSteps.map { if (it == 100) tr("标准", "Default") else "$it%" }
        val scaleIdx = ((env.optDouble("textScale", 1.0) * 100 - 85) / 5).roundToInt().coerceIn(scaleSteps.indices)
        kit.Range(tr("字体缩放", "Text scale"), scaleIdx, scaleLabels, true) {
            theme("textScale", scaleSteps[it] / 100.0)
        }
    }

    kit.Action(tr("恢复默认主题", "Reset theme"), Modifier.fillMaxWidth()) {
        command(
            "theme",
            "uiStyle" to "miuix",
            "value" to "system",
            "style" to "vivid",
            "seed" to DEFAULT_SEED_COLOR,
            "dynamic" to false,
            "pureBlack" to false,
            "floatingBar" to true,
            "filledIcons" to true,
            "liquidGlass" to "ultra",
            "textScale" to 1.0,
        )
    }
}

@Composable private fun Screen.AccentGrid(seed: Long, dynamic: Boolean) {
    val haptics = LocalHapticFeedback.current
    val fixed = presets
    val custom = buildSet {
        val stored = env.arr("customColors")
        repeat(stored.length()) {
            val argb = stored.optLong(it) and 0xFFFFFFFFL
            if (argb >= 0xFF000000L && argb !in fixed) add(argb)
        }
        if (seed !in fixed) add(seed)
    }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val swatches = fixed.keys + custom + 0L
    SettingsGrid(swatches.toList()) { value ->
        val checked = !dynamic && value == seed
        val shape = RoundedCornerShape(16.dp)
        val fill by animateColorAsState(if (checked) colors.primary.copy(.11f) else Color.Transparent)
        Column(Modifier.fillMaxWidth().clip(shape).background(fill).semantics { selected = checked }
            .combinedClickable(
                role = if (value == 0L) Role.Button else Role.RadioButton,
                onLongClickLabel = tr("编辑或删除", "Edit or delete"),
                onLongClick = if (value in custom) ({ editing = value }) else null,
                onClick = {
                    if (value == 0L) editing = 0L
                    else if (!checked) {
                        haptics.tick()
                        command("theme", "seed" to value, "dynamic" to false)
                    }
                }
            ).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (value == 0L) {
                Box(Modifier.size(46.dp).background(colors.surface, CircleShape), contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.ic_detail_add, colors.primary, 24.dp)
                }
            } else Swatch(Color(value.toInt()), checked, Modifier.size(46.dp))
            val name = fixed[value] ?: if (value == 0L) tr("自定义", "Custom") else "#" + hexColor(value)
            kit.Label(name, size = if (value in custom) 11 else 13, color = if (checked) colors.primary else colors.text, bold = checked)
        }
    }
    editing?.let { original ->
        var hex by rememberSaveable(original) { mutableStateOf(hexColor(if (original == 0L) seed else original)) }
        val parsed = hex.takeIf { it.matches(Regex("[a-fA-F0-9]{6}")) }?.toLong(16)?.or(0xFF000000L)
        val previewColor = Color((parsed ?: seed).toInt())
        val hsv = remember(previewColor) {
            FloatArray(3).also { android.graphics.Color.colorToHSV(previewColor.toArgb(), it) }
        }
        var hue by remember(original) { mutableFloatStateOf(hsv[0]) }
        var sat by remember(original) { mutableFloatStateOf(hsv[1]) }
        var value by remember(original) { mutableFloatStateOf(hsv[2]) }
        fun applyHsv(h: Float, s: Float, v: Float) {
            hue = h
            sat = s
            value = v
            val argb = android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)).toLong() and 0xFFFFFFFFL
            hex = hexColor(argb)
        }
        kit.Dialog(tr("自定义主题色", "Custom accent"), null, { editing = null }, actions = {
            DialogActions(tr("取消", "Cancel"), tr("应用", "Apply"), { editing = null }, {
                if (parsed != null) {
                    val saved = (custom - original + parsed) - fixed.keys
                    if (dynamic || parsed != seed) haptics.tick()
                    command("theme", "seed" to parsed, "customColors" to saved, "dynamic" to false)
                    editing = null
                }
            }, enabled = parsed != null)
        }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Swatch(previewColor, false, Modifier.size(48.dp).border(1.dp, colors.divider, CircleShape))
                    Box(Modifier.weight(1f)) {
                        kit.Input(tr("色值 (HEX)", "Hex color"), hex) { raw ->
                            val clean = raw.trim().removePrefix("#")
                            hex = clean
                            clean.takeIf { it.matches(Regex("[a-fA-F0-9]{6}")) }?.toLong(16)?.let { rgb ->
                                val out = FloatArray(3)
                                android.graphics.Color.colorToHSV(rgb.toInt(), out)
                                hue = out[0]
                                sat = out[1]
                                value = out[2]
                            }
                        }
                    }
                }
                if (parsed == null) {
                    kit.Label(tr("请输入 6 位十六进制颜色", "Enter a six-digit hex color"), size = 13, color = colors.error)
                }
                HsvGradientSlider(
                    label = tr("色相", "Hue"), degrees = true,
                    fraction = (hue / 360f).coerceIn(0f, 1f),
                    gradient = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red),
                    onFractionChange = { applyHsv(it * 360f, sat, value) },
                )
                HsvGradientSlider(
                    label = tr("饱和度", "Saturation"),
                    fraction = sat.coerceIn(0f, 1f),
                    gradient = listOf(
                        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0f, value))),
                        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, value))),
                    ),
                    onFractionChange = { applyHsv(hue, it, value) },
                )
                HsvGradientSlider(
                    label = tr("亮度", "Brightness"),
                    fraction = value.coerceIn(0f, 1f),
                    gradient = listOf(
                        Color.Black,
                        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 1f))),
                    ),
                    onFractionChange = { applyHsv(hue, sat, it) },
                )
                if (original != 0L) {
                    kit.CommandRow(tr("删除主题色", "Delete color"), icon = R.drawable.ic_detail_delete, destructive = true) {
                        command("theme", "customColors" to (custom - original),
                            "seed" to if (original == seed) DEFAULT_SEED_COLOR else seed)
                        editing = null
                    }
                }
            }
        }
    }
}

@Composable private fun HsvGradientSlider(
    label: String,
    fraction: Float,
    gradient: List<Color>,
    degrees: Boolean = false,
    onFractionChange: (Float) -> Unit,
) {
    val latestOnChange by rememberUpdatedState(onFractionChange)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        kit.Label(label, size = 13, color = colors.muted)
        val readout = if (degrees) "${(fraction * 360).roundToInt()}°"
            else "${(fraction * 100).roundToInt()}%"
        kit.Label(readout, size = 13, bold = true)
    }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress { latestOnChange(it.coerceIn(0f, 1f)); true }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.coerceAtLeast(1).toFloat()
                    latestOnChange((offset.x / w).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val w = size.width.coerceAtLeast(1).toFloat()
                    latestOnChange((change.position.x / w).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val thumbSize = 24.dp
        val travel = (maxWidth - thumbSize).coerceAtLeast(0.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(gradient))
                .border(0.6.dp, colors.divider, CircleShape),
        )
        Box(
            Modifier
                .offset(x = travel * fraction.coerceIn(0f, 1f))
                .size(thumbSize)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
                .border(2.dp, colors.primary, CircleShape),
        )
    }
}

@Composable private fun Swatch(tint: Color, checked: Boolean, modifier: Modifier) {
    Box(modifier.clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.5f)) {
            Spacer(Modifier.weight(1f).fillMaxHeight().background(lerp(tint, Color.White, .65f)))
            Spacer(Modifier.weight(1f).fillMaxHeight().background(lerp(tint, Color.Black, .4f)))
        }
        if (checked) Box(Modifier.fillMaxSize(.53f).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_card_check, lerp(tint, Color.Black, .25f), 15.dp)
        }
    }
}

@Composable private fun <T> SettingsGrid(items: List<T>, minCellWidth: Dp = 64.dp, cell: @Composable (T) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp)) {
        val columnWidth = minCellWidth * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = ((maxWidth + 4.dp) / (columnWidth + 4.dp)).toInt().coerceIn(1, 4)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { item -> Box(Modifier.weight(1f)) { cell(item) } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable private fun ThemePreview(uiStyle: String, style: String, floating: Boolean) {
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        val stack = maxWidth < 146.dp + 138.dp * scale
        val summaryWidth = maxWidth - 150.dp
        val summary: @Composable () -> Unit = {
            Column(Modifier.widthIn(max = 196.dp),
                horizontalAlignment = if (stack) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    kit.Label("Aa", Modifier.alignByBaseline(), size = 38, bold = true)
                    kit.Label(uiStyle, Modifier.alignByBaseline(), size = 13, color = colors.muted, maxLines = 1)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PreviewBadge(style, R.drawable.ic_dash_theme)
                    PreviewBadge(if (floating) tr("悬浮", "Floating") else tr("固定", "Docked"), R.drawable.ic_card_phone)
                    PreviewBadge("${(scale * 100).roundToInt()}%", R.drawable.ic_dash_sliders)
                }
            }
        }
        if (stack) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PreviewPhone(floating)
            summary()
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            PreviewPhone(floating)
            Box(Modifier.widthIn(max = summaryWidth)) { summary() }
        }
    }
}

@Composable private fun PreviewBadge(label: String, icon: Int) {
    Row(Modifier.background(colors.card, CircleShape).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Glyph(icon, colors.primary, 16.dp)
        kit.Label(label, size = 13, bold = true)
    }
}

/** A local miniature. Its tab selection never changes the app navigation stack. */
@Composable private fun PreviewPhone(floating: Boolean) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(R.drawable.ic_pods_buds to tr("预览仪表盘", "Preview dashboard"),
        R.drawable.ic_dash_sliders to tr("预览控制", "Preview controls"),
        R.drawable.ic_dash_settings to tr("预览设置", "Preview settings"))
    val shape = RoundedCornerShape(20.dp)
    val inset by animateDpAsState(if (floating) 8.dp else 0.dp)
    Box(Modifier.size(126.dp, 232.dp).shadow(6.dp, shape).background(colors.surface)
        .border(1.dp, colors.muted.copy(.2f), shape)) {
        Crossfade(tab, Modifier.fillMaxSize().padding(10.dp), label = "Appearance preview") { page ->
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Spacer(Modifier.width(42.dp).height(5.dp).background(colors.text, CircleShape))
                if (page == 0) Box(Modifier.fillMaxWidth().height(78.dp)
                    .background(colors.primary.copy(.1f), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.ic_pods_buds, colors.primary, 42.dp)
                }
                repeat(if (page == 0) 2 else 4) { i ->
                    Row(Modifier.fillMaxWidth().height(32.dp).background(colors.card, RoundedCornerShape(10.dp)).padding(7.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (page == 2) Glyph(tabs[i % 3].first, colors.primary, 12.dp)
                        Spacer(Modifier.weight(1f).height(4.dp).background(colors.muted.copy(.35f), CircleShape))
                        Box(Modifier.size(21.dp, 12.dp).background(if (i % 2 == 0) colors.primary else colors.muted.copy(.35f), CircleShape)
                            .padding(2.dp), contentAlignment = if (i % 2 == 0) Alignment.CenterEnd else Alignment.CenterStart) {
                            Spacer(Modifier.size(8.dp).background(colors.card, CircleShape))
                        }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = inset, end = inset, bottom = inset)
            .background(colors.card, RoundedCornerShape(inset * 3)).padding(3.dp)) {
            tabs.forEachIndexed { i, (glyph, label) ->
                val fill by animateColorAsState(if (i == tab) colors.primary.copy(.14f) else Color.Transparent)
                Box(Modifier.weight(1f).height(32.dp).clip(CircleShape).background(fill)
                    .semantics { contentDescription = label }.selectable(i == tab, role = Role.Tab) { tab = i },
                    contentAlignment = Alignment.Center) { Glyph(glyph, if (i == tab) colors.primary else colors.muted, 16.dp) }
            }
        }
    }
}

private fun Screen.currentIcon(): LauncherIcons.Choice {
    val id = env.str("appIcon", "default")
    return LauncherIcons.choices.firstOrNull { it.id == id } ?: LauncherIcons.choices.first()
}

@Composable internal fun Screen.Icons() {
    val haptics = LocalHapticFeedback.current
    var switching by remember { mutableStateOf(false) }
    val selected = currentIcon()
    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        BrandIcon(108.dp)
        kit.Label(tr("当前图标 · ${selected.zh}", "Current · ${selected.en}"), size = 15, bold = true)
    }

    val groups = remember { LauncherIcons.choices.groupBy { it.group } }
    groups.forEach { (group, items) ->
        Section(when (group) {
            "classic" -> tr("经典", "Classic")
            "tech" -> tr("科技", "Technology")
            "music" -> tr("音乐", "Music")
            "art" -> tr("艺术", "Art")
            "holiday" -> tr("节日", "Holidays")
            "color" -> tr("纯色", "Solid")
            "gradient" -> tr("渐变", "Gradient")
            else -> group
        })
        // The page shares one scroll container. Render each group once, when first seen.
        var seen by remember(group) { mutableStateOf(group == "classic") }
        kit.Panel(Modifier.onVisibilityChanged(minFractionVisible = .01f) { if (it) seen = true }) {
            SettingsGrid(items, minCellWidth = if (NativeLanguage.english) 78.dp else 64.dp) { item ->
                IconOption(item, item.id == selected.id, seen, !switching) {
                    switching = true
                    request("setAppIcon", json("icon" to item.id)) {
                        switching = false
                        if (it == true) haptics.tick() else haptics.result(false)
                        command("status")
                    }
                }
            }
        }
    }
    Hint(tr("桌面图标可能需要几秒钟才会更新。", "Your launcher may take a few seconds to update the icon."))
}

private val thumbnailSize = 62.dp

@Composable private fun IconOption(
    item: LauncherIcons.Choice, chosen: Boolean, seen: Boolean, enabled: Boolean, select: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
        .selectable(chosen, enabled = enabled && !chosen, role = Role.RadioButton, onClick = select)
        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.widthIn(max = thumbnailSize).fillMaxWidth().aspectRatio(1f)) {
            Box(Modifier.matchParentSize().clip(RoundedCornerShape(25)).background(colors.surface)) {
                if (seen) key(item.resource) { IconThumbnail(item) }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = chosen,
                modifier = Modifier.align(Alignment.BottomEnd).offset(2.dp, 2.dp),
                enter = fadeIn(tween(160)) + scaleIn(tween(180), initialScale = .7f),
                exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = .7f),
            ) {
                Box(Modifier.size(22.dp).background(colors.primary, CircleShape).border(2.dp, colors.card, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.ic_card_check, colors.onPrimary, 14.dp)
                }
            }
        }
        BasicText(tr(item.zh, item.en), style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp,
            fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            color = if (chosen) colors.primary else colors.text))
    }
}

@Composable private fun IconThumbnail(item: LauncherIcons.Choice) {
    val resources = LocalResources.current
    val side = with(LocalDensity.current) { thumbnailSize.roundToPx() }
    val image by produceState<ImageBitmap?>(null, item.resource, resources, side) {
        value = withContext(Dispatchers.Default) {
            val icon = resources.getDrawable(item.resource, null) as AdaptiveIconDrawable
            val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            LauncherIcons.drawPreview(icon, android.graphics.Canvas(bitmap), side)
            bitmap.asImageBitmap()
        }
    }
    image?.let { Image(it, null, Modifier.fillMaxSize()) }
}
