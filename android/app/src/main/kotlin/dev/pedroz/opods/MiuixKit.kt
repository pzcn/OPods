package dev.pedroz.opods

import android.os.Build
import android.view.MotionEvent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.GlassStyles
import top.yukonga.miuix.kmp.preference.*
import top.yukonga.miuix.kmp.theme.*
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.window.WindowDialog

internal val glassAvailable get() = Build.VERSION.SDK_INT >= 33
internal val LocalGlassMode = staticCompositionLocalOf { GlassMode.Ultra }
internal val LocalGlassBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalPageBackdrop = staticCompositionLocalOf<Backdrop?> { null }
private val LocalPageBarState = staticCompositionLocalOf<TopAppBarState?> { null }

private class MiuixBarState(private val bar: TopAppBarState) : PageBarState {
    override fun snapshot() = MiuixBarState(TopAppBarState(bar.heightOffsetLimit, bar.heightOffset, bar.contentOffset))

    @Composable override fun Provide(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalPageBarState provides bar, content = content)
    }
}

internal val bionicGlassStyle get() = GlassStyles.BionicMediumThin

internal object MiuixKit : PodsKit {
    override val supportsGlass get() = glassAvailable
    private val LocalPureBlack = staticCompositionLocalOf { false }

    @Composable override fun Theme(appearance: Appearance, content: @Composable () -> Unit) {
        val controller = remember(appearance) {
            ThemeController(
                colorSchemeMode = if (appearance.dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
                keyColor = appearance.seed,
                paletteStyle = when (appearance.style) {
                    "vivid" -> ThemePaletteStyle.Vibrant
                    "tinted" -> ThemePaletteStyle.Expressive
                    "monochrome" -> ThemePaletteStyle.Neutral
                    else -> ThemePaletteStyle.TonalSpot
                }
            )
        }
        val scheme = controller.currentColors()
        val dark = appearance.dark
        val defaultPalette = appearance.seed == Color(DEFAULT_SEED_COLOR) && (appearance.style.isEmpty() || appearance.style == "vivid")
        val accent = when {
            !defaultPalette -> scheme.primary
            dark -> Color(0xFF3898FF)
            else -> Color(DEFAULT_SEED_COLOR)
        }
        val background = when {
            dark && appearance.black -> Color.Black
            defaultPalette -> if (dark) Color(0xFF0D1117) else Color(0xFFF3F6FA)
            dark -> lerp(Color(0xFF0F1114), accent, .035f)
            else -> lerp(Color(0xFFF5F6F8), accent, .028f)
        }
        val panel = when {
            dark && appearance.black -> Color(0xFF141619)
            dark -> lerp(Color(0xFF1A1D21), accent, .03f)
            else -> Color.White
        }
        val panelHigh = when {
            dark -> lerp(panel, Color.White, .06f)
            else -> lerp(background, accent, .04f)
        }
        val onAccent = if (accent.luminance() > .42f) Color(0xFF061524) else Color.White

        val effectiveGlass = if (glassAvailable) appearance.glass else GlassMode.Off
        CompositionLocalProvider(
            LocalKit provides this,
            LocalPureBlack provides (dark && appearance.black),
            LocalGlassMode provides effectiveGlass,
        ) {
            MiuixTheme(
                colors = scheme.copy(
                    background = background,
                    surface = background,
                    surfaceContainer = panel,
                    surfaceContainerHigh = panelHigh,
                    primary = accent,
                    onPrimary = onAccent,
                ),
                content = content,
            )
        }
    }

    @Composable override fun palette(): Palette {
        val s = MiuixTheme.colorScheme
        val dark = s.surface.luminance() < .35f
        val soft = lerp(s.surfaceContainer, s.primary, if (dark) .22f else .12f)
        return Palette(
            surface = s.surface,
            card = s.surfaceContainer,
            cardHigh = s.surfaceContainerHigh,
            primary = s.primary,
            primarySoft = soft,
            onPrimary = s.onPrimary,
            text = s.onSurface,
            muted = s.onSurfaceVariantSummary,
            divider = s.dividerLine,
            error = if (s.surface.luminance() < .4f) Color(0xFFFF8585) else Color(0xFFC22D37),
        )
    }

    @Composable override fun Shell(
        tabs: List<Tab>,
        selected: Int,
        floating: Boolean,
        select: (Int) -> Unit,
        bannerText: String?,
        dockVisible: Boolean,
        dockPeekProgress: DockPeek?,
        body: @Composable (PaddingValues) -> Unit,
    ) {
        val rail = LocalPodsLayout.current.rail
        val glassMode = LocalGlassMode.current
        val glassOn = glassMode != GlassMode.Off && glassAvailable
        val dark = colors.surface.luminance() < .35f
        val backdrop = if (glassOn) rememberLayerBackdrop(backgroundColor = colors.surface) else null
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            Box(Modifier.fillMaxSize()) {
                Scaffold(
                    bottomBar = {
                        if (!rail && tabs.isNotEmpty()) AnimatedDock(dockVisible, dockPeekProgress, floating, 10.dp, selected, select) { selectTab ->
                            if (floating) {
                                when {
                                    glassMode == GlassMode.Standard && backdrop != null -> {
                                        GlassNavigationBar(
                                            items = tabs.map { GlassNavigationItem(icon = it.icon, label = it.title, contentDescription = it.title) },
                                            selectedIndex = selected,
                                            onSelect = selectTab,
                                            backdrop = backdrop,
                                            // AnimatedDock owns navigation bar insets and the floating margin.
                                            defaultWindowInsetsPadding = false,
                                            modifier = Modifier.windowInsetsPadding(
                                                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
                                            ).widthIn(max = 320.dp),
                                            style = bionicGlassStyle,
                                            material = null,
                                            selectedColor = colors.primary,
                                            unselectedColor = colors.muted,
                                        )
                                    }
                                    else -> {
                                        IosLiquidGlassDock(
                                            tabs = tabs,
                                            selected = selected,
                                            select = selectTab,
                                            backdrop = if (glassMode == GlassMode.Ultra) backdrop else null,
                                            dark = dark,
                                            modifier = Modifier.widthIn(max = 320.dp),
                                        )
                                    }
                                }
                            } else {
                                NavigationBar {
                                    tabs.forEachIndexed { i, t ->
                                        NavigationBarItem(i == selected, { selectTab(i) }, t.icon, t.title)
                                    }
                                }
                            }
                        }
                    },
                ) { padding ->
                    val mod = if (backdrop != null) Modifier.fillMaxSize().layerBackdrop(backdrop) else Modifier.fillMaxSize()
                    Box(mod) {
                        body(padding)
                    }
                }
                if (rail && tabs.isNotEmpty()) {
                    TabletNavigationRail(tabs, selected, floating, select, dockVisible, dockPeekProgress)
                }
                GlassFloatingBanner(bannerText, backdrop, glassMode, dark, Modifier.align(Alignment.TopCenter))
            }
        }
    }

    @Composable private fun GlassFloatingBanner(
        text: String?,
        backdrop: Backdrop?,
        glassMode: GlassMode,
        dark: Boolean,
        modifier: Modifier = Modifier,
    ) {
        AnimatedBanner(text, modifier) { message ->
            val pillMod = when {
                backdrop != null && glassMode == GlassMode.Ultra ->
                    Modifier.iosLiquidPill(backdrop, dark, CircleShape)
                backdrop != null ->
                    Modifier.glassPanel(backdrop = backdrop, shape = GlassShape(24.dp), style = bionicGlassStyle)
                else ->
                    Modifier.shadow(10.dp, CircleShape).background(colors.card, CircleShape).border(.6.dp, colors.divider, CircleShape)
            }
            Row(
                pillMod.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(7.dp).background(colors.primary, CircleShape))
                Label(message, size = 13, color = colors.text, bold = true, maxLines = 2)
            }
        }
    }

    @Composable override fun rememberPageBarState(): PageBarState {
        val bar = rememberTopAppBarState()
        return remember(bar) { MiuixBarState(bar) }
    }

    @Composable override fun PageFrame(
        title: String,
        headerStyle: HeaderStyle,
        back: (() -> Unit)?,
        actions: @Composable RowScope.() -> Unit,
        compactTitleAlpha: (() -> Float)?,
        compactBarColor: Color?,
        overScroll: Boolean,
        body: @Composable (PaddingValues, Modifier) -> Unit,
    ) {
        if (headerStyle == HeaderStyle.None) {
            body(PaddingValues(0.dp), Modifier)
            return
        }
        val barState = LocalPageBarState.current ?: rememberTopAppBarState()
        val scrollBehavior = MiuixScrollBehavior(state = barState, canScroll = { compactTitleAlpha == null })
        val scrollModifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
        // The dashboard already paints the surface and the glow across the fold.
        val pageSurface = if (LocalDashboardDetail.current) Color.Transparent else colors.surface
        val pageBackdrop = if (LocalGlassMode.current != GlassMode.Off && glassAvailable) {
            rememberLayerBackdrop(backgroundColor = pageSurface)
        } else null
        val navIcon: @Composable () -> Unit = {
            if (back != null) {
                Box(Modifier.padding(start = 8.dp)) {
                    if (pageBackdrop != null) {
                        HeaderIcon(R.drawable.ic_sub_back, tr("返回", "Back"), pageBackdrop, click = back)
                    } else {
                        DetailAction(R.drawable.ic_sub_back, tr("返回", "Back"), back)
                    }
                }
            }
        }
        Scaffold(
            containerColor = pageSurface,
            topBar = {
                if (pageBackdrop != null) {
                    CompositionLocalProvider(LocalPageBackdrop provides pageBackdrop) {
                        GlassTopAppBar(
                            title = title,
                            expandable = headerStyle == HeaderStyle.Large,
                            titleAlpha = compactTitleAlpha ?: { 1f },
                            progressiveBlur = true,
                            backdrop = pageBackdrop,
                            scrollBehavior = scrollBehavior,
                            style = bionicGlassStyle,
                            navigationIcon = navIcon,
                            actions = actions,
                        )
                    }
                } else {
                    when (headerStyle) {
                        HeaderStyle.Large -> TopAppBar(
                            title = title,
                            color = MiuixTheme.colorScheme.surface,
                            navigationIcon = navIcon,
                            actions = actions,
                            scrollBehavior = scrollBehavior,
                        )
                        HeaderStyle.Compact -> {
                            val alpha = compactTitleAlpha?.invoke() ?: 1f
                            SmallTopAppBar(
                                title = title,
                                color = (compactBarColor ?: MiuixTheme.colorScheme.surface).copy(alpha = alpha),
                                titleColor = MiuixTheme.colorScheme.onSurface.copy(alpha = alpha),
                                navigationIcon = navIcon,
                                actions = actions,
                                scrollBehavior = scrollBehavior,
                            )
                        }
                        HeaderStyle.None -> Unit
                    }
                }
            },
        ) { topPadding ->
            val mod = if (pageBackdrop != null) Modifier.fillMaxSize().layerBackdrop(pageBackdrop) else Modifier.fillMaxSize()
            Box(mod) {
                body(topPadding, if (overScroll) scrollModifier.overScrollVertical() else scrollModifier)
            }
        }
    }

    @Composable override fun Refresh(enabled: Boolean, refreshing: Boolean, topPadding: Dp,
        refresh: () -> Unit, content: @Composable () -> Unit) {
        DashboardPull(enabled, refreshing, refresh, content) { offset, fraction ->
            val dark = colors.surface.luminance() < .35f
            val spin = if (refreshing && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                rememberInfiniteTransition(label = "RefreshSpin").animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
                    label = "RefreshAngle",
                )
            } else null
            val accent = colors.primary
            val track = colors.divider
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topPadding + 6.dp)
                    .graphicsLayer {
                        translationY = offset * 0.58f - 18.dp.toPx() * (1f - fraction)
                        alpha = fraction.coerceIn(0f, 1f)
                        val s = 0.72f + 0.28f * fraction
                        scaleX = s
                        scaleY = s
                    }
                    .size(38.dp)
                    .semantics {
                        contentDescription = if (refreshing) tr("正在刷新", "Refreshing")
                            else tr("下拉刷新", "Pull to refresh")
                    }
                    .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(if (dark) .28f else .12f))
                    .background(colors.card.copy(alpha = if (dark) .92f else .97f), CircleShape)
                    .border(.6.dp, Color.White.copy(alpha = if (dark) .14f else .75f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(18.dp).graphicsLayer { rotationZ = spin?.value ?: (fraction * 220f) }) {
                    val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(track.copy(alpha = 0.35f), style = stroke)
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = if (refreshing) 260f else (fraction * 280f).coerceAtLeast(24f),
                        useCenter = false,
                        style = stroke,
                    )
                }
            }
        }
    }

    override val panelRadius = 20.dp

    @Composable override fun Panel(modifier: Modifier, shape: RoundedCornerShape?, content: @Composable ColumnScope.() -> Unit) {
        val borderMod = if (LocalPureBlack.current) {
            Modifier.border(.6.dp, colors.text.copy(.10f), shape ?: RoundedCornerShape(panelRadius))
        } else Modifier
        Card(
            modifier = modifier.fillMaxWidth().then(borderMod).then(if (shape == null) Modifier else Modifier.clip(shape)),
            cornerRadius = if (shape == null) panelRadius else 0.dp,
            content = content,
        )
    }

    @Composable override fun SectionTitle(title: String) {
        SmallTitle(
            text = title,
            insideMargin = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 4.dp),
        )
    }

    @Composable override fun Divider(inset: Int) {
        HorizontalDivider(
            modifier = Modifier.padding(start = inset.dp, end = 16.dp),
            thickness = .6.dp,
            color = colors.divider,
        )
    }

    @Composable override fun Label(
        text: String,
        modifier: Modifier,
        size: Int,
        color: Color,
        bold: Boolean,
        maxLines: Int,
    ) {
        Text(
            text = text,
            modifier = modifier,
            color = color,
            fontSize = size.sp,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            lineHeight = (size * 1.35f).sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        )
    }

    private val rowInsets = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

    private fun leadingIcon(icon: Int?, enabled: Boolean = true): (@Composable () -> Unit)? {
        if (icon == null) return null
        return { DetailIcon(icon, Modifier.padding(end = 6.dp).alpha(if (enabled) 1f else 0.38f)) }
    }

    @Composable override fun Info(title: String, summary: String?, value: String?, icon: Int?, locked: Boolean, enabled: Boolean) {
        BasicComponent(
            title = title,
            summary = summary,
            startAction = leadingIcon(icon, enabled),
            insideMargin = rowInsets,
            enabled = enabled,
            endActions = {
                if (value != null) {
                    Text(
                        text = value,
                        modifier = Modifier.weight(1f, fill = false).alpha(if (enabled) 1f else 0.5f),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (locked) {
                    Spacer(Modifier.width(8.dp))
                    Glyph(R.drawable.ic_detail_lock, MiuixTheme.colorScheme.onSurfaceVariantActions, 16.dp)
                }
            },
        )
    }

    @Composable override fun Link(title: String, summary: String?, enabled: Boolean, icon: Int?, click: () -> Unit) {
        ArrowPreference(
            title = title,
            summary = summary,
            startAction = leadingIcon(icon, enabled),
            insideMargin = rowInsets,
            enabled = enabled,
            onClick = if (enabled) click else null,
        )
    }

    @Composable override fun CommandRow(title: String, summary: String?, enabled: Boolean, icon: Int?,
        destructive: Boolean, click: () -> Unit) {
        BasicComponent(
            title = title,
            titleColor = BasicComponentDefaults.titleColor(if (destructive) colors.error else colors.primary),
            summary = summary,
            startAction = leadingIcon(icon, enabled),
            insideMargin = rowInsets,
            role = Role.Button,
            enabled = enabled,
            onClick = if (enabled) click else null,
        )
    }

    @Composable override fun CheckMark(checked: Boolean, enabled: Boolean) {
        Checkbox(state = ToggleableState(checked), onClick = null, enabled = enabled)
    }

    @Composable override fun Thumb(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
        if (LocalGlassMode.current == GlassMode.Ultra && glassAvailable) {
            IosLiquidSwitch(checked = checked, enabled = enabled, change = change)
        } else {
            Switch(checked = checked, enabled = enabled, onCheckedChange = { if (enabled) change(it) })
        }
    }

    @Composable override fun ToggleRow(title: String, checked: Boolean, summary: String?, enabled: Boolean, icon: Int?, change: (Boolean) -> Unit) {
        if (LocalGlassMode.current == GlassMode.Ultra && glassAvailable) {
            BasicComponent(
                title = title,
                summary = summary,
                startAction = leadingIcon(icon, enabled),
                insideMargin = rowInsets,
                enabled = enabled,
                onClick = if (enabled) ({ change(!checked) }) else null,
                endActions = {
                    IosLiquidSwitch(checked = checked, enabled = enabled, change = change)
                },
            )
        } else {
            SwitchPreference(
                checked = checked,
                startAction = leadingIcon(icon, enabled),
                insideMargin = rowInsets,
                onCheckedChange = { if (enabled) change(it) },
                title = title,
                summary = summary,
                enabled = enabled,
            )
        }
    }

    @Composable override fun CheckRow(title: String, checked: Boolean, summary: String?, enabled: Boolean, icon: Int?, change: (Boolean) -> Unit) {
        CheckboxPreference(
            title = title,
            checked = checked,
            onCheckedChange = { if (enabled) change(it) },
            summary = summary,
            startAction = leadingIcon(icon, enabled),
            checkboxLocation = CheckboxLocation.End,
            insideMargin = rowInsets,
            enabled = enabled,
        )
    }

    @Composable override fun RadioRow(title: String, selected: Boolean, summary: String?, enabled: Boolean, icon: Int?, click: () -> Unit) {
        RadioButtonPreference(
            title = title,
            selected = selected,
            onClick = { if (enabled) click() },
            summary = summary,
            startAction = leadingIcon(icon, enabled),
            radioButtonLocation = RadioButtonLocation.End,
            insideMargin = rowInsets,
            enabled = enabled,
        )
    }

    @Composable override fun ChoiceRow(title: String, items: List<String>, index: Int, enabled: Boolean, icon: Int?,
        style: ChoiceStyle, descriptions: List<String>, select: (Int) -> Unit) {
        if (items.isEmpty()) return Info(title, value = "—", icon = icon)
        if (style == ChoiceStyle.Inline && index in items.indices) {
            // Some translated labels or accessibility font sizes do not fit equal-width segments.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (!segmentsFit(items, maxWidth - 32.dp, 16.dp)) {
                    ChoiceRow(title, items, index, enabled, icon, ChoiceStyle.Menu, descriptions, select)
                } else {
                    BasicComponent(
                        title = title, insideMargin = rowInsets, startAction = leadingIcon(icon, enabled), enabled = enabled,
                        bottomAction = {
                            val modifier = Modifier.padding(top = 10.dp)
                            Segments(items, index, if (enabled) modifier else modifier.clearAndSetSemantics { disabled() }) {
                                if (enabled && it != index && it in items.indices) select(it)
                            }
                        },
                    )
                }
            }
            return
        }
        val backdrop = LocalGlassBackdrop.current
        val choose: (Int) -> Unit = { if (enabled && it in items.indices) select(it) }
        val list = style == ChoiceStyle.List || descriptions.isNotEmpty() || index !in items.indices
        when {
            // WindowSpinnerPreference owns its dialog and cannot move it off a hinge.
            list && LocalWindowPodsLayout.current.separating -> {
                var open by remember { mutableStateOf(false) }
                Link(title, items.getOrNull(index), enabled, icon) { open = true }
                if (open) Dialog(title, null, { open = false }, actions = {
                    Action(tr("取消", "Cancel"), Modifier.fillMaxWidth()) { open = false }
                }) {
                    items.forEachIndexed { i, text ->
                        RadioRow(text, i == index, descriptions.getOrNull(i), enabled, null) {
                            open = false
                            choose(i)
                        }
                    }
                }
            }
            // A dialog gives long names and secondary descriptions their own lines.
            // A missing selection stays unselected instead of silently choosing row zero.
            list -> {
                val rows = remember(items, descriptions) {
                    items.mapIndexed { i, text -> DropdownItem(text, summary = descriptions.getOrNull(i)) }
                }
                WindowSpinnerPreference(
                    items = rows, selectedIndex = index, title = title,
                    dialogButtonString = tr("取消", "Cancel"), enabled = enabled,
                    startAction = leadingIcon(icon, enabled), insideMargin = rowInsets,
                    onSelectedIndexChange = choose,
                )
            }
            backdrop != null -> GlassDropdownPreference(
                items = items, selectedIndex = index, title = title, backdrop = backdrop,
                sizing = style.menuMaxHeight?.let { GlassPopupSizing(maxHeight = it) } ?: GlassPopupSizing(),
                enabled = enabled, startAction = leadingIcon(icon, enabled), insideMargin = rowInsets,
                onSelectedIndexChange = choose,
            )
            else -> WindowDropdownPreference(
                items = items, selectedIndex = index, title = title, enabled = enabled,
                maxHeight = style.menuMaxHeight,
                startAction = leadingIcon(icon, enabled), insideMargin = rowInsets, onSelectedIndexChange = choose,
            )
        }
    }

    @Composable override fun Segments(labels: List<String>, selected: Int, modifier: Modifier, select: (Int) -> Unit) {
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
                top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow(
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

    @Composable override fun Progress(progress: Float?, modifier: Modifier) {
        if (progress == null) LinearProgressIndicator(modifier = modifier)
        else LinearProgressIndicator(progress = progress, modifier = modifier)
    }

    @Composable override fun NumberWheel(value: Int, range: IntRange, label: (Int) -> String, change: (Int) -> Unit) {
        NumberPicker(value = value, onValueChange = change, range = range, label = label,
            modifier = Modifier.fillMaxWidth(), visibleItemCount = 5, wrapAround = false)
    }

    @Composable override fun Action(title: String, modifier: Modifier, enabled: Boolean, primary: Boolean, click: () -> Unit) {
        TextButton(
            text = title,
            onClick = click,
            modifier = modifier,
            enabled = enabled,
            minWidth = 48.dp,
            minHeight = 48.dp,
            textStyle = MiuixTheme.textStyles.button.copy(textAlign = TextAlign.Center),
            insideMargin = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
            colors = if (primary) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
        )
    }

    @Suppress("DEPRECATION")
    @Composable override fun Input(title: String, value: String, change: (String) -> Unit) {
        TextField(value = value, onValueChange = change, label = title, singleLine = true, modifier = Modifier.fillMaxWidth())
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable override fun Range(title: String, index: Int, values: List<String>, enabled: Boolean, commit: (Int) -> Unit) {
        if (values.size < 2) return Info(title, null, values.firstOrNull() ?: "—")
        var draft by remember(values, enabled) { mutableStateOf<Int?>(null) }
        val shown = (draft ?: index).coerceIn(values.indices)
        if (LocalGlassMode.current == GlassMode.Ultra && glassAvailable) {
            Column(Modifier.padding(rowInsets)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label(title, Modifier.weight(1f), 15, colors.text, bold = true)
                    Label(values[shown], size = 14, color = colors.primary, bold = true)
                }
                IosLiquidSlider(title = title, index = index, values = values, enabled = enabled,
                    onPreview = { draft = it }, onCommit = commit, modifier = Modifier.padding(top = 8.dp))
            }
            return
        }
        val gesture = remember(values, enabled) { SliderCommit() }
        val haptics = LocalHapticFeedback.current
        SliderPreference(
            title = title, valueText = values[shown], value = shown.toFloat(), enabled = enabled,
            valueRange = 0f..values.lastIndex.toFloat(), steps = values.size - 2,
            showKeyPoints = values.size in 3..11, insideMargin = rowInsets,
            hapticEffect = SliderDefaults.SliderHapticEffect.None,
            onValueChange = {
                val next = it.roundToInt().coerceIn(values.indices)
                if (enabled) haptics.slider(draft ?: shown, next, values.lastIndex)
                draft = next
            },
            modifier = Modifier.semantics { contentDescription = title }.motionEventSpy { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> gesture.down()
                    MotionEvent.ACTION_UP -> gesture.up()
                    MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                        gesture.cancel()
                        draft = null
                    }
                }
            },
            onValueChangeFinished = {
                val next = draft
                draft = null
                if (gesture.accept() && enabled && next != null && next != index) commit(next)
            },
        )
    }

    @Composable override fun Confirmation(
        title: String, message: String, dismiss: () -> Unit, destructiveLabel: String?, confirm: () -> Unit,
    ) {
        Dialog(title, message, dismiss, actions = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action(tr("取消", "Cancel"), Modifier.weight(1f), click = dismiss)
                if (destructiveLabel == null) {
                    Action(tr("确认", "Confirm"), Modifier.weight(1f), primary = true, click = confirm)
                } else {
                    TextButton(
                        text = destructiveLabel,
                        onClick = confirm,
                        modifier = Modifier.weight(1f),
                        minHeight = 48.dp,
                        colors = ButtonDefaults.textButtonColors(color = colors.error.copy(.12f), textColor = colors.error),
                        textStyle = MiuixTheme.textStyles.button.copy(textAlign = TextAlign.Center),
                        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 11.dp),
                    )
                }
            }
        }) {}
    }

    @Composable private fun WindowTitle(title: String) {
        if (title.isNotBlank()) Text(
            title, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            fontSize = MiuixTheme.textStyles.title4.fontSize, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, color = MiuixTheme.colorScheme.onSurface,
        )
    }

    @Composable override fun Dialog(
        title: String, message: String?, dismiss: () -> Unit,
        actions: (@Composable () -> Unit)?, content: @Composable () -> Unit,
    ) {
        val backdrop = LocalGlassBackdrop.current
        val body = windowContent {
            Box(Modifier.dialogSafeArea()) {
                DialogBody(actions, heading = { if (backdrop == null) WindowTitle(title) }) {
                    if (!message.isNullOrBlank()) Text(
                        message, modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center, color = MiuixTheme.colorScheme.onSurfaceSecondary,
                        fontSize = MiuixTheme.textStyles.body1.fontSize,
                    )
                    content()
                }
            }
        }
        val glassMode = LocalGlassMode.current
        val centered = true.takeIf { LocalWindowPodsLayout.current.tablet }
        val pane = Modifier.dialogPane()
        if (backdrop != null && glassMode == GlassMode.Ultra) {
            val stroke = rememberGravityRotatedStroke(iosSpecular, extraDegrees = -45f)
            GlassDialog(
                show = true,
                modifier = pane,
                largeScreen = centered,
                backdrop = backdrop,
                title = title,
                stroke = stroke.value,
                onDismissRequest = dismiss,
                content = body,
            )
        } else if (backdrop != null) {
            GlassDialog(
                show = true,
                modifier = pane,
                largeScreen = centered,
                backdrop = backdrop,
                title = title,
                onDismissRequest = dismiss,
                content = body,
            )
        } else {
            WindowDialog(show = true, modifier = pane, largeScreen = centered, onDismissRequest = dismiss, content = body)
        }
    }
}

/** Miuix invokes the finish handler for cancelled drags too. Accessibility actions have no pointer. */
internal class SliderCommit {
    private var down = false
    private var cancelled = false
    fun down() { down = true; cancelled = false }
    fun up() { down = false }
    fun cancel() { cancelled = true; down = false }
    fun accept(): Boolean {
        val allow = !down && !cancelled
        cancelled = false
        return allow
    }
}
