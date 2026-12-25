// SPDX-License-Identifier: GPL-3.0-only
// Adapted from compose-miuix-ui (IosLiquidGlassNavigationBar, Apache 2.0)
// and InstallerX-Revived / KernelSU (GPL-3.0).

package dev.pedroz.opods

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.EdgeLightSource
import top.yukonga.miuix.kmp.material.EdgePeak
import top.yukonga.miuix.kmp.material.EdgeStroke
import top.yukonga.miuix.kmp.material.drawEdgeStroke
import top.yukonga.miuix.kmp.material.sensor.rememberDeviceTilt

private val LocalDockContentColor = staticCompositionLocalOf { Color.Unspecified }
private val LocalDockTabScale = staticCompositionLocalOf { { 1f } }

internal val iosSpecular: EdgeStroke = EdgeStroke(
    width = 1.dp,
    bevel = 2.0.dp,
    color = Color.White.copy(alpha = 0.14f),
    primary = EdgeLightSource(x = 0.5f, y = -0.3f, z = -0.05f, color = Color.White, intensity = 1f),
    secondary = EdgeLightSource(x = 0.5f, y = 0.8f, z = -0.5f, color = Color.White, intensity = 0.4f),
    peak = EdgePeak.Axial,
)

private const val LIGHT_REF_X = 0.5f
private const val LIGHT_REF_Y = 0.7f
private const val GRAVITY_DIR_THRESHOLD_SQ = 0.01f
private const val GRAVITY_ANGLE_STEP_RAD = (3.0 * PI / 180.0).toFloat()

@Composable
private fun rememberQuantizedGravityAngle(): State<Float> {
    val tiltState = rememberDeviceTilt()
    return remember(tiltState) {
        derivedStateOf {
            val tilt = tiltState.value
            val gx = tilt.gravityX
            val gy = tilt.gravityY
            if (gx * gx + gy * gy > GRAVITY_DIR_THRESHOLD_SQ) {
                (atan2(gy, gx) / GRAVITY_ANGLE_STEP_RAD).roundToInt() * GRAVITY_ANGLE_STEP_RAD
            } else {
                (-PI / 2).toFloat()
            }
        }
    }
}

@Composable
internal fun rememberGravityRotatedStroke(
    base: EdgeStroke,
    extraDegrees: Float,
): State<EdgeStroke> {
    val gravityAngle = rememberQuantizedGravityAngle()
    return remember(gravityAngle, base, extraDegrees) {
        derivedStateOf {
            val rad = gravityAngle.value + (extraDegrees * PI / 180.0).toFloat()
            val opposite = rad + PI.toFloat()
            base.copy(
                primary = base.primary.copy(
                    x = LIGHT_REF_X + cos(rad),
                    y = LIGHT_REF_Y + sin(rad),
                ),
                secondary = base.secondary.copy(
                    x = LIGHT_REF_X + cos(opposite),
                    y = LIGHT_REF_Y + sin(opposite),
                ),
            )
        }
    }
}

/**
 * iOS 26-style floating liquid glass dock with convex refraction, rim chromatic dispersion,
 * gravity-reactive specular rim lighting, and a draggable magnifying droplet indicator.
 * When [backdrop] is null (Liquid Glass off), renders the same floating pill geometry cleanly opaque.
 */
@Composable
internal fun IosLiquidGlassDock(
    tabs: List<Tab>,
    selected: Int,
    select: (Int) -> Unit,
    backdrop: Backdrop?,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val c = colors
    val pillShape = remember { CircleShape }
    val isLiquid = backdrop != null && glassAvailable
    val containerColor = if (isLiquid) {
        c.card.copy(alpha = if (dark) 0.40f else 0.44f)
    } else {
        c.card
    }

    val tabsBackdrop = if (isLiquid) rememberLayerBackdrop() else null
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()
    val tabsCount = tabs.size

    var tabWidthPx by remember { mutableFloatStateOf(0f) }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }

    val offsetAnimation = remember { Animatable(0f) }
    val rubberBandPx = with(density) { 4.dp.toPx() }
    val panelOffset by remember(rubberBandPx) {
        derivedStateOf {
            if (totalWidthPx == 0f) 0f
            else {
                val fraction = (offsetAnimation.value / totalWidthPx).fastCoerceIn(-1f, 1f)
                rubberBandPx * fraction.sign * EaseOut.transform(abs(fraction))
            }
        }
    }

    var currentIndex by remember { mutableIntStateOf(selected.coerceIn(0, tabsCount - 1)) }
    val selectedUpdated by rememberUpdatedState(selected)
    val onSelectedUpdated by rememberUpdatedState(select)

    fun indexAt(positionX: Float): Int {
        if (tabWidthPx == 0f) return currentIndex
        val horizontalPaddingPx = with(density) { 4.dp.toPx() }
        val logicalX = if (isLtr) positionX else totalWidthPx - positionX
        return ((logicalX - horizontalPaddingPx) / tabWidthPx)
            .toInt()
            .fastCoerceIn(0, tabsCount - 1)
    }

    val dampedDragAnimation = remember(animationScope, tabsCount, density, isLtr) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = currentIndex.toFloat(),
            valueRange = 0f..(tabsCount - 1).toFloat(),
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 76f / 54f,
            canDrag = { position -> position.x in 0f..totalWidthPx },
            onDragStarted = { position -> updateValue(indexAt(position.x).toFloat()) },
            onDragStopped = {
                val targetIndex = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                if (currentIndex != targetIndex) {
                    currentIndex = targetIndex
                    onSelectedUpdated(targetIndex)
                }
                updateValue(targetIndex.toFloat())
                animationScope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
            },
            onDragCancelled = {
                updateValue(currentIndex.toFloat())
                animationScope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
            },
            onDrag = { _, dragAmount ->
                if (tabWidthPx > 0f && dragAmount.x != 0f) {
                    updateValue(
                        (targetValue + dragAmount.x / tabWidthPx * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat()),
                    )
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            },
        )
    }

    LaunchedEffect(dampedDragAnimation) {
        snapshotFlow { selectedUpdated.coerceIn(0, tabsCount - 1) }.collectLatest { index ->
            if (currentIndex != index) {
                currentIndex = index
                dampedDragAnimation.animateToValue(index.toFloat())
            }
        }
    }

    val activateTab = remember(dampedDragAnimation) {
        { index: Int ->
            if (currentIndex != index) {
                currentIndex = index
                onSelectedUpdated(index)
            }
            dampedDragAnimation.animateToValue(index.toFloat())
        }
    }

    val tabsContent: @Composable RowScope.() -> Unit = {
        val scale = LocalDockTabScale.current
        val contentColor = LocalDockContentColor.current
        tabs.forEachIndexed { index, tab ->
            Column(
                modifier = Modifier
                    .defaultMinSize(minWidth = 84.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = tab.title
                        this.selected = index == currentIndex
                        role = Role.Tab
                        onClick {
                            activateTab(index)
                            true
                        }
                    }
                    .onKeyEvent { event ->
                        val isActivate = event.key == Key.Enter ||
                            event.key == Key.NumPadEnter ||
                            event.key == Key.Spacebar
                        if (isActivate) {
                            if (event.type == KeyEventType.KeyUp) activateTab(index)
                            true
                        } else false
                    }
                    .focusable()
                    .fillMaxHeight()
                    .weight(1f)
                    .graphicsLayer {
                        val itemScale = scale()
                        scaleX = itemScale
                        scaleY = itemScale
                    },
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    imageVector = tab.icon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    colorFilter = ColorFilter.tint(contentColor),
                )
                Text(
                    text = tab.title,
                    color = contentColor,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = if (contentColor == c.primary) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    val interactiveHighlight =
        if (isLiquid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            remember(animationScope, tabWidthPx) {
                InteractiveHighlight(
                    animationScope = animationScope,
                    position = { size, _ ->
                        Offset(
                            if (isLtr) {
                                (dampedDragAnimation.value + 0.5f) * tabWidthPx + panelOffset
                            } else {
                                size.width - (dampedDragAnimation.value + 0.5f) * tabWidthPx + panelOffset
                            },
                            size.height / 2f,
                        )
                    },
                )
            }
        } else null

    val baseStroke = if (isLiquid) rememberGravityRotatedStroke(iosSpecular, extraDegrees = -45f) else null
    val pillStroke = if (isLiquid) rememberGravityRotatedStroke(iosSpecular, extraDegrees = 90f) else null
    val combinedBackdrop = if (backdrop != null && tabsBackdrop != null) {
        rememberCombinedBackdrop(backdrop, tabsBackdrop)
    } else null

    Box(
        modifier = modifier.width(IntrinsicSize.Min),
        contentAlignment = Alignment.CenterStart,
    ) {
        CompositionLocalProvider(LocalDockContentColor provides c.muted) {
            Row(
                Modifier
                    .onSizeChanged { size ->
                        totalWidthPx = size.width.toFloat()
                        val contentWidthPx = totalWidthPx - with(density) { 8.dp.toPx() }
                        tabWidthPx = (contentWidthPx / tabsCount).coerceAtLeast(0f)
                    }
                    .graphicsLayer { translationX = panelOffset }
                    .dropShadow(
                        shape = pillShape,
                        shadow = Shadow(
                            radius = 12.dp,
                            color = Color.Black,
                            alpha = if (dark) 0.24f else 0.10f,
                        ),
                    )
                    .then(
                        if (backdrop != null && isLiquid) {
                            Modifier.drawBackdrop(
                                backdrop = backdrop,
                                shape = { pillShape },
                                effects = {
                                    padding = maxOf(padding, 40.dp.toPx())
                                    vibrancy()
                                    blur(4.dp.toPx(), 4.dp.toPx())
                                    lens(
                                        refractionHeight = 24.dp.toPx(),
                                        refractionAmount = 24.dp.toPx(),
                                    )
                                },
                                onDrawFront = {
                                    baseStroke?.let { drawEdgeStroke(shape = pillShape, stroke = it.value, alpha = 0.78f) }
                                },
                                layerBlock = {
                                    val width = size.width.coerceAtLeast(1f)
                                    val s = lerp(1f, 1f + 16.dp.toPx() / width, dampedDragAnimation.pressProgress)
                                    scaleX = s
                                    scaleY = s
                                },
                                onDrawSurface = { drawRect(containerColor) },
                            )
                        } else {
                            Modifier
                                .background(containerColor, pillShape)
                                .border(.6.dp, c.divider, pillShape)
                        },
                    )
                    .then(
                        if (isLiquid && interactiveHighlight != null) {
                            interactiveHighlight.modifier.then(interactiveHighlight.gestureModifier)
                        } else Modifier,
                    )
                    .then(dampedDragAnimation.modifier)
                    .height(62.dp)
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = tabsContent,
            )
        }

        if (isLiquid && tabsBackdrop != null) {
            CompositionLocalProvider(
                LocalDockTabScale provides { lerp(1f, 1.18f, dampedDragAnimation.pressProgress) },
                LocalDockContentColor provides c.primary,
            ) {
                Row(
                    Modifier
                        .clearAndSetSemantics {}
                        .alpha(0f)
                        .layerBackdrop(tabsBackdrop)
                        .graphicsLayer { translationX = panelOffset }
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { pillShape },
                            effects = {
                                vibrancy()
                                blur(4.dp.toPx(), 4.dp.toPx())
                                lens(
                                    refractionHeight = 24.dp.toPx(),
                                    refractionAmount = 24.dp.toPx(),
                                )
                            },
                            onDrawSurface = { drawRect(containerColor) },
                        )
                        .then(interactiveHighlight?.modifier ?: Modifier)
                        .height(54.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = tabsContent,
                )
            }
        }

        if (tabWidthPx > 0f) {
            val tabWidthDp = with(density) { tabWidthPx.toDp() }
            if (combinedBackdrop != null && pillStroke != null) {
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .graphicsLayer {
                            val progressOffset = dampedDragAnimation.value * tabWidthPx
                            translationX = if (isLtr) progressOffset + panelOffset else -progressOffset + panelOffset
                        }
                        .drawBackdrop(
                            backdrop = combinedBackdrop,
                            shape = { pillShape },
                            effects = {
                                val progress = dampedDragAnimation.pressProgress
                                lens(
                                    refractionHeight = 10.dp.toPx() * progress,
                                    refractionAmount = 14.dp.toPx() * progress,
                                    depthEffect = true,
                                    chromaticAberration = 0.5f,
                                )
                            },
                            onDrawFront = {
                                drawEdgeStroke(
                                    shape = pillShape,
                                    stroke = pillStroke.value,
                                    alpha = dampedDragAnimation.pressProgress,
                                )
                            },
                            layerBlock = {
                                scaleX = dampedDragAnimation.scaleX
                                scaleY = dampedDragAnimation.scaleY
                                val velocity = dampedDragAnimation.velocity / 10f
                                scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                                scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                            },
                            onDrawSurface = {
                                val progress = dampedDragAnimation.pressProgress
                                drawRect(
                                    color = if (!dark) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f),
                                    alpha = 1f - progress,
                                )
                                drawRect(Color.Black.copy(alpha = 0.03f * progress))
                            },
                        )
                        .innerShadow(shape = pillShape) {
                            InnerShadow(
                                radius = 8.dp * dampedDragAnimation.pressProgress,
                                color = Color.Black.copy(alpha = 0.15f),
                                alpha = dampedDragAnimation.pressProgress,
                            )
                        }
                        .height(54.dp)
                        .width(tabWidthDp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .graphicsLayer {
                            val progressOffset = dampedDragAnimation.value * tabWidthPx
                            translationX = if (isLtr) progressOffset + panelOffset else -progressOffset + panelOffset
                        }
                        .clip(pillShape)
                        .background(c.primary.copy(alpha = if (dark) 0.20f else 0.13f), pillShape)
                        .height(54.dp)
                        .width(tabWidthDp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    CompositionLocalProvider(LocalDockContentColor provides c.primary) {
                        Row(
                            Modifier
                                .clearAndSetSemantics {}
                                .wrapContentWidth(align = Alignment.Start, unbounded = true)
                                .requiredWidth(with(density) { (totalWidthPx - 8.dp.toPx()).toDp() })
                                .height(54.dp)
                                .graphicsLayer {
                                    val progressOffset = dampedDragAnimation.value * tabWidthPx
                                    translationX = if (isLtr) -progressOffset else progressOffset
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            content = tabsContent,
                        )
                    }
                }
            }
        }
    }
}

/** Circular iOS 26 liquid glass icon button with convex lens refraction and specular rim. */
@Composable
internal fun IosLiquidButton(
    @DrawableRes icon: Int,
    label: String,
    backdrop: Backdrop,
    dark: Boolean,
    click: () -> Unit,
) {
    val c = colors
    val feedback = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) 0.90f else 1f, spring(0.6f, 520f), label = "IosLiquidBtn")
    val stroke = rememberGravityRotatedStroke(iosSpecular, extraDegrees = -45f)
    val surfaceColor = c.card.copy(alpha = if (dark) 0.36f else 0.44f)
    Box(
        Modifier
            .size(42.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .dropShadow(
                shape = CircleShape,
                shadow = Shadow(radius = 8.dp, color = Color.Black, alpha = if (dark) 0.20f else 0.08f),
            )
            .drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    padding = maxOf(padding, 20.dp.toPx())
                    vibrancy()
                    blur(3.dp.toPx(), 3.dp.toPx())
                    lens(
                        refractionHeight = 10.dp.toPx(),
                        refractionAmount = 14.dp.toPx(),
                        depthEffect = true,
                        chromaticAberration = 0.25f,
                    )
                },
                onDrawFront = {
                    drawEdgeStroke(shape = CircleShape, stroke = stroke.value, alpha = 0.78f)
                },
                onDrawSurface = { drawRect(surfaceColor) },
            )
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                click()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, c.text.copy(.92f), 19.dp)
    }
}

/** Capsule iOS 26 liquid glass surface modifier for floating banners/pills. */
@Composable
internal fun Modifier.iosLiquidPill(
    backdrop: Backdrop,
    dark: Boolean,
    shape: Shape = CircleShape,
): Modifier {
    val stroke = rememberGravityRotatedStroke(iosSpecular, extraDegrees = -45f)
    val surfaceColor = colors.card.copy(alpha = if (dark) 0.42f else 0.50f)
    return this
        .dropShadow(
            shape = shape,
            shadow = Shadow(radius = 10.dp, color = Color.Black, alpha = if (dark) 0.22f else 0.10f),
        )
        .drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                padding = maxOf(padding, 24.dp.toPx())
                vibrancy()
                blur(4.dp.toPx(), 4.dp.toPx())
                lens(
                    refractionHeight = 14.dp.toPx(),
                    refractionAmount = 18.dp.toPx(),
                    depthEffect = true,
                    chromaticAberration = 0.20f,
                )
            },
            onDrawFront = {
                drawEdgeStroke(shape = shape, stroke = stroke.value, alpha = 0.78f)
            },
            onDrawSurface = { drawRect(surfaceColor) },
        )
}
