package com.prismui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.prismui.foundation.BorderSide
import com.prismui.foundation.BoxConstraints
import com.prismui.foundation.ShapeBorder
import kotlin.math.max
import kotlin.math.roundToInt

/** Flutter's WidgetStateProperty. */
typealias StateProperty<T> = (Set<WidgetState>) -> T?

/** Builds what stands behind a button's padded content and fills the button. */
typealias ButtonLayerBuilder = @Composable (states: Set<WidgetState>, content: @Composable () -> Unit) -> Unit

/** The layer behind a button's padded content, with the fill it paints. */
@Immutable
class ButtonBackground(
    val builder: ButtonLayerBuilder,
    /** What [builder] fills the button with, resolving to null for clear glass. Unset, the fill is [ButtonStyle.backgroundColor]. */
    val fill: StateProperty<Color>? = null,
)

/** How a button looks: own style, then [ButtonTheme], then the defaults. */
@Immutable
data class ButtonStyle(
    val foregroundColor: StateProperty<Color>? = null,
    val backgroundColor: StateProperty<Color>? = null,
    /** Laid over the background; a hover it resolves replaces the surface's. */
    val overlayColor: StateProperty<Color>? = null,
    val textStyle: TextStyle? = null,
    val side: StateProperty<BorderSide>? = null,
    val shape: ShapeBorder? = null,
    val padding: EdgeInsets? = null,
    val minimumSize: Size? = null,
    val fixedSize: Size? = null,
    val maximumSize: Size? = null,
    val iconSize: Float? = null,
    val tapTargetSize: TapTargetSize? = null,
    val backgroundLayer: ButtonBackground? = null,
    val pressLook: PressLook? = null,
    val ringStandsOff: Boolean? = null,
) {
    fun merge(other: ButtonStyle?): ButtonStyle {
        if (other == null) return this
        return ButtonStyle(
            foregroundColor ?: other.foregroundColor,
            backgroundColor ?: other.backgroundColor,
            overlayColor ?: other.overlayColor,
            textStyle ?: other.textStyle,
            side ?: other.side,
            shape ?: other.shape,
            padding ?: other.padding,
            minimumSize ?: other.minimumSize,
            fixedSize ?: other.fixedSize,
            maximumSize ?: other.maximumSize,
            iconSize ?: other.iconSize,
            tapTargetSize ?: other.tapTargetSize,
            backgroundLayer ?: other.backgroundLayer,
            pressLook ?: other.pressLook,
            ringStandsOff ?: other.ringStandsOff,
        )
    }

    companion object {
        /** Leaves an unset disabled color to the theme and the defaults. */
        fun from(
            foregroundColor: Color? = null,
            disabledForegroundColor: Color? = null,
            backgroundColor: Color? = null,
            disabledBackgroundColor: Color? = null,
            textStyle: TextStyle? = null,
            shape: ShapeBorder? = null,
            padding: EdgeInsets? = null,
            minimumSize: Size? = null,
            fixedSize: Size? = null,
            maximumSize: Size? = null,
            iconSize: Float? = null,
            tapTargetSize: TapTargetSize? = null,
            backgroundLayer: ButtonBackground? = null,
            pressLook: PressLook? = null,
            ringStandsOff: Boolean? = null,
        ) = ButtonStyle(
            foregroundColor = byEnabled(foregroundColor, disabledForegroundColor),
            backgroundColor = byEnabled(backgroundColor, disabledBackgroundColor),
            textStyle = textStyle,
            shape = shape,
            padding = padding,
            minimumSize = minimumSize,
            fixedSize = fixedSize,
            maximumSize = maximumSize,
            iconSize = iconSize,
            tapTargetSize = tapTargetSize,
            backgroundLayer = backgroundLayer,
            pressLook = pressLook,
            ringStandsOff = ringStandsOff,
        )

        private fun byEnabled(enabled: Color?, disabled: Color?): StateProperty<Color>? {
            if ((enabled ?: disabled) == null) return null
            return { states -> if (WidgetState.Disabled in states) disabled else enabled }
        }
    }
}

/** A style for each kind of button. */
@Immutable
data class ButtonThemeData(
    val icon: ButtonStyle? = null,
    val text: ButtonStyle? = null,
    val filled: ButtonStyle? = null,
    val outlined: ButtonStyle? = null,
) {
    fun merge(other: ButtonThemeData) = ButtonThemeData(
        icon = icon?.merge(other.icon) ?: other.icon,
        text = text?.merge(other.text) ?: other.text,
        filled = filled?.merge(other.filled) ?: other.filled,
        outlined = outlined?.merge(other.outlined) ?: other.outlined,
    )
}

val LocalButtonTheme = compositionLocalOf { ButtonThemeData() }

/** Styles the buttons below, replacing the theme above. */
@Composable
fun ButtonTheme(data: ButtonThemeData, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalButtonTheme provides data, content = content)

/** Lays [data] over the theme above. */
@Composable
fun MergeButtonTheme(data: ButtonThemeData, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalButtonTheme provides data.merge(LocalButtonTheme.current), content = content)

/** Rounds alpha as Color.withOpacity does. */
internal fun faded(color: Color, opacity: Float): Color = color.copy(alpha = (255 * opacity).roundToInt() / 255f)

object IconButtonDefaults {
    const val minimumSize = 40f

    /** What a default button leaves beside a glyph, its tap target included. */
    @Composable
    @ReadOnlyComposable
    fun edgeInset(glyphSize: Float = 24f): Float = (max(minimumSize, Card.tapTarget().width) - glyphSize) / 2
}

@Composable
private fun iconThemeStyle(): ButtonStyle {
    val iconTheme = LocalIconTheme.current
    val defaultColor = if (Theme.brightness == Brightness.Light) Color(0xDD000000) else Colors.White
    val ambient = ButtonStyle.from(
        foregroundColor = if (iconTheme.color == defaultColor) null else iconTheme.color,
        iconSize = if (iconTheme.size == 24f) null else iconTheme.size,
    )
    return LocalButtonTheme.current.icon?.merge(ambient) ?: ambient
}

private fun iconDefaults(theme: ThemeData, filled: Boolean): ButtonStyle {
    val colors = theme.colorScheme
    return ButtonStyle(
        foregroundColor = { states ->
            when {
                WidgetState.Disabled in states -> faded(colors.onSurface, 0.38f)
                filled -> colors.onPrimary
                WidgetState.Selected in states -> colors.primary
                else -> colors.onSurfaceVariant
            }
        },
        backgroundColor = { states ->
            when {
                !filled -> Colors.Transparent
                WidgetState.Disabled in states -> faded(colors.onSurface, 0.12f)
                else -> colors.primary
            }
        },
        shape = AppShape.full,
        padding = EdgeInsets.all(8f),
        minimumSize = Size(IconButtonDefaults.minimumSize, IconButtonDefaults.minimumSize),
        maximumSize = Size(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
        iconSize = 24f,
        tapTargetSize = theme.tapTargetSize,
        pressLook = PressLook.Tint,
        ringStandsOff = false,
    )
}

/** An icon button pressed as iOS 27 presses one: no ripple, a tint while held. */
@Composable
fun IconButton(
    onPressed: (() -> Unit)?,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    selectedIcon: (@Composable () -> Unit)? = null,
    isSelected: Boolean? = null,
    tooltip: String? = null,
    iconSize: Float? = null,
    padding: EdgeInsets? = null,
    style: ButtonStyle? = null,
) = IconButtonImpl(onPressed, icon, modifier, selectedIcon, isSelected, tooltip, iconSize, padding, style, filled = false)

/** Flutter's IconButton.filled. */
@Composable
fun FilledIconButton(
    onPressed: (() -> Unit)?,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    tooltip: String? = null,
    iconSize: Float? = null,
    padding: EdgeInsets? = null,
    style: ButtonStyle? = null,
) = IconButtonImpl(onPressed, icon, modifier, null, null, tooltip, iconSize, padding, style, filled = true)

@Composable
private fun IconButtonImpl(
    onPressed: (() -> Unit)?,
    icon: @Composable () -> Unit,
    modifier: Modifier,
    selectedIcon: (@Composable () -> Unit)?,
    isSelected: Boolean?,
    tooltip: String?,
    iconSize: Float?,
    padding: EdgeInsets?,
    style: ButtonStyle?,
    filled: Boolean,
) {
    val merged = if (iconSize == null && padding == null) style
    else (style ?: ButtonStyle()).merge(ButtonStyle(iconSize = iconSize, padding = padding))
    StyledButton(
        style = merged,
        themeStyle = iconThemeStyle(),
        defaults = iconDefaults(Theme.data, filled),
        onPressed = onPressed,
        selected = isSelected ?: false,
        tooltip = tooltip,
        modifier = modifier,
        content = if (isSelected == true && selectedIcon != null) selectedIcon else icon,
    )
}

private class LabelColors(
    val foreground: StateProperty<Color>,
    val background: StateProperty<Color>,
    val side: StateProperty<BorderSide>?,
    val ringStandsOff: Boolean,
)

private fun scaledPadding(p1: EdgeInsets, p2: EdgeInsets, p3: EdgeInsets, textScale: Float): EdgeInsets = when {
    textScale <= 1 -> p1
    textScale < 2 -> EdgeInsets.lerp(p1, p2, textScale - 1)
    textScale < 3 -> EdgeInsets.lerp(p2, p3, textScale - 2)
    else -> p3
}

private fun disabledOr(colors: ColorScheme, enabled: Color): StateProperty<Color> =
    { s -> if (WidgetState.Disabled in s) faded(colors.onSurface, 0.38f) else enabled }

private fun filledPadding(withIcon: Boolean, textScale: Float) = if (withIcon) scaledPadding(
    EdgeInsets(16f, 0f, 24f, 0f), EdgeInsets(8f, 0f, 12f, 0f), EdgeInsets(4f, 0f, 6f, 0f), textScale,
) else scaledPadding(
    EdgeInsets.symmetric(horizontal = 24f), EdgeInsets.symmetric(horizontal = 12f), EdgeInsets.symmetric(horizontal = 6f), textScale,
)

private enum class LabelKind { Text, Filled, Outlined }

private fun labelColors(kind: LabelKind, colors: ColorScheme) = when (kind) {
    LabelKind.Text -> LabelColors(disabledOr(colors, colors.primary), { Colors.Transparent }, null, false)
    LabelKind.Filled -> LabelColors(
        disabledOr(colors, colors.onPrimary),
        { s -> if (WidgetState.Disabled in s) faded(colors.onSurface, 0.12f) else colors.primary },
        null,
        true,
    )
    LabelKind.Outlined -> LabelColors(
        disabledOr(colors, colors.primary),
        { Colors.Transparent },
        { s -> BorderSide(color = if (WidgetState.Disabled in s) faded(colors.onSurface, 0.12f) else colors.outline) },
        false,
    )
}

private fun labelPadding(kind: LabelKind, withIcon: Boolean, textScale: Float) = when (kind) {
    LabelKind.Text -> if (!withIcon) scaledPadding(
        EdgeInsets.symmetric(horizontal = 12f, vertical = 8f), EdgeInsets.symmetric(horizontal = 8f),
        EdgeInsets.symmetric(horizontal = 4f), textScale,
    ) else scaledPadding(
        EdgeInsets(12f, 8f, 16f, 8f), EdgeInsets.symmetric(horizontal = 4f), EdgeInsets.symmetric(horizontal = 4f), textScale,
    )
    else -> filledPadding(withIcon, textScale)
}

@Composable
private fun LabelButton(
    kind: LabelKind,
    onPressed: (() -> Unit)?,
    modifier: Modifier,
    style: ButtonStyle?,
    icon: (@Composable () -> Unit)?,
    label: @Composable () -> Unit,
) {
    val theme = Theme.data
    val textStyle = AppTextStyle.Subheadline.of(emphasized = true)
    // Flutter scales the label's own size and divides by 14, so a 15 sp label
    // reads as a scale of 15/14 even at the default text size.
    val ambientScale = textScale
    val labelScale = ambientScale * textStyle.fontSize.value / 14f
    val colors = labelColors(kind, theme.colorScheme)
    val defaults = ButtonStyle(
        foregroundColor = colors.foreground,
        backgroundColor = colors.background,
        textStyle = textStyle,
        side = colors.side,
        shape = AppShape.full,
        padding = labelPadding(kind, icon != null, labelScale),
        minimumSize = Size(64f, 40f),
        maximumSize = Size(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
        iconSize = 18f,
        tapTargetSize = theme.tapTargetSize,
        pressLook = PressLook.Tint,
        ringStandsOff = colors.ringStandsOff,
    )
    val themeData = LocalButtonTheme.current
    val themeStyle = when (kind) {
        LabelKind.Text -> themeData.text
        LabelKind.Filled -> themeData.filled
        LabelKind.Outlined -> themeData.outlined
    }
    val content: @Composable () -> Unit = if (icon == null) label else {
        {
            val scale = (ambientScale * (style?.textStyle?.fontSize?.takeIf { it.isSpecified }?.value ?: 14f) / 14f).coerceIn(1f, 2f) - 1
            val spacing = 8f + (4f - 8f) * scale
            FlutterRow(spacing = spacing) {
                icon()
                label()
            }
        }
    }
    StyledButton(style, themeStyle, defaults, onPressed, false, null, modifier, content)
}

/** Laid out as a Material 3 text button, pressed as [IconButton] is. */
@Composable
fun TextButton(
    onPressed: (() -> Unit)?,
    modifier: Modifier = Modifier,
    style: ButtonStyle? = null,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) = LabelButton(LabelKind.Text, onPressed, modifier, style, icon, content)

/** Laid out as a Material 3 filled button, pressed as [IconButton] is. */
@Composable
fun FilledButton(
    onPressed: (() -> Unit)?,
    modifier: Modifier = Modifier,
    style: ButtonStyle? = null,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) = LabelButton(LabelKind.Filled, onPressed, modifier, style, icon, content)

/** Laid out as a Material 3 outlined button, pressed as [IconButton] is. */
@Composable
fun OutlinedButton(
    onPressed: (() -> Unit)?,
    modifier: Modifier = Modifier,
    style: ButtonStyle? = null,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) = LabelButton(LabelKind.Outlined, onPressed, modifier, style, icon, content)

/** A [PressSurface] laid out and colored by a resolved [ButtonStyle]. */
@Composable
private fun StyledButton(
    style: ButtonStyle?,
    themeStyle: ButtonStyle?,
    defaults: ButtonStyle,
    onPressed: (() -> Unit)?,
    selected: Boolean,
    tooltip: String?,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val states = remember { WidgetStatesController() }
    states.update(WidgetState.Disabled, onPressed == null)
    states.update(WidgetState.Selected, selected)
    val s = states.value

    fun <T> resolve(p: (ButtonStyle?) -> T?): T? = p(style) ?: p(themeStyle) ?: p(defaults)
    fun <T> resolveFor(p: (ButtonStyle?) -> StateProperty<T>?): T? =
        p(style)?.invoke(s) ?: p(themeStyle)?.invoke(s) ?: p(defaults)?.invoke(s)

    val hoveredStates = s + WidgetState.Hovered
    val hoverOverlay = style?.overlayColor?.invoke(hoveredStates)
        ?: themeStyle?.overlayColor?.invoke(hoveredStates)
        ?: defaults.overlayColor?.invoke(hoveredStates)
    val stylesHover = hoverOverlay != null && hoverOverlay.alpha > 0f

    val pad = resolve { it?.padding }!!
    val tapTarget = when (resolve { it?.tapTargetSize }!!) {
        TapTargetSize.Padded -> Size(kMinInteractiveDimension, kMinInteractiveDimension)
        TapTargetSize.ShrinkWrap -> Size.Zero
    }
    val minimum = run {
        val min = resolve { it?.minimumSize }!!
        val maxS = resolve { it?.maximumSize }!!
        var c = BoxConstraints(min.width, maxS.width, min.height, maxS.height)
        val fixed = resolve { it?.fixedSize }
        if (fixed != null) {
            val sz = c.constrain(fixed)
            if (sz.width.isFinite()) c = c.copy(minWidth = sz.width, maxWidth = sz.width)
            if (sz.height.isFinite()) c = c.copy(minHeight = sz.height, maxHeight = sz.height)
        }
        c
    }
    val background = resolveFor { it?.backgroundColor }
    val layer = resolve { it?.backgroundLayer }
    val cs = Theme.colorScheme
    // Not [fill], which an overlay shifts off primary.
    val filled = layer?.fill?.invoke(s) ?: background
    val overlay = resolveFor { it?.overlayColor }
    val fill = if (overlay == null || overlay.alpha == 0f) background ?: Colors.Transparent
    else alphaBlend(overlay, background ?: Colors.Transparent)

    var inner: @Composable () -> Unit = {
        Padded(pad) { ExactAlign { content() } }
    }
    if (layer != null) {
        val padded = inner
        inner = { layer.builder(s, padded) }
    }
    if (tooltip != null) {
        val c = inner
        inner = { Tooltip(tooltip) { c() } }
    }
    PressSurface(
        fill = fill,
        shape = resolve { it?.shape }!!,
        modifier = modifier,
        look = resolve { it?.pressLook }!!,
        side = resolveFor { it?.side } ?: BorderSide.None,
        ringColor = focusRingSide(cs, fill = filled).color,
        ringStandsOff = resolve { it?.ringStandsOff }!!,
        foreground = resolveFor { it?.foregroundColor },
        iconSize = resolve { it?.iconSize },
        textStyle = resolve { it?.textStyle },
        minimum = minimum,
        tapTarget = tapTarget,
        onPressed = onPressed,
        selected = selected,
        statesController = states,
        reportsHover = true,
        showsHover = !stylesHover,
        childFills = true,
        clipsChild = layer != null,
        content = inner,
    )
}
