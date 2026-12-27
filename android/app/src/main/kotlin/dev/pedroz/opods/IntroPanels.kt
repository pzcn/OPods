package dev.pedroz.opods

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds

/** Keep the full-size visual independent of the controls, which may scroll or page. */
@Composable internal fun IntroPanels(
    modifier: Modifier = Modifier.fillMaxSize(),
    leading: @Composable BoxScope.() -> Unit,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    val layout = LocalPodsLayout.current
    Box(modifier) {
        if (layout.split || layout.tabletop) {
            val visual = if (layout.tabletop) {
                Modifier.fillMaxWidth().height(layout.topHeight)
                    .consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            } else {
                Modifier.width(layout.leadingWidth).fillMaxHeight()
            }
            Box(visual.clipToBounds(), contentAlignment = Alignment.Center, content = leading)
        }
        val controls = when {
            layout.tabletop -> Modifier.padding(top = layout.topHeight + layout.gutter).clipToBounds()
                .consumeWindowInsets(WindowInsets.statusBars.only(WindowInsetsSides.Top))
            layout.split -> Modifier.padding(start = layout.leadingWidth + layout.gutter).clipToBounds()
            else -> Modifier
        }
        BoxWithConstraints(
            controls.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
            content = content,
        )
    }
}
