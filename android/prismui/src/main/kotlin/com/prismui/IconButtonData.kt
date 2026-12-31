package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon

/** An icon button's data: what bars and section headers build their buttons from. */
@Immutable
data class IconButtonData(
    val glyph: Glyph,
    val onPressed: (() -> Unit)?,
    val tooltip: String? = null,
    val isLoading: Boolean = false,
    /** Non-null makes the button a toggle that shows this state. */
    val isSelected: Boolean? = null,
    val selectedGlyph: Glyph? = null,
    /** Non-null makes the button open these items as a menu. */
    val menuItems: (() -> List<PopupMenuItem>)? = null,
) {
    fun resolveGlyph(selectedFallback: Glyph? = null): Glyph =
        if (isSelected == true) selectedGlyph ?: selectedFallback ?: glyph else glyph
}

/** An app bar action from [IconButtonData], standing in a spinner while loading. */
@Composable
fun AppBarActionButton(data: IconButtonData, icon: (@Composable () -> Unit)? = null) {
    val cs = Theme.colorScheme
    val glass = TonalButtonThemeDefaults.glass
    val resolvedGlyph = data.resolveGlyph()
    val button: @Composable (onPressed: (() -> Unit)?) -> Unit = { onPressed ->
        IconButton(
            tooltip = data.tooltip,
            isSelected = data.isSelected,
            style = if (data.isSelected == true) ButtonStyle.from(
                backgroundColor = if (glass) null else cs.primary,
                foregroundColor = cs.onPrimary,
            ) else null,
            onPressed = if (data.isLoading) null else onPressed,
            icon = {
                if (data.isLoading) ActivityIndicator(size = TonalButtonSize.Bar.icon)
                else BarItemGlyph(key = if (icon == null) resolvedGlyph else null) { (icon ?: { GlyphIcon(resolvedGlyph) })() }
            },
        )
    }
    val items = data.menuItems
    if (items == null) button(data.onPressed)
    else PopupAnchor(targetBuilder = { open -> button(open) }, popupBuilder = { PopupMenu(items()) })
}
