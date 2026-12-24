package dev.pedroz.opods

import android.view.MotionEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.preference.*
import top.yukonga.miuix.kmp.theme.*
import top.yukonga.miuix.kmp.window.WindowDialog

internal object MiuixKit : PodsKit {
    @Composable override fun Theme(appearance: Appearance, content: @Composable () -> Unit) {
        val controller = remember(appearance) {
            ThemeController(
                colorSchemeMode = if (appearance.dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
                keyColor = appearance.seed,
                paletteStyle = when (appearance.style) {
                    "vivid" -> ThemePaletteStyle.Vibrant
                    "tinted" -> ThemePaletteStyle.Expressive
                    "monochrome" -> ThemePaletteStyle.Neutral
                    else -> ThemePaletteStyle.TonalSpot
                }
            )
        }
        val scheme = controller.currentColors()
        val font = remember(appearance.font) {
            appearance.font.takeIf { it.isNotBlank() }?.let { FontFamily(android.graphics.Typeface.create(it, android.graphics.Typeface.NORMAL)) }
        }
        CompositionLocalProvider(LocalKit provides this, LocalFont provides font) {
            // A very light tint keeps white cards distinct even with a custom seed.
            val dark = appearance.dark
            val defaultPalette = appearance.seed == Color(0xFF006D61) && appearance.style !in listOf("monochrome", "tinted")
            val accent = when {
                !defaultPalette -> scheme.primary
                dark -> Color(0xFF10D4BF)
                else -> appearance.seed
            }
            val background = when {
                dark && appearance.black -> Color.Black
                defaultPalette -> if (dark) Color(0xFF0E1A19) else Color(0xFFEEF4F3)
                dark -> lerp(Color(0xFF101313), accent, .042f)
                else -> lerp(Color(0xFFF7F8F9), accent, .038f)
            }
            val panel = if (dark) lerp(Color(0xFF1F2122), accent, .025f) else Color.White
            MiuixTheme(colors = scheme.copy(surface = background, surfaceContainer = panel, primary = accent), content = content)
        }
    }
    private val LocalFont = staticCompositionLocalOf<FontFamily?> { null }

    @Composable override fun palette() = with(MiuixTheme.colorScheme) {
        Palette(surface, surfaceContainer, primary, onSurface, onSurfaceVariantSummary)
    }

    @Composable override fun Frame(title: String, back: (() -> Unit)?, actions: @Composable RowScope.() -> Unit,
        tabs: List<Tab>, selected: Int, floating: Boolean, select: (Int) -> Unit, body: @Composable (PaddingValues) -> Unit) {
        Scaffold(
            topBar = {
                if (tabs.isEmpty()) SmallTopAppBar(title = title, navigationIcon = {
                    if (back != null) {
                        val label = tr("返回", "Back")
                        Box(Modifier.size(48.dp).clickable(onClickLabel = label, onClick = back)
                            .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                            Label("‹", size = 34)
                        }
                    }
                }, actions = actions)
            },
            bottomBar = {
                if (tabs.isNotEmpty()) {
                    if (floating) PodsDock(tabs, selected, select)
                    else NavigationBar {
                        tabs.forEachIndexed { i, t -> NavigationBarItem(i == selected, { select(i) }, t.icon, t.title) }
                    }
                }
            },
            content = body
        )
    }
    @Composable override fun Refresh(enabled: Boolean, refreshing: Boolean, refresh: () -> Unit, content: @Composable () -> Unit) {
        if (enabled) PullToRefresh(isRefreshing = refreshing, onRefresh = refresh,
            contentPadding = WindowInsets.statusBars.asPaddingValues(), content = content)
        else content()
    }
    @Composable override fun Panel(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
        val shape = RoundedCornerShape(21.dp)
        Card(modifier = modifier.fillMaxWidth().border(1.dp, colors.text.copy(.055f), shape),
            cornerRadius = 21.dp, content = content)
    }
    @Composable override fun Label(text: String, modifier: Modifier, size: Int, color: Color, bold: Boolean, maxLines: Int) {
        Text(text, modifier, color = color, fontSize = size.sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis, fontFamily = LocalFont.current,
            lineHeight = (size * 1.35f).sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal)
    }
    @Composable override fun Info(title: String, summary: String?, value: String?) {
        BasicComponent(title = title, summary = summary, endActions = {
            if (value != null) Text(value, color = MiuixTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        })
    }
    private val rowInsets = PaddingValues(horizontal = 16.dp, vertical = 10.dp)

    private fun leadingIcon(icon: Int?): (@Composable () -> Unit)? {
        if (icon == null) return null
        return {
            val tint = colors.primary
            Box(Modifier.padding(end = 6.dp).size(34.dp)
                .background(tint.copy(.11f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center) { Glyph(icon, tint, 19.dp) }
        }
    }

    @Composable override fun Link(title: String, summary: String?, enabled: Boolean, icon: Int?, click: () -> Unit) {
        ArrowPreference(title = title, summary = summary, startAction = leadingIcon(icon), insideMargin = rowInsets, enabled = enabled, onClick = if (enabled) click else null)
    }
    @Composable override fun Thumb(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
        Switch(checked = checked, enabled = enabled, onCheckedChange = { if (enabled) change(it) })
    }
    @Composable override fun Toggle(title: String, checked: Boolean, summary: String?, enabled: Boolean, icon: Int?, change: (Boolean) -> Unit) {
        SwitchPreference(checked = checked, startAction = leadingIcon(icon), insideMargin = rowInsets, onCheckedChange = { if (enabled) change(it) }, title = title, summary = summary, enabled = enabled)
    }
    @Composable override fun Choice(title: String, items: List<String>, index: Int, enabled: Boolean, icon: Int?, select: (Int) -> Unit) {
        if (items.isEmpty()) Info(title, null, "—")
        else WindowDropdownPreference(items, index.coerceIn(items.indices), title, enabled = enabled, startAction = leadingIcon(icon), insideMargin = rowInsets,
            onSelectedIndexChange = { if (enabled && it != index && it in items.indices) select(it) })
    }
    @Composable override fun Action(title: String, modifier: Modifier, enabled: Boolean, primary: Boolean, click: () -> Unit) {
        TextButton(title, click, modifier, enabled = enabled, minWidth = 42.dp,
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            colors = if (primary) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors())
    }
    @Suppress("DEPRECATION")
    @Composable override fun Input(title: String, value: String, change: (String) -> Unit) {
        TextField(value = value, onValueChange = change, label = title, singleLine = true, modifier = Modifier.fillMaxWidth())
    }
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable override fun Range(title: String, index: Int, values: List<String>, enabled: Boolean, commit: (Int) -> Unit) {
        if (values.size < 2) return Info(title, null, values.firstOrNull() ?: "—")
        var draft by remember(values, enabled) { mutableStateOf<Int?>(null) }
        val gesture = remember { SliderCommit() }
        val shown = (draft ?: index).coerceIn(values.indices)
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(title, Modifier.weight(1f))
                Label(values[shown], color = colors.primary, bold = true)
            }
            Slider(
                value = shown.toFloat(), valueRange = 0f..values.lastIndex.toFloat(), steps = values.size - 2,
                enabled = enabled, onValueChange = { draft = it.roundToInt() },
                modifier = Modifier.padding(top = 10.dp).fillMaxWidth().semantics { contentDescription = title }
                    .motionEventSpy { event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> gesture.down()
                            MotionEvent.ACTION_UP -> gesture.up()
                            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> { gesture.cancel(); draft = null }
                        }
                    },
                onValueChangeFinished = {
                    val next = draft
                    draft = null
                    if (gesture.accept() && enabled && next != null && next != index) commit(next)
                }
            )
        }
    }
    @Composable override fun Dialog(title: String, message: String?, dismiss: () -> Unit, content: @Composable () -> Unit) {
        WindowDialog(show = true, title = title, summary = message, onDismissRequest = dismiss, content = content)
    }
}

/** Miuix invokes the finish handler for cancelled drags too. Accessibility actions have no pointer. */
internal class SliderCommit {
    private var down = false
    private var cancelled = false
    fun down() { down = true; cancelled = false }
    fun up() { down = false }
    fun cancel() { cancelled = true; down = false }
    fun accept(): Boolean {
        val allow = !down && !cancelled
        cancelled = false
        return allow
    }
}
