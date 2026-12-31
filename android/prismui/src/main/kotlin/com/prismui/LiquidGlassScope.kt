package com.prismui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

/** How much of iOS's glass the panes draw: the standard tier folds the haze into the frost and parts no colors. */
enum class LiquidGlassQuality { Standard, Ultra }

@Immutable
data class LiquidGlassScopeData(val enabled: Boolean = false, val quality: LiquidGlassQuality = LiquidGlassQuality.Ultra)

/** Whether the navigation dock and the buttons of a page's bar are glass. */
val LocalLiquidGlass = compositionLocalOf { LiquidGlassScopeData() }
