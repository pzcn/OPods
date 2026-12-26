package dev.pedroz.opods

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun Screen.AboutScreen(scroll: ScrollState) {
    // Keep the brand palette local to About, preserving the active renderer and day/night mode.
    val appearance = Appearance(
        dark = colors.surface.luminance() < .35f,
        seed = Color(DEFAULT_SEED_COLOR),
        style = "vivid",
        black = false,
        glass = LocalGlassMode.current,
    )
    kit.Theme(appearance) { AboutContent(scroll) }
}

@Composable
private fun Screen.AboutContent(scroll: ScrollState) {
    val c = colors
    val haptic = LocalHapticFeedback.current
    var heroHeight by remember { mutableIntStateOf(0) }
    var overScrollOffset by remember { mutableFloatStateOf(0f) }
    var taps by remember { mutableIntStateOf(0) }
    val gapPx = with(LocalDensity.current) { 10.dp.roundToPx() }
    val scrollSpan = (heroHeight + gapPx).coerceAtLeast(1)
    val scrollProgress by remember(scroll, scrollSpan) {
        derivedStateOf {
            if (heroHeight <= 0) 0f else (scroll.value.toFloat() / scrollSpan).coerceIn(0f, 1f)
        }
    }
    val showTopTitle by remember(scroll, scrollSpan) {
        derivedStateOf { scrollProgress >= 0.45f }
    }
    val topTitleAlpha by animateFloatAsState(
        targetValue = if (showTopTitle) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "AboutTopTitleAlpha",
    )

    val version = env.str("appVersion", BuildConfig.VERSION_NAME)
    fun open(path: String) = command("openGitHub", "url" to "https://github.com/$path")
    fun tapVersion() {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        taps++
        if (taps >= 7) {
            taps = 0
            go(Page.Debug)
        } else if (taps >= 4) {
            val n = 7 - taps
            message(tr("再点击 $n 次打开调试设置", "$n more taps for debug settings"))
        }
    }

    kit.PageFrame(
        title = Page.About.title,
        headerStyle = HeaderStyle.Compact,
        back = back,
        actions = {},
        compactTitleAlpha = { topTitleAlpha },
        overScroll = false,
    ) { innerPadding, scrollModifier ->
        val topPad = innerPadding.calculateTopPadding()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val bottomPad = navBottom + 28.dp
        BoxWithConstraints(Modifier.fillMaxSize().background(c.surface), contentAlignment = Alignment.TopCenter) {
            val density = LocalDensity.current
            val viewportHeight = maxHeight
            val viewportPx = with(density) { viewportHeight.roundToPx() }
            val topPx = with(density) { topPad.roundToPx() }
            val roomy = viewportHeight >= 560.dp && density.fontScale <= 1.3f
            val heroTop = if (roomy) 56.dp else 18.dp
            val heroBottom = if (roomy) 88.dp else 16.dp
            val canPin = roomy && (heroHeight == 0 || heroHeight + topPx <= viewportPx)
            val contentMinHeight = if (canPin) (viewportHeight - topPad - bottomPad).coerceAtLeast(0.dp) else 0.dp

            val signatureBackdrop = rememberLayerBackdrop(backgroundColor = c.surface)
            Box(Modifier.fillMaxSize().layerBackdrop(signatureBackdrop)) {
                AboutBackground(topPad + heroTop)
            }

            val miuixScrollMod = if (kit === MiuixKit) {
                Modifier
                    .scrollEndHaptic()
                    .overScrollVertical({ overScrollOffset = it })
            } else Modifier
            val overscrollFactory = if (kit === MiuixKit) null else LocalOverscrollFactory.current

            CompositionLocalProvider(LocalOverscrollFactory provides overscrollFactory) {
                Column(
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxSize()
                        .then(miuixScrollMod)
                        .then(scrollModifier)
                        .verticalScroll(scroll)
                        .padding(start = 16.dp, end = 16.dp, top = topPad, bottom = bottomPad),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Keep the hero pinned behind the scrolling cards on normal screens; on short screens scroll naturally.
                    AboutHeader(
                        version = version,
                        backdrop = signatureBackdrop,
                        topSpace = heroTop,
                        bottomSpace = heroBottom,
                        modifier = Modifier.fillMaxWidth().zIndex(0f).onSizeChanged { heroHeight = it.height }
                            .graphicsLayer {
                                translationY = if (canPin && heroHeight > 0) {
                                    scroll.value.toFloat().coerceAtMost(scrollSpan.toFloat()) - overScrollOffset
                                } else 0f
                            },
                        // A short viewport scrolls the links normally. Only a pinned header fades.
                        progress = { if (canPin) scrollProgress else 0f },
                        onVersion = ::tapVersion,
                        onLicense = { open("pzcn/OPods/blob/main/LICENSE") },
                    )
                    // Reserve at least one viewport below the hero so the cards always glide cleanly up to the top bar.
                    Box(Modifier.fillMaxWidth().zIndex(1f).heightIn(min = contentMinHeight)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Section(tr("项目", "Project"))
                                kit.Panel {
                                    kit.Link(
                                        tr("项目主页", "Project homepage"),
                                        "github.com/pzcn/OPods",
                                        icon = R.drawable.ic_dash_grid,
                                    ) { open("pzcn/OPods") }
                                    kit.Link(
                                        tr("问题反馈", "Report an issue"),
                                        tr("提交 Bug 或功能建议", "Submit a bug report or feature request"),
                                        icon = R.drawable.ic_control_chat,
                                    ) { open("pzcn/OPods/issues") }
                                    kit.Link(
                                        Page.Licenses.title,
                                        tr("GPL-3.0 · 第三方开源组件许可", "GPL-3.0 · Open source licenses"),
                                        icon = R.drawable.ic_dash_guide,
                                    ) { go(Page.Licenses) }
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Section(tr("致谢", "Credits"))
                                kit.Panel {
                                    kit.Link(
                                        "Miuix",
                                        "compose-miuix-ui/miuix",
                                        icon = R.drawable.ic_dash_theme,
                                    ) { open("compose-miuix-ui/miuix") }
                                    kit.Link(
                                        "HeyMelody for Windows",
                                        "swift-lee/heymelody-windows",
                                        icon = R.drawable.ic_card_laptop,
                                    ) { open("swift-lee/heymelody-windows") }
                                }
                            }
                            BasicText(
                                text = tr("独立开发，与设备厂商无隶属关系。", "Independently developed. Unaffiliated with the manufacturers."),
                                style = TextStyle(fontSize = 12.sp, color = c.muted, textAlign = TextAlign.Center),
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Screen.AboutHeader(
    version: String,
    backdrop: Backdrop,
    topSpace: Dp,
    bottomSpace: Dp,
    modifier: Modifier,
    progress: () -> Float,
    onVersion: () -> Unit,
    onLicense: () -> Unit,
) {
    val c = colors
    Column(
        modifier = modifier.padding(top = topSpace, bottom = bottomSpace, start = 8.dp, end = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(88.dp)
                .graphicsLayer {
                    val p = ((progress() - 0.35f) / 0.15f).coerceIn(0f, 1f)
                    alpha = 1f - p
                    scaleX = 1f - p * 0.05f
                    scaleY = 1f - p * 0.05f
                },
        ) {
            BrandIcon(86.dp)
        }

        val signatureVisible by remember(progress) { derivedStateOf { progress() < .35f } }
        GlassWordmark(
            width = 166.dp,
            durationMillis = 1550,
            backdrop = backdrop,
            visible = signatureVisible,
            modifier = Modifier
                .padding(top = 10.dp, bottom = 2.dp)
                .graphicsLayer {
                    val p = ((progress() - 0.20f) / 0.15f).coerceIn(0f, 1f)
                    alpha = 1f - p
                    scaleX = 1f - p * 0.05f
                    scaleY = 1f - p * 0.05f
                },
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val p = ((progress() - 0.05f) / 0.15f).coerceIn(0f, 1f)
                    alpha = 1f - p
                    scaleX = 1f - p * 0.05f
                    scaleY = 1f - p * 0.05f
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val interactive by remember(progress) { derivedStateOf { progress() < .20f } }
            FlowRow(
                horizontalArrangement = Arrangement.Center,
                verticalArrangement = Arrangement.Center,
            ) {
                BasicText(
                    text = version,
                    style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.muted, textAlign = TextAlign.Center),
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = interactive, onClick = onVersion)
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                )
                BasicText(
                    text = "GPL-3.0 ↗",
                    style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.primary),
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = interactive, onClick = onLicense)
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                )
            }
            BasicText(
                text = tr("OPPO 与一加耳机伴侣", "Companion for OPPO and OnePlus earbuds"),
                style = TextStyle(fontSize = 13.sp, color = c.muted.copy(alpha = .82f), textAlign = TextAlign.Center),
            )
        }
    }
}

@Composable
private fun AboutBackground(brandTop: Dp) {
    val primary = colors.primary
    val dark = colors.surface.luminance() < .35f
    // Carry the two mist colours through the spaces between cards.
    val wash = remember(primary, dark) {
        val key = mistTint(primary, -8f, dark)
        val fill = mistTint(primary, 32f, dark)
        Brush.linearGradient(
            0f to key.copy(if (dark) .24f else .17f),
            .42f to fill.copy(if (dark) .20f else .14f),
            .76f to key.copy(if (dark) .085f else .06f),
            1f to fill.copy(if (dark) .18f else .12f),
        )
    }
    Box(Modifier.fillMaxSize().background(wash))

    // Anchor the centre of the welcome mist just below the wordmark, independent of
    // the height of the scrollable credits or a wrapped version line.
    Box(
        Modifier.fillMaxWidth().padding(top = (brandTop - 34.dp).coerceAtLeast(0.dp))
            .wrapContentHeight(Alignment.Top, unbounded = true).height(440.dp)
            .graphicsLayer(),
    ) {
        MistLayer(style = 0, speed = .28f)
    }
}
