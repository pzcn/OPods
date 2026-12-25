package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
)

internal enum class GlassMode { Off, Standard, Ultra }

internal fun parseGlassMode(raw: String): GlassMode = when (raw) {
    "off" -> GlassMode.Off
    "standard" -> GlassMode.Standard
    else -> GlassMode.Ultra
}

internal data class Appearance(
    val dark: Boolean,
    val seed: Color,
    val style: String,
    val black: Boolean,
    val font: String,
    val glass: GlassMode = GlassMode.Ultra,
)

internal data class Tab(val title: String, val icon: ImageVector)

internal enum class HeaderStyle { None, Large, Compact }

/** Only this contract is visible to features. Renderers do not own device state, navigation or writes. */
internal interface PodsKit {
    @Composable fun Theme(appearance: Appearance, content: @Composable () -> Unit)
    @Composable fun palette(): Palette
    @Composable fun Shell(
        tabs: List<Tab>,
        selected: Int,
        floating: Boolean,
        select: (Int) -> Unit,
        bannerText: String? = null,
        body: @Composable (PaddingValues) -> Unit,
    )
    @Composable fun PageFrame(
        title: String,
        headerStyle: HeaderStyle,
        back: (() -> Unit)?,
        actions: @Composable RowScope.() -> Unit,
        body: @Composable (PaddingValues, Modifier) -> Unit,
    )
    @Composable fun Refresh(enabled: Boolean, refreshing: Boolean, refresh: () -> Unit, content: @Composable () -> Unit)
    @Composable fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit)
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
    @Composable fun Info(title: String, summary: String? = null, value: String? = null)
    @Composable fun Link(title: String, summary: String? = null, enabled: Boolean = true, icon: Int? = null, click: () -> Unit)
    @Composable fun Thumb(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit)
    @Composable fun Toggle(title: String, checked: Boolean, summary: String? = null, enabled: Boolean = true, icon: Int? = null, change: (Boolean) -> Unit)
    @Composable fun Choice(title: String, items: List<String>, index: Int, enabled: Boolean = true, icon: Int? = null, select: (Int) -> Unit)
    @Composable fun Action(title: String, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = false, click: () -> Unit)
    @Composable fun Input(title: String, value: String, change: (String) -> Unit)
    @Composable fun Range(title: String, index: Int, values: List<String>, enabled: Boolean, commit: (Int) -> Unit)
    @Composable fun Dialog(title: String, message: String?, dismiss: () -> Unit, content: @Composable () -> Unit)
}

internal val LocalKit = staticCompositionLocalOf<PodsKit> { error("Missing OPods theme") }
internal val kit: PodsKit @Composable get() = LocalKit.current
internal val colors: Palette @Composable get() = kit.palette()

@Composable internal fun Section(title: String) = kit.SectionTitle(title)

@Composable internal fun Hint(text: String) {
    kit.Label(text, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), 13, colors.muted)
}

@Composable internal fun Confirm(title: String, message: String, dismiss: () -> Unit, confirm: () -> Unit) {
    kit.Dialog(title, message, dismiss) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            kit.Action(tr("取消", "Cancel"), Modifier.weight(1f), click = dismiss)
            kit.Action(tr("确认", "Confirm"), Modifier.weight(1f), primary = true) { dismiss(); confirm() }
        }
    }
}
