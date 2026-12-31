package dev.pedroz.opods

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

private val families = listOf(5, 10, 1, 2)
private enum class NoisePicker { All, Strength }

@Composable internal fun Screen.NoiseCard(
    compactHeading: Boolean = true,
    cardWidth: Dp? = null,
    standalone: Boolean = false,
    extra: (@Composable () -> Unit)? = null,
) = key(s.deviceId) {
    val card = Modifier.deviceReadiness(s.controlReady("anc"))
    key(s.session) { NoiseCardContent(card, compactHeading, cardWidth, standalone, extra) }
}

@Composable private fun Screen.NoiseCardContent(
    card: Modifier, compactHeading: Boolean, cardWidth: Dp?, standalone: Boolean, extra: (@Composable () -> Unit)?,
) {
    val mode = s.effective("anc")
    val options = s.visibleOptions("anc")
    val group = mode?.takeIf(::isKnownNoiseMode)?.let(::noiseFamily)
    val enabled = mode != null && options.isNotEmpty() && s.canEdit("anc")
    val title = controlName("anc")
    val haptic = LocalHapticFeedback.current
    var picker by remember(enabled, mode, options) { mutableStateOf<NoisePicker?>(null) }
    var lastLevel by remember { mutableStateOf<Int?>(null) }
    var lastAdaptive by remember { mutableStateOf<Int?>(null) }
    val confirmed = s.value("anc")
    if (confirmed in ancLevels) SideEffect { lastLevel = confirmed }
    if (confirmed in adaptiveLevels) SideEffect { lastAdaptive = confirmed }

    val primary = if (mode == null) listOf(5, 1, 2) else families.filter { noiseTarget(it, options) != null }
    val strengths = ancLevels.filter(options::contains)
    val secondary = when (group) {
        5 -> strengths
        10 -> adaptiveLevels.filter(options::contains)
        2 -> transparencyModes.filter(options::contains)
        else -> emptyList()
    }.takeIf { it.size >= 2 && primary.size >= 2 }.orEmpty()
    fun commit(target: Int) {
        if (!enabled || target == mode || target !in options) return
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        write("anc", target)
    }

    val density = LocalDensity.current
    val width = if (cardWidth != null && LocalPodsLayout.current.tablet) cardWidth
        else with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val narrow = width < 380.dp || density.fontScale > 1.21f
    kit.Panel(card) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp,
            top = if (compactHeading) 16.dp else 12.dp, bottom = if (extra == null) 16.dp else 6.dp)) {
            Row(Modifier.fillMaxWidth().clickable(enabled = enabled && options.isNotEmpty(),
                onClickLabel = tr("全部模式", "All modes")) { picker = NoisePicker.All },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compactHeading) 8.dp else 16.dp)) {
                val tint = if (mode == null) colors.muted else colors.primary
                if (compactHeading) Glyph(R.drawable.ic_card_sound, tint, 19.dp)
                else Box(Modifier.size(34.dp).background(tint.copy(.1f), RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_card_sound, tint, 19.dp) }
                Column(Modifier.weight(1f)) {
                    kit.Label(if (standalone) tr("全部模式", "All modes") else title, size = 16, bold = true)
                    if (mode == null) kit.Label(if (s.online) tr("同步中", "Syncing") else tr("未连接", "Disconnected"),
                        size = 12, color = colors.muted)
                    else if (options.isEmpty()) kit.Label(
                        if (group == null) tr("暂无可用模式", "No modes available") else noiseOptionName(mode),
                        size = 12, color = colors.muted)
                }
                if ("anc" in s.busy) {
                    val updating = tr("处理中", "Updating")
                    Box(Modifier.semantics { contentDescription = updating }) {
                        Glyph(R.drawable.ic_dash_refresh, colors.primary, 16.dp)
                    }
                } else if (standalone && enabled) {
                    Glyph(R.drawable.ic_card_go, colors.muted, 16.dp)
                } else if (compactHeading && enabled && group != 5 && primary.size >= 2 && strengths.size >= 2) {
                    // Select an explicit level straight from Off or Transparency, without first sending ANC on.
                    val action = tr("选择降噪强度", "Set ANC level")
                    val iconOnly = width < 320.dp * density.fontScale
                    Row(
                        Modifier.heightIn(min = 36.dp).clip(CircleShape).clickable(role = Role.Button) { picker = NoisePicker.Strength }
                            .then(if (iconOnly) Modifier.semantics { contentDescription = action } else Modifier)
                            .padding(horizontal = if (iconOnly) 12.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Glyph(R.drawable.ic_dash_sliders, colors.primary, 16.dp)
                        if (!iconOnly) kit.Label(action, size = 13, color = colors.primary, bold = true)
                    }
                }
            }
            if (primary.size >= 2) {
                Spacer(Modifier.height(12.dp))
                NoiseSegments(tr("降噪档位", "Noise level"), primary,
                    primary.map { if (it == 2 && (10 in primary || narrow)) tr("通透", "Ambient") else noiseName(it) },
                    group, enabled, tonal = false) { family ->
                    noiseTarget(family, options, if (family == 10) lastAdaptive else lastLevel)?.let(::commit)
                }
                AnimatedContent(targetState = secondary, contentAlignment = Alignment.TopCenter,
                    transitionSpec = {
                        (fadeIn(tween(180, easing = EaseOutCubic)) togetherWith
                            fadeOut(tween(180, easing = EaseInCubic))).using(
                            SizeTransform(clip = false) { _, _ -> tween(200, easing = EaseOutCubic) })
                    }, label = "Noise detail") { modes ->
                    if (modes.isEmpty()) Spacer(Modifier.fillMaxWidth())
                    else Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        val label = when (noiseFamily(modes.first())) {
                            2 -> tr("通透模式", "Transparency mode")
                            10 -> tr("自适应降噪范围", "Adaptive ANC range")
                            else -> tr("降噪强度", "ANC level")
                        }
                        kit.Label(label, Modifier.padding(start = 4.dp, bottom = 10.dp), 12, colors.muted, true)
                        NoiseSegments(label, modes, modes.map {
                            when {
                                it == 2 -> tr("标准", "Standard")
                                it == 8 && narrow && modes.size >= 4 -> tr("中度", "Med")
                                else -> noiseName(it)
                            }
                        }, mode, enabled && modes == secondary, tonal = true, ::commit)
                    }
                }
            }
            if (primary.size < 2 && options.isNotEmpty()) FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { option ->
                    val active = option == mode
                    val label = noiseOptionName(option)
                    kit.Label(label, Modifier.background(if (active) colors.primary.copy(.16f) else colors.surface, CircleShape)
                        .selectable(active, enabled, Role.RadioButton) { commit(option) }
                        .padding(horizontal = 12.dp, vertical = 8.dp), 14, if (active) colors.primary else colors.text, active)
                }
            }
        }
        extra?.invoke()
    }
    if (picker != null && enabled) {
        val strengthOnly = picker == NoisePicker.Strength
        val pickerTitle = if (strengthOnly) tr("降噪强度", "ANC level") else title
        kit.Dialog(pickerTitle, null, { picker = null }) {
            Column(Modifier.selectableGroup()) {
                (if (strengthOnly) strengths else options).forEach { option ->
                    kit.Radio(noiseOptionName(option), selected = mode == option) {
                        picker = null
                        if (mode != option) write("anc", option)
                    }
                }
            }
        }
    }
}

@Composable private fun NoiseSegments(
    title: String, modes: List<Int>, labels: List<String>, value: Int?, enabled: Boolean, tonal: Boolean,
    commit: (Int) -> Unit,
) {
    val selected = value?.let(modes::indexOf) ?: -1
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val liquid = LocalGlassMode.current == GlassMode.Ultra && glassAvailable
        val size = if (liquid) 14 else 15
        val fits = segmentsFit(labels, maxWidth, 8.dp, size)
        if (fits || !liquid && segmentsFit(labels, maxWidth, 8.dp, 13)) {
            NoiseTrack(title, modes, labels, selected, enabled, tonal, if (fits) size else 13, commit)
        } else {
            FlowRow(
                Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = title },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                maxItemsInEachRow = if (labels.size == 4) 2 else labels.size,
            ) {
                labels.forEachIndexed { i, label ->
                    val active = i == selected
                    val fill = if (!active) colors.surface else if (tonal) colors.primarySoft else colors.primary
                    val ink = if (!active) colors.text else if (tonal) colors.primary else colors.onPrimary
                    Box(
                        Modifier.weight(1f).clip(CircleShape).background(fill)
                            .selectable(active, enabled, Role.RadioButton) { if (!active) commit(modes[i]) }
                            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        kit.Label(label, size = 14, color = ink, bold = active)
                    }
                }
            }
        }
    }
}

@Composable private fun NoiseTrack(
    title: String, modes: List<Int>, labels: List<String>, selected: Int, enabled: Boolean, tonal: Boolean,
    labelSize: Int, commit: (Int) -> Unit,
) {
    if (kit === PrismKit) {
        val pairs = remember(modes, labels) { modes.indices.map { i -> i to labels[i] } }
        com.prismui.SegmentedControl(
            segments = pairs,
            value = selected,
            onChanged = { idx -> if (enabled && idx in modes.indices && idx != selected) commit(modes[idx]) },
            tonal = tonal,
            enabled = enabled,
            semanticLabel = title,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    if (LocalGlassMode.current == GlassMode.Ultra && glassAvailable) {
        IosLiquidSegmentedControl(
            labels = labels,
            selectedIndex = selected,
            enabled = enabled,
            tonal = tonal,
            title = title,
        ) { commit(modes[it]) }
        return
    }
    val c = colors
    val dark = c.card.luminance() < .4f
    val track = lerp(c.card, c.text, if (dark) .085f else .065f)
    val fill = if (tonal) c.primarySoft else c.primary
    val ink = if (tonal) c.primary else c.onPrimary
    var drag by remember { mutableStateOf<Float?>(null) }
    val send by rememberUpdatedState(commit)
    val position by animateFloatAsState(drag ?: selected.coerceAtLeast(0).toFloat(),
        spring(if (drag == null) .85f else .88f, if (drag == null) 240f else 500f), label = "Noise thumb")
    val lift by animateFloatAsState(if (drag != null || selected >= 0 && abs(position - selected) > .35f) 1f else 0f,
        spring(.98f, 600f), label = "Noise lift")
    val thumb = remember { Path() }
    Box(Modifier.fillMaxWidth().background(track, CircleShape).padding(4.dp)
        .selectableGroup().semantics { contentDescription = title }
        .pointerInput(enabled, modes, selected) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val start = awaitFirstDown(requireUnconsumed = false)
                val step = size.width.coerceAtLeast(1).toFloat() / modes.size
                val origin = (start.position.x / step).toInt().coerceIn(modes.indices)
                val grab = if (origin == selected) start.position.x - (selected + .5f) * step else 0f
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
                            val edge = 12.dp.toPx() / step
                            val x = ((change.position.x - grab) / step - .5f).coerceIn(-edge, modes.lastIndex + edge)
                            val release = change.changedToUp()
                            change.consume()
                            if (release) {
                                val target = x.roundToInt().coerceIn(modes.indices)
                                if (target != selected) send(modes[target])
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
        }) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            labels.forEachIndexed { i, label ->
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val alpha by animateFloatAsState(if (pressed && selected != i) .2f else 1f, spring(1f, 169f), label = "Noise press")
                Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 36.dp)
                    .selectable(selected == i, interactionSource = interaction, indication = null,
                        enabled = enabled, role = Role.RadioButton) { if (selected != i) send(modes[i]) },
                    contentAlignment = Alignment.Center) { kit.Label(label, Modifier.alpha(alpha), labelSize, c.text.copy(.8f), maxLines = 1) }
            }
        }
        // Keep text contrast correct even while the thumb is between two labels.
        Row(Modifier.matchParentSize().clearAndSetSemantics { }.drawWithContent {
            if (selected != -1 || drag != null) {
                val width = size.width / modes.size
                val x = (position + .5f) * width
                val rx = width / 2 + 12.dp.toPx() * lift
                val ry = size.height / 2 + 8.dp.toPx() * lift
                val y = size.height / 2
                thumb.reset()
                thumb.addRoundRect(RoundRect(x - rx, y - ry, x + rx, y + ry, CornerRadius(ry)))
                drawPath(thumb, fill)
                clipPath(thumb) { this@drawWithContent.drawContent() }
            }
        }) {
            labels.forEach { label ->
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    kit.Label(label, size = labelSize, color = ink, bold = true, maxLines = 1)
                }
            }
        }
    }
}
