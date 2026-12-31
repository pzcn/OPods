package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit

const val kMinInteractiveDimension = 48f
const val kThemeAnimationDuration = 200L

enum class ThemeMode { System, Light, Dark }
enum class TapTargetSize { Padded, ShrinkWrap }
enum class TargetPlatform { Android, Fuchsia, IOS, Linux, MacOS, Windows }

private val baselineSeed = Color(0xFF6750A4)
private val defaultSchemes = HashMap<Brightness, ColorScheme>()

private fun defaultScheme(brightness: Brightness) = defaultSchemes.getOrPut(brightness) {
    seededColorScheme(baselineSeed, brightness, ColorStyle.Soft)
}

@Immutable
class ThemeData private constructor(
    val colorScheme: ColorScheme,
    private val elevatedColorScheme: ColorScheme,
    val fontFamily: FontFamily?,
    val tapTargetSize: TapTargetSize,
    val scaffoldBackgroundColor: Color,
) {
    /** What sheets present with. It presents with itself, so a sheet over a sheet lifts no further. */
    val elevated: ThemeData by lazy {
        if (elevatedColorScheme === colorScheme) this else ThemeData(
            colorScheme = elevatedColorScheme,
            elevatedColorScheme = elevatedColorScheme,
            fontFamily = fontFamily,
            tapTargetSize = tapTargetSize,
            scaffoldBackgroundColor = SurfaceLevel.Page.colorOf(elevatedColorScheme),
        )
    }

    val brightness: Brightness get() = colorScheme.brightness

    val iconTheme: IconThemeData
        get() = IconThemeData(color = if (brightness == Brightness.Dark) Colors.White else Color(0xDD000000))

    val displayTextStyle: TextStyle by lazy { textStyle(display = true) }
    val bodyTextStyle: TextStyle by lazy { textStyle(display = false) }

    private fun textStyle(display: Boolean): TextStyle = TextStyle(
        color = colorScheme.onSurface,
        textDecoration = TextDecoration.None,
        fontFamily = fontFamily ?: systemFontOf(TargetPlatform.Android, display),
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = EvenLeading,
        // Flutter's text is unhinted and subpixel positioned.
        textMotion = TextMotion.Animated,
    )

    /** A new [colorScheme] takes its own elevated scheme and page color. */
    fun copy(
        colorScheme: ColorScheme? = null,
        fontFamily: FontFamily? = null,
        tapTargetSize: TapTargetSize? = null,
        scaffoldBackgroundColor: Color? = null,
    ): ThemeData = ThemeData(
        colorScheme = colorScheme ?: this.colorScheme,
        elevatedColorScheme = colorScheme?.elevated ?: this.elevatedColorScheme,
        fontFamily = fontFamily ?: this.fontFamily,
        tapTargetSize = tapTargetSize ?: this.tapTargetSize,
        scaffoldBackgroundColor = scaffoldBackgroundColor
            ?: if (colorScheme == null) this.scaffoldBackgroundColor else SurfaceLevel.Page.colorOf(colorScheme),
    )

    companion object {
        operator fun invoke(
            colorScheme: ColorScheme? = null,
            brightness: Brightness? = null,
            fontFamily: FontFamily? = null,
            tapTargetSize: TapTargetSize? = null,
            scaffoldBackgroundColor: Color? = null,
        ): ThemeData {
            val scheme = colorScheme ?: defaultScheme(brightness ?: Brightness.Light)
            return ThemeData(
                colorScheme = scheme,
                elevatedColorScheme = scheme.elevated,
                fontFamily = fontFamily,
                tapTargetSize = tapTargetSize ?: TapTargetSize.Padded,
                scaffoldBackgroundColor = scaffoldBackgroundColor ?: SurfaceLevel.Page.colorOf(scheme),
            )
        }

        /** Black or white, whichever reads against [color]. */
        fun estimateBrightnessForColor(color: Color): Brightness {
            val l = color.computeLuminance()
            return if ((l + 0.05) * (l + 0.05) > 0.15) Brightness.Light else Brightness.Dark
        }
    }
}

/** Flutter's `TextLeadingDistribution.even`: extra leading split evenly. */
val EvenLeading = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

val LocalTheme = staticCompositionLocalOf { ThemeData() }

@Composable
fun Theme(data: ThemeData, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalTheme provides data,
        LocalIconTheme provides data.iconTheme,
        content = content,
    )
}

/** What Flutter reads off `Theme.of(context)` and `context.colorScheme`. */
object Theme {
    val data: ThemeData
        @Composable @ReadOnlyComposable get() = LocalTheme.current

    val colorScheme: ColorScheme
        @Composable @ReadOnlyComposable get() = LocalTheme.current.colorScheme

    val brightness: Brightness
        @Composable @ReadOnlyComposable get() = LocalTheme.current.brightness
}

@Immutable
data class IconThemeData(
    val color: Color? = null,
    val opacity: Float? = null,
    val size: Float? = null,
    val fill: Float? = null,
) {
    fun merge(other: IconThemeData?): IconThemeData = if (other == null) this else IconThemeData(
        color = other.color ?: color,
        opacity = other.opacity ?: opacity,
        size = other.size ?: size,
        fill = other.fill ?: fill,
    )
}

val LocalIconTheme = staticCompositionLocalOf { IconThemeData() }

/** Flutter's `IconTheme.merge`. */
@Composable
fun IconTheme(data: IconThemeData, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIconTheme provides LocalIconTheme.current.merge(data), content = content)
}

@Suppress("unused")
private val unspecified: TextUnit = TextUnit.Unspecified
