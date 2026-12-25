package dev.pedroz.opods

import android.os.Build
import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalOverscrollFactory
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.GlassStyles
import top.yukonga.miuix.kmp.preference.*
import top.yukonga.miuix.kmp.window.WindowBottomSheet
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
    private val LocalFont = staticCompositionLocalOf<FontFamily?> { null }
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
        val font = remember(appearance.font) {
            appearance.font.takeIf { it.isNotBlank() }?.let {
                FontFamily(android.graphics.Typeface.create(it, android.graphics.Typeface.NORMAL))
            }
        }
        val dark = appearance.dark
        val defaultPalette = appearance.seed == Color(0xFF006D61) && appearance.style !in listOf("monochrome", "tinted")
        val accent = when {
            !defaultPalette -> scheme.primary
            dark -> Color(0xFF14C9B5)
            else -> Color(0xFF006D61)
        }
        val background = when {
            dark && appearance.black -> Color.Black
            defaultPalette -> if (dark) Color(0xFF0C1212) else Color(0xFFF3F6F6)
            dark -> lerp(Color(0xFF0F1112), accent, .035f)
            else -> lerp(Color(0xFFF5F6F7), accent, .028f)
        }
        val panel = when {
            dark && appearance.black -> Color(0xFF141717)
            dark -> lerp(Color(0xFF1A1E1E), accent, .03f)
            else -> Color.White
        }
        val panelHigh = when {
            dark -> lerp(panel, Color.White, .06f)
            else -> lerp(background, accent, .04f)
        }
        val onAccent = if (accent.luminance() > .42f) Color(0xFF061A17) else Color.White

        val effectiveGlass = if (glassAvailable) appearance.glass else GlassMode.Off
        CompositionLocalProvider(
            LocalKit provides this,
            LocalFont provides font,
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
        )
    }

    @Composable override fun Shell(
        tabs: List<Tab>,
        selected: Int,
        floating: Boolean,
        select: (Int) -> Unit,
        bannerText: String?,
        dockVisible: Boolean,
        dockPeekProgress: (() -> Float)?,
        body: @Composable (PaddingValues) -> Unit,
    ) {
        val glassMode = LocalGlassMode.current
        val glassOn = glassMode != GlassMode.Off && glassAvailable
        val dark = colors.surface.luminance() < .35f
        val backdrop = if (glassOn) rememberLayerBackdrop(backgroundColor = colors.surface) else null
        val dockAnim = remember { Animatable(if (dockVisible) 1f else 0f) }
        LaunchedEffect(dockVisible, dockPeekProgress) {
            if (dockPeekProgress != null) {
                snapshotFlow { dockPeekProgress().coerceIn(0f, 1f) }.collect { dockAnim.snapTo(it) }
            } else {
                val target = if (dockVisible) 1f else 0f
                if (dockAnim.value != target) {
                    dockAnim.animateTo(target, tween(if (dockVisible) 300 else 220, easing = MiuixNavEasing))
                }
            }
        }
        val dockOnScreen by remember { derivedStateOf { dockAnim.value > 0.005f } }
        val dockEntered by remember { derivedStateOf { dockAnim.value > 0.85f } }
        val interactive = dockVisible && dockPeekProgress == null && dockEntered
        val selectTab: (Int) -> Unit = { if (interactive) select(it) }
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            Box(Modifier.fillMaxSize()) {
                Scaffold(
                    bottomBar = {
                        if (tabs.isNotEmpty() && (dockVisible || dockPeekProgress != null || dockOnScreen)) {
                            val dockMod = Modifier.fillMaxWidth()
                                .then(if (floating) Modifier.navigationBarsPadding().padding(horizontal = 24.dp, vertical = 10.dp) else Modifier)
                                .graphicsLayer {
                                    val p = (dockPeekProgress?.invoke() ?: dockAnim.value).coerceIn(0f, 1f)
                                    alpha = p
                                    translationY = (1f - p) * if (floating) 32.dp.toPx() else size.height
                                    scaleX = if (floating) 0.92f + 0.08f * p else 1f
                                    scaleY = scaleX
                                }
                                .then(if (interactive) Modifier else Modifier.clearAndSetSemantics {})
                            Box(dockMod, contentAlignment = Alignment.Center) {
                                if (floating) {
                                    when {
                                        glassMode == GlassMode.Standard && backdrop != null -> {
                                            GlassNavigationBar(
                                                items = tabs.map { GlassNavigationItem(icon = it.icon, label = it.title, contentDescription = it.title) },
                                                selectedIndex = selected,
                                                onSelect = selectTab,
                                                backdrop = backdrop,
                                                modifier = Modifier.widthIn(max = 320.dp),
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
                        }
                    },
                ) { padding ->
                    val mod = if (backdrop != null) Modifier.fillMaxSize().layerBackdrop(backdrop) else Modifier.fillMaxSize()
                    Box(mod) {
                        body(padding)
                    }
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
        AnimatedVisibility(
            visible = !text.isNullOrBlank(),
            modifier = modifier.statusBarsPadding().padding(top = 12.dp, start = 20.dp, end = 20.dp),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { -it / 2 },
        ) {
            // Keep the last message and its width until AnimatedVisibility disposes the pill.
            var lastMessage by remember { mutableStateOf(text.orEmpty()) }
            if (!text.isNullOrBlank()) SideEffect { lastMessage = text }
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
                Label(text?.takeIf { it.isNotBlank() } ?: lastMessage, size = 13, color = colors.text, bold = true, maxLines = 2)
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
        val pageBackdrop = if (LocalGlassMode.current != GlassMode.Off && glassAvailable) {
            rememberLayerBackdrop(backgroundColor = colors.surface)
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
                                color = MiuixTheme.colorScheme.surface.copy(alpha = alpha),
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
        if (!enabled) {
            content()
            return
        }
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current
        val onRefresh by rememberUpdatedState(refresh)
        val isRefreshing by rememberUpdatedState(refreshing)
        val thresholdPx = with(density) { 74.dp.toPx() }
        val maxPullPx = with(density) { 126.dp.toPx() }
        val pull = remember { Animatable(0f) }
        var armed by remember { mutableStateOf(false) }

        LaunchedEffect(refreshing) {
            if (refreshing) {
                pull.animateTo(thresholdPx * 0.72f, spring(0.82f, 420f))
            } else {
                armed = false
                pull.animateTo(0f, spring(0.85f, 420f))
            }
        }

        val connection = remember(thresholdPx, maxPullPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.y >= 0f || pull.value <= 0f || isRefreshing) {
                        return Offset.Zero
                    }
                    val consumed = available.y.coerceAtLeast(-pull.value / 0.55f)
                    val next = (pull.value + consumed * 0.55f).coerceAtLeast(0f)
                    if (next < thresholdPx) armed = false
                    scope.launch { pull.snapTo(next) }
                    return Offset(0f, consumed)
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y <= 0f) return Offset.Zero
                    if (isRefreshing) {
                        // Consume repeated downward pulls while refreshing so the page never stretches or slides down.
                        return Offset(0f, available.y)
                    }
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    val resistance = 0.48f * (1f - (pull.value / maxPullPx).coerceIn(0f, 0.72f))
                    val next = (pull.value + available.y * resistance).coerceIn(0f, maxPullPx)
                    if (!armed && next >= thresholdPx) {
                        armed = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    scope.launch { pull.snapTo(next) }
                    return Offset(0f, available.y)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (isRefreshing || pull.value <= 0f) return Velocity.Zero
                    val trigger = armed
                    armed = false
                    if (trigger) onRefresh()
                    // Reconnect and ignored pulls never enter the refreshing state.
                    // Only an actual state change may pin the spinner on screen.
                    scope.launch { pull.animateTo(0f, spring(0.85f, 420f)) }
                    return Velocity(0f, available.y)
                }
            }
        }

        Box(Modifier.fillMaxSize().nestedScroll(connection)) {
            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                content()
            }
            val offset = pull.value
            if (offset > 1f || refreshing) {
                val fraction = (offset / thresholdPx).coerceIn(0f, 1f)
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
                            translationY = offset * 0.58f - with(density) { 18.dp.toPx() } * (1f - fraction)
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
    }

    @Composable override fun Panel(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
        val borderMod = if (LocalPureBlack.current) {
            Modifier.border(.6.dp, colors.text.copy(.10f), RoundedCornerShape(20.dp))
        } else Modifier
        Card(
            modifier = modifier.fillMaxWidth().then(borderMod),
            cornerRadius = 20.dp,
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
            fontFamily = LocalFont.current,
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
            titleColor = BasicComponentDefaults.titleColor(if (destructive) Color(0xFFD94D4D) else colors.primary),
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

    @Composable override fun Toggle(title: String, checked: Boolean, summary: String?, enabled: Boolean, icon: Int?, change: (Boolean) -> Unit) {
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

    @Composable override fun Check(title: String, checked: Boolean, summary: String?, enabled: Boolean, icon: Int?, change: (Boolean) -> Unit) {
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

    @Composable override fun Radio(title: String, selected: Boolean, summary: String?, enabled: Boolean, icon: Int?, click: () -> Unit) {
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

    @Composable override fun Choice(title: String, items: List<String>, index: Int, enabled: Boolean, icon: Int?,
        style: ChoiceStyle, descriptions: List<String>, select: (Int) -> Unit) {
        if (items.isEmpty()) return Info(title, value = "—", icon = icon)
        if (style == ChoiceStyle.Inline && index in items.indices) {
            // Some translated labels or accessibility font sizes do not fit equal-width segments.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val measurer = rememberTextMeasurer()
                val textStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold)
                val width = with(LocalDensity.current) { ((maxWidth - 32.dp) / items.size - 16.dp).toPx() }
                if (items.any { measurer.measure(it, textStyle, maxLines = 1).size.width > width }) {
                    Choice(title, items, index, enabled, icon, ChoiceStyle.Menu, descriptions, select)
                } else {
                    BasicComponent(
                        title = title, insideMargin = rowInsets, startAction = leadingIcon(icon, enabled), enabled = enabled,
                        bottomAction = {
                            val modifier = Modifier.padding(top = 10.dp)
                            SegmentedTabs(items, index, if (enabled) modifier else modifier.clearAndSetSemantics { disabled() }) {
                                if (enabled && it != index && it in items.indices) select(it)
                            }
                        },
                    )
                }
            }
            return
        }
        val backdrop = LocalGlassBackdrop.current
        val choose: (Int) -> Unit = { if (enabled && it != index && it in items.indices) select(it) }
        when {
            // A dialog gives long names and secondary descriptions their own lines.
            // A missing selection stays unselected instead of silently choosing row zero.
            style == ChoiceStyle.List || descriptions.isNotEmpty() || index !in items.indices -> {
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
                enabled = enabled, startAction = leadingIcon(icon, enabled), insideMargin = rowInsets,
                onSelectedIndexChange = choose,
            )
            else -> WindowDropdownPreference(
                items = items, selectedIndex = index, title = title, enabled = enabled,
                startAction = leadingIcon(icon, enabled), insideMargin = rowInsets, onSelectedIndexChange = choose,
            )
        }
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
            minWidth = 42.dp,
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
        SliderPreference(
            title = title, valueText = values[shown], value = shown.toFloat(), enabled = enabled,
            valueRange = 0f..values.lastIndex.toFloat(), steps = values.size - 2,
            showKeyPoints = values.size in 3..11, insideMargin = rowInsets,
            onValueChange = { draft = it.roundToInt().coerceIn(values.indices) },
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

    @Composable override fun Dialog(title: String, message: String?, dismiss: () -> Unit, content: @Composable () -> Unit) {
        val backdrop = LocalGlassBackdrop.current
        val glassMode = LocalGlassMode.current
        if (backdrop != null && glassMode == GlassMode.Ultra) {
            val stroke = rememberGravityRotatedStroke(iosSpecular, extraDegrees = -45f)
            GlassDialog(
                show = true,
                backdrop = backdrop,
                title = title,
                summary = message,
                stroke = stroke.value,
                onDismissRequest = dismiss,
                content = content,
            )
        } else if (backdrop != null) {
            GlassDialog(
                show = true,
                backdrop = backdrop,
                title = title,
                summary = message,
                onDismissRequest = dismiss,
                content = content,
            )
        } else {
            WindowDialog(show = true, title = title, summary = message, onDismissRequest = dismiss, content = content)
        }
    }

    @Composable override fun Sheet(title: String, dismiss: () -> Unit, content: @Composable () -> Unit) {
        val backdrop = LocalGlassBackdrop.current
        val glassMode = LocalGlassMode.current
        if (backdrop != null && glassMode == GlassMode.Ultra) {
            val stroke = rememberGravityRotatedStroke(iosSpecular, extraDegrees = -45f)
            GlassBottomSheet(
                onDismissRequest = dismiss,
                show = true,
                backdrop = backdrop,
                title = title,
                stroke = stroke.value,
            ) { innerPadding ->
                Column(Modifier.fillMaxWidth().padding(innerPadding).padding(bottom = 12.dp)) {
                    content()
                }
            }
        } else if (backdrop != null) {
            GlassBottomSheet(
                onDismissRequest = dismiss,
                show = true,
                backdrop = backdrop,
                title = title,
            ) { innerPadding ->
                Column(Modifier.fillMaxWidth().padding(innerPadding).padding(bottom = 12.dp)) {
                    content()
                }
            }
        } else {
            WindowBottomSheet(
                show = true,
                title = title,
                onDismissRequest = dismiss,
            ) {
                Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                    content()
                }
            }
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
