package dev.pedroz.opods

import android.animation.ValueAnimator
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class GuideSlide(val title: String, val body: String)

private fun guidePhase(t: Float, start: Float, end: Float): Float {
    if (end <= start) return if (t >= end) 1f else 0f
    return EaseInOutCubic.transform(((t - start) / (end - start)).coerceIn(0f, 1f))
}

@Composable internal fun Screen.QuickGuideScreen(
    standalone: Boolean,
    onDone: () -> Unit,
    onBack: (() -> Unit)? = null,
    active: Boolean = true,
) {
    val slides = listOf(
        GuideSlide(
            tr("添加耳机", "Add your earbuds"),
            tr(
                "先在系统蓝牙中连接耳机，再回到 OPods 点「添加耳机」。",
                "Connect your earbuds in Bluetooth settings, then tap “Add earbuds” in OPods.",
            ),
        ),
        GuideSlide(
            tr("自定义首页", "Make it yours"),
            tr(
                "点首页右上角的铅笔添加或移除卡片，长按卡片拖动排序。",
                "Tap the pencil to add or remove dashboard cards. Touch and hold to rearrange them.",
            ),
        ),
        GuideSlide(
            tr("随时掌控", "Quick controls"),
            tr(
                "展开通知查看电量和快捷操作，也可以把耳机小组件添加到桌面。",
                "Expand the notification for battery levels and shortcuts, or add a home screen widget.",
            ),
        ),
    )
    val pagerState = rememberPagerState(pageCount = { slides.size })
    val scope = rememberCoroutineScope()
    val reduced = !ValueAnimator.areAnimatorsEnabled()
    val current = pagerState.currentPage
    val last = current == slides.lastIndex
    var previewing by remember { mutableStateOf(false) }

    fun goTo(target: Int, duration: Int = 360) {
        scope.launch {
            try {
                if (reduced) pagerState.scrollToPage(target)
                else pagerState.animateScrollToPage(target, animationSpec = tween(duration, easing = EaseInOutCubic))
            } finally {
                previewing = false
            }
        }
    }

    val handleBack: (() -> Unit)? = when {
        current > 0 -> { { goTo(current - 1) } }
        standalone -> onDone
        else -> onBack
    }
    // An offset below half a page keeps the pager on its current step and keeps the
    // nested back handler enabled, even when previewing the first slide.
    PredictiveBackHandler(enabled = active && !readOnly && !LocalPageLeaving.current && current > 0) { events ->
        val origin = pagerState.currentPage
        val speed = BackGestureSpeed()
        try {
            events.collect { event ->
                speed.add(event)
                if (!reduced && origin > 0) {
                    previewing = true
                    pagerState.scrollToPage(origin, -.48f * event.progress.coerceIn(0f, 1f))
                }
            }
            if (origin > 0 && pagerState.currentPage == origin) {
                val duration = if (previewing) {
                    BackMotion.Slide.settleMillis(-pagerState.currentPageOffsetFraction, speed.release())
                } else 360
                goTo(origin - 1, duration)
            }
        } catch (_: CancellationException) {
            if (previewing) goTo(origin, 155)
        }
    }

    IntroPanels(
        modifier = Modifier.fillMaxSize().background(colors.surface).blockStepInput(previewing),
        leading = {
            Crossfade(current, animationSpec = tween(if (reduced) 0 else 180), label = "GuideScene") { index ->
                val t = guideAnimation(index, current, reduced, previewing)
                BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
                    GuideArt(index, t, Modifier.fillMaxSize(), maxWidth, maxHeight)
                }
            }
        },
    ) {
        val layout = LocalPodsLayout.current
        val divided = layout.split || layout.tabletop
        val tight = layout.tabletop && maxHeight < 340.dp
        Column(
            Modifier.statusBarsPadding().widthIn(max = 528.dp).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (handleBack != null) {
                    DetailAction(R.drawable.ic_sub_back, tr("返回", "Back"), handleBack)
                }
                kit.Label(
                    if (standalone) tr("使用指南", "User guide") else tr("快速上手", "Quick start"),
                    Modifier.weight(1f).padding(start = 6.dp),
                    size = 21,
                    color = colors.text,
                    bold = true,
                    maxLines = 1,
                )
                if (!standalone && !last) {
                    kit.Label(
                        tr("跳过", "Skip"),
                        Modifier.clip(CircleShape).clickable(onClick = onDone)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        size = 14,
                        color = colors.muted,
                        bold = true,
                    )
                }
            }

            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !previewing,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { pageIndex ->
                val t = if (divided) null else guideAnimation(pageIndex, current, reduced, previewing)
                GuideSlidePage(pageIndex, slides[pageIndex], t)
            }

            val pageLabel = tr("第 ${current + 1} 页，共 ${slides.size} 页", "Page ${current + 1} of ${slides.size}")
            Row(
                Modifier.semantics(mergeDescendants = true) { contentDescription = pageLabel },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(slides.size) { index ->
                    val active = index == current
                    val width by animateDpAsState(
                        targetValue = if (active) 22.dp else 7.dp,
                        animationSpec = if (reduced) tween(0) else tween(220, easing = EaseOutCubic),
                        label = "GuideDotWidth",
                    )
                    Box(
                        Modifier
                            .size(width = width, height = 7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (active) colors.primary else colors.muted.copy(alpha = 0.25f)),
                    )
                }
            }

            Box(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(
                    start = 24.dp, end = 24.dp,
                    top = if (tight) 8.dp else 24.dp, bottom = if (tight) 8.dp else 20.dp,
                ),
            ) {
                kit.Action(
                    if (last) tr("完成", "Done") else tr("下一步", "Next"),
                    Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    primary = true,
                ) {
                    if (last) onDone() else goTo(current + 1)
                }
            }
        }
    }
}

@Composable private fun guideAnimation(index: Int, current: Int, reduced: Boolean, previewing: Boolean): Float {
    val anim = remember(index) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(current == index, reduced) {
        if (current == index) {
            if (reduced || previewing) {
                anim.snapTo(1f)
            } else {
                anim.snapTo(0f)
                anim.animateTo(1f, tween(2100, easing = LinearEasing))
            }
        }
    }
    return if (previewing && index < current) 1f else anim.value
}

@Composable private fun GuideArt(pageIndex: Int, t: Float, modifier: Modifier, width: Dp, height: Dp) {
    val scale = minOf(height / 232.dp, width / 304.dp).coerceIn(0f, 1.25f)
    Box(modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        // Lay out the illustration at its design size before scaling the entire scene.
        Box(Modifier.requiredSize(304.dp, 232.dp).graphicsLayer { scaleX = scale; scaleY = scale }) {
            GuideIllustration(pageIndex, t)
        }
    }
}

@Composable private fun GuideSlidePage(pageIndex: Int, slide: GuideSlide, t: Float?) {
    val c = colors
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pageHeight = maxHeight
        val artHeight = (pageHeight * 0.48f).coerceIn(128.dp, 306.dp)
        val artWidth = maxWidth - 56.dp
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = pageHeight)
                .padding(horizontal = 28.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (t != null) {
                GuideArt(pageIndex, t, Modifier.height(artHeight).fillMaxWidth(), artWidth, artHeight)
                Spacer(Modifier.height(28.dp))
            }
            BasicText(
                text = slide.title,
                modifier = Modifier.semantics { heading() },
                style = TextStyle(
                    textAlign = TextAlign.Center,
                    color = c.text,
                    fontSize = 28.sp,
                    lineHeight = 35.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Spacer(Modifier.height(12.dp))
            BasicText(
                text = slide.body,
                style = TextStyle(
                    textAlign = TextAlign.Center,
                    color = c.muted,
                    fontSize = 15.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.Normal,
                ),
            )
        }
    }
}

// One short, silent animation per page. No device, permissions or live data.
@Composable private fun GuideIllustration(page: Int, t: Float) {
    val c = colors
    val dark = c.surface.luminance() < 0.35f
    val accent = c.primary
    val tint = accent.copy(alpha = 0.13f)
    val ink = c.muted.copy(alpha = 0.32f)
    val cardBg = c.card
    val hair = c.divider
    val onPrimary = c.onPrimary

    @Composable
    fun SkeletonBar(width: Dp, height: Dp, color: Color) {
        Box(
            Modifier
                .size(width, height)
                .clip(RoundedCornerShape(height))
                .background(color),
        )
    }

    @Composable
    fun GuideCard(width: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
        val shape = RoundedCornerShape(22.dp)
        Box(
            modifier
                .width(width)
                .shadow(
                    elevation = 14.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.24f else 0.08f),
                    spotColor = Color.Black.copy(alpha = if (dark) 0.28f else 0.10f),
                )
                .clip(shape)
                .background(cardBg)
                .border(0.7.dp, hair, shape)
                .padding(16.dp),
        ) {
            content()
        }
    }

    @Composable
    fun Symbol(icon: Int, on: Boolean = false) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (on) accent else tint),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(icon, if (on) onPrimary else accent, 20.dp)
        }
    }

    Box(
        Modifier
            .size(304.dp, 232.dp)
            .background(
                Brush.radialGradient(
                    colors = listOf(tint, accent.copy(alpha = 0f)),
                    radius = 290f,
                ),
            ),
    ) {
        when (page) {
            0 -> {
                val linked = guidePhase(t, 0.50f, 0.82f)
                for (offset in listOf(0.0f, 0.14f)) {
                    val ringScale = 0.64f + 0.36f * guidePhase(t, 0.08f + offset, 0.74f + offset)
                    Box(
                        Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = 2.dp)
                            .size(148.dp)
                            .graphicsLayer {
                                scaleX = ringScale
                                scaleY = ringScale
                            }
                            .border(1.dp, accent.copy(alpha = (0.22f * (1f - linked)).coerceIn(0f, 1f)), CircleShape),
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = (26f + 10f * (1f - linked)).dp),
                ) {
                    Glyph(R.drawable.ic_live_buds, accent, 100.dp)
                }
                GuideCard(
                    width = 226.dp,
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = 140.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Symbol(R.drawable.ic_dash_bluetooth)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SkeletonBar(88.dp, 8.dp, ink)
                            SkeletonBar(54.dp, 6.dp, tint)
                        }
                        Spacer(Modifier.weight(1f))
                        Glyph(
                            if (linked < 0.5f) R.drawable.ic_detail_add else R.drawable.ic_card_check,
                            accent,
                            (22f + 5f * linked).dp,
                        )
                    }
                }
            }

            1 -> {
                val drag = guidePhase(t, 0.28f, 0.78f)
                val lift = (guidePhase(t, 0.12f, 0.33f) - guidePhase(t, 0.76f, 0.96f)).coerceIn(0f, 1f)

                @Composable
                fun DragTile(icon: Int, on: Boolean, modifier: Modifier) {
                    GuideCard(width = 119.dp, modifier = modifier) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Symbol(icon, on = on)
                                Glyph(R.drawable.ic_dash_drag, ink, 20.dp)
                            }
                            SkeletonBar(if (on) 52.dp else 72.dp, 7.dp, if (on) accent else ink)
                        }
                    }
                }

                GuideCard(
                    width = 250.dp,
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = 18.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Symbol(R.drawable.ic_dash_sliders)
                        SkeletonBar(84.dp, 8.dp, ink)
                        Spacer(Modifier.weight(1f))
                        Glyph(R.drawable.ic_dash_edit, accent, 20.dp)
                    }
                }

                DragTile(
                    icon = R.drawable.ic_detail_eq,
                    on = false,
                    modifier = Modifier.offset(x = (158f - 131f * drag).dp, y = 100.dp),
                )
                DragTile(
                    icon = R.drawable.ic_tile_spatial,
                    on = true,
                    modifier = Modifier
                        .offset(x = (27f + 131f * drag).dp, y = (100f - 29f * lift).dp)
                        .graphicsLayer {
                            rotationZ = -3.72f * lift
                            val s = 1f + 0.07f * lift
                            scaleX = s
                            scaleY = s
                        },
                )
            }

            else -> {
                val expand = guidePhase(t, 0.18f, 0.56f)
                val fill = guidePhase(t, 0.42f, 0.84f)

                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = 17.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(Color.Black)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(R.drawable.ic_live_buds, Color.White, 18.dp)
                    BasicText(
                        text = "82%",
                        style = TextStyle(
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }

                GuideCard(
                    width = 248.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = 67.dp)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            val s = 0.45f + 0.55f * expand
                            scaleX = s
                            scaleY = s
                            alpha = expand
                        },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Glyph(R.drawable.ic_live_buds, accent, 22.dp)
                            SkeletonBar(84.dp, 8.dp, ink)
                            Spacer(Modifier.weight(1f))
                            Glyph(R.drawable.ic_dash_power, accent, 20.dp)
                        }
                        Box(Modifier.fillMaxWidth()) {
                            SkeletonBar(214.dp, 7.dp, tint)
                            SkeletonBar((175f * fill).dp, 7.dp, accent)
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Symbol(R.drawable.ic_tile_noise, on = fill > 0.5f)
                            Symbol(R.drawable.ic_card_wear)
                            Symbol(R.drawable.ic_dash_bell)
                        }
                    }
                }
            }
        }
    }
}
