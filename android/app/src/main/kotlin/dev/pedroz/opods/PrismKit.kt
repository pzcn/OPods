package dev.pedroz.opods

import android.view.MotionEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.motionEventSpy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.prismui.ActivityIndicator
import com.prismui.AppCorner
import com.prismui.AppRadius
import com.prismui.AppShape
import com.prismui.AppTextStyle
import com.prismui.Brightness
import com.prismui.ButtonStyle
import com.prismui.ColorStyle
import com.prismui.EdgeInsets
import com.prismui.ElasticPress
import com.prismui.FilledButton
import com.prismui.FloatingNavigationBar
import com.prismui.GlassBackdrop
import com.prismui.GlassOrder
import com.prismui.LinearProgressIndicator
import com.prismui.LiquidGlassHost
import com.prismui.LiquidGlassQuality
import com.prismui.LiquidGlassScopeData
import com.prismui.LiquidGlassShape
import com.prismui.LiquidGlassStyle
import com.prismui.LocalIconTheme
import com.prismui.LocalLiquidGlass
import com.prismui.LocalUiLocalizations
import com.prismui.MediaQueryScope
import com.prismui.NavigationBar
import com.prismui.NavigationDestination
import com.prismui.NavigationDockDefaults
import com.prismui.NavigationDockDestination
import com.prismui.SegmentedControl
import com.prismui.SelectionCheck
import com.prismui.Slider
import com.prismui.SurfaceLevel
import com.prismui.Switch
import com.prismui.Text
import com.prismui.ThemeData
import com.prismui.TonalButtonSize
import com.prismui.TonalButtonTheme
import com.prismui.UiLocalizations
import com.prismui.drawLiquidGlass
import com.prismui.foundation.CornerRadii
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphBox
import com.prismui.icons.GlyphCircle
import com.prismui.icons.GlyphIcon
import com.prismui.icons.GlyphPolyline
import com.prismui.icons.GlyphRole
import com.prismui.icons.Glyphs
import com.prismui.icons.v
import com.prismui.liquidGlassPane
import com.prismui.menuShadowsOf
import com.prismui.rememberGlassContext
import com.prismui.rememberLiquidGlassPane
import com.prismui.seededColorScheme
import com.prismui.toPureBlack
import kotlin.math.roundToInt

private object PrismTabGlyphs {
    val dashboard = Glyph(
        listOf(
            GlyphBox(3.5f, 3.5f, 10.5f, 11.5f, 2f),
            GlyphBox(13.5f, 3.5f, 20.5f, 9.5f, 2f),
            GlyphBox(3.5f, 14.5f, 10.5f, 20.5f, 2f),
            GlyphBox(13.5f, 12.5f, 20.5f, 20.5f, 2f),
        ),
    )

    val sliders = Glyph(
        listOf(
            GlyphPolyline(listOf(v(3.2f, 5.5f), v(10.4f, 5.5f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(v(18.6f, 5.5f), v(20.8f, 5.5f)), role = GlyphRole.Line),
            GlyphCircle(14.5f, 5.5f, 2.5f),
            GlyphPolyline(listOf(v(3.2f, 12f), v(4.4f, 12f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(v(12.6f, 12f), v(20.8f, 12f)), role = GlyphRole.Line),
            GlyphCircle(8.5f, 12f, 2.5f),
            GlyphPolyline(listOf(v(3.2f, 18.5f), v(11.4f, 18.5f)), role = GlyphRole.Line),
            GlyphPolyline(listOf(v(19.6f, 18.5f), v(20.8f, 18.5f)), role = GlyphRole.Line),
            GlyphCircle(15.5f, 18.5f, 2.5f),
        ),
    )

    val settings = Glyph(
        listOf(
            GlyphPolyline(
                listOf(
                    v(9.87f, 5.44f, 0.6f), v(10.09f, 3f, 0.9f), v(13.91f, 3f, 0.9f), v(14.13f, 5.44f, 0.6f),
                    v(16.62f, 6.87f, 0.6f), v(18.84f, 5.84f, 0.9f), v(20.75f, 9.16f, 0.9f), v(18.75f, 10.57f, 0.6f),
                    v(18.75f, 13.43f, 0.6f), v(20.75f, 14.84f, 0.9f), v(18.84f, 18.16f, 0.9f), v(16.62f, 17.13f, 0.6f),
                    v(14.13f, 18.56f, 0.6f), v(13.91f, 21f, 0.9f), v(10.09f, 21f, 0.9f), v(9.87f, 18.56f, 0.6f),
                    v(7.38f, 17.13f, 0.6f), v(5.16f, 18.16f, 0.9f), v(3.25f, 14.84f, 0.9f), v(5.25f, 13.43f, 0.6f),
                    v(5.25f, 10.57f, 0.6f), v(3.25f, 9.16f, 0.9f), v(5.16f, 5.84f, 0.9f), v(7.38f, 6.87f, 0.6f),
                ),
                closed = true,
            ),
            GlyphCircle(12f, 12f, 3f, role = GlyphRole.Detail),
        ),
    )

    fun forTab(index: Int): Glyph = when (index) {
        0 -> dashboard
        1 -> sliders
        else -> settings
    }
}

private object PrismStrings : UiLocalizations {
    override val back get() = tr("返回", "Back")
    override val cancel get() = tr("取消", "Cancel")
    override val clearSearch get() = tr("清除搜索", "Clear search")
    override val close get() = tr("关闭", "Close")
    override val copy get() = tr("复制", "Copy")
    override val cut get() = tr("剪切", "Cut")
    override val dialog get() = tr("对话框", "Dialog")
    override val hidePassword get() = tr("隐藏密码", "Hide password")
    override val more get() = tr("更多", "More")
    override val noSearchResults get() = tr("无结果", "No results")
    override val paste get() = tr("粘贴", "Paste")
    override val reset get() = tr("重置", "Reset")
    override val select get() = tr("选择", "Select")
    override val search get() = tr("搜索", "Search")
    override val selectAll get() = tr("全选", "Select all")
    override val showLess get() = tr("收起", "Show less")
    override val showMore get() = tr("展开", "Show more")
    override val showPassword get() = tr("显示密码", "Show password")
    override val sort get() = tr("排序", "Sort")
    override val submit get() = tr("确定", "Submit")
}

private class PrismBarScrollState(initialCollapsePx: Float = 0f, initialScrolledPx: Float = 0f) {
    var collapsePx by mutableFloatStateOf(initialCollapsePx)
    var scrolledPx by mutableFloatStateOf(initialScrolledPx)
}

private val LocalPrismBarState = staticCompositionLocalOf<PrismBarScrollState?> { null }
private val LocalPrismPureBlack = staticCompositionLocalOf { false }

private class PrismBarState(private val bar: PrismBarScrollState) : PageBarState {
    override fun snapshot() = PrismBarState(PrismBarScrollState(bar.collapsePx, bar.scrolledPx))

    @Composable override fun Provide(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalPrismBarState provides bar, content = content)
    }
}

/** Authentic iOS / PrismUI press tint without a Material ripple. */
private fun Modifier.prismRowClickable(
    enabled: Boolean = true,
    role: Role? = null,
    onClick: (() -> Unit)?,
): Modifier = if (onClick == null) this else composed {
    val cs = com.prismui.Theme.colorScheme
    val dark = cs.brightness == Brightness.Dark
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressColor by animateColorAsState(
        targetValue = if (pressed && enabled) cs.onSurface.copy(alpha = if (dark) 0.09f else 0.055f) else Color.Transparent,
        animationSpec = tween(durationMillis = if (pressed) 40 else 180),
        label = "PrismRowPress",
    )
    this
        .background(pressColor)
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
}

internal object PrismKit : PodsKit {
    override val supportsGlass: Boolean get() = glassAvailable

    @Composable override fun Theme(appearance: Appearance, content: @Composable () -> Unit) {
        val prismStyle = when (appearance.style) {
            "tinted" -> ColorStyle.Tinted
            "soft" -> ColorStyle.Soft
            "monochrome" -> ColorStyle.Monochrome
            else -> ColorStyle.Vivid
        }
        val brightness = if (appearance.dark) Brightness.Dark else Brightness.Light
        val scheme = remember(appearance) {
            seededColorScheme(appearance.seed, brightness, prismStyle)
                .toPureBlack(appearance.dark && appearance.black)
        }
        val themeData = remember(scheme) { ThemeData(colorScheme = scheme) }
        val effectiveGlass = if (glassAvailable) appearance.glass else GlassMode.Off
        val glassQuality = when (effectiveGlass) {
            GlassMode.Off -> null
            GlassMode.Standard -> LiquidGlassQuality.Standard
            GlassMode.Ultra -> LiquidGlassQuality.Ultra
        }
        CompositionLocalProvider(
            LocalKit provides this,
            LocalPrismPureBlack provides (appearance.dark && appearance.black),
            LocalGlassMode provides effectiveGlass,
            LocalGlassBackdrop provides null,
            LocalPageBackdrop provides null,
            LocalUiLocalizations provides PrismStrings,
            LocalLiquidGlass provides LiquidGlassScopeData(
                enabled = glassQuality != null,
                quality = glassQuality ?: LiquidGlassQuality.Ultra,
            ),
        ) {
            com.prismui.Theme(themeData) {
                MediaQueryScope {
                    LiquidGlassHost(enabled = glassQuality != null) {
                        content()
                    }
                }
            }
        }
    }

    @Composable override fun palette(): Palette {
        val cs = com.prismui.Theme.colorScheme
        val dark = cs.brightness == Brightness.Dark
        val surface = SurfaceLevel.Page.colorOf(cs)
        val card = SurfaceLevel.Card.colorOf(cs)
        val cardHigh = SurfaceLevel.Block.colorOf(cs)
        val soft = lerp(card, cs.primary, if (dark) 0.22f else 0.12f)
        return Palette(
            surface = surface,
            card = card,
            cardHigh = cardHigh,
            primary = cs.primary,
            primarySoft = soft,
            onPrimary = cs.onPrimary,
            text = cs.onSurface,
            muted = cs.onSurfaceVariant,
            divider = cs.outlineVariant,
            error = cs.error,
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
        val cs = com.prismui.Theme.colorScheme
        val pageBg = SurfaceLevel.Page.colorOf(cs)
        val rail = LocalPodsLayout.current.rail
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val bottomPad = when {
            rail || tabs.isEmpty() -> 0.dp
            floating -> navBottom + 84.dp
            else -> navBottom + 80.dp
        }
        Box(Modifier.fillMaxSize().background(pageBg)) {
            GlassOrder(0) {
                GlassBackdrop(underlay = pageBg) { backdropMod ->
                    Box(Modifier.fillMaxSize().then(backdropMod)) {
                        body(PaddingValues(bottom = bottomPad))
                    }
                }
            }
            if (!rail && tabs.isNotEmpty()) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    GlassOrder(2) {
                        AnimatedDock(dockVisible, dockPeekProgress, floating, 10.dp, selected, select) { selectTab ->
                            if (floating) {
                                val destinations = remember(tabs) {
                                    tabs.mapIndexed { idx, tab ->
                                        NavigationDockDestination(PrismTabGlyphs.forTab(idx), tab.title)
                                    }
                                }
                                val dockHeight = NavigationDockDefaults.height().dp
                                FloatingNavigationBar(
                                    destinations = destinations,
                                    selectedIndex = selected.coerceIn(tabs.indices),
                                    onSelected = selectTab,
                                    modifier = Modifier.widthIn(max = 320.dp).height(dockHeight),
                                )
                            } else {
                                val destinations = remember(tabs) {
                                    tabs.map { tab ->
                                        NavigationDestination(
                                            icon = {
                                                Icon(
                                                    imageVector = tab.icon,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(22.dp),
                                                    tint = LocalIconTheme.current.color ?: cs.onSurfaceVariant,
                                                )
                                            },
                                            label = tab.title,
                                        )
                                    }
                                }
                                NavigationBar(
                                    destinations = destinations,
                                    selectedIndex = selected.coerceIn(tabs.indices),
                                    onDestinationSelected = selectTab,
                                )
                            }
                        }
                    }
                }
            }
            if (rail && tabs.isNotEmpty()) {
                GlassOrder(2) {
                    TabletNavigationRail(tabs, selected, floating, select, dockVisible, dockPeekProgress)
                }
            }
            GlassOrder(3) {
                PrismFloatingBanner(bannerText, Modifier.align(Alignment.TopCenter))
            }
        }
    }

    @Composable private fun PrismFloatingBanner(text: String?, modifier: Modifier = Modifier) {
        val cs = com.prismui.Theme.colorScheme
        val glassOn = LocalLiquidGlass.current.enabled
        AnimatedBanner(text, modifier) { message ->
            val content: @Composable () -> Unit = {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(7.dp).background(cs.primary, CircleShape))
                    Label(message, size = 13, color = cs.onSurface, bold = true, maxLines = 2)
                }
            }
            if (glassOn) {
                val pane = rememberLiquidGlassPane()
                val glassCtx = rememberGlassContext()
                Box(
                    Modifier
                        .liquidGlassPane(pane)
                        .drawWithContent {
                            drawLiquidGlass(
                                state = pane,
                                context = glassCtx,
                                rect = Rect(Offset.Zero, size),
                                shape = LiquidGlassShape.Corners(AppRadius.full),
                                style = LiquidGlassStyle.banner(cs),
                                shadows = menuShadowsOf(cs),
                            )
                            drawContent()
                        },
                ) { content() }
            } else {
                Box(
                    Modifier
                        .shadow(8.dp, CircleShape, ambientColor = cs.shadow.copy(alpha = 0.16f))
                        .background(SurfaceLevel.floatingOf(cs).colorOf(cs), CircleShape)
                        .border(0.6.dp, cs.outlineVariant.copy(alpha = 0.5f), CircleShape),
                ) { content() }
            }
        }
    }

    @Composable override fun rememberPageBarState(): PageBarState {
        val bar = remember { PrismBarScrollState() }
        return remember(bar) { PrismBarState(bar) }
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
        val cs = com.prismui.Theme.colorScheme
        val glassOn = LocalLiquidGlass.current.enabled
        val density = LocalDensity.current
        val barState = LocalPrismBarState.current ?: remember { PrismBarScrollState() }
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val compactBarHeight = 52.dp
        val largeExtraHeight = if (headerStyle == HeaderStyle.Large) 46.dp else 0.dp
        val maxCollapsePx = with(density) { largeExtraHeight.toPx() }
        val canCollapse = headerStyle == HeaderStyle.Large && compactTitleAlpha == null

        val connection = remember(barState, maxCollapsePx, canCollapse) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (!canCollapse || available.y >= 0f) return Offset.Zero
                    val prev = barState.collapsePx
                    val next = (prev - available.y).coerceIn(0f, maxCollapsePx)
                    barState.collapsePx = next
                    val consumed = prev - next
                    return Offset(0f, consumed)
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    barState.scrolledPx = (barState.scrolledPx - consumed.y).coerceAtLeast(0f)
                    if (!canCollapse || available.y <= 0f) return Offset.Zero
                    val prev = barState.collapsePx
                    val next = (prev - available.y).coerceIn(0f, maxCollapsePx)
                    barState.collapsePx = next
                    return Offset(0f, prev - next)
                }
            }
        }

        val collapseFraction = if (maxCollapsePx > 0f) (barState.collapsePx / maxCollapsePx).coerceIn(0f, 1f) else 1f
        val currentExtraDp = with(density) { (maxCollapsePx - barState.collapsePx.coerceIn(0f, maxCollapsePx)).toDp() }
        val totalBarHeight = statusTop + compactBarHeight + currentExtraDp
        val pageBg = SurfaceLevel.Page.colorOf(cs)
        val scrolledBg = SurfaceLevel.Card.colorOf(cs)
        val alpha = compactTitleAlpha?.invoke() ?: if (headerStyle == HeaderStyle.Large) {
            ((collapseFraction - 0.55f) / 0.45f).coerceIn(0f, 1f)
        } else 1f
        val barFillAlpha = when (headerStyle) {
            HeaderStyle.Compact -> compactTitleAlpha?.invoke() ?: 0.96f
            HeaderStyle.Large -> (collapseFraction * 0.96f).coerceIn(0f, 0.96f)
            HeaderStyle.None -> 0f
        }
        val useGlassBar = glassOn && compactBarColor == null && barFillAlpha > 0.01f
        val barPane = if (glassOn && compactBarColor == null) rememberLiquidGlassPane() else null
        val barGlassCtx = if (glassOn && compactBarColor == null) rememberGlassContext() else null
        val solidBarColor = (compactBarColor ?: lerp(pageBg, scrolledBg, collapseFraction)).copy(
            alpha = if (compactBarColor != null) alpha else barFillAlpha,
        )

        Box(Modifier.fillMaxSize()) {
            body(PaddingValues(top = statusTop + compactBarHeight + largeExtraHeight), Modifier.nestedScroll(connection))
            GlassOrder(1) {
                val barChromeMod = if (useGlassBar && barPane != null && barGlassCtx != null) {
                    Modifier
                        .liquidGlassPane(barPane)
                        .drawWithContent {
                            drawLiquidGlass(
                                state = barPane,
                                context = barGlassCtx,
                                rect = Rect(Offset.Zero, size),
                                shape = LiquidGlassShape.Corners(CornerRadii.ZERO),
                                style = LiquidGlassStyle.regular(cs),
                                opacity = barFillAlpha,
                            )
                            drawContent()
                        }
                } else {
                    Modifier.background(solidBarColor)
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .height(totalBarHeight)
                        .then(barChromeMod)
                        .padding(top = statusTop),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(compactBarHeight)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (back != null) {
                            TonalButtonTheme(size = TonalButtonSize.Bar) {
                                ElasticPress {
                                    com.prismui.IconButton(
                                        onPressed = back,
                                        tooltip = tr("返回", "Back"),
                                        modifier = Modifier.semantics { contentDescription = tr("返回", "Back") },
                                        icon = { GlyphIcon(Glyphs.chevronBack, size = 22f, color = cs.onSurface) },
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.width(8.dp))
                        }
                        Box(Modifier.weight(1f), contentAlignment = if (back != null) Alignment.CenterStart else Alignment.Center) {
                            val hideCompactSemantics = headerStyle == HeaderStyle.Large && alpha <= 0.05f
                            Text(
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = AppTextStyle.Headline.of().copy(color = cs.onSurface),
                                modifier = Modifier
                                    .padding(horizontal = if (back != null) 6.dp else 0.dp)
                                    .alpha(alpha)
                                    .then(if (hideCompactSemantics) Modifier.clearAndSetSemantics {} else Modifier),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
                    }
                    if (headerStyle == HeaderStyle.Large && currentExtraDp > 1.dp) {
                        val largeAlpha = (1f - collapseFraction * 1.5f).coerceIn(0f, 1f)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(currentExtraDp)
                                .padding(horizontal = 20.dp)
                                .graphicsLayer {
                                    this.alpha = largeAlpha
                                    translationY = -barState.collapsePx * 0.2f
                                }
                                .then(if (largeAlpha <= 0.05f) Modifier.clearAndSetSemantics {} else Modifier),
                            contentAlignment = Alignment.BottomStart,
                        ) {
                            Text(
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = AppTextStyle.LargeTitle.of(emphasized = true).copy(color = cs.onSurface),
                                modifier = Modifier.padding(bottom = 6.dp),
                            )
                        }
                    }
                }
            }
            if (barFillAlpha > 0.4f) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = totalBarHeight)
                        .height(0.5.dp)
                        .background(cs.outlineVariant.copy(alpha = 0.5f * barFillAlpha)),
                )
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
        val cs = com.prismui.Theme.colorScheme
        val glassOn = LocalLiquidGlass.current.enabled
        DashboardPull(enabled, refreshing, refresh, content) { offset, fraction ->
            val desc = if (refreshing) tr("正在刷新", "Refreshing") else tr("下拉刷新", "Pull to refresh")
            val indicatorAlpha = if (refreshing) 1f else (fraction * 1.35f).coerceIn(0f, 1f)
            val indicatorScale = if (refreshing) 1f else (0.76f + 0.24f * fraction.coerceIn(0f, 1f))
            val pane = if (glassOn) rememberLiquidGlassPane() else null
            val glassCtx = if (glassOn) rememberGlassContext() else null
            val surfaceMod = if (glassOn && pane != null && glassCtx != null) {
                Modifier
                    .liquidGlassPane(pane)
                    .drawWithContent {
                        drawLiquidGlass(
                            state = pane,
                            context = glassCtx,
                            rect = Rect(Offset.Zero, size),
                            shape = LiquidGlassShape.Corners(AppRadius.full),
                            style = LiquidGlassStyle.regular(cs),
                            shadows = menuShadowsOf(cs),
                        )
                        drawContent()
                    }
            } else {
                Modifier
                    .shadow(8.dp, CircleShape, ambientColor = cs.shadow.copy(alpha = 0.16f))
                    .background(SurfaceLevel.floatingOf(cs).colorOf(cs), CircleShape)
                    .border(0.6.dp, cs.outlineVariant.copy(alpha = 0.45f), CircleShape)
            }
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topPadding + 8.dp)
                    .graphicsLayer {
                        translationY = offset * 0.55f - 14.dp.toPx() * (1f - indicatorAlpha)
                        alpha = indicatorAlpha
                        scaleX = indicatorScale
                        scaleY = indicatorScale
                    }
                    .size(40.dp)
                    .semantics { contentDescription = desc }
                    .then(surfaceMod),
                contentAlignment = Alignment.Center,
            ) {
                if (refreshing) {
                    ActivityIndicator(size = 20f, color = cs.primary)
                } else {
                    Canvas(Modifier.size(18.dp).graphicsLayer { rotationZ = fraction * 220f }) {
                        val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                        drawCircle(cs.outlineVariant.copy(alpha = 0.4f), style = stroke)
                        drawArc(
                            color = cs.primary,
                            startAngle = -90f,
                            sweepAngle = (fraction * 280f).coerceAtLeast(24f),
                            useCenter = false,
                            style = stroke,
                        )
                    }
                }
            }
        }
    }

    override val panelRadius = 20.dp

    @Composable override fun Panel(
        modifier: Modifier,
        shape: RoundedCornerShape?,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        val cs = com.prismui.Theme.colorScheme
        val fill = SurfaceLevel.Card.colorOf(cs)
        val clipShape = shape ?: AppShape.all(panelRadius.value).asShape()
        val borderMod = if (LocalPrismPureBlack.current) {
            Modifier.border(0.6.dp, cs.outlineVariant.copy(alpha = 0.5f), clipShape)
        } else Modifier
        Column(
            modifier
                .fillMaxWidth()
                .then(borderMod)
                .clip(clipShape)
                .background(fill),
            content = content,
        )
    }

    @Composable override fun SectionTitle(title: String) {
        val cs = com.prismui.Theme.colorScheme
        Text(
            text = title,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
            style = AppTextStyle.Footnote.of(emphasized = true),
            color = cs.onSurfaceVariant,
        )
    }

    @Composable override fun Divider(inset: Int) {
        val cs = com.prismui.Theme.colorScheme
        HorizontalDivider(
            modifier = Modifier.padding(start = inset.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = cs.outlineVariant.copy(alpha = 0.65f),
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
        val cs = com.prismui.Theme.colorScheme
        Text(
            text = text,
            modifier = modifier,
            color = if (color == Color.Unspecified) cs.onSurface else color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                fontSize = size.sp,
                lineHeight = (size * 1.34f).sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }

    @Composable private fun PrismRow(
        title: String,
        summary: String? = null,
        icon: Int? = null,
        enabled: Boolean = true,
        titleColor: Color = com.prismui.Theme.colorScheme.onSurface,
        role: Role? = null,
        selectedState: Boolean? = null,
        onClick: (() -> Unit)? = null,
        value: String? = null,
        valueColor: Color = com.prismui.Theme.colorScheme.onSurfaceVariant,
        trailing: @Composable RowScope.() -> Unit = {},
    ) {
        val cs = com.prismui.Theme.colorScheme
        val textAlpha = if (enabled) 1f else 0.38f
        val semMod = if (selectedState != null) {
            Modifier.semantics {
                if (role != null) this.role = role
                this.selected = selectedState
            }
        } else Modifier
        Row(
            Modifier
                .fillMaxWidth()
                .then(semMod)
                .prismRowClickable(enabled = enabled, role = role, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) {
                DetailIcon(icon, Modifier.alpha(if (enabled) 1f else 0.38f))
            }
            val labels: @Composable () -> Unit = {
                Text(
                    text = title,
                    color = titleColor.copy(alpha = textAlpha),
                    style = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
                )
                if (!summary.isNullOrBlank()) {
                    Text(
                        text = summary,
                        color = cs.onSurfaceVariant.copy(alpha = textAlpha),
                        style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
                    )
                }
            }
            if (value.isNullOrBlank()) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { labels() }
            } else {
                BoxWithConstraints(Modifier.weight(1f)) {
                    val measure = rememberTextMeasurer()
                    val titleWidth = measure.measure(title, TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium), maxLines = 1).size.width
                    val valueWidth = measure.measure(value, TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1).size.width
                    val current: @Composable () -> Unit = {
                        Text(
                            text = value,
                            color = valueColor.copy(alpha = textAlpha),
                            style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
                        )
                    }
                    if (titleWidth + valueWidth + with(LocalDensity.current) { 12.dp.toPx() } <= constraints.maxWidth) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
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
            }
            trailing()
        }
    }

    @Composable override fun Info(title: String, summary: String?, value: String?, icon: Int?, locked: Boolean, enabled: Boolean) {
        val cs = com.prismui.Theme.colorScheme
        PrismRow(title = title, summary = summary, icon = icon, enabled = enabled, value = value) {
            if (locked) {
                Glyph(R.drawable.ic_detail_lock, cs.onSurfaceVariant, 16.dp)
            }
        }
    }

    @Composable override fun Link(title: String, summary: String?, enabled: Boolean, icon: Int?, click: () -> Unit) {
        val cs = com.prismui.Theme.colorScheme
        PrismRow(
            title = title,
            summary = summary,
            icon = icon,
            enabled = enabled,
            onClick = if (enabled) click else null,
        ) {
            GlyphIcon(
                Glyphs.chevronForward,
                size = 18f,
                color = cs.onSurfaceVariant.copy(alpha = if (enabled) 0.75f else 0.35f),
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
        val cs = com.prismui.Theme.colorScheme
        PrismRow(
            title = title,
            summary = summary,
            icon = icon,
            enabled = enabled,
            titleColor = if (destructive) cs.error else cs.primary,
            role = Role.Button,
            onClick = if (enabled) click else null,
        )
    }

    @Composable override fun CheckMark(checked: Boolean, enabled: Boolean) {
        Box(Modifier.alpha(if (enabled) 1f else 0.38f)) {
            SelectionCheck(visible = checked)
        }
    }

    @Composable override fun Thumb(checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
        Switch(
            value = checked,
            onChanged = if (enabled) change else null,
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
        PrismRow(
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
        PrismRow(
            title = title,
            summary = summary,
            icon = icon,
            enabled = enabled,
            role = Role.Checkbox,
            onClick = if (enabled) ({ change(!checked) }) else null,
        ) {
            com.prismui.Checkbox(
                value = checked,
                onChanged = if (enabled) ({ next -> change(next == true) }) else null,
            )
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
        PrismRow(
            title = title,
            summary = summary,
            icon = icon,
            enabled = enabled,
            role = Role.RadioButton,
            selectedState = selected,
            onClick = if (enabled) click else null,
        ) {
            Box(Modifier.alpha(if (enabled) 1f else 0.38f)) {
                SelectionCheck(visible = selected)
            }
        }
    }

    @Composable override fun Segments(labels: List<String>, selected: Int, modifier: Modifier, select: (Int) -> Unit) {
        if (labels.isEmpty()) return
        val safeSelected = selected.coerceIn(labels.indices)
        val pairs = remember(labels) { labels.mapIndexed { idx, label -> idx to label } }
        SegmentedControl(
            segments = pairs,
            value = safeSelected,
            onChanged = { next -> if (next != selected) select(next) },
            modifier = modifier.fillMaxWidth(),
        )
    }

    @Composable override fun Progress(progress: Float?, modifier: Modifier) {
        LinearProgressIndicator(modifier = modifier, value = progress)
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
        val cs = com.prismui.Theme.colorScheme
        if (style == ChoiceStyle.Inline && index in items.indices) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (!segmentsFit(items, maxWidth - 32.dp, 16.dp)) {
                    ChoiceRow(title, items, index, enabled, icon, ChoiceStyle.Menu, descriptions, select)
                } else {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (icon != null) DetailIcon(icon, Modifier.alpha(if (enabled) 1f else 0.38f))
                            Text(
                                text = title,
                                color = cs.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
                                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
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
            PrismRow(
                title = title,
                summary = if (useDialog && index in descriptions.indices) descriptions[index] else null,
                icon = icon,
                enabled = enabled,
                onClick = if (enabled) ({ open = true }) else null,
                value = currentLabel,
                valueColor = cs.primary,
            ) {
                GlyphIcon(
                    if (useDialog) Glyphs.chevronForward else Glyphs.picker,
                    size = 17f,
                    color = cs.onSurfaceVariant.copy(alpha = if (enabled) 0.75f else 0.35f),
                )
            }
            if (!useDialog) {
                AnchoredActionPopup(
                    open = open,
                    close = { open = false },
                    modifier = style.menuMaxHeight?.let { Modifier.heightIn(max = it) } ?: Modifier,
                ) {
                    val itemShape = AppShape.md.asShape()
                    items.forEachIndexed { idx, item ->
                        val chosen = idx == index
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(itemShape)
                                .prismRowClickable {
                                    open = false
                                    if (enabled) select(idx)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = item,
                                modifier = Modifier.weight(1f),
                                color = if (chosen) cs.primary else cs.onSurface,
                                style = TextStyle(
                                    fontSize = 15.sp,
                                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                            if (chosen) {
                                GlyphIcon(Glyphs.check, size = 17f, color = cs.primary)
                            }
                        }
                    }
                }
            }
        }
        if (useDialog && open) {
            Dialog(
                title = title,
                message = null,
                dismiss = { open = false },
                actions = {
                    Action(tr("取消", "Cancel"), Modifier.fillMaxWidth()) { open = false }
                },
            ) {
                items.forEachIndexed { idx, item ->
                    RadioRow(item, idx == index, descriptions.getOrNull(idx), enabled, null) {
                        open = false
                        if (enabled && idx != index) select(idx)
                    }
                }
            }
        }
    }

    @Composable override fun NumberWheel(value: Int, range: IntRange, label: (Int) -> String, change: (Int) -> Unit) {
        val cs = com.prismui.Theme.colorScheme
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
                    .clip(AppShape.md.asShape())
                    .background(cs.primaryContainer.copy(alpha = 0.5f)),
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
                            color = if (active) cs.primary else cs.onSurfaceVariant,
                            style = TextStyle(
                                fontSize = if (active) 18.sp else 15.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            ),
                        )
                    }
                }
            }
        }
    }

    @Composable override fun Action(
        title: String,
        modifier: Modifier,
        enabled: Boolean,
        primary: Boolean,
        click: () -> Unit,
    ) {
        val cs = com.prismui.Theme.colorScheme
        val style = if (primary) {
            ButtonStyle.from(
                minimumSize = Size(48f, 48f),
                padding = EdgeInsets.symmetric(horizontal = 16f, vertical = 10f),
            )
        } else {
            ButtonStyle.from(
                backgroundColor = SurfaceLevel.Block.colorOf(cs),
                foregroundColor = cs.onSurface,
                minimumSize = Size(48f, 48f),
                padding = EdgeInsets.symmetric(horizontal = 16f, vertical = 10f),
            )
        }
        FilledButton(
            onPressed = if (enabled) click else null,
            modifier = modifier,
            style = style,
        ) {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontSize = 15.sp,
                    fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                ),
            )
        }
    }

    @Suppress("DEPRECATION")
    @Composable override fun Input(title: String, value: String, change: (String) -> Unit) {
        val cs = com.prismui.Theme.colorScheme
        var focused by remember { mutableStateOf(false) }
        val fieldShape = AppShape.md.asShape()
        val borderColor by animateColorAsState(
            targetValue = if (focused) cs.primary else cs.outlineVariant.copy(alpha = 0.5f),
            animationSpec = tween(150),
            label = "PrismInputBorder",
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(fieldShape)
                .background(SurfaceLevel.Block.colorOf(cs).copy(alpha = if (focused) 0.72f else 0.5f))
                .border(if (focused) 1.4.dp else 0.7.dp, borderColor, fieldShape)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    color = if (focused) cs.primary else cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = change,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = cs.onSurface,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    cursorBrush = SolidColor(cs.primary),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { focused = it.isFocused }
                        .padding(vertical = 2.dp),
                )
                if (focused && value.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .prismRowClickable(role = Role.Button) { change("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        GlyphIcon(Glyphs.clearField, size = 18f, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable override fun Range(
        title: String,
        index: Int,
        values: List<String>,
        enabled: Boolean,
        commit: (Int) -> Unit,
    ) {
        if (values.size < 2) return Info(title, null, values.firstOrNull() ?: "—", enabled = enabled)
        val cs = com.prismui.Theme.colorScheme
        var draft by remember(values, enabled) { mutableStateOf<Int?>(null) }
        val shown = (draft ?: index).coerceIn(values.indices)
        val gesture = remember(values, enabled) { SliderCommit() }
        val haptics = LocalHapticFeedback.current
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    color = cs.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                )
                Text(
                    text = values[shown],
                    color = cs.primary.copy(alpha = if (enabled) 1f else 0.45f),
                    style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            Slider(
                value = shown.toFloat(),
                min = 0f,
                max = values.lastIndex.toFloat(),
                divisions = (values.size - 1).takeIf { it > 1 },
                onChanged = if (enabled) { nextFloat ->
                    val next = nextFloat.roundToInt().coerceIn(values.indices)
                    haptics.slider(draft ?: shown, next, values.lastIndex)
                    draft = next
                } else null,
                onChangeEnd = {
                    val next = draft
                    draft = null
                    if (gesture.accept() && enabled && next != null && next != index) commit(next)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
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
            )
        }
    }

    @Composable override fun Confirmation(
        title: String,
        message: String,
        dismiss: () -> Unit,
        destructiveLabel: String?,
        confirm: () -> Unit,
    ) {
        val cs = com.prismui.Theme.colorScheme
        Dialog(
            title = title,
            message = message,
            dismiss = dismiss,
            actions = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Action(tr("取消", "Cancel"), Modifier.weight(1f), click = dismiss)
                    if (destructiveLabel == null) {
                        Action(tr("确认", "Confirm"), Modifier.weight(1f), primary = true, click = confirm)
                    } else {
                        FilledButton(
                            onPressed = confirm,
                            modifier = Modifier.weight(1f),
                            style = ButtonStyle.from(
                                backgroundColor = cs.statusFills.error.copy(alpha = 0.14f),
                                foregroundColor = cs.error,
                                minimumSize = Size(48f, 48f),
                                padding = EdgeInsets.symmetric(horizontal = 14f, vertical = 10f),
                            ),
                        ) {
                            Text(
                                text = destructiveLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                            )
                        }
                    }
                }
            },
        ) {}
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable override fun Dialog(
        title: String,
        message: String?,
        dismiss: () -> Unit,
        actions: (@Composable () -> Unit)?,
        content: @Composable () -> Unit,
    ) {
        val cs = com.prismui.Theme.colorScheme
        val dark = cs.brightness == Brightness.Dark
        val cardShape = AppShape.all(AppCorner.alert).asShape()
        val rimColor = if (dark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.7f)
        val body = windowContent {
            Box(
                Modifier
                    .dialogSafeArea()
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .shadow(22.dp, cardShape, ambientColor = cs.shadow.copy(alpha = if (dark) 0.42f else 0.2f))
                    .clip(cardShape)
                    .background(SurfaceLevel.floatingOf(cs).colorOf(cs))
                    .border(0.7.dp, rimColor, cardShape),
            ) {
                Box(Modifier.padding(22.dp)) {
                    DialogBody(
                        actions = actions,
                        heading = {
                            if (title.isNotBlank()) {
                                Text(
                                    text = title,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                    color = cs.onSurface,
                                    style = TextStyle(
                                        fontSize = 18.sp,
                                        lineHeight = 24.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                    ),
                                )
                            }
                        },
                    ) {
                        if (!message.isNullOrBlank()) {
                            Text(
                                text = message,
                                modifier = Modifier.fillMaxWidth(),
                                color = cs.onSurfaceVariant,
                                style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center),
                            )
                        }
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
