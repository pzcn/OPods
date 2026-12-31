package dev.pedroz.opods

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.prismui.drawLiquidGlass
import com.prismui.liquidGlassPane
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShape

internal val PodsRailWidth = 96.dp

/** The shell draws the rail above the backdrop. The pane host reserves its width. */
@Composable
internal fun TabletNavigationRail(
    tabs: List<Tab>,
    selected: Int,
    floating: Boolean,
    select: (Int) -> Unit,
    dockVisible: Boolean,
    dockPeekProgress: DockPeek?,
) {
    AnimatedDock(dockVisible, dockPeekProgress, floating, 0.dp, selected, select) { selectTab ->
        val palette = colors
        val backdrop = LocalGlassBackdrop.current
        val prismGlass = kit === PrismKit && floating && com.prismui.LocalLiquidGlass.current.enabled
        val prismPane = if (prismGlass) com.prismui.rememberLiquidGlassPane() else null
        val prismCtx = if (prismGlass) com.prismui.rememberGlassContext() else null
        val prismCs = if (kit === PrismKit) com.prismui.Theme.colorScheme else null
        val panel = when {
            !floating -> Modifier
            prismGlass && prismPane != null && prismCtx != null && prismCs != null ->
                Modifier
                    .liquidGlassPane(prismPane)
                    .drawWithContent {
                        drawLiquidGlass(
                            state = prismPane,
                            context = prismCtx,
                            rect = Rect(Offset.Zero, size),
                            shape = com.prismui.LiquidGlassShape.Corners(com.prismui.AppRadius.full),
                            style = com.prismui.LiquidGlassStyle.pill(prismCs),
                            shadows = com.prismui.dockShadows(prismCs),
                        )
                        drawContent()
                    }
            backdrop != null && LocalGlassMode.current == GlassMode.Ultra ->
                Modifier.iosLiquidPill(backdrop, palette.surface.luminance() < .35f)
            backdrop != null ->
                Modifier.glassPanel(backdrop = backdrop, shape = GlassShape(40.dp), style = bionicGlassStyle)
            else -> Modifier.shadow(6.dp, CircleShape)
                .background(palette.cardHigh, CircleShape)
                .border(.6.dp, palette.divider, CircleShape)
        }
        Box(
            Modifier.fillMaxSize()
                .then(if (floating) Modifier else Modifier.background(palette.card))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .then(panel)
                    .padding(4.dp)
                    .verticalScroll(rememberScrollState())
                    .selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(if (floating) 4.dp else 12.dp),
            ) {
                val selectedTint = if (kit === Md3eKit) MaterialTheme.colorScheme.onPrimaryContainer else palette.primary
                tabs.forEachIndexed { index, tab ->
                    val active = index == selected
                    val pill by animateColorAsState(
                        if (active) palette.primarySoft else Color.Transparent,
                        spring(0.82f, 520f),
                        label = "RailPill",
                    )
                    val tint by animateColorAsState(
                        if (active) selectedTint else palette.muted,
                        tween(180),
                        label = "RailTint",
                    )
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 68.dp)
                            .clip(CircleShape)
                            .background(pill)
                            .selectable(active, role = Role.Tab) { selectTab(index) }
                            .padding(horizontal = 3.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        Image(
                            imageVector = tab.icon,
                            contentDescription = tab.title,
                            modifier = Modifier.size(23.dp),
                            colorFilter = ColorFilter.tint(tint),
                        )
                        kit.Label(tab.title, size = 11, color = tint, bold = active, maxLines = 1)
                    }
                }
            }
        }
    }
}
