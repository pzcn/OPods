package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.max

/**
 * Flutter's MediaQuery padding and view insets, in dp: what the system draws
 * over. Null below no app reads the window's own insets.
 */
val LocalMediaPadding = compositionLocalOf<EdgeInsets?> { null }
val LocalViewInsets = compositionLocalOf<EdgeInsets?> { null }

@Composable
private fun insetsOf(insets: WindowInsets): EdgeInsets {
    val d = LocalDensity.current
    val dir = LocalLayoutDirection.current
    return EdgeInsets(
        insets.getLeft(d, dir) / d.density,
        insets.getTop(d) / d.density,
        insets.getRight(d, dir) / d.density,
        insets.getBottom(d) / d.density,
    )
}

/** MediaQuery.paddingOf(context). */
val mediaPadding: EdgeInsets
    @Composable get() = LocalMediaPadding.current ?: insetsOf(WindowInsets.safeDrawing)

/** MediaQuery.viewInsetsOf(context): the keyboard. */
val viewInsets: EdgeInsets
    @Composable get() = LocalViewInsets.current ?: insetsOf(WindowInsets.ime)

/** Provides the window's insets as media padding, for an app root. */
@Composable
fun MediaQueryScope(content: @Composable () -> Unit) {
    val p = insetsOf(WindowInsets.safeDrawing)
    CompositionLocalProvider(LocalMediaPadding provides p, LocalViewInsets provides insetsOf(WindowInsets.ime), content = content)
}

/** Flutter's MediaQuery.removePadding. */
@Composable
fun RemovePadding(
    left: Boolean = false, top: Boolean = false, right: Boolean = false, bottom: Boolean = false,
    content: @Composable () -> Unit,
) {
    val p = mediaPadding
    CompositionLocalProvider(
        LocalMediaPadding provides EdgeInsets(
            if (left) 0f else p.left, if (top) 0f else p.top,
            if (right) 0f else p.right, if (bottom) 0f else p.bottom,
        ),
        content = content,
    )
}

/** Flutter's SafeArea: pads by the media padding and removes it below. */
@Composable
fun SafeArea(
    modifier: Modifier = Modifier,
    left: Boolean = true, top: Boolean = true, right: Boolean = true, bottom: Boolean = true,
    minimum: EdgeInsets = EdgeInsets.Zero,
    content: @Composable () -> Unit,
) {
    val p = mediaPadding
    val pad = EdgeInsets(
        max(if (left) p.left else 0f, minimum.left), max(if (top) p.top else 0f, minimum.top),
        max(if (right) p.right else 0f, minimum.right), max(if (bottom) p.bottom else 0f, minimum.bottom),
    )
    Padded(pad, modifier) {
        RemovePadding(left, top, right, bottom, content)
    }
}

@Suppress("unused") private val unusedDir = LayoutDirection.Ltr
@Suppress("unused") @ReadOnlyComposable @Composable private fun unusedFn() = Unit
@Suppress("unused") private fun unusedUnion(a: WindowInsets, b: WindowInsets) = a.union(b)
