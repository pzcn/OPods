package com.prismui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

/** The text scale Flutter's MediaQuery carries. */
val textScale: Float
    @Composable @ReadOnlyComposable get() = LocalDensity.current.fontScale

private val adaptiveScale: Float
    @Composable @ReadOnlyComposable get() = 1 + (textScale - 1) * 0.5f

/** Flutter's `num.ap(context)`: grows with the text scale at half its rate. */
@Composable
@ReadOnlyComposable
fun Float.ap(): Float = this * adaptiveScale

/** Flutter's `num.mAp(context)`: [ap] that never shrinks below 1. */
@Composable
@ReadOnlyComposable
fun Float.mAp(): Float = this * min(adaptiveScale, 1f)

@Composable
@ReadOnlyComposable
fun Int.ap(): Float = toFloat().ap()

@Composable
@ReadOnlyComposable
fun Int.mAp(): Float = toFloat().mAp()

/** Spaces a page's self-drawn sections. */
const val infoSectionSpacing = 16f
const val infoSectionContentGap = 8f

/** Pads a small card of figures set among a list's sections. */
val figureCardPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

const val listHeaderGap = 6f
const val viewSwitcherHeight = 44f
const val footnoteGlyphSize = 14f

/** iOS 27 sets these by the width of the view a list spans, not the list's. */
@Immutable
class ListInsets private constructor(val margin: Float, val leading: Float) {
    val trailing: Float get() = margin

    fun page(top: Float = 0f, bottom: Float = 0f) = EdgeInsets(margin, top, margin, bottom)

    override fun equals(other: Any?) = other is ListInsets && other.margin == margin && other.leading == leading
    override fun hashCode() = margin.hashCode() * 31 + leading.hashCode()

    companion object {
        val compact = ListInsets(16f, 16f)
        val regular = ListInsets(20f, 16f)
        val wide = ListInsets(20f, 20f)

        fun forWidth(width: Float): ListInsets = when {
            width > 402 -> wide
            width >= 400 -> regular
            else -> compact
        }

        val current: ListInsets
            @Composable @ReadOnlyComposable
            get() = LocalViewScope.current?.listInsets
                ?: forWidth(LocalConfiguration.current.screenWidthDp.toFloat())
    }
}

const val listSectionGap = 35f

@Composable
@ReadOnlyComposable
fun listHeaderPadding(): EdgeInsets {
    val leading = ListInsets.current.leading
    val s = 1f.mAp()
    return EdgeInsets(leading * s, listSectionGap * s, leading * s, listHeaderGap * s)
}

/** iOS's least tap target, under any text size. */
const val listRowMinHeight = 44f
const val listRowVerticalPadding = 15.5f
const val listTwoLineRowVerticalPadding = 10f

/** How tall a ListRow stands around a title and an optional subtitle this tall. */
fun listRowExtent(
    titleHeight: Float,
    subtitleHeight: Float? = null,
    minHeight: Float = listRowMinHeight,
    verticalPadding: Float? = null,
): Float {
    val padding = verticalPadding
        ?: if (subtitleHeight == null) listRowVerticalPadding else listTwoLineRowVerticalPadding
    return max(minHeight, titleHeight + (subtitleHeight ?: 0f) + 2 * padding)
}

/** The width of a column a row reserves for a mark of its own, or for an app icon sized to it. */
const val listLeadingSlotWidth = 24f

/**
 * What the line glyphs leave bare on each side of their 24 grid: 2.25 at the
 * median. It is in grid units and scales with the size a glyph is drawn at.
 */
const val listLeadingGlyphInkInset = 2.25f
const val pageToolbarHeight = 72f
const val sheetToolbarHeight = 48f
const val sheetAppBarHeight = 68f
const val appBarContentGap = 12f
const val bannerBarClearance = 59f

const val midDuration = 200L
const val commonDuration = 300L
const val fadeTabDuration = 220L

/** The plate a filled prefix icon stands on, and the glyph it draws on it. */
const val listBadgeSize = 30f
const val listBadgeGlyphSize = 20f

/** The title gap a row sets after a badge, as iOS sets its settings icons. */
const val listBadgeTitleGap = 12f

/** From the box of an info header's line glyph to its label. */
const val infoHeaderGlyphGap = listBadgeTitleGap

/** The title gap after a leading that declares none of its own. */
const val listLeadingTitleGap = 16f
