package dev.pedroz.opods

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal val LocalFilledIcons = staticCompositionLocalOf { true }

@OptIn(ExperimentalSharedTransitionApi::class)
internal val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

internal val LocalAnimatedScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

// A blank path is the generic earbuds icon, whereas null means there is no matching lobby row.
internal val LocalLobbyThumbnail = compositionLocalOf<String?> { null }
internal val LocalLobbyProgress = compositionLocalOf<State<Float>?> { null }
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
                alpha = 1f
                val scale = bounds.size.minDimension / size.minDimension
                scaleX = scale
                scaleY = scale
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
            // A deeply scrolled row can be far outside the viewport. In that case use
            // the page fade instead of flying a thumbnail in from offscreen.
            val bounds = if (it.boundsInWindow().isEmpty) null else Rect(it.positionInRoot(), it.size.toSize())
            if (dashboard) returning.dashboard = bounds else returning.row = bounds
        }.graphicsLayer { alpha = if (returning.measured) 0f else 1f }
    } else if (key.isBlank() || shared == null || animated == null) this
    else with(shared) {
        // Keep the dashboard renderer at its native size in the overlay. A sharedElement
        // would replace it with the list's front-facing still on the very first frame.
        this@composed.sharedBounds(
            sharedContentState = rememberSharedContentState(key = "earbud:$key"),
            animatedVisibilityScope = animated,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(),
            enter = if (dashboard) EnterTransition.None else fadeIn(tween(60, DeviceTransitionMillis - 60)),
            exit = if (dashboard) ExitTransition.None else fadeOut(snap()),
            boundsTransform = { _, _ -> tween(DeviceTransitionMillis, easing = FastOutSlowInEasing) },
        )
    }
}

@Composable internal fun DetailAction(@DrawableRes icon: Int, label: String, click: () -> Unit) {
    if (kit === PrismKit) {
        com.prismui.TonalButtonTheme(size = com.prismui.TonalButtonSize.Bar) {
            com.prismui.ElasticPress {
                com.prismui.IconButton(
                    onPressed = click,
                    tooltip = label,
                    modifier = Modifier.semantics { contentDescription = label },
                    icon = { Glyph(icon, colors.text, 20.dp) },
                )
            }
        }
        return
    }
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .clickable(role = Role.Button, onClick = click)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, colors.text, 21.dp)
    }
}

@Composable internal fun DetailIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = colors.primary) {
    val shape = if (kit === PrismKit) com.prismui.AppShape.sm.asShape() else RoundedCornerShape(10.dp)
    Box(
        modifier.size(34.dp).background(
            if (LocalFilledIcons.current) tint.copy(.11f) else Color.Transparent,
            shape,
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

@Composable internal fun SegmentedTabs(
    labels: List<String>, selected: Int, modifier: Modifier = Modifier,
    compactLabels: List<String>? = null, select: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val padding = when {
            kit === Md3eKit -> 24.dp
            // GlassSegmentedTabRow adds 16 dp on each side of a label, plus track spacing.
            kit === MiuixKit && LocalGlassMode.current == GlassMode.Standard -> 40.dp
            else -> 16.dp
        }
        val fitted = when {
            segmentsFit(labels, maxWidth, padding) -> labels
            compactLabels != null && compactLabels.size == labels.size &&
                segmentsFit(compactLabels, maxWidth, padding) -> compactLabels
            else -> null
        }
        if (fitted != null) {
            kit.Segmented(fitted, selected, select = select)
        } else {
            kit.Panel(Modifier.selectableGroup()) {
                labels.forEachIndexed { index, title ->
                    kit.Radio(title, selected == index) { if (index != selected) select(index) }
                }
            }
        }
    }
}

@Composable internal fun segmentsFit(labels: List<String>, width: Dp, padding: Dp, size: Int = 14): Boolean {
    val text = rememberTextMeasurer()
    val available = with(LocalDensity.current) { (width / labels.size - padding).toPx() }
    val style = TextStyle(fontSize = size.sp, fontWeight = FontWeight.Medium)
    return labels.all { text.measure(it, style, maxLines = 1).size.width <= available }
}
