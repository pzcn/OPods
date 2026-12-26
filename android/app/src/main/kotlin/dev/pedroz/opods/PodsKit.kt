package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal data class Palette(
    val surface: Color,
    val card: Color,
    val cardHigh: Color,
    val primary: Color,
    val primarySoft: Color,
    val onPrimary: Color,
    val text: Color,
    val muted: Color,
    val divider: Color,
    val error: Color,
)

/** Compact menus for short names, inline for comparable modes, lists for detailed options. */
internal enum class ChoiceStyle(val menuMaxHeight: Dp? = null) {
    Menu, CompactMenu(304.dp), Inline, List,
}

internal enum class GlassMode { Off, Standard, Ultra }

internal fun parseGlassMode(raw: String): GlassMode = when (raw) {
    "off" -> GlassMode.Off
    "standard" -> GlassMode.Standard
    else -> GlassMode.Ultra
}

internal const val DEFAULT_SEED_COLOR = 0xFF007AFFL

internal data class Appearance(
    val dark: Boolean,
    val seed: Color,
    val style: String,
    val black: Boolean,
    val glass: GlassMode = GlassMode.Ultra,
)

internal data class Tab(val title: String, val icon: ImageVector)

internal enum class HeaderStyle { None, Large, Compact }

/** A renderer owns its collapsing header. Back previews must never mutate the live header. */
internal interface PageBarState {
    fun snapshot(): PageBarState
    @Composable fun Provide(content: @Composable () -> Unit)
}

/** Only this contract is visible to features. Renderers do not own device state, navigation or writes. */
internal interface PodsKit {
    val supportsGlass: Boolean get() = false
    @Composable fun Theme(appearance: Appearance, content: @Composable () -> Unit)
    @Composable fun palette(): Palette
    @Composable fun Shell(
        tabs: List<Tab>,
        selected: Int,
        floating: Boolean,
        select: (Int) -> Unit,
        bannerText: String? = null,
        dockVisible: Boolean = tabs.isNotEmpty(),
        dockPeekProgress: (() -> Float)? = null,
        body: @Composable (PaddingValues) -> Unit,
    )
    @Composable fun rememberPageBarState(): PageBarState
    @Composable fun PageFrame(
        title: String,
        headerStyle: HeaderStyle,
        back: (() -> Unit)?,
        actions: @Composable RowScope.() -> Unit,
        compactTitleAlpha: (() -> Float)? = null,
        compactBarColor: Color? = null,
        overScroll: Boolean = true,
        body: @Composable (PaddingValues, Modifier) -> Unit,
    )
    @Composable fun Refresh(enabled: Boolean, refreshing: Boolean, topPadding: Dp, refresh: () -> Unit, content: @Composable () -> Unit)
    val panelRadius: Dp
    @Composable fun Panel(
        modifier: Modifier = Modifier,
        shape: RoundedCornerShape? = null,
        content: @Composable ColumnScope.() -> Unit,
    )
    @Composable fun SectionTitle(title: String)
    @Composable fun Divider(inset: Int = 16)
    @Composable fun Label(
        text: String,
        modifier: Modifier = Modifier,
        size: Int = 15,
        color: Color = Color.Unspecified,
        bold: Boolean = false,
        maxLines: Int = Int.MAX_VALUE,
    )
    @Composable fun Info(title: String, summary: String? = null, value: String? = null, icon: Int? = null, locked: Boolean = false, enabled: Boolean = true)
    @Composable fun Link(title: String, summary: String? = null, enabled: Boolean = true, icon: Int? = null, click: () -> Unit)
    @Composable fun CommandRow(title: String, summary: String? = null, enabled: Boolean = true, icon: Int? = null,
        destructive: Boolean = false, click: () -> Unit)
    @Composable fun CheckMark(checked: Boolean, enabled: Boolean)
    @Composable fun Thumb(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit)
    @Composable fun ToggleRow(title: String, checked: Boolean, summary: String?, enabled: Boolean, icon: Int?, change: (Boolean) -> Unit)
    @Composable fun CheckRow(title: String, checked: Boolean, summary: String?, enabled: Boolean, icon: Int?, change: (Boolean) -> Unit)
    @Composable fun RadioRow(title: String, selected: Boolean, summary: String?, enabled: Boolean, icon: Int?, click: () -> Unit)
    @Composable fun ChoiceRow(title: String, items: List<String>, index: Int, enabled: Boolean, icon: Int?,
        style: ChoiceStyle, descriptions: List<String>, select: (Int) -> Unit)
    @Composable fun Segments(labels: List<String>, selected: Int, modifier: Modifier, select: (Int) -> Unit)
    @Composable fun Progress(progress: Float? = null, modifier: Modifier = Modifier)
    @Composable fun NumberWheel(value: Int, range: IntRange, label: (Int) -> String, change: (Int) -> Unit)
    @Composable fun Action(title: String, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = false, click: () -> Unit)
    @Composable fun Input(title: String, value: String, change: (String) -> Unit)
    @Composable fun Range(title: String, index: Int, values: List<String>, enabled: Boolean, commit: (Int) -> Unit)
    @Composable fun Dialog(title: String, message: String?, dismiss: () -> Unit, content: @Composable () -> Unit)
    @Composable fun Confirmation(title: String, message: String, dismiss: () -> Unit, destructiveLabel: String?, confirm: () -> Unit)
    @Composable fun Sheet(title: String, dismiss: () -> Unit, content: @Composable () -> Unit)
}

internal val LocalKit = staticCompositionLocalOf<PodsKit> { error("Missing OPods theme") }
internal val kit: PodsKit @Composable get() = LocalKit.current
internal val colors: Palette @Composable get() = kit.palette()

// Sheet content may be hosted in its own window. Take the larger of the gesture
// strip and the system bars/IME, and let Compose subtract already consumed insets.
@Composable internal fun Modifier.sheetSafeArea(): Modifier = windowInsetsPadding(
    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        .union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom)),
)

// Dialog and popup windows may provide their own density and feedback.
@Composable internal fun windowContent(content: @Composable () -> Unit): @Composable () -> Unit {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    return { CompositionLocalProvider(LocalDensity provides density, LocalHapticFeedback provides haptics, content = content) }
}

@Composable internal fun Section(title: String) = kit.SectionTitle(title)

@Composable internal fun Hint(text: String) {
    kit.Label(text, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), 13, colors.muted)
}

@Composable internal fun Confirm(
    title: String, message: String, dismiss: () -> Unit,
    destructiveLabel: String? = null, confirm: () -> Unit,
) {
    kit.Confirmation(title, message, dismiss, destructiveLabel) {
        dismiss()
        confirm()
    }
}
