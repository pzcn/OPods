package dev.pedroz.opods

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow

internal val LocalFilledIcons = staticCompositionLocalOf { true }

@OptIn(ExperimentalSharedTransitionApi::class)
internal val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

internal val LocalAnimatedScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

// The shared overlay draws the incoming content from frame one. A blank path is
// the generic earbuds icon, whereas null means there is no matching lobby row.
internal val LocalLobbyThumbnail = compositionLocalOf<String?> { null }
internal const val DeviceTransitionMillis = 420

// The read-only predictive preview lives outside AnimatedContent. Measure its
// actual model slot and the selected list row in the same coordinate space.
internal class LobbyModelReturn(val device: String, val thumbnail: String) {
    var row by mutableStateOf<Rect?>(null)
    var dashboard by mutableStateOf<Rect?>(null)
    val measured get() = row != null && dashboard != null
}

internal val LocalModelReturn = compositionLocalOf<LobbyModelReturn?> { null }

@Composable internal fun LobbyModelReturn.Overlay(progress: () -> Float) {
    var origin by remember(this) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    // Draw at dashboard resolution and transform only the layer as the finger moves.
    Box(Modifier.size(248.dp).onGloballyPositioned { origin = it.positionInRoot() }
        .graphicsLayer {
            val start = row
            val end = dashboard
            if (start == null || end == null) {
                alpha = 0f
            } else {
                val bounds = lerp(start, end, progress().coerceIn(0f, 1f))
                scaleX = bounds.width / size.width
                scaleY = bounds.height / size.height
                translationX = bounds.center.x - origin.x - size.width / 2f
                translationY = bounds.center.y - origin.y - size.height / 2f
            }
        }, contentAlignment = Alignment.Center) {
        ProductImage(null, "", thumbnail, bundled = false, scaleIcon = true)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
internal fun Modifier.earbudHero(key: String, dashboard: Boolean = false): Modifier = composed {
    val shared = LocalSharedScope.current
    val animated = LocalAnimatedScope.current
    val returning = LocalModelReturn.current
    if (returning != null && returning.device == key) {
        this@composed.onGloballyPositioned {
            val bounds = Rect(it.positionInRoot(), it.size.toSize())
            if (dashboard) returning.dashboard = bounds else returning.row = bounds
        }.graphicsLayer { alpha = if (returning.measured) 0f else 1f }
    } else if (key.isBlank() || shared == null || animated == null) this
    else with(shared) {
        this@composed.sharedElement(
            sharedContentState = rememberSharedContentState(key = "earbud:$key"),
            animatedVisibilityScope = animated,
            boundsTransform = { _, _ -> tween(DeviceTransitionMillis, easing = FastOutSlowInEasing) },
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
internal fun Modifier.cardSharedBounds(key: String): Modifier = composed {
    val shared = LocalSharedScope.current
    val animated = LocalAnimatedScope.current
    if (key.isBlank() || shared == null || animated == null) this
    else with(shared) {
        this@composed.sharedBounds(
            sharedContentState = rememberSharedContentState(key = "card:$key"),
            animatedVisibilityScope = animated,
            boundsTransform = { _, _ -> tween(340, easing = FastOutSlowInEasing) },
        )
    }
}

@Composable internal fun DetailAction(@DrawableRes icon: Int, label: String, click: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .clickable(role = Role.Button, onClick = click)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, colors.text, 21.dp)
    }
}

@Composable internal fun DetailIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = colors.primary) {
    Box(
        modifier.size(34.dp).background(
            if (LocalFilledIcons.current) tint.copy(.11f) else Color.Transparent,
            RoundedCornerShape(10.dp),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, tint, 19.dp)
    }
}

@Composable internal fun DetailRow(
    @DrawableRes icon: Int,
    title: String,
    value: String? = null,
    summary: String? = null,
    enabled: Boolean = true,
    click: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (click == null) Modifier else Modifier.clickable(enabled, onClick = click))
            .heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DetailIcon(icon)
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            kit.Label(title, size = 15, color = if (enabled) colors.text else colors.muted, bold = true)
            if (!summary.isNullOrBlank()) kit.Label(summary, Modifier.padding(top = 2.dp), 13, colors.muted)
        }
        if (!value.isNullOrBlank()) kit.Label(value, Modifier.widthIn(max = 154.dp), 14, colors.muted)
        if (click != null) Box(Modifier.padding(start = 10.dp)) {
            Glyph(R.drawable.ic_card_go, colors.muted, 16.dp)
        }
    }
}

@Composable internal fun SegmentedTabs(labels: List<String>, selected: Int, modifier: Modifier = Modifier, select: (Int) -> Unit) {
    if (labels.isEmpty()) return
    val safeSelected = selected.coerceIn(labels.indices)
    val mode = if (glassAvailable) LocalGlassMode.current else GlassMode.Off
    when (mode) {
        GlassMode.Ultra -> {
            IosLiquidSegmentedControl(
                labels = labels,
                selectedIndex = safeSelected,
                tonal = true,
                modifier = modifier,
            ) { if (it != selected) select(it) }
        }
        GlassMode.Standard -> {
            val localBackdrop = rememberLayerBackdrop(backgroundColor = colors.surface)
            GlassSegmentedTabRow(
                tabs = labels,
                selectedIndex = safeSelected,
                onSelect = { if (it != selected) select(it) },
                backdrop = localBackdrop,
                modifier = modifier.fillMaxWidth(),
                style = bionicGlassStyle,
            )
        }
        GlassMode.Off -> {
            TabRowWithContour(
                tabs = labels,
                selectedTabIndex = safeSelected,
                onTabSelected = { if (it != selected) select(it) },
                modifier = modifier.fillMaxWidth(),
            )
        }
    }
}
