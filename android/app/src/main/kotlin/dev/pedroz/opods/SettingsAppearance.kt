package dev.pedroz.opods

import android.graphics.Bitmap
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.semantics.stateDescription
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
private val hueSpectrum = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
private fun hexColor(argb: Long) = "%06X".format(argb and 0xFFFFFFL)

@Composable internal fun Screen.ThemeSettings(initialSetup: Boolean = false) {
    val seed = env.optLong("seedColor", DEFAULT_SEED_COLOR) and 0xFFFFFFFFL
    val dynamic = env.optBoolean("dynamic") && env.optInt("accent") != 0
    val appearance = Appearance(
        dark = colors.surface.luminance() < .5f,
        seed = Color(if (dynamic) env.optInt("accent") else seed.toInt()),
        style = env.str("colorStyle", "vivid"),
        black = env.optBoolean("pureBlack"),
        glass = parseGlassMode(env.str("liquidGlass")),
    )

    if (!initialSetup) ThemeHeading()
    InterfaceStylePicker(appearance) { command("theme", "uiStyle" to it) }

    Section(tr("外观模式", if (initialSetup) "Display mode" else "Appearance"))
    if (initialSetup) ThemeModeTabs() else AppearanceModes(appearance)
    Section(tr("主题色", "Accent color"))
    kit.Panel {
        if (env.optInt("accent") != 0) {
            kit.Toggle(tr("跟随系统配色", "Use system colors"), dynamic) { command("theme", "dynamic" to it) }
            kit.Divider()
        }
        AccentGrid(seed, dynamic, presetsOnly = initialSetup)
    }
    if (initialSetup) return

    Section(tr("色彩风格", "Color style"))
    ColorStyles(appearance)
    Section(tr("界面与排版", "Layout & scale"))
    LayoutSettings()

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

@Composable private fun Screen.ThemeHeading() {
    val icon = currentIcon()
    FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Section(tr("界面风格", "Interface style"))
        Row(
            Modifier.padding(top = 8.dp).clip(CircleShape).clickable(role = Role.Button) { go(Page.Icons) }
                .semantics { if (icon.id == "default") stateDescription = tr(icon.zh, icon.en) }
                .heightIn(min = 48.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandIcon(24.dp)
            Column {
                kit.Label(Page.Icons.title, size = 14, bold = true)
                if (icon.id != "default") kit.Label(tr(icon.zh, icon.en), size = 12, color = colors.muted)
            }
            Glyph(R.drawable.ic_card_go, colors.muted, 14.dp)
        }
    }
}

@Composable private fun Screen.ThemeModeTabs(modifier: Modifier = Modifier) {
    val modes = listOf("system", "light", "dark")
    SegmentedTabs(
        listOf(tr("跟随系统", "System"), tr("浅色", "Light"), tr("深色", "Dark")),
        modes.indexOf(env.str("theme")).coerceAtLeast(0),
        modifier = modifier,
        compactLabels = listOf(tr("系统", "Auto"), tr("浅色", "Light"), tr("深色", "Dark")),
    ) { command("theme", "value" to modes[it]) }
}

@Composable private fun Screen.AppearanceModes(appearance: Appearance) {
    kit.Panel {
        ThemeModeTabs(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp))
        kit.Toggle(tr("纯黑模式", "Pure black"), appearance.black) { command("theme", "pureBlack" to it) }
        if (kit.supportsGlass) {
            kit.Divider()
            val options = listOf("off", "standard", "ultra")
            val selected = options.indexOfFirst { parseGlassMode(it) == appearance.glass }
            val labels = listOf(tr("无模糊", "No blur"), tr("磨砂玻璃", "Frosted"), tr("液态玻璃", "Liquid glass"))
            // Keep the control stable as the renderer changes underneath it. The frosted
            // tab row reserves 32 dp per label for padding before accounting for gaps.
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)) {
                val track = colors.text.copy(alpha = .07f)
                val width = maxWidth
                Row(
                    Modifier.fillMaxWidth().clip(CircleShape).background(track).horizontalScroll(rememberScrollState())
                        .widthIn(min = width).width(IntrinsicSize.Max).selectableGroup().padding(4.dp),
                ) {
                    labels.forEachIndexed { index, label ->
                        val active = index == selected
                        val fill by animateColorAsState(if (active) colors.card else Color.Transparent)
                        Box(
                            Modifier.weight(1f).heightIn(min = 38.dp).clip(CircleShape).background(fill)
                                .radioChoice(active) { command("theme", "liquidGlass" to options[index]) }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            kit.Label(label, size = 14, color = if (active) colors.primary else colors.text,
                                bold = active, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Screen.ColorStyles(appearance: Appearance) {
    val styles = listOf(
        "vivid" to tr("鲜明", "Vivid"), "tinted" to tr("着色", "Tinted"),
        "soft" to tr("轻柔", "Soft"), "monochrome" to tr("单色", "Mono"),
    )
    kit.Panel {
        SettingsGrid(styles, minCellWidth = if (NativeLanguage.english) 56.dp else 46.dp, evenColumns = true) { (id, label) ->
            val checked = appearance.style == id
            val shape = RoundedCornerShape(14.dp)
            val fill by animateColorAsState(if (checked) colors.primarySoft else Color.Transparent)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(fill).radioChoice(checked) {
                    command("theme", "style" to id)
                }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (checked) PaletteSample(colors)
                else kit.Theme(appearance.copy(style = id, glass = GlassMode.Off)) {
                    PaletteSample(colors)
                }
                kit.Label(label, size = 13, color = if (checked) colors.primary else colors.text, bold = checked)
            }
        }
    }
}

@Composable private fun PaletteSample(palette: Palette) {
    Canvas(Modifier.size(48.dp, 26.dp)) {
        val radius = size.height * .46f
        listOf(palette.text, palette.primarySoft, palette.primary).forEachIndexed { index, color ->
            val at = center.copy(x = center.x + (1 - index) * (center.x - size.height / 2))
            drawCircle(palette.card, size.height / 2, at)
            drawCircle(color, radius, at)
        }
    }
}

@Composable private fun Screen.LayoutSettings() {
    val floating = env.optBoolean("floatingBar", true)
    kit.Panel {
        LayoutPreview(floating)
        kit.Toggle(tr("悬浮底栏", "Floating navigation"), floating, icon = R.drawable.ic_card_phone) {
            command("theme", "floatingBar" to it)
        }
        kit.Divider(66)
        kit.Toggle(tr("列表图标底色", "Tint icon backgrounds"), env.optBoolean("filledIcons", true),
            icon = R.drawable.ic_dash_grid) { command("theme", "filledIcons" to it) }
        kit.Divider()
        val scaleSteps = (85..135 step 5).toList()
        val scaleLabels = scaleSteps.map { if (it == 100) tr("标准", "Default") else "$it%" }
        val scaleIdx = ((env.optDouble("textScale", 1.0) * 100 - 85) / 5).roundToInt().coerceIn(scaleSteps.indices)
        kit.Range(tr("字体缩放", "Text scale"), scaleIdx, scaleLabels, true) {
            command("theme", "textScale" to scaleSteps[it] / 100.0)
        }
    }
}

@Composable private fun Screen.AccentGrid(seed: Long, dynamic: Boolean, presetsOnly: Boolean) {
    val haptics = LocalHapticFeedback.current
    val fixed = presets
    val custom = if (presetsOnly) emptySet<Long>() else buildSet {
        val stored = env.arr("customColors")
        repeat(stored.length()) {
            val argb = stored.optLong(it) and 0xFFFFFFFFL
            if (argb >= 0xFF000000L && argb !in fixed) add(argb)
        }
        if (seed !in fixed) add(seed)
    }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val cellWidth = if (NativeLanguage.english || custom.isNotEmpty()) 56.dp else 46.dp
    SettingsGrid((fixed.keys + custom).toList(), minCellWidth = cellWidth) { value ->
        val checked = !dynamic && value == seed
        val tint = Color(value.toInt())
        val edge by animateColorAsState(if (checked) tint else Color.Transparent)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).semantics { selected = checked }
                .combinedClickable(
                    role = Role.RadioButton,
                    onLongClickLabel = tr("编辑或删除", "Edit or delete"),
                    onLongClick = if (value in custom) ({ editing = value }) else null,
                    onClick = {
                        if (!checked) {
                            haptics.tick()
                            command("theme", "seed" to value, "dynamic" to false)
                        }
                    },
                ).padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier.size(42.dp).border(2.dp, edge, CircleShape).padding(4.dp)
                    .background(tint, CircleShape).border(.6.dp, colors.text.copy(.10f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (checked) Glyph(R.drawable.ic_card_check, if (tint.luminance() > .3f) Color.Black else Color.White, 20.dp)
            }
            kit.Label(fixed[value] ?: "#" + hexColor(value), size = if (value in custom) 11 else 13,
                color = if (checked) colors.primary else colors.text, bold = checked)
        }
    }
    if (presetsOnly) return
    kit.Divider()
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { editing = 0L }
            .heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val ink = colors.text
        Box(Modifier.size(26.dp).border(3.dp, Brush.sweepGradient(hueSpectrum), CircleShape),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(10.dp)) {
                val stroke = 1.6.dp.toPx()
                drawLine(ink, center.copy(x = 0f), center.copy(x = size.width), stroke)
                drawLine(ink, center.copy(y = 0f), center.copy(y = size.height), stroke)
            }
        }
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            kit.Label(tr("自定义", "Custom"), Modifier.padding(end = 8.dp), size = 15)
            if (custom.isNotEmpty()) kit.Label(tr("长按色块编辑", "Hold to edit"), size = 13, color = colors.muted)
        }
        Glyph(R.drawable.ic_card_go, colors.muted, 15.dp)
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
                    Spacer(Modifier.size(48.dp).background(previewColor, CircleShape).border(1.dp, colors.divider, CircleShape))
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
                    gradient = hueSpectrum,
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

@Composable private fun <T> SettingsGrid(
    items: List<T>, minCellWidth: Dp, evenColumns: Boolean = false, cell: @Composable (T) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup().padding(10.dp)) {
        val columnWidth = (minCellWidth * LocalDensity.current.fontScale.coerceAtLeast(1f)).coerceAtLeast(48.dp)
        val capacity = ((maxWidth + 4.dp) / (columnWidth + 4.dp)).toInt().coerceIn(1, 4)
        val columns = if (evenColumns && capacity == 3) 2 else capacity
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

/** A local sample. Selecting a tab here never changes app navigation. */
@Composable private fun LayoutPreview(floating: Boolean) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(
        R.drawable.ic_dash_grid to tr("预览仪表盘", "Preview dashboard"),
        R.drawable.ic_dash_sliders to tr("预览控制", "Preview controls"),
        R.drawable.ic_dash_settings to tr("预览设置", "Preview settings"),
    )
    val samples = listOf(
        R.drawable.ic_card_listening to tr("今日听音", "Listening today"),
        R.drawable.ic_card_gestures to tr("手势控制", "Gestures"),
        R.drawable.ic_dash_stars to tr("播放动效", "Playback effects"),
    )
    val floatProgress by animateFloatAsState(if (floating) 1f else 0f, tween(220))
    val inset = 12.dp * floatProgress
    val scale = (LocalDensity.current.fontScale * 100).roundToInt()
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(12.dp).clip(shape).background(colors.surface)
            .border(1.dp, colors.text.copy(.07f), shape),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Crossfade(tab, label = "Layout sample") { page ->
            Row(
                Modifier.fillMaxWidth().padding(12.dp).background(colors.card, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DetailIcon(samples[page].first)
                FlowRow(
                    Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    kit.Label(samples[page].second, Modifier.padding(end = 8.dp), size = 16, bold = true)
                    kit.Label("Aa  $scale%", size = 14, color = colors.muted)
                }
            }
        }
        val barShape = RoundedCornerShape(inset * 3)
        Row(
            Modifier.padding(bottom = inset).fillMaxWidth(1f - .26f * floatProgress)
                .shadow(inset / 5, barShape, clip = true).background(colors.card).padding(3.dp).selectableGroup(),
        ) {
            tabs.forEachIndexed { i, (glyph, label) ->
                val fill by animateColorAsState(if (i == tab) colors.primarySoft else Color.Transparent)
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).background(fill)
                        .semantics { contentDescription = label }.selectable(i == tab, role = Role.Tab) { tab = i },
                    contentAlignment = Alignment.Center,
                ) { Glyph(glyph, if (i == tab) colors.primary else colors.muted, 21.dp) }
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
