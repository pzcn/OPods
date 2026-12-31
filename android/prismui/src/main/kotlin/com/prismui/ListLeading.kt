package com.prismui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon

/**
 * What a row's leading leaves around its visible part: [ink], the bare space
 * on each side of it, and [titleGap], the distance from its visible right
 * edge to the title.
 */
@Immutable
data class ListLeadingFit(val ink: Float, val titleGap: Float) {
    companion object {
        val Solid = ListLeadingFit(0f, listLeadingTitleGap)
        val Badge = ListLeadingFit(0f, listBadgeTitleGap)
        fun ink(ink: Float) = ListLeadingFit(ink, listLeadingTitleGap)
        fun lineIcon(ink: Float) = ListLeadingFit(ink, 14f)
    }
}

/** Mutable slot populated during composition by a leading widget inside a [ListRow]. */
internal class ListLeadingFitSlot {
    var fit: ListLeadingFit = ListLeadingFit.Solid
    var reported: Boolean = false
}

internal val LocalListLeadingFitSlot = compositionLocalOf<ListLeadingFitSlot?> { null }

/** Declares [fit] for the enclosing [ListRow]'s leading slot. */
@Composable
fun ReportListLeadingFit(fit: ListLeadingFit) {
    val slot = LocalListLeadingFitSlot.current ?: return
    if (!slot.reported) {
        slot.fit = fit
        slot.reported = true
    }
}

/** How a [ListRow]'s unstyled leading [GlyphIcon] is styled. */
@Immutable
data class ListLeadingStyleData(
    val toneOf: ((Glyph) -> GlyphTone)? = null,
    internal val useItemIcon: Boolean = false,
)

val LocalListLeadingStyle = compositionLocalOf<ListLeadingStyleData?> { null }

/** A glyph's own color, fill or size takes precedence over [toneOf]. */
@Composable
fun ListLeadingStyle(
    toneOf: ((Glyph) -> GlyphTone)? = null,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalListLeadingStyle provides ListLeadingStyleData(toneOf = toneOf), content = content)
}

/**
 * A glyph filled on a rounded plate, as iOS sets a settings row's icon.
 * A badge is given only a [tone]: it reads the colors from the theme itself,
 * and which tone a glyph takes is [ListLeadingStyle]'s to pick.
 */
@Composable
fun GlyphBadge(
    glyph: Glyph,
    tone: GlyphTone,
    modifier: Modifier = Modifier,
) {
    ReportListLeadingFit(ListLeadingFit.Badge)
    val (plate, color) = Theme.colorScheme.glyphFills.of(tone)
    ExactBox(
        modifier
            .shapeDecoration(AppShape.sm, plate)
            .size(listBadgeSize.dp)
            .exactSizeDp(listBadgeSize, listBadgeSize),
    ) {
        ExactAlign {
            GlyphIcon(glyph, size = listBadgeGlyphSize, color = color, fill = 1f)
        }
    }
}
