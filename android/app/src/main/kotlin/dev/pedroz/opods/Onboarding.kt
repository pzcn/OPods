package dev.pedroz.opods

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

private enum class OnboardingStep { Welcome, Appearance, Effects, Add }

// Do not let a second pointer skip setup or open a permission prompt from the preview.
internal fun Modifier.blockStepInput(block: Boolean): Modifier = if (!block) this else pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

// Seek the same transition as a button press. The logical state stays unchanged until commit.
@Composable private fun Screen.onboardingTransition(value: Int, onBack: () -> Unit): Transition<Int> {
    val previous = value - 1
    val state = remember { SeekableTransitionState(value) }
    val transition = rememberTransition(state, "OnboardingStage")
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(value)
    val enabled = value > 0 && !readOnly && !LocalPageLeaving.current
    LaunchedEffect(value) { state.animateTo(value) }
    PredictiveBackHandler(enabled = enabled) { events ->
        val animate = android.animation.ValueAnimator.areAnimatorsEnabled()
        try {
            events.collect { event ->
                if (animate && previous >= 0 && latest == value) {
                    state.seekTo(event.progress.coerceIn(0f, 1f) * .56f, previous)
                }
            }
            if (previous >= 0 && latest == value) onBack()
        } catch (_: CancellationException) {
            if (latest == value && state.targetState == previous) {
                scope.launch { state.animateTo(value, tween(160, easing = EaseOutCubic)) }
            }
        }
    }
    return transition
}

@Composable internal fun Screen.Welcome() {
    var step by rememberSaveable { mutableStateOf(OnboardingStep.Welcome) }
    val savedMode = when {
        !env.optBoolean("playbackEffects", true) -> 0
        env.optBoolean("musicReactive") && env.optBoolean("audioAllowed") -> 2
        else -> 1
    }
    var mode by rememberSaveable { mutableIntStateOf(savedMode) }
    var style by rememberSaveable { mutableStateOf(env.mistStyle()) }
    var pending by remember { mutableStateOf<Any?>(null) }
    var audioFallback by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf("") }
    var added by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val devices = setupDevices(active = step == OnboardingStep.Add && added.isEmpty())
    val selected = devices.firstOrNull { it.address == picked } ?: devices.firstOrNull()
    val saved = env.arr("savedDevices").objects().firstOrNull { it.str("address") == added }

    fun move(to: OnboardingStep) {
        pending = null
        step = to
    }

    fun continueEffects() {
        if (pending != null || step != OnboardingStep.Effects) return
        fun apply(value: Int, fallback: Boolean = false) {
            mode = value
            audioFallback = fallback
            command("playbackEffect", "playbackEffects" to (value != 0),
                "musicReactive" to (value == 2), "mistStyle" to style.id)
            move(OnboardingStep.Add)
        }
        if (mode != 2 || env.optBoolean("audioAllowed")) {
            apply(mode)
            return
        }
        val token = Any()
        pending = token
        request("requestMusicAccess") { granted ->
            // Navigation or a different choice supersedes a late result.
            if (!scope.isActive || pending !== token) return@request
            if (granted == true) apply(2) else apply(1, fallback = true)
        }
    }

    fun complete(address: String?) {
        request("completeOnboarding") { result ->
            if (!scope.isActive || result == null || result == false) return@request
            if (address == null) root(Page.Lobby) else added = address
        }
    }

    fun backStep() {
        if (step != OnboardingStep.Welcome) move(OnboardingStep.entries[step.ordinal - 1])
    }
    val stages = onboardingTransition(step.ordinal, ::backStep)
    androidx.activity.compose.BackHandler(enabled = added.isNotEmpty() && !readOnly && !LocalPageLeaving.current) {
        root(Page.Home)
    }
    val layout = LocalPodsLayout.current
    val divided = layout.split || layout.tabletop
    val reduced = !android.animation.ValueAnimator.areAnimatorsEnabled()
    val hero: @Composable () -> Unit = {
        SetupVisual(step, divided, mode, style, saved ?: selected?.item)
    }
    IntroPanels(
        modifier = Modifier.fillMaxSize().background(colors.surface)
            .blockStepInput(stages.targetState != step.ordinal),
        leading = { Box(Modifier.fillMaxSize().systemBarsPadding()) { hero() } },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter) {
            val height = maxHeight
            // Measure each page at its final size, even while the wordmark is docking.
            // The welcome visual occupies most of the phone and would push the next
            // page's controls off screen if its animated height were used as a spacer.
            fun visualHeight(page: OnboardingStep): Dp = when {
                divided -> 0.dp
                page == OnboardingStep.Welcome -> (height - 80.dp).coerceAtLeast(0.dp)
                height < 460.dp -> 0.dp
                page == OnboardingStep.Appearance -> (height - 690.dp).coerceIn(88.dp, 178.dp)
                page == OnboardingStep.Effects -> (height - 555.dp).coerceIn(106.dp, 254.dp)
                else -> (height * .32f).coerceAtMost(268.dp)
            }
            val motion = tween<Dp>(if (reduced) 0 else 320, easing = EaseOutCubic)
            val heroHeight by animateDpAsState(visualHeight(step), motion, label = "Visual height")
            val heroOffset by animateDpAsState(if (step == OnboardingStep.Welcome) 0.dp else 56.dp,
                motion, label = "Visual inset")
            if (!divided && heroHeight > 0.dp) {
                Box(Modifier.padding(top = heroOffset).fillMaxWidth().height(heroHeight)) { hero() }
            }
            stages.AnimatedContent(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
                transitionSpec = {
                    val direction = if (targetState > initialState) 1 else -1
                    if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else (slideInHorizontally(tween(330, easing = EaseOutCubic)) { direction * it / 6 } + fadeIn(tween(260))) togetherWith
                        (slideOutHorizontally(tween(260, easing = EaseInCubic)) { -direction * it / 8 } + fadeOut(tween(200)))
                },
            ) { index ->
                val page = OnboardingStep.entries[index]
                val headerHeight = visualHeight(page)
                Box(Modifier.fillMaxSize().blockStepInput(page != step)) {
                    when (page) {
                        OnboardingStep.Welcome -> Column(Modifier.fillMaxSize(),
                            verticalArrangement = if (divided) Arrangement.Center else Arrangement.Bottom,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            if (divided) {
                                kit.Label(tr("你的耳机，更多可能", "More from your earbuds"),
                                    size = 22, color = colors.text, bold = true)
                                Spacer(Modifier.height(20.dp))
                            }
                            SetupButton(tr("开始使用", "Get started")) { move(OnboardingStep.Appearance) }
                        }
                        OnboardingStep.Appearance -> SetupPage(
                            tr("界面外观", "Appearance"), headerHeight, ::backStep,
                            action = { SetupButton(tr("继续", "Continue")) { move(OnboardingStep.Effects) } },
                        ) { ThemeSettings(initialSetup = true) }
                        OnboardingStep.Effects -> SetupPage(
                            tr("播放动效", "Playback effects"), headerHeight, ::backStep,
                            skip = tr("跳过", "Skip"), onSkip = {
                                audioFallback = false
                                mode = savedMode
                                style = env.mistStyle()
                                move(OnboardingStep.Add)
                            },
                            action = {
                                SetupButton(if (pending != null) tr("等待授权…", "Waiting for permission…")
                                    else tr("继续", "Continue"), pending == null, ::continueEffects)
                            },
                        ) {
                            SetupEffects(mode, style, onMode = { pending = null; mode = it },
                                onStyle = { pending = null; style = it })
                        }
                        OnboardingStep.Add -> SetupEarbuds(
                            headerHeight, devices, selected, audioFallback, added, saved,
                            onBack = ::backStep, onLater = { complete(null) },
                            onSelect = { picked = it }, onAdded = { complete(it) },
                        )
                    }
                }
            }
        }
    }
}

@Composable internal fun SetupButton(title: String, enabled: Boolean = true, click: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        kit.Action(title, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled, primary = true, click = click)
    }
}

@Composable internal fun SetupPage(
    title: String, visualHeight: Dp, onBack: (() -> Unit)?,
    skip: String? = null, onSkip: () -> Unit = {},
    action: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) DetailAction(R.drawable.ic_sub_back, tr("返回", "Back"), onBack)
            kit.Label(title, Modifier.weight(1f).padding(start = 10.dp), 20, colors.text, bold = true)
            if (skip != null) {
                kit.Label(skip, Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onSkip)
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 14.dp),
                    14, colors.muted, bold = true)
            }
        }
        Spacer(Modifier.height(visualHeight))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
        action()
    }
}

@Composable private fun Screen.SetupEffects(
    mode: Int, style: MistStyle, onMode: (Int) -> Unit, onStyle: (MistStyle) -> Unit,
) {
    SegmentedTabs(listOf(tr("关闭", "Off"), tr("自由流动", "Ambient"), tr("随声波动", "Sound waves")),
        mode, select = onMode)
    Hint(when {
        mode == 0 -> tr("播放时保持静态背景，稍后可在设置中开启动效。", "Keep the background still. You can enable effects later in Settings.")
        mode == 1 -> tr("播放时背景缓慢流动，无需录音权限。", "The background moves gently during playback. No microphone access is needed.")
        env.optBoolean("audioAllowed") -> tr("预览使用示例节奏。播放时，背景会跟随音乐变化。", "This preview uses a sample rhythm. During playback the background follows your music.")
        else -> tr("预览使用示例节奏。继续时申请录音权限，仅分析播放频谱，不保存音频。",
            "This preview uses a sample rhythm. Continue to allow microphone access for spectrum analysis. No audio is saved.")
    })
    if (mode != 0) {
        Section(tr("动效样式", "Effect style"))
        MistStyleCards(style, mode == 2, onStyle)
    }
}

@Composable private fun Screen.SetupVisual(
    step: OnboardingStep, divided: Boolean, mode: Int, style: MistStyle, device: org.json.JSONObject?,
) {
    val backdrop = rememberLayerBackdrop(backgroundColor = colors.surface)
    val welcome = step == OnboardingStep.Welcome
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().layerBackdrop(backdrop).background(colors.surface)) {
            if (mode != 0) MistLayer(style, speed = if (welcome) .28f else 1f, tuning = env.tuning(style),
                sample = step == OnboardingStep.Effects && mode == 2)
        }
        if (step == OnboardingStep.Add) {
            Box(Modifier.size(minOf(maxWidth * .8f, maxHeight * .86f, 268.dp)), contentAlignment = Alignment.Center) {
                SetupArtwork(device)
            }
        } else {
            val available = maxHeight
            val brand = BrandSize.forHeight(available)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (welcome && available >= 170.dp) {
                    BrandIcon(brand.icon)
                    Spacer(Modifier.height(brand.gap))
                }
                GlassWordmark(
                    width = if (welcome || divided) brand.wordmark else 172.dp,
                    durationMillis = 2000, backdrop = backdrop,
                    animate = welcome && android.animation.ValueAnimator.areAnimatorsEnabled(),
                )
                if (welcome && !divided && available >= 106.dp) {
                    Spacer(Modifier.height(6.dp))
                    kit.Label(tr("你的耳机，更多可能", "More from your earbuds"), size = 16, color = colors.muted)
                }
            }
        }
    }
}
