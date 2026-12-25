// SPDX-License-Identifier: GPL-3.0-only
// iOS 26 Liquid Glass interactive controls built on top of LiquidOptics (Apache 2.0) & Miuix Blur.

package dev.pedroz.opods

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.material.drawEdgeStroke

/**
 * iOS 26-style Liquid Glass Switch.
 * Crisp pill capsule at rest; stretches into a transparent convex-lens droplet while pressed or dragged.
 */
@Composable
internal fun IosLiquidSwitch(
    checked: Boolean,
    enabled: Boolean,
    change: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = colors
    val dark = c.surface.luminance() < .35f
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val onChange by rememberUpdatedState(change)
    val currentChecked by rememberUpdatedState(checked)

    var pressed by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }

    val targetFraction = dragFraction ?: if (checked) 1f else 0f
    val fraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = if (dragFraction != null) 1100f else 480f),
        label = "IosSwitchPos",
    )
    val pressProgress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
        label = "IosSwitchPress",
    )

    val trackBackdrop = rememberLayerBackdrop()
    val pillStroke = rememberGravityRotatedStroke(iosSpecular, extraDegrees = 90f)

    val trackWidth = 54.dp
    val trackHeight = 30.dp
    val thumbWidth = 32.dp
    val thumbHeight = 24.dp
    val inset = 3.dp
    val travelPx = with(density) { (trackWidth - thumbWidth - inset * 2).toPx() }
    val offTrack = lerp(c.card, c.text, if (dark) .16f else .14f)
    val trackColor = lerp(offTrack, c.primary, fraction.fastCoerceIn(0f, 1f))

    Box(
        modifier = modifier
            .size(trackWidth, trackHeight)
            .alpha(if (enabled) 1f else 0.45f)
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
                if (!enabled) disabled()
                else onClick {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onChange(!currentChecked)
                    true
                }
            }
            .pointerInput(enabled, isLtr, travelPx) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    // Keep the clickable row from treating an aborted switch drag as a tap.
                    val down = awaitFirstDown()
                    down.consume()
                    val startFraction = if (currentChecked) 1f else 0f
                    var dragged = false
                    var latest = startFraction
                    pressed = true
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.size > 1) break
                            val changeEvent = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (changeEvent.isConsumed) break
                            val released = changeEvent.changedToUp()
                            val dx = (changeEvent.position.x - down.position.x) * if (isLtr) 1f else -1f
                            val dy = changeEvent.position.y - down.position.y
                            if (!dragged && abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) break
                            if (!dragged && abs(dx) > viewConfiguration.touchSlop * 0.5f) {
                                dragged = true
                            }
                            if (dragged) {
                                latest = (startFraction + dx / travelPx.coerceAtLeast(1f)).fastCoerceIn(0f, 1f)
                                dragFraction = latest
                                if (!released) changeEvent.consume()
                            }
                            if (released) {
                                val next = if (dragged) latest >= 0.5f else !currentChecked
                                if (next != currentChecked) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onChange(next)
                                }
                                changeEvent.consume()
                                break
                            }
                            if (!changeEvent.pressed) break
                        }
                    } finally {
                        pressed = false
                        dragFraction = null
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Track recorded for local liquid-lens refraction under the pressed thumb.
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(trackBackdrop)
                .clip(CircleShape)
                .background(trackColor),
        )

        // Thumb: solid crisp white pill at rest; morphs into transparent refractive droplet while pressed/dragged.
        Box(
            Modifier
                .padding(horizontal = inset)
                .graphicsLayer {
                    val offsetPx = fraction.fastCoerceIn(0f, 1f) * travelPx
                    translationX = if (isLtr) offsetPx else -offsetPx
                    scaleX = lerp(1f, 1.28f, pressProgress)
                    scaleY = lerp(1f, 1.26f, pressProgress)
                }
                .dropShadow(
                    shape = CircleShape,
                    shadow = Shadow(
                        radius = lerp(4f, 8f, pressProgress).dp,
                        color = Color.Black,
                        alpha = lerp(0.18f, 0.22f, pressProgress),
                    ),
                )
                .then(
                    if (glassAvailable && pressProgress > 0.01f) {
                        Modifier
                            .drawBackdrop(
                                backdrop = trackBackdrop,
                                shape = { CircleShape },
                                effects = {
                                    vibrancy()
                                    lens(
                                        refractionHeight = 9.dp.toPx() * pressProgress,
                                        refractionAmount = 12.dp.toPx() * pressProgress,
                                        depthEffect = true,
                                        chromaticAberration = 0.45f,
                                    )
                                },
                                onDrawFront = {
                                    drawEdgeStroke(
                                        shape = CircleShape,
                                        stroke = pillStroke.value,
                                        alpha = 0.85f * pressProgress,
                                    )
                                },
                                onDrawSurface = {
                                    drawRect(Color.White.copy(alpha = lerp(1f, 0.14f, pressProgress)))
                                },
                            )
                            .innerShadow(shape = CircleShape) {
                                InnerShadow(
                                    radius = 6.dp * pressProgress,
                                    color = Color.Black.copy(alpha = 0.16f),
                                    alpha = pressProgress,
                                )
                            }
                    } else {
                        Modifier.background(Color.White, CircleShape)
                    },
                )
                .size(thumbWidth, thumbHeight),
        )
    }
}

/**
 * iOS 26-style Liquid Glass Slider.
 * Elongated capsule thumb turns into a transparent magnifying glass lens over the track during drags.
 */
@Composable
internal fun IosLiquidSlider(
    title: String,
    index: Int,
    values: List<String>,
    enabled: Boolean,
    onPreview: (Int?) -> Unit,
    onCommit: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (values.size < 2) return
    val c = colors
    val dark = c.surface.luminance() < .35f
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val lastIdx = values.lastIndex
    val onPreviewUpdated by rememberUpdatedState(onPreview)
    val onCommitUpdated by rememberUpdatedState(onCommit)
    val currentIndex by rememberUpdatedState(index.coerceIn(0, lastIdx))

    var widthPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }

    val thumbWidth = 34.dp
    val thumbHeight = 22.dp
    val thumbWidthPx = with(density) { thumbWidth.toPx() }
    val activeTrackPx = (widthPx - thumbWidthPx).coerceAtLeast(1f)

    val targetFraction = dragFraction ?: (currentIndex.toFloat() / lastIdx)
    val fraction by animateFloatAsState(
        targetValue = targetFraction.fastCoerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.82f, stiffness = if (dragging) 1200f else 520f),
        label = "IosSliderPos",
    )
    val pressProgress by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 540f),
        label = "IosSliderPress",
    )

    val trackBackdrop = rememberLayerBackdrop()
    val pillStroke = rememberGravityRotatedStroke(iosSpecular, extraDegrees = 90f)
    val offTrack = lerp(c.card, c.text, if (dark) .15f else .11f)
    val activeColor = c.primary

    fun fractionAt(x: Float): Float {
        val logicalX = if (isLtr) x else widthPx - x
        return ((logicalX - thumbWidthPx / 2f) / activeTrackPx).fastCoerceIn(0f, 1f)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .semantics {
                contentDescription = title
                progressBarRangeInfo = ProgressBarRangeInfo(currentIndex.toFloat(), 0f..lastIdx.toFloat(), (lastIdx - 1).coerceAtLeast(0))
                if (!enabled) disabled()
                else setProgress { target ->
                    val next = target.roundToInt().coerceIn(0, lastIdx)
                    if (next != currentIndex) onCommitUpdated(next)
                    true
                }
            }
            .pointerInput(enabled, values, isLtr, activeTrackPx) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var latestIndex = currentIndex
                    var active = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.singleOrNull() ?: break
                            if (change.id != down.id || change.isConsumed) break
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!active && abs(dy) > viewConfiguration.touchSlop && abs(dy) > abs(dx)) {
                                break
                            }
                            if (!active && abs(dx) > viewConfiguration.touchSlop * 0.5f && abs(dx) >= abs(dy)) {
                                active = true
                                dragging = true
                            }
                            if (active) {
                                val f = fractionAt(change.position.x)
                                dragFraction = f
                                val step = (f * lastIdx).roundToInt().coerceIn(0, lastIdx)
                                if (step != latestIndex) {
                                    latestIndex = step
                                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    onPreviewUpdated(step)
                                }
                            }
                            // Only an unconsumed up is a commit. Disposal and cancellation clear the preview.
                            if (change.changedToUp()) {
                                val target = if (active) {
                                    latestIndex
                                } else {
                                    (fractionAt(change.position.x) * lastIdx).roundToInt().coerceIn(0, lastIdx)
                                }
                                change.consume()
                                if (target != currentIndex) {
                                    if (!active) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    onCommitUpdated(target)
                                }
                                break
                            }
                            if (!change.pressed) break
                            if (active) change.consume()
                        }
                    } finally {
                        dragging = false
                        dragFraction = null
                        onPreviewUpdated(null)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Track layer sampled by the transparent refractive thumb while dragging.
        Canvas(
            Modifier
                .fillMaxSize()
                .layerBackdrop(trackBackdrop),
        ) {
            val trackH = 6.dp.toPx()
            val top = (size.height - trackH) / 2f
            val r = CornerRadius(trackH / 2f, trackH / 2f)
            val startX = thumbWidthPx / 2f
            val span = (size.width - thumbWidthPx).coerceAtLeast(1f)
            drawRoundRect(
                color = offTrack,
                topLeft = Offset(startX, top),
                size = Size(span, trackH),
                cornerRadius = r,
            )
            val filledW = span * fraction
            if (filledW > 0.5f) {
                val left = if (isLtr) startX else startX + span - filledW
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(left, top),
                    size = Size(filledW, trackH),
                    cornerRadius = r,
                )
            }
            if (values.size <= 13) {
                val dotR = 1.6.dp.toPx()
                for (i in 0..lastIdx) {
                    val t = i.toFloat() / lastIdx
                    val cx = startX + span * (if (isLtr) t else 1f - t)
                    val passed = t <= fraction + 0.01f
                    drawCircle(
                        color = if (passed) c.onPrimary.copy(alpha = 0.45f) else c.muted.copy(alpha = 0.35f),
                        radius = dotR,
                        center = Offset(cx, size.height / 2f),
                    )
                }
            }
        }

        // Liquid glass pill thumb.
        if (widthPx > 0f) {
            Box(
                Modifier
                    .graphicsLayer {
                        val pos = fraction * activeTrackPx
                        translationX = if (isLtr) pos else activeTrackPx - pos
                        scaleX = lerp(1f, 1.28f, pressProgress)
                        scaleY = lerp(1f, 1.34f, pressProgress)
                    }
                    .dropShadow(
                        shape = CircleShape,
                        shadow = Shadow(
                            radius = lerp(5f, 9f, pressProgress).dp,
                            color = Color.Black,
                            alpha = lerp(0.16f, 0.22f, pressProgress),
                        ),
                    )
                    .then(
                        if (glassAvailable && pressProgress > 0.01f) {
                            Modifier
                                .drawBackdrop(
                                    backdrop = trackBackdrop,
                                    shape = { CircleShape },
                                    effects = {
                                        vibrancy()
                                        lens(
                                            refractionHeight = 9.dp.toPx() * pressProgress,
                                            refractionAmount = 13.dp.toPx() * pressProgress,
                                            depthEffect = true,
                                            chromaticAberration = 0.45f,
                                        )
                                    },
                                    onDrawFront = {
                                        drawEdgeStroke(
                                            shape = CircleShape,
                                            stroke = pillStroke.value,
                                            alpha = 0.88f * pressProgress,
                                        )
                                    },
                                    onDrawSurface = {
                                        drawRect(Color.White.copy(alpha = lerp(1f, 0.12f, pressProgress)))
                                    },
                                )
                                .innerShadow(shape = CircleShape) {
                                    InnerShadow(
                                        radius = 6.dp * pressProgress,
                                        color = Color.Black.copy(alpha = 0.16f),
                                        alpha = pressProgress,
                                    )
                                }
                        } else {
                            Modifier
                                .background(Color.White, CircleShape)
                                .border(.5.dp, c.divider.copy(alpha = 0.7f), CircleShape)
                        },
                    )
                    .size(thumbWidth, thumbHeight),
            )
        }
    }
}

/**
 * iOS 26-style Liquid Glass Segmented Control.
 * Supports tap and scroll-safe horizontal drag; thumb morphs into a transparent convex-lens magnifier while sliding.
 */
@Composable
internal fun IosLiquidSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    enabled: Boolean = true,
    tonal: Boolean = true,
    title: String? = null,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val c = colors
    val dark = c.card.luminance() < .4f
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val haptic = LocalHapticFeedback.current
    val send by rememberUpdatedState(onSelect)
    val count = labels.size
    val selected = selectedIndex.takeIf { it in labels.indices } ?: -1

    val track = lerp(c.card, c.text, if (dark) .09f else .065f)
    val fill = when {
        !tonal -> c.primary
        dark -> lerp(c.card, Color.White, .12f)
        else -> c.card
    }
    val ink = if (!tonal) c.onPrimary else c.primary
    val surfaceTint by animateColorAsState(fill, label = "SegFill")

    var totalWidthPx by remember { mutableFloatStateOf(0f) }
    var drag by remember { mutableStateOf<Float?>(null) }

    val position by animateFloatAsState(
        targetValue = drag ?: selected.coerceAtLeast(0).toFloat(),
        animationSpec = spring(if (drag == null) 0.84f else 0.90f, if (drag == null) 280f else 620f),
        label = "IosSegPos",
    )
    val lift by animateFloatAsState(
        targetValue = if (drag != null || (selected >= 0 && abs(position - selected) > 0.25f)) 1f else 0f,
        animationSpec = spring(0.88f, 520f),
        label = "IosSegLift",
    )
    val activeBg = lerp(surfaceTint, track, lift * 0.78f)
    val activeInk = if (!tonal) lerp(ink, c.text, lift * 0.65f) else ink

    val trackBackdrop = rememberLayerBackdrop()
    val activeBackdrop = rememberLayerBackdrop()
    val combinedBackdrop = rememberCombinedBackdrop(trackBackdrop, activeBackdrop)
    val pillStroke = rememberGravityRotatedStroke(iosSpecular, extraDegrees = 90f)

    val inset = 4.dp
    val insetPx = with(density) { inset.toPx() }
    val slotWidthPx = ((totalWidthPx - insetPx * 2) / count).coerceAtLeast(0f)

    val semanticsMod = Modifier
        .selectableGroup()
        .then(if (title != null) Modifier.semantics { contentDescription = title } else Modifier)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { totalWidthPx = it.width.toFloat() }
            .then(semanticsMod)
            .pointerInput(enabled, count, selected, isLtr) {
                if (!enabled || count < 2) return@pointerInput
                awaitEachGesture {
                    val start = awaitFirstDown(requireUnconsumed = false)
                    val step = size.width.coerceAtLeast(1).toFloat() / count
                    val logicalStart = if (isLtr) start.position.x else size.width - start.position.x
                    val origin = (logicalStart / step).toInt().coerceIn(0, count - 1)
                    val grab = if (origin == selected) logicalStart - (selected + 0.5f) * step else 0f
                    if (origin == selected) drag = selected.toFloat()
                    var dragging = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                            if (change.id != start.id || change.isConsumed) break
                            val delta = change.position - start.position
                            if (!dragging && abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) >= abs(delta.x)) break
                            if (!dragging && abs(delta.x) > viewConfiguration.touchSlop) dragging = true
                            if (dragging) {
                                val edge = 10.dp.toPx() / step
                                val logicalX = if (isLtr) change.position.x else size.width - change.position.x
                                val x = ((logicalX - grab) / step - 0.5f).coerceIn(-edge, count - 1 + edge)
                                val release = change.changedToUp()
                                change.consume()
                                if (release) {
                                    val target = x.roundToInt().coerceIn(0, count - 1)
                                    if (target != selected) {
                                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        send(target)
                                    }
                                    break
                                }
                                drag = x
                            }
                            if (!change.pressed) break
                        }
                    } finally {
                        drag = null
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Layer 1: Track + unselected labels.
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .layerBackdrop(trackBackdrop)
                .background(track, CircleShape)
                .padding(inset),
        ) {
            labels.forEachIndexed { i, label ->
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val alpha by animateFloatAsState(if (pressed && selected != i) .3f else 1f, spring(1f, 220f), label = "SegPress")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 36.dp)
                        .selectable(
                            selected = selected == i,
                            interactionSource = interaction,
                            indication = null,
                            enabled = enabled,
                            role = Role.RadioButton,
                        ) {
                            if (selected != i) {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                send(i)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    kit.Label(label, Modifier.alpha(alpha), 14, c.text.copy(.78f), maxLines = 1)
                }
            }
        }

        // Layer 2: Hidden active-tinted pass (background + crisp active text) recorded for the thumb.
        Row(
            Modifier
                .matchParentSize()
                .clearAndSetSemantics {}
                .alpha(0f)
                .layerBackdrop(activeBackdrop)
                .background(activeBg, CircleShape)
                .padding(inset),
        ) {
            labels.forEach { label ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            val s = lerp(1f, 1.12f, lift)
                            scaleX = s
                            scaleY = s
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    kit.Label(label, size = 14, color = activeInk, bold = true, maxLines = 1)
                }
            }
        }

        // Layer 3: Sliding liquid glass pill thumb.
        if (slotWidthPx > 0f && (selected != -1 || drag != null)) {
            val slotWidthDp = with(density) { slotWidthPx.toDp() }
            Box(
                Modifier
                    .padding(inset)
                    .matchParentSize(),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(slotWidthDp)
                        .graphicsLayer {
                            val offsetPx = position * slotWidthPx
                            translationX = if (isLtr) offsetPx else -offsetPx
                            scaleX = lerp(1f, 1.10f, lift)
                            scaleY = lerp(1f, 1.24f, lift)
                        }
                        .dropShadow(
                            shape = CircleShape,
                            shadow = Shadow(
                                radius = lerp(if (tonal) 5f else 4f, 10f, lift).dp,
                                color = Color.Black,
                                alpha = lerp(if (dark) 0.18f else 0.08f, 0.22f, lift),
                            ),
                        )
                        .then(
                            if (glassAvailable) {
                                Modifier
                                    .drawBackdrop(
                                        backdrop = combinedBackdrop,
                                        shape = { CircleShape },
                                        effects = {
                                            if (lift > 0.01f) {
                                                vibrancy()
                                                lens(
                                                    refractionHeight = 10.dp.toPx() * lift,
                                                    refractionAmount = 14.dp.toPx() * lift,
                                                    depthEffect = true,
                                                    chromaticAberration = 0.45f,
                                                )
                                            }
                                        },
                                        onDrawFront = {
                                            drawEdgeStroke(
                                                shape = CircleShape,
                                                stroke = pillStroke.value,
                                                alpha = lerp(if (tonal) 0.55f else 0.35f, 0.92f, lift),
                                            )
                                        },
                                        onDrawSurface = {
                                            if (lift > 0.01f) {
                                                drawRect(Color.White.copy(alpha = if (dark) 0.08f * lift else 0.14f * lift))
                                            }
                                        },
                                    )
                                    .innerShadow(shape = CircleShape) {
                                        InnerShadow(
                                            radius = 7.dp * lift,
                                            color = Color.Black.copy(alpha = 0.15f),
                                            alpha = lift,
                                        )
                                    }
                            } else {
                                Modifier.background(surfaceTint, CircleShape)
                            },
                        ),
                )
            }
        }
    }
}
