package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.text.TextStyle
import kotlin.math.max

// Flutter's BuildContextExtension (context.dart).

val listTitleStyle: TextStyle
    @Composable @ReadOnlyComposable get() = LocalListTextScale.current.title.of().copy(color = Theme.colorScheme.onSurface)

/** A value at a row's end, set apart from the row's title. */
val listValueStyle: TextStyle
    @Composable @ReadOnlyComposable get() = LocalListTextScale.current.title.of().copy(color = Theme.colorScheme.onSurfaceVariant)

val listSubtitleStyle: TextStyle
    @Composable @ReadOnlyComposable get() = LocalListTextScale.current.subtitle.of().copy(color = Theme.colorScheme.onSurfaceVariant)

val listCaptionStyle: TextStyle
    @Composable @ReadOnlyComposable get() = AppTextStyle.Footnote.of().copy(color = Theme.colorScheme.onSurfaceVariant)

val cardHeaderStyle: TextStyle
    @Composable @ReadOnlyComposable get() = AppTextStyle.Headline.of().copy(color = Theme.colorScheme.onSurfaceVariant.opacity80)

val isInCompactSheet: Boolean
    @Composable @ReadOnlyComposable get() = LocalSheet.current?.type?.isCompact ?: false

val isMobileView: Boolean
    @Composable @ReadOnlyComposable get() = LocalViewScope.current?.isMobile ?: (LocalConfiguration.current.screenWidthDp < 600)

/** The top system inset, in dp (MediaQuery.paddingOf(context).top). */
val topPadding: Float
    @Composable get() = mediaPadding.top

/** The bottom system inset, in dp. */
val bottomPadding: Float
    @Composable get() = mediaPadding.bottom

/** Where a page's app bar ends, for a body built outside the scaffold's. */
val appBarInset: Float
    @Composable get() = LocalFloatingBarInset.current
        ?: if (isInCompactSheet) sheetAppBarHeight else topPadding + pageToolbarHeight

/** A compact sheet's header already trails its own gap. */
val contentTopPadding: Float
    @Composable get() = LocalTopInset.current
        ?: if (isInCompactSheet) sheetAppBarHeight else appBarInset + appBarContentGap

val sectionsTopPadding: Float
    @Composable get() = max(0f, contentTopPadding - listHeaderPadding().top)

/** What the end of a body scrolls clear of. */
val bottomInset: Float
    @Composable get() = LocalBottomInset.current + bottomPadding
