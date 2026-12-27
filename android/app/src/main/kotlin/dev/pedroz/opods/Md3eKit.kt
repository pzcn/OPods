package dev.pedroz.opods

import android.view.MotionEvent
import androidx.collection.intListOf
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
private val LocalMd3eBarState = staticCompositionLocalOf<TopAppBarState?> { null }

@OptIn(ExperimentalMaterial3Api::class)
private class Md3eBarState(private val bar: TopAppBarState) : PageBarState {
    override fun snapshot() = Md3eBarState(TopAppBarState(bar.heightOffsetLimit, bar.heightOffset, bar.contentOffset))

    @Composable override fun Provide(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalMd3eBarState provides bar, content = content)
    }
}

private fun shiftHue(color: Color, degrees: Float, satMul: Float, valMul: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    hsv[0] = ((hsv[0] + degrees) % 360f + 360f) % 360f
    hsv[1] = (hsv[1] * satMul).coerceIn(0f, 1f)
    hsv[2] = (hsv[2] * valMul).coerceIn(0f, 1f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

private fun md3eColorScheme(appearance: Appearance): ColorScheme {
    val dark = appearance.dark
    val seed = appearance.seed
    val accent = when (appearance.style) {
        "monochrome" -> if (dark) Color(0xFFD8DADC) else Color(0xFF3A3F42)
        "tinted" -> shiftHue(seed, 28f, if (dark) 0.72f else 0.90f, if (dark) 0.88f else 0.62f)
        "soft" -> shiftHue(seed, 0f, if (dark) 0.42f else 0.52f, if (dark) 0.84f else 0.56f)
        else -> {
            if (seed == Color(DEFAULT_SEED_COLOR)) {
                if (dark) Color(0xFF5CABFF) else Color(DEFAULT_SEED_COLOR)
            } else {
                shiftHue(seed, 0f, if (dark) 0.68f else 0.92f, if (dark) 0.90f else 0.60f)
            }
        }
    }
    val secondary = when (appearance.style) {
        "monochrome" -> if (dark) Color(0xFFB4B8BC) else Color(0xFF5A6064)
        "tinted" -> shiftHue(accent, -42f, 0.55f, if (dark) 0.82f else 0.52f)
        else -> shiftHue(accent, 18f, 0.42f, if (dark) 0.80f else 0.50f)
    }
    val tintAmount = when (appearance.style) {
        "monochrome" -> 0f
        "tinted" -> if (dark) 0.06f else 0.045f
        "soft" -> if (dark) 0.03f else 0.025f
        else -> if (dark) 0.045f else 0.035f
    }
    return if (dark) {
        val surface = if (appearance.black) Color.Black else lerp(Color(0xFF101317), accent, tintAmount)
        val containerLow = if (appearance.black) Color(0xFF111316) else lerp(Color(0xFF181B20), accent, tintAmount * 1.1f)
        val container = if (appearance.black) Color(0xFF16191D) else lerp(Color(0xFF1D2127), accent, tintAmount * 1.25f)
        val containerHigh = if (appearance.black) Color(0xFF20242A) else lerp(Color(0xFF272C33), accent, tintAmount * 1.4f)
        val onPrimary = if (accent.luminance() > 0.42f) Color(0xFF001C38) else Color.White
        val primaryContainer = lerp(container, accent, 0.28f)
        val onPrimaryContainer = lerp(accent, Color.White, 0.68f)
        darkColorScheme(
            primary = accent,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = if (secondary.luminance() > 0.42f) Color(0xFF0D1B2A) else Color.White,
            secondaryContainer = lerp(containerHigh, secondary, 0.24f),
            onSecondaryContainer = lerp(secondary, Color.White, 0.72f),
            background = surface,
            onBackground = Color(0xFFE5E9EE),
            surface = surface,
            onSurface = Color(0xFFE5E9EE),
            surfaceVariant = containerHigh,
            onSurfaceVariant = Color(0xFFA7B0B9),
            surfaceContainerLowest = if (appearance.black) Color.Black else Color(0xFF0B0E12),
            surfaceContainerLow = containerLow,
            surfaceContainer = container,
            surfaceContainerHigh = containerHigh,
            surfaceContainerHighest = lerp(containerHigh, Color.White, 0.07f),
            outline = Color(0xFF6F7782),
            outlineVariant = Color(0xFF2B3139),
        )
    } else {
        val surface = lerp(Color(0xFFF6F8FA), accent, tintAmount)
        val containerLow = lerp(Color.White, accent, tintAmount * 0.55f)
        val container = Color.White
        val containerHigh = lerp(Color(0xFFEBEEF3), accent, tintAmount * 1.6f)
        val onPrimary = if (accent.luminance() > 0.46f) Color(0xFF061524) else Color.White
        val primaryContainer = lerp(Color.White, accent, 0.16f)
        val onPrimaryContainer = lerp(accent, Color.Black, 0.35f)
        lightColorScheme(
            primary = accent,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = lerp(Color.White, secondary, 0.16f),
            onSecondaryContainer = lerp(secondary, Color.Black, 0.35f),
            background = surface,
            onBackground = Color(0xFF171B20),
            surface = surface,
            onSurface = Color(0xFF171B20),
            surfaceVariant = containerHigh,
            onSurfaceVariant = Color(0xFF5D6670),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = containerLow,
            surfaceContainer = container,
            surfaceContainerHigh = containerHigh,
            surfaceContainerHighest = lerp(Color(0xFFE2E7EE), accent, tintAmount * 2f),
            outline = Color(0xFF707782),
            outlineVariant = Color(0xFFDDE3EA),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
internal object Md3eKit : PodsKit {
    // Keep the popup aligned to the value even when a tablet has room outside the panel.
    private val choiceAnchor = MenuAnchorPosition.Custom(
        xCandidates = {
            intListOf(if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - menuSize.width else anchorBounds.left)
        },
        yCandidates = { intListOf(anchorBounds.bottom, anchorBounds.top - menuSize.height) },
    )

    override val supportsGlass: Boolean = false

    @Composable override fun Theme(appearance: Appearance, content: @Composable () -> Unit) {
        val scheme = remember(appearance) { md3eColorScheme(appearance) }
        CompositionLocalProvider(
            LocalKit provides this,
            LocalGlassMode provides GlassMode.Off,
            LocalGlassBackdrop provides null,
            LocalPageBackdrop provides null,
        ) {
            MaterialExpressiveTheme(
                colorScheme = scheme,
                motionScheme = MotionScheme.expressive(),
                content = content,
            )
        }
    }

    @Composable override fun palette(): Palette {
        val s = MaterialTheme.colorScheme
        return Palette(
            surface = s.surface,
            card = s.surfaceContainer,
            cardHigh = s.surfaceContainerHigh,
            primary = s.primary,
            primarySoft = s.primaryContainer,
            onPrimary = s.onPrimary,
            text = s.onSurface,
            muted = s.onSurfaceVariant,
            divider = s.outlineVariant,
            error = s.error,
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
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (!rail && tabs.isNotEmpty()) AnimatedDock(dockVisible, dockPeekProgress, floating, 12.dp, selected, select) { selectTab ->
                        if (floating) {
                            Md3eFloatingDock(tabs, selected, selectTab)
                        } else {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                tonalElevation = 0.dp,
                            ) {
                                tabs.forEachIndexed { i, t ->
                                    val chosen = i == selected
                                    NavigationBarItem(
                                        selected = chosen,
                                        onClick = { selectTab(i) },
                                        icon = { Icon(t.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                                        label = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    )
                                }
                            }
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize()) {
                    body(padding)
                }
            }

            if (rail && tabs.isNotEmpty()) {
                TabletNavigationRail(tabs, selected, floating, select, dockVisible, dockPeekProgress)
            }
            AnimatedBanner(bannerText, Modifier.align(Alignment.TopCenter)) { message ->
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(7.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                        Text(
                            text = message,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }

    @Composable private fun Md3eFloatingDock(
        tabs: List<Tab>,
        selected: Int,
        select: (Int) -> Unit,
    ) {
        val scheme = MaterialTheme.colorScheme
        Surface(
            modifier = Modifier.widthIn(max = 328.dp),
            shape = CircleShape,
            color = scheme.surfaceContainerHigh,
            shadowElevation = 6.dp,
            tonalElevation = 3.dp,
            border = androidx.compose.foundation.BorderStroke(0.6.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
        ) {
            Row(
                Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab ->
                    val active = index == selected
                    val pillColor by animateColorAsState(
                        if (active) scheme.primaryContainer else Color.Transparent,
                        spring(0.82f, 520f),
                        label = "Md3eDockPill",
                    )
                    val contentTint by animateColorAsState(
                        if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        tween(180),
                        label = "Md3eDockTint",
                    )
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(pillColor)
                            .selectable(active, role = Role.Tab) { select(index) }
                            .semantics { contentDescription = tab.title }
                            .padding(horizontal = if (active) 18.dp else 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(tab.icon, contentDescription = null, tint = contentTint, modifier = Modifier.size(21.dp))
                        if (active) {
                            Text(
                                text = tab.title,
                                color = contentTint,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable override fun rememberPageBarState(): PageBarState {
        val bar = rememberTopAppBarState()
        return remember(bar) { Md3eBarState(bar) }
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
        val barState = LocalMd3eBarState.current ?: rememberTopAppBarState()
        val scrollBehavior = if (headerStyle == HeaderStyle.Large) {
            TopAppBarDefaults.exitUntilCollapsedScrollBehavior(barState)
        } else {
            TopAppBarDefaults.pinnedScrollBehavior(barState)
        }
        val navIcon: @Composable () -> Unit = {
            if (back != null) {
                IconButton(onClick = back, modifier = Modifier.semantics { contentDescription = tr("返回", "Back") }) {
                    Glyph(R.drawable.ic_sub_back, MaterialTheme.colorScheme.onSurface, 22.dp)
                }
            }
        }
        val surface = MaterialTheme.colorScheme.surface
        val scrolled = MaterialTheme.colorScheme.surfaceContainer
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                when (headerStyle) {
                    HeaderStyle.Large -> LargeTopAppBar(
                        title = {
                            Text(
                                text = title,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = navIcon,
                        actions = actions,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = surface,
                            scrolledContainerColor = scrolled,
                        ),
                        scrollBehavior = scrollBehavior,
                    )
                    HeaderStyle.Compact -> {
                        val alpha = compactTitleAlpha?.invoke() ?: 1f
                        TopAppBar(
                            title = {
                                Text(
                                    text = title,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.alpha(alpha),
                                )
                            },
                            navigationIcon = navIcon,
                            actions = actions,
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = (compactBarColor ?: surface).copy(alpha = alpha),
                                scrolledContainerColor = (compactBarColor ?: scrolled).copy(alpha = alpha),
                            ),
                            scrollBehavior = scrollBehavior,
                        )
                    }
                    HeaderStyle.None -> Unit
                }
            },
        ) { innerPadding ->
            Box(Modifier.fillMaxSize()) {
                body(innerPadding, Modifier.nestedScroll(scrollBehavior.nestedScrollConnection))
            }
        }
    }

    @Composable override fun Refresh(
        enabled: Boolean,
        refreshing: Boolean,
        topPadding: Dp,
        refresh: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        DashboardPull(enabled, refreshing, refresh, content) { offset, progress ->
            val indicatorAlpha = if (refreshing) 1f else (progress * 1.4f).coerceIn(0f, 1f)
            val indicatorScale = if (refreshing) 1f else (0.72f + 0.28f * progress.coerceAtMost(1f))
            val desc = if (refreshing) tr("正在刷新", "Refreshing") else tr("下拉刷新", "Pull to refresh")
            Surface(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topPadding + 10.dp)
                    .graphicsLayer {
                        translationY = offset * 0.55f - 12.dp.toPx() * (1f - indicatorAlpha)
                        alpha = indicatorAlpha
                        scaleX = indicatorScale
                        scaleY = indicatorScale
                    }
                    .size(44.dp)
                    .semantics { contentDescription = desc },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (refreshing) {
                        LoadingIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary)
                    } else {
                        CircularProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.6.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }

    override val panelRadius = 24.dp

    @Composable override fun Panel(modifier: Modifier, shape: RoundedCornerShape?, content: @Composable ColumnScope.() -> Unit) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape ?: RoundedCornerShape(panelRadius),
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 1.dp,
        ) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }

    @Composable override fun SectionTitle(title: String) {
        Text(
            text = title,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
            color = MaterialTheme.colorScheme.primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }

    @Composable override fun Divider(inset: Int) {
        HorizontalDivider(
            modifier = Modifier.padding(start = inset.dp, end = 16.dp),
            thickness = 0.6.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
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
            color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface else color,
            fontSize = size.sp,
            lineHeight = (size * 1.35f).sp,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }

    @Composable private fun Md3eRow(
        title: String,
        summary: String? = null,
        icon: Int? = null,
        enabled: Boolean = true,
        titleColor: Color = MaterialTheme.colorScheme.onSurface,
        role: Role? = null,
        onClick: (() -> Unit)? = null,
        value: String? = null,
        valueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
        trailing: @Composable RowScope.() -> Unit = {},
    ) {
        val textAlpha = if (enabled) 1f else 0.38f
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = role, onClick = onClick) else Modifier)
                .heightIn(min = 58.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) {
                DetailIcon(icon, Modifier.alpha(if (enabled) 1f else 0.38f))
            }
            val labels: @Composable () -> Unit = {
                Text(title, color = titleColor.copy(alpha = textAlpha), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (!summary.isNullOrBlank()) Text(
                    summary, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha),
                    fontSize = 13.sp, lineHeight = 18.sp,
                )
            }
            if (value.isNullOrBlank()) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { labels() }
            } else BoxWithConstraints(Modifier.weight(1f)) {
                // Measure the actual slot left by the icon and trailing affordance.
                val measure = rememberTextMeasurer()
                val titleWidth = measure.measure(title, TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium), maxLines = 1).size.width
                val valueWidth = measure.measure(value, TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1).size.width
                val current: @Composable () -> Unit = {
                    Text(value, color = valueColor.copy(alpha = textAlpha), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                if (titleWidth + valueWidth + with(LocalDensity.current) { 12.dp.toPx() } <= constraints.maxWidth) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { labels() }
                        current()
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        labels()
                        current()
                    }
                }
            }
            trailing()
        }
    }

    @Composable override fun Info(title: String, summary: String?, value: String?, icon: Int?, locked: Boolean, enabled: Boolean) {
        Md3eRow(title = title, summary = summary, icon = icon, enabled = enabled, value = value) {
            if (locked) {
                Glyph(R.drawable.ic_detail_lock, MaterialTheme.colorScheme.onSurfaceVariant, 16.dp)
            }
        }
    }

    @Composable override fun Link(title: String, summary: String?, enabled: Boolean, icon: Int?, click: () -> Unit) {
        Md3eRow(
            title = title,
            summary = summary,
            icon = icon,
            enabled = enabled,
            onClick = if (enabled) click else null,
        ) {
            Glyph(
                R.drawable.ic_card_go,
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
                16.dp,
            )
        }
    }

    @Composable override fun CommandRow(
        title: String,
        summary: String?,
        enabled: Boolean,
        icon: Int?,
        destructive: Boolean,
        click: () -> Unit,
    ) {
        Md3eRow(
            title = title,
            summary = summary,
            icon = icon,
            enabled = enabled,
            titleColor = if (destructive) colors.error else MaterialTheme.colorScheme.primary,
            role = Role.Button,
            onClick = if (enabled) click else null,
        )
    }

    @Composable override fun CheckMark(checked: Boolean, enabled: Boolean) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
    }

    @Composable override fun Thumb(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
        Switch(
            checked = checked,
            onCheckedChange = { if (enabled) change(it) },
            enabled = enabled,
            thumbContent = if (checked) {
                { Glyph(R.drawable.ic_card_check, MaterialTheme.colorScheme.onPrimaryContainer, 14.dp) }
            } else null,
        )
    }

    @Composable override fun ToggleRow(
        title: String,
        checked: Boolean,
        summary: String?,
        enabled: Boolean,
        icon: Int?,
        change: (Boolean) -> Unit,
    ) {
        Md3eRow(
            title = title,
            summary = summary,
            icon = icon,
            enabled = enabled,
            role = Role.Switch,
            onClick = if (enabled) ({ change(!checked) }) else null,
        ) {
            Thumb(checked, enabled, change)
        }
    }

    @Composable override fun CheckRow(
        title: String,
        checked: Boolean,
        summary: String?,
        enabled: Boolean,
        icon: Int?,
        change: (Boolean) -> Unit,
    ) {
        Md3eRow(
            title = title,
            summary = summary,
            icon = icon,
            enabled = enabled,
            role = Role.Checkbox,
            onClick = if (enabled) ({ change(!checked) }) else null,
        ) {
            Checkbox(checked = checked, onCheckedChange = if (enabled) change else null, enabled = enabled)
        }
    }

    @Composable override fun RadioRow(
        title: String,
        selected: Boolean,
        summary: String?,
        enabled: Boolean,
        icon: Int?,
        click: () -> Unit,
    ) {
        Md3eRow(
            title = title,
            summary = summary,
            icon = icon,
            enabled = enabled,
            role = Role.RadioButton,
            onClick = if (enabled) click else null,
        ) {
            RadioButton(selected = selected, onClick = if (enabled) click else null, enabled = enabled)
        }
    }

    @Composable override fun Segments(labels: List<String>, selected: Int, modifier: Modifier, select: (Int) -> Unit) {
        if (labels.isEmpty()) return
        val safeSelected = selected.coerceIn(labels.indices)
        SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
            labels.forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = idx == safeSelected,
                    onClick = { if (idx != selected) select(idx) },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = labels.size),
                    icon = {},
                ) {
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }

    @Composable override fun Progress(progress: Float?, modifier: Modifier) {
        if (progress == null) LinearWavyProgressIndicator(modifier = modifier)
        else LinearWavyProgressIndicator(progress = { progress }, modifier = modifier)
    }

    @Composable override fun ChoiceRow(
        title: String,
        items: List<String>,
        index: Int,
        enabled: Boolean,
        icon: Int?,
        style: ChoiceStyle,
        descriptions: List<String>,
        select: (Int) -> Unit,
    ) {
        if (items.isEmpty()) return Info(title, value = "—", icon = icon, enabled = enabled)
        if (style == ChoiceStyle.Inline && index in items.indices) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (!segmentsFit(items, maxWidth - 32.dp, 24.dp, 13)) {
                    ChoiceRow(title, items, index, enabled, icon, ChoiceStyle.Menu, descriptions, select)
                } else {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (icon != null) DetailIcon(icon, Modifier.alpha(if (enabled) 1f else 0.38f))
                            Text(
                                text = title,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        val segMod = if (enabled) Modifier else Modifier.clearAndSetSemantics { disabled() }
                        Segments(items, index, segMod) { if (enabled) select(it) }
                    }
                }
            }
            return
        }
        var open by remember { mutableStateOf(false) }
        val currentLabel = items.getOrNull(index)
        val useDialog = style == ChoiceStyle.List || descriptions.isNotEmpty() || index !in items.indices
        Box(Modifier.fillMaxWidth()) {
            Md3eRow(
                title = title,
                summary = if (useDialog && index in descriptions.indices) descriptions[index] else null,
                icon = icon,
                enabled = enabled,
                onClick = if (enabled) ({ open = true }) else null,
                value = currentLabel,
                valueColor = MaterialTheme.colorScheme.primary,
            ) {
                Glyph(
                    if (useDialog) R.drawable.ic_card_go else R.drawable.ic_card_choices,
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
                    16.dp,
                )
            }
            if (!useDialog) {
                val menu = windowContent {
                    items.forEachIndexed { idx, item ->
                        val chosen = idx == index
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = item,
                                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            trailingIcon = if (chosen) {
                                { Glyph(R.drawable.ic_card_check, MaterialTheme.colorScheme.primary, 17.dp) }
                            } else null,
                            onClick = {
                                open = false
                                if (enabled) select(idx)
                            },
                        )
                    }
                }
                DropdownMenuPopup(
                    expanded = open,
                    onDismissRequest = { open = false },
                    popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(choiceAnchor),
                ) {
                    DropdownMenuGroup(
                        modifier = Modifier.overlayBackPreview(open),
                        shapes = MenuDefaults.groupShapes(RoundedCornerShape(20.dp)),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Column(Modifier.heightIn(max = style.menuMaxHeight ?: Dp.Unspecified)
                            .verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) { menu() }
                    }
                }
            }
        }
        if (useDialog && open) {
            AlertDialog(
                modifier = Modifier.dialogPane { open = false }.overlayBackPreview(),
                properties = alertProperties(),
                onDismissRequest = { open = false },
                shape = RoundedCornerShape(28.dp),
                title = windowContent { Text(title, fontWeight = FontWeight.SemiBold) },
                text = windowContent {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        items.forEachIndexed { idx, item ->
                            val chosen = idx == index
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        open = false
                                        if (enabled && idx != index) select(idx)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                RadioButton(selected = chosen, onClick = null)
                                Column(Modifier.weight(1f)) {
                                    Text(item, fontSize = 15.sp, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
                                    val desc = descriptions.getOrNull(idx)
                                    if (!desc.isNullOrBlank()) {
                                        Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = windowContent {
                    TextButton(onClick = { open = false }) { Text(tr("取消", "Cancel")) }
                },
            )
        }
    }

    @Composable override fun NumberWheel(value: Int, range: IntRange, label: (Int) -> String, change: (Int) -> Unit) {
        val items = remember(range) { range.toList() }
        val initial = items.indexOf(value).coerceAtLeast(0)
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = initial)
        val fling = rememberSnapFlingBehavior(lazyListState = listState)
        val rowHeight = 44.dp
        LaunchedEffect(listState.isScrollInProgress) {
            if (!listState.isScrollInProgress) {
                val centerIndex = listState.firstVisibleItemIndex.coerceIn(items.indices)
                val target = items[centerIndex]
                if (target != value) change(target)
            }
        }
        Box(
            Modifier.fillMaxWidth().height(rowHeight * 5),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
            )
            LazyColumn(
                state = listState,
                flingBehavior = fling,
                contentPadding = PaddingValues(vertical = rowHeight * 2),
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items(items.size) { idx ->
                    val item = items[idx]
                    val active by remember(listState, idx) {
                        derivedStateOf { idx == listState.firstVisibleItemIndex }
                    }
                    Box(Modifier.fillMaxWidth().height(rowHeight), contentAlignment = Alignment.Center) {
                        Text(
                            text = label(item),
                            fontSize = if (active) 18.sp else 15.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    @Composable override fun Action(title: String, modifier: Modifier, enabled: Boolean, primary: Boolean, click: () -> Unit) {
        if (primary) {
            Button(
                onClick = click,
                modifier = modifier,
                enabled = enabled,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            ) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
        } else {
            FilledTonalButton(
                onClick = click,
                modifier = modifier,
                enabled = enabled,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            ) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            }
        }
    }

    @Composable override fun Input(title: String, value: String, change: (String) -> Unit) {
        OutlinedTextField(
            value = value,
            onValueChange = change,
            label = { Text(title) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable override fun Range(title: String, index: Int, values: List<String>, enabled: Boolean, commit: (Int) -> Unit) {
        if (values.size < 2) return Info(title, null, values.firstOrNull() ?: "—", enabled = enabled)
        var draft by remember(values, enabled) { mutableStateOf<Int?>(null) }
        val shown = (draft ?: index).coerceIn(values.indices)
        val gesture = remember(values, enabled) { SliderCommit() }
        val haptics = LocalHapticFeedback.current
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
                )
                Text(
                    text = values[shown],
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.45f),
                )
            }
            val slider = remember(values.size) {
                SliderState(shown.toFloat(), values.size - 2, 0f..values.lastIndex.toFloat())
            }
            // Device updates own the value outside an active drag.
            slider.value = shown.toFloat()
            Slider(
                state = slider,
                onValueChange = {
                    val next = it.roundToInt().coerceIn(values.indices)
                    if (enabled) haptics.slider(draft ?: shown, next, values.lastIndex)
                    draft = next
                },
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = title }
                    .motionEventSpy { event ->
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
    }

    @Composable override fun Confirmation(
        title: String, message: String, dismiss: () -> Unit, destructiveLabel: String?, confirm: () -> Unit,
    ) {
        AlertDialog(
            modifier = Modifier.dialogPane(dismiss).overlayBackPreview(),
            properties = alertProperties(),
            onDismissRequest = dismiss,
            title = windowContent { Text(title) },
            text = windowContent { Text(message, Modifier.verticalScroll(rememberScrollState())) },
            dismissButton = windowContent { TextButton(onClick = dismiss) { Text(tr("取消", "Cancel")) } },
            confirmButton = windowContent {
                TextButton(onClick = confirm) {
                    Text(destructiveLabel ?: tr("确认", "Confirm"), color = if (destructiveLabel == null) colors.primary else colors.error)
                }
            },
        )
    }

    @Composable private fun alertProperties() = if (LocalWindowPodsLayout.current.separating) {
        DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    } else DialogProperties()

    @Composable override fun Dialog(
        title: String, message: String?, dismiss: () -> Unit,
        actions: (@Composable () -> Unit)?, content: @Composable () -> Unit,
    ) {
        val body = windowContent {
            Surface(
                modifier = Modifier.dialogSafeArea().padding(horizontal = 24.dp, vertical = 20.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Box(Modifier.padding(24.dp)) {
                    DialogBody(actions, heading = {
                        if (title.isNotBlank()) Text(
                            title, Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }) {
                        if (!message.isNullOrBlank()) Text(
                            message, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp, lineHeight = 20.sp,
                        )
                        content()
                    }
                }
            }
        }
        BasicAlertDialog(
            modifier = Modifier.dialogPane(dismiss).overlayBackPreview(),
            onDismissRequest = dismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            content = body,
        )
    }
}
