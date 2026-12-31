package com.prismui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class Brightness { Light, Dark }

/** The color roles every component draws with. */
@Immutable
data class ColorScheme(
    val brightness: Brightness,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val primaryFixed: Color,
    val secondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceBright: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    val shadow: Color,
    val scrim: Color,
    val inverseSurface: Color,
    val onInverseSurface: Color,
    val inversePrimary: Color,
    val glyphFills: GlyphFills,
    val statusFills: StatusFills,
) {
    companion object {
        fun fromSeed(
            seedColor: Color,
            brightness: Brightness = Brightness.Light,
            style: ColorStyle = ColorStyle.Soft,
        ): ColorScheme = seededColorScheme(seedColor, brightness, style)

        fun lerp(a: ColorScheme, b: ColorScheme, t: Float): ColorScheme {
            if (a === b) return a
            return ColorScheme(
                brightness = if (t < 0.5f) a.brightness else b.brightness,
                primary = androidx.compose.ui.graphics.lerp(a.primary, b.primary, t),
                onPrimary = androidx.compose.ui.graphics.lerp(a.onPrimary, b.onPrimary, t),
                primaryContainer = androidx.compose.ui.graphics.lerp(a.primaryContainer, b.primaryContainer, t),
                onPrimaryContainer = androidx.compose.ui.graphics.lerp(a.onPrimaryContainer, b.onPrimaryContainer, t),
                primaryFixed = androidx.compose.ui.graphics.lerp(a.primaryFixed, b.primaryFixed, t),
                secondary = androidx.compose.ui.graphics.lerp(a.secondary, b.secondary, t),
                secondaryContainer = androidx.compose.ui.graphics.lerp(a.secondaryContainer, b.secondaryContainer, t),
                onSecondaryContainer = androidx.compose.ui.graphics.lerp(a.onSecondaryContainer, b.onSecondaryContainer, t),
                tertiary = androidx.compose.ui.graphics.lerp(a.tertiary, b.tertiary, t),
                tertiaryContainer = androidx.compose.ui.graphics.lerp(a.tertiaryContainer, b.tertiaryContainer, t),
                onTertiaryContainer = androidx.compose.ui.graphics.lerp(a.onTertiaryContainer, b.onTertiaryContainer, t),
                error = androidx.compose.ui.graphics.lerp(a.error, b.error, t),
                onError = androidx.compose.ui.graphics.lerp(a.onError, b.onError, t),
                errorContainer = androidx.compose.ui.graphics.lerp(a.errorContainer, b.errorContainer, t),
                onErrorContainer = androidx.compose.ui.graphics.lerp(a.onErrorContainer, b.onErrorContainer, t),
                surface = androidx.compose.ui.graphics.lerp(a.surface, b.surface, t),
                onSurface = androidx.compose.ui.graphics.lerp(a.onSurface, b.onSurface, t),
                surfaceBright = androidx.compose.ui.graphics.lerp(a.surfaceBright, b.surfaceBright, t),
                surfaceContainerLowest = androidx.compose.ui.graphics.lerp(a.surfaceContainerLowest, b.surfaceContainerLowest, t),
                surfaceContainerLow = androidx.compose.ui.graphics.lerp(a.surfaceContainerLow, b.surfaceContainerLow, t),
                surfaceContainer = androidx.compose.ui.graphics.lerp(a.surfaceContainer, b.surfaceContainer, t),
                surfaceContainerHigh = androidx.compose.ui.graphics.lerp(a.surfaceContainerHigh, b.surfaceContainerHigh, t),
                surfaceContainerHighest = androidx.compose.ui.graphics.lerp(a.surfaceContainerHighest, b.surfaceContainerHighest, t),
                onSurfaceVariant = androidx.compose.ui.graphics.lerp(a.onSurfaceVariant, b.onSurfaceVariant, t),
                outline = androidx.compose.ui.graphics.lerp(a.outline, b.outline, t),
                outlineVariant = androidx.compose.ui.graphics.lerp(a.outlineVariant, b.outlineVariant, t),
                shadow = androidx.compose.ui.graphics.lerp(a.shadow, b.shadow, t),
                scrim = androidx.compose.ui.graphics.lerp(a.scrim, b.scrim, t),
                inverseSurface = androidx.compose.ui.graphics.lerp(a.inverseSurface, b.inverseSurface, t),
                onInverseSurface = androidx.compose.ui.graphics.lerp(a.onInverseSurface, b.onInverseSurface, t),
                inversePrimary = androidx.compose.ui.graphics.lerp(a.inversePrimary, b.inversePrimary, t),
                glyphFills = GlyphFills.lerp(a.glyphFills, b.glyphFills, t),
                statusFills = StatusFills.lerp(a.statusFills, b.statusFills, t),
            )
        }
    }
}
