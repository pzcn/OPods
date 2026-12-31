package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.DpSize

// Flutter's InheritedWidgets as CompositionLocals (inherited.dart,
// list_text.dart, view_scope.dart, item_position.dart).

val LocalPageActive = compositionLocalOf { true }

object BottomInsetScope {
    const val dockedSearchHeight = 48f
    const val dockedSearchMargin = 16f
    const val dockedSearchInset = dockedSearchMargin + dockedSearchHeight
}

val LocalBottomInset = compositionLocalOf { 0f }

/** The room content still has to leave at its top, where the scaffold has placed something. */
val LocalTopInset = compositionLocalOf<Float?> { null }

/** How far a page's app bar reaches over the body floating under it. */
val LocalFloatingBarInset = compositionLocalOf<Float?> { null }

enum class ItemPosition {
    Start, Middle, End, StartAndEnd;

    companion object {
        fun get(index: Int, length: Int): ItemPosition = when {
            length == 1 -> StartAndEnd
            index == length - 1 -> End
            index == 0 -> Start
            else -> Middle
        }
    }
}

val LocalItemPosition = compositionLocalOf<ItemPosition?> { null }

@Immutable
data class ProxyDecorator(val isProxyDecorator: Boolean, val lift: Float)

val LocalProxyDecorator = compositionLocalOf<ProxyDecorator?> { null }

enum class SheetType {
    Page, BottomSheet, SideSheet, FormSheet;

    val isCompact get() = this == BottomSheet || this == FormSheet
}

@Immutable
class SheetInfo(
    val type: SheetType,
    val nestedNavigatorPop: ((Any?) -> Unit)? = null,
    /** The close button's way out of the sheet; [nestedNavigatorPop] only pops. */
    val onClose: (() -> Unit)? = null,
)

val LocalSheet = compositionLocalOf<SheetInfo?> { null }

/** How far a sheet's content hangs below the screen at its current detent. */
@Immutable
class SheetOverhang(val overhang: State<Float>, val fitsContent: Boolean = false)

val LocalSheetOverhang = compositionLocalOf<SheetOverhang?> { null }

/** Lets a sheet's content take over what a drag away or a tap outside does. */
class SheetDismissHandlerHolder {
    var handler: (suspend () -> Unit)? = null
}

val LocalSheetDismiss = staticCompositionLocalOf<SheetDismissHandlerHolder?> { null }

enum class ListTextScale(val title: AppTextStyle, val subtitle: AppTextStyle, val header: AppTextStyle) {
    Regular(AppTextStyle.Body, AppTextStyle.Subheadline, AppTextStyle.Headline),
    Compact(AppTextStyle.Subheadline, AppTextStyle.Footnote, AppTextStyle.Subheadline),
}

val LocalListTextScale = compositionLocalOf { ListTextScale.Regular }

@Composable
fun ListTextScope(scale: ListTextScale, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalListTextScale provides scale, content = content)

/** Flutter's ViewScope: the size of the view, its kind, and caption controls. */
@Immutable
data class ViewScopeData(
    val size: DpSize,
    val isMobile: Boolean,
    val windowControls: DpSize = DpSize.Zero,
) {
    val listInsets: ListInsets get() = ListInsets.forWidth(size.width.value)
}

val LocalViewScope = compositionLocalOf<ViewScopeData?> { null }

@Composable
fun ViewScope(size: DpSize, isMobile: Boolean, windowControls: DpSize = DpSize.Zero, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalViewScope provides ViewScopeData(size, isMobile, windowControls), content = content)
