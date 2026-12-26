package dev.pedroz.opods

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

@Composable internal fun Screen.ConnectionPage(page: Page) {
    when (page) {
        Page.Lobby -> Lobby()
        Page.Connect -> ConnectionSettings()
        Page.Welcome -> Welcome()
        else -> Unit
    }
}

private enum class OnboardingStep { Welcome, Appearance, Access, Guide }

private fun interval(t: Float, start: Float, end: Float, easing: Easing = FastOutSlowInEasing): Float {
    if (end <= start) return if (t >= end) 1f else 0f
    return easing.transform(((t - start) / (end - start)).coerceIn(0f, 1f))
}

@Composable private fun Screen.Welcome() {
    var step by rememberSaveable { mutableStateOf(OnboardingStep.Welcome) }
    var forward by remember { mutableStateOf(true) }
    var returning by remember { mutableStateOf(false) }
    var skipping by remember { mutableStateOf(false) }
    var fromT by remember { mutableFloatStateOf(0f) }
    // An untouched demo ends on Sound waves. Keep a manual choice across navigation and recreation.
    var selectedEffect by rememberSaveable {
        mutableStateOf<Int?>(if (env.optBoolean("playbackEffects", true)) null else 0)
    }
    var awaitingAccess by remember { mutableStateOf<Any?>(null) }
    var audioFallback by rememberSaveable { mutableStateOf(false) }
    // After recreation there is no running animation to finish docking the controls.
    val film = remember { Animatable(if (step == OnboardingStep.Welcome) 0f else 1f) }
    val scope = rememberCoroutineScope()
    val reduced = !android.animation.ValueAnimator.areAnimatorsEnabled()

    fun startShowcase() {
        step = OnboardingStep.Appearance
        forward = true
        returning = false
        skipping = false
        scope.launch {
            if (reduced || selectedEffect == 0) film.snapTo(1f)
            else film.animateTo(1f, tween(4400, easing = LinearEasing))
        }
    }

    fun skipPreview() {
        if (skipping || film.value >= 1f) return
        scope.launch {
            if (reduced) {
                skipping = false
                film.snapTo(1f)
            } else {
                fromT = film.value
                skipping = true
                returning = false
                film.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
                skipping = false
            }
        }
    }

    fun applyEffect(mode: Int) {
        command("playbackEffect", "playbackEffects" to (mode != 0), "musicReactive" to (mode == 2))
    }

    fun continueAppearance() {
        if (step != OnboardingStep.Appearance || awaitingAccess != null) return
        fun advance(mode: Int, fallback: Boolean = false) {
            selectedEffect = mode
            audioFallback = fallback
            applyEffect(mode)
            forward = true
            step = OnboardingStep.Access
        }
        val mode = selectedEffect ?: 2
        if (mode != 2 || env.optBoolean("audioAllowed")) {
            advance(mode)
            return
        }
        val pending = Any()
        awaitingAccess = pending
        request("requestMusicAccess") { granted ->
            // A later selection, Back or Skip supersedes a delayed permission result.
            if (!scope.isActive || awaitingAccess !== pending || step != OnboardingStep.Appearance) return@request
            awaitingAccess = null
            if (granted == true) advance(2) else advance(1, fallback = true)
        }
    }

    fun finishOnboarding() {
        awaitingAccess = null
        if (step == OnboardingStep.Appearance) {
            // Skip never opens a permission dialog or enables an unapproved effect.
            selectedEffect?.takeIf { it != 2 || env.optBoolean("audioAllowed") }?.let(::applyEffect)
        }
        request("completeOnboarding") { if (it != null) root(Page.Lobby) }
    }

    fun goBack() {
        when (step) {
            OnboardingStep.Welcome -> Unit
            OnboardingStep.Appearance -> {
                awaitingAccess = null
                forward = false
                skipping = false
                step = OnboardingStep.Welcome
                scope.launch {
                    if (reduced) {
                        returning = false
                        film.snapTo(0f)
                    } else {
                        fromT = film.value
                        returning = true
                        film.animateTo(0f, tween(if (fromT >= .74f) 420 else 340, easing = FastOutSlowInEasing))
                        returning = false
                    }
                }
            }
            OnboardingStep.Access -> { forward = false; step = OnboardingStep.Appearance }
            OnboardingStep.Guide -> { forward = false; step = OnboardingStep.Access }
        }
    }

    BackHandler(enabled = step != OnboardingStep.Welcome) { goBack() }

    val pageKey = when (step) {
        OnboardingStep.Welcome, OnboardingStep.Appearance -> 0
        OnboardingStep.Access -> 1
        OnboardingStep.Guide -> 2
    }

    AnimatedContent(
        targetState = pageKey,
        modifier = Modifier.fillMaxSize().background(colors.surface),
        transitionSpec = {
            if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            else if (forward) {
                (slideInHorizontally(tween(340, easing = EaseOutCubic)) { it / 6 } + fadeIn(tween(280))) togetherWith
                    (slideOutHorizontally(tween(280, easing = EaseInCubic)) { -it / 8 } + fadeOut(tween(220)))
            } else {
                (slideInHorizontally(tween(340, easing = EaseOutCubic)) { -it / 6 } + fadeIn(tween(280))) togetherWith
                    (slideOutHorizontally(tween(280, easing = EaseInCubic)) { it / 8 } + fadeOut(tween(220)))
            }
        },
        label = "OnboardingStage",
    ) { stage ->
        when (stage) {
            0 -> OnboardingShowcase(
                step = step,
                t = film.value,
                reduced = reduced,
                returning = returning,
                skipping = skipping,
                fromT = fromT,
                selectedEffect = selectedEffect,
                awaitingAccess = awaitingAccess != null,
                onStart = ::startShowcase,
                onSkipPreview = ::skipPreview,
                onFinish = ::finishOnboarding,
                onBack = ::goBack,
                onSelectEffect = { mode ->
                    awaitingAccess = null
                    selectedEffect = mode
                },
                onContinue = ::continueAppearance,
            )
            1 -> OnboardingSubStage(
                title = tr("权限与服务", "Permissions & services"),
                onBack = ::goBack,
                onSkip = ::finishOnboarding,
                cta = tr("继续", "Continue"),
                onCta = { forward = true; step = OnboardingStep.Guide },
            ) {
                if (audioFallback && !env.optBoolean("audioAllowed")) {
                    Hint(tr("未获录音权限，已使用「自由流动」。可返回重新选择「随声波动」。",
                        "Microphone access wasn't granted. Ambient is active. Go back to try Sound waves again."))
                }
                kit.Panel {
                    PermissionLinks()
                    kit.Divider(66)
                    BluetoothLink()
                }
                Hint(tr("设备和健康记录默认保存在本机。只有手动备份时才会写入你选择的位置。", "Device and health records stay on this phone unless you back them up to a location you choose."))
            }
            else -> QuickGuideScreen(
                standalone = false,
                onDone = ::finishOnboarding,
                onBack = ::goBack,
            )
        }
    }
}

@Composable private fun Screen.OnboardingSubStage(
    title: String,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    cta: String,
    onCta: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DetailAction(R.drawable.ic_sub_back, tr("返回", "Back"), onBack)
            kit.Label(title, Modifier.weight(1f).padding(start = 8.dp), 20, colors.text, bold = true)
            kit.Label(
                tr("跳过", "Skip"),
                Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onSkip)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                14,
                colors.muted,
                bold = true,
            )
        }
        Column(
            Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
        Box(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
            kit.Action(cta, Modifier.fillMaxWidth().heightIn(min = 52.dp), primary = true, click = onCta)
        }
    }
}

@Composable private fun Screen.OnboardingShowcase(
    step: OnboardingStep,
    t: Float,
    reduced: Boolean,
    returning: Boolean,
    skipping: Boolean,
    fromT: Float,
    selectedEffect: Int?,
    awaitingAccess: Boolean,
    onStart: () -> Unit,
    onSkipPreview: () -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit,
    onSelectEffect: (Int) -> Unit,
    onContinue: () -> Unit,
) {
    val welcome = step == OnboardingStep.Welcome
    val returnP = if (returning && fromT > 0f) (t / fromT).coerceIn(0f, 1f) else 0f
    val returnDocked = returning && fromT >= .74f
    val skipP = if (skipping && fromT < 1f) ((t - fromT) / (1f - fromT)).coerceIn(0f, 1f) else 1f

    val reveal = when {
        returning -> interval(returnP, 0f, if (returnDocked) .55f else .85f, EaseOutCubic)
        skipping -> 1f
        else -> interval(t, 0f, .13f, EaseOutCubic)
    }
    val markReveal = when {
        returning -> if (returnDocked) reveal else interval(returnP, .15f, .95f, EaseOutCubic)
        skipping -> 1f
        else -> interval(t, .035f, .155f, EaseOutCubic)
    }
    val compareIn = interval(t, .06f, .16f, EaseOutCubic)
    val compareOut = 1f - interval(t, .68f, .76f, EaseInCubic)
    val compare = when {
        returning -> if (returnDocked) 0f else interval(returnP, .35f, 1f, EaseInCubic) * compareIn * compareOut
        skipping -> (1f - interval(skipP, 0f, .38f, EaseInCubic)) * compareIn * compareOut
        else -> compareIn * compareOut
    }
    val skipIn = if (skipping) 1f else interval(t, .02f, .08f, EaseOutCubic)
    val dock = when {
        returning -> if (returnDocked) interval(returnP, .15f, .95f, FastOutSlowInEasing) else 0f
        skipping -> interval(skipP, .05f, .88f, FastOutSlowInEasing)
        else -> interval(t, .74f, .96f, FastOutSlowInEasing)
    }
    val settings = when {
        returning -> if (returnDocked) interval(returnP, .55f, 1f, EaseInCubic) else 0f
        skipping -> interval(skipP, .32f, 1f, EaseOutCubic)
        else -> interval(t, .86f, 1f, EaseOutCubic)
    }
    val ready = !welcome && !skipping && t >= .999f
    val effectMode = selectedEffect ?: 2
    val shownMode = when {
        welcome && !returning -> when {
            !env.optBoolean("playbackEffects", true) -> 0
            env.optBoolean("musicReactive") -> 2
            else -> 1
        }
        !skipping && t < .38f && selectedEffect == null -> 1
        else -> effectMode
    }
    val mistEnv = remember(env, shownMode, env.optInt("mistStyle")) {
        env.merged(json("playbackEffects" to (shownMode != 0), "musicReactive" to (shownMode == 2)))
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fullW = maxWidth
        val fullH = maxHeight
        val contentW = (fullW - 32.dp).coerceAtMost(540.dp)
        val dockedH = (fullH * .27f).coerceIn(168.dp, 236.dp)
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val scroll = rememberScrollState()
        val signatureBackdrop = if (reveal < 1f) rememberLayerBackdrop(backgroundColor = colors.surface) else null

        Column(
            Modifier.fillMaxSize()
                .padding(bottom = if (settings > 0f) navBottom + 78.dp else 0.dp)
                .verticalScroll(scroll, enabled = ready),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height((statusTop + 56.dp) * dock))
            val stageW = lerp(fullW, contentW, dock)
            val stageH = lerp(fullH, dockedH, dock)
            val radius = 24.dp * dock
            Box(
                Modifier.width(stageW).height(stageH)
                    .clip(RoundedCornerShape(radius)),
                contentAlignment = Alignment.Center,
            ) {
                val ground = if (shownMode == 0 && dock > 0f) colors.card else colors.surface
                Box(
                    Modifier.matchParentSize()
                        .then(if (signatureBackdrop != null) Modifier.layerBackdrop(signatureBackdrop) else Modifier)
                        .background(ground),
                ) {
                    if (shownMode != 0) Mist(mistEnv, true)
                }
                if (markReveal > 0f) {
                    val markScale = 1f - .16f * dock
                    SoundMark(
                        reactive = shownMode == 2,
                        off = shownMode == 0,
                        intro = markReveal,
                        modifier = Modifier.size(210.dp, 120.dp).graphicsLayer {
                            alpha = markReveal
                            scaleX = markScale
                            scaleY = markScale
                        },
                    )
                }
                if (compare > 0.01f) {
                    Column(
                        Modifier.align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 48.dp)
                            .widthIn(max = 320.dp)
                            .graphicsLayer {
                                alpha = compare
                                translationY = (1f - compare) * 26f
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        SegmentedTabs(
                            listOf(tr("自由流动", "Ambient"), tr("随声波动", "Sound waves")),
                            selected = if (shownMode == 2) 1 else 0,
                        ) { idx -> onSelectEffect(if (idx == 1) 2 else 1) }
                        Spacer(Modifier.height(10.dp))
                        kit.Label(
                            if (shownMode == 2) tr("示例节奏", "Sample beat")
                            else tr("缓慢流动", "Gentle flow"),
                            size = 13,
                            color = colors.muted,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (settings > 0f) {
                Column(
                    Modifier.width(contentW).padding(top = 12.dp, bottom = 20.dp).graphicsLayer {
                        alpha = settings
                        translationY = if (reduced) 0f else (1f - settings) * 48f
                    },
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Section(tr("播放动效", "Playback effects"))
                    SegmentedTabs(
                        listOf(tr("关闭", "Off"), tr("自由流动", "Ambient"), tr("随声波动", "Sound waves")),
                        effectMode,
                    ) { onSelectEffect(it) }
                    if (effectMode == 2) {
                        Hint(if (env.optBoolean("audioAllowed")) {
                            tr("预览使用示例节奏。播放时仅分析频谱，不保存音频。",
                                "The preview uses a sample beat. Playback analysis uses only the spectrum. No audio is saved.")
                        } else {
                            tr("预览使用示例节奏。继续时申请录音权限，仅分析播放频谱，不保存音频。",
                                "The preview uses a sample beat. Continue to request microphone access for spectrum analysis. No audio is saved.")
                        })
                    }
                    if (effectMode != 0) {
                        Section(tr("动效样式", "Style"))
                        SegmentedTabs(
                            listOf(tr("漫雾", "Drift"), tr("潮汐", "Tide"), tr("旋流", "Swirl")),
                            env.optInt("mistStyle").coerceIn(0, 2),
                        ) { command("playbackEffect", "mistStyle" to it) }
                    }
                    Section(tr("主题模式", "Appearance"))
                    val modes = listOf("system" to tr("跟随系统", "System"), "light" to tr("浅色", "Light"), "dark" to tr("深色", "Dark"))
                    val currentTheme = env.str("theme", "system")
                    Row(Modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        modes.forEach { (id, label) ->
                            val selected = currentTheme == id
                            Box(
                                Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(RoundedCornerShape(18.dp))
                                    .background(if (selected) colors.primarySoft else colors.card)
                                    .border(1.5.dp, if (selected) colors.primary else Color.Transparent, RoundedCornerShape(18.dp))
                                    .radioChoice(selected) { command("theme", "value" to id) }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                kit.Label(label, size = 14, color = if (selected) colors.primary else colors.text, bold = selected)
                            }
                        }
                    }
                }
            }
        }

        // Welcome hero overlay (fades & glides away as film starts)
        if (reveal < 1f) {
            val welcomeExit = reveal
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val available = maxHeight
                    val brand = BrandSize.forHeight(available)
                    Column(
                        Modifier.graphicsLayer {
                            alpha = (1f - welcomeExit * 1.25f).coerceIn(0f, 1f)
                            translationY = -26f * welcomeExit
                            val sc = 1f - .12f * welcomeExit
                            scaleX = sc; scaleY = sc
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (available >= 170.dp) {
                            BrandIcon(brand.icon)
                            Spacer(Modifier.height(brand.gap))
                        }
                        GlassWordmark(
                            width = brand.wordmark,
                            durationMillis = 2000,
                            backdrop = signatureBackdrop,
                            visible = welcomeExit < .8f,
                            animate = !reduced && !returning,
                        )
                        if (available >= 106.dp) {
                            Spacer(Modifier.height(6.dp))
                            kit.Label(tr("你的耳机，更多可能", "More from your earbuds"), size = 16, color = colors.muted)
                        }
                    }
                }
                kit.Action(
                    tr("开始使用", "Get started"),
                    Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(min = 52.dp).graphicsLayer {
                        alpha = (1f - welcomeExit * 1.25f).coerceIn(0f, 1f)
                        translationY = 36f * welcomeExit
                    },
                    enabled = welcome && !returning,
                    primary = true,
                    click = onStart,
                )
            }
        }

        // Top bar during showcase & personalization
        if (!welcome) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(if (ready) colors.surface else Color.Transparent)
                    .statusBarsPadding().height(56.dp).padding(horizontal = 8.dp)
                    .graphicsLayer { alpha = if (reduced) 1f else skipIn },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.alpha(settings)) {
                    DetailAction(R.drawable.ic_sub_back, tr("返回", "Back")) { if (settings >= .9f) onBack() }
                }
                kit.Label(
                    tr("个性化设置", "Personalize"),
                    Modifier.weight(1f).padding(start = 8.dp).alpha(settings),
                    20,
                    colors.text,
                    bold = true,
                    maxLines = 1,
                )
                kit.Label(
                    tr("跳过", "Skip"),
                    Modifier.clip(CircleShape).clickable(role = Role.Button) { if (ready) onFinish() else onSkipPreview() }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    14,
                    colors.muted,
                    bold = true,
                )
            }
        }

        // Bottom Continue button once docked
        if (settings > 0f) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(colors.surface)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .graphicsLayer {
                        alpha = settings
                        translationY = if (reduced) 0f else (1f - settings) * 24f
                    },
                contentAlignment = Alignment.Center,
            ) {
                kit.Action(
                    if (awaitingAccess) tr("等待授权…", "Waiting for permission…") else tr("继续", "Continue"),
                    Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = 52.dp),
                    enabled = ready && !awaitingAccess,
                    primary = true,
                    click = onContinue,
                )
            }
        }
    }
}

/** Animated 25-bar sound ribbon matching the original IntroMist SoundMark. */
@Composable private fun SoundMark(reactive: Boolean, off: Boolean, intro: Float, modifier: Modifier = Modifier) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(owner, reactive, off) {
        if (off || !android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            val start = withFrameMillis { it }
            while (true) {
                withFrameMillis { time = (it - start) / 1000f }
                kotlinx.coroutines.delay(26)
            }
        }
    }
    val tint = colors.primary
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val scale = size.width / 200f
        val stroke = 4.2f * scale
        for (i in -12..12) {
            val x = i / 12f
            val window = 1f - x * x
            var h = if (off) 0f else window * (12f + 8f * sin(time * 2.7f + x * 4f))
            if (reactive && !off) {
                val pulse1 = ((time * .75f) % 1f)
                val pulse2 = ((time * .75f + .5f) % 1f)
                val d1 = (abs(x) - pulse1) * 4.8f
                val d2 = (abs(x) - pulse2) * 4.8f
                h += (exp(-d1 * d1) * 28f + exp(-d2 * d2) * 22f) * window
            }
            val ripple = EaseOutCubic.transform((intro * 1.45f - abs(x) * .45f).coerceIn(0f, 1f))
            val half = (h * ripple * scale).coerceIn(2f, size.height * .46f)
            val px = cx + i * 7.5f * scale
            val alpha = (if (off) .34f else .95f) * (.42f + window * .58f) * ripple
            drawLine(tint.copy(alpha), Offset(px, cy - half), Offset(px, cy + half), stroke, StrokeCap.Round)
        }
    }
}

@Composable private fun Screen.ConnectionSettings() {
    Section(tr("连接行为", "Connection"))
    kit.Panel {
        kit.Toggle(
            tr("自动连接", "Auto-connect"),
            env.optBoolean("autoConnect"),
            tr("耳机连接系统蓝牙后自动同步状态", "Sync automatically when earbuds connect via Bluetooth"),
            icon = R.drawable.ic_dash_bluetooth,
        ) { command("companionSync", "autoConnect" to it) }
        kit.Divider(66)
        kit.Toggle(
            tr("系统蓝牙电量补充", "Supplement battery readings"),
            env.optBoolean("fast"),
            tr("同步前先显示系统上报的电量", "Show the system battery reading before sync"),
            icon = R.drawable.ic_dash_power,
        ) { command("fastPair", "value" to it) }
    }
    Section(tr("权限与后台保活", "Permissions & background"))
    kit.Panel {
        PermissionLinks(includeAudio = true)
        kit.Divider(66)
        BluetoothLink()
        kit.Divider(66)
        kit.Link(tr("电池优化设置", "Battery optimization"), tr("避免后台服务被系统休眠中断", "Keep background sync alive"), icon = R.drawable.ic_dash_power) {
            system("battery")
        }
        kit.Divider(66)
        kit.Link(tr("应用权限详情", "App permissions"), icon = R.drawable.ic_dash_settings) { system("app") }
    }
}

@Composable private fun Screen.PermissionLinks(includeAudio: Boolean = false) {
    val allowed = env.optBoolean("allowed")
    val notices = env.optBoolean("notices")
    val audioAllowed = env.optBoolean("audioAllowed")
    kit.Link(
        tr("附近设备权限", "Nearby devices"),
        if (allowed) tr("已允许", "Allowed") else tr("未授权", "Not allowed"),
        icon = R.drawable.ic_dash_devices,
    ) { command("authorize") }
    kit.Divider(66)
    kit.Link(
        tr("通知权限", "Notifications"),
        if (notices) tr("已允许", "Allowed") else tr("未开启", "Off"),
        icon = R.drawable.ic_dash_bell,
    ) {
        if (!notices && env.optInt("api") >= 33) command("authorizeNotifications") else system("channel")
    }
    if (includeAudio) {
        kit.Divider(66)
        kit.Link(
            tr("录音权限", "Microphone"),
            if (audioAllowed) tr("已允许 · 用于随声波动频谱", "Allowed · For sound wave effects")
            else tr("未授权 · 用于随声波动动效", "Not allowed · For sound wave effects"),
            icon = R.drawable.ic_card_sound,
        ) {
            if (audioAllowed) system("app") else request("requestMusicAccess") { granted ->
                if (granted == false) message(tr("录音权限未授予，可在应用权限详情中开启",
                    "Microphone access denied. You can enable it in App permissions."))
            }
        }
    }
}

@Composable private fun Screen.BluetoothLink() {
    val radio = env.optBoolean("enabled")
    kit.Link(
        tr("系统蓝牙设置", "Bluetooth settings"),
        if (radio) tr("已开启", "On") else tr("未开启", "Off"),
        icon = R.drawable.ic_dash_bluetooth,
    ) { system("bluetooth") }
}

internal fun PodsState.lobbyThumbnail(item: JSONObject): String {
    val art = env.obj("artwork").obj(ArtworkResolver.cacheKey(item.str("product"), item.number("color")))
    return art.str("modelPath").ifBlank { art.str("path") }
}

@Composable internal fun Screen.Lobby() {
    val saved = env.arr("savedDevices").objects()
    val connected = env.arr("connectedAddresses").strings()
    val allowed = env.optBoolean("allowed")
    val radio = env.optBoolean("enabled")
    var removing by remember(saved.map { it.str("address") }.toSet()) { mutableStateOf<String?>(null) }
    var pairing by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable(saved.isEmpty()) { mutableStateOf(false) }
    BackHandler(enabled = editing && removing == null) { editing = false }
    val headerBackdrop = if (LocalGlassMode.current != GlassMode.Off && glassAvailable) {
        rememberLayerBackdrop(backgroundColor = colors.surface)
    } else null
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        val bgMod = if (headerBackdrop != null) Modifier.matchParentSize().layerBackdrop(headerBackdrop) else Modifier.matchParentSize()
        Box(bgMod.background(colors.surface))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(
                painterResource(R.drawable.ic_opods),
                contentDescription = null,
                modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
            )
            kit.Label("OPods", Modifier.weight(1f), size = 24, bold = true)
            HeaderIcon(R.drawable.ic_dash_settings, Page.Settings.title, headerBackdrop) { go(Page.Settings) }
            if (saved.isNotEmpty()) {
                HeaderIcon(
                    if (editing) R.drawable.ic_card_check else R.drawable.ic_dash_edit,
                    if (editing) tr("完成编辑", "Done editing") else tr("编辑耳机列表", "Edit earbuds"),
                    headerBackdrop,
                ) {
                    pairing = false
                    editing = !editing
                }
            }
        }
    }
    if (saved.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(88.dp).background(colors.primarySoft, CircleShape), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_control_phones, colors.primary, 42.dp)
            }
            Spacer(Modifier.height(22.dp))
            kit.Label(tr("添加你的第一副耳机", "Add your first earbuds"), size = 21, bold = true)
            kit.Label(
                tr("从系统蓝牙已配对的设备中选择", "Choose a device paired in Bluetooth settings"),
                Modifier.padding(top = 8.dp),
                14,
                colors.muted,
            )
        }
    } else {
        kit.Label(tr("我的耳机", "My earbuds"), Modifier.padding(start = 4.dp, top = 4.dp), 19, colors.text, bold = true)
        SavedEarbuds(saved, connected, editing) { removing = it }
    }
    AnimatedVisibility(
        visible = !editing,
        enter = fadeIn(tween(150, delayMillis = 90)) + scaleIn(tween(230), initialScale = .92f),
        exit = fadeOut(tween(90)) + scaleOut(tween(120), targetScale = .92f),
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Row(
                Modifier.clip(CircleShape).background(colors.primary).clickable(enabled = !editing, role = Role.Button) {
                    pairing = !pairing
                    if (pairing) command(if (allowed) "status" else "authorize")
                }.heightIn(min = 48.dp).padding(horizontal = 22.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(if (pairing) R.drawable.ic_dash_close else R.drawable.ic_detail_add, colors.onPrimary, 18.dp)
                kit.Label(
                    if (pairing) tr("收起列表", "Close list") else tr("添加耳机", "Add earbuds"),
                    Modifier.padding(start = 8.dp),
                    15,
                    colors.onPrimary,
                    true,
                )
            }
        }
    }
    AnimatedVisibility(
        visible = !editing && (pairing || !radio || !allowed),
        enter = fadeIn(tween(180)) + expandVertically(tween(220, easing = EaseOutCubic), expandFrom = Alignment.Top),
        exit = fadeOut(tween(140)) + shrinkVertically(tween(180, easing = EaseInCubic), shrinkTowards = Alignment.Top),
    ) {
        kit.Panel {
            if (pairing && radio && allowed) {
                val available = env.arr("devices").objects().filter { item -> saved.none { it.str("address") == item.str("address") } }
                if (available.isEmpty()) Hint(tr("没有其他已配对的耳机", "No other paired earbuds"))
                available.sortedByDescending { it.optBoolean("suggested") }.forEachIndexed { idx, d ->
                    if (idx > 0) kit.Divider(66)
                    kit.Link(d.str("name"), d.str("address"), icon = R.drawable.ic_control_phones) {
                        command("addDevice", "address" to d.str("address"), "name" to d.str("name"))
                        root(Page.Home)
                    }
                }
            }
            if (!allowed) kit.Link(tr("允许访问附近的设备", "Allow nearby devices"), icon = R.drawable.ic_dash_devices) { command("authorize") }
            BluetoothLink()
        }
    }
    saved.firstOrNull { it.str("address") == removing }?.let { item ->
        Confirm(
            tr("移除耳机？", "Remove earbuds?"),
            item.str("name") + "\n" + item.str("address") + "\n\n" +
                tr("这副耳机的本地记录和档案也会被删除。", "This also deletes local history and profiles for these earbuds."),
            { removing = null },
            destructiveLabel = tr("移除", "Remove"),
        ) { command("removeDevice", "address" to item.str("address")) }
    }
}

// Keep a single shared image per address, even when editing is reversed halfway through.
@Composable private fun Screen.SavedEarbuds(
    saved: List<JSONObject>, connected: List<String>, editing: Boolean, remove: (String) -> Unit,
) {
    val transition = updateTransition(editing, label = "Earbud list")
    val progress by transition.animateFloat(
        transitionSpec = { tween(if (targetState) 270 else 220, easing = EaseOutCubic) },
        label = "Separate earbud cards",
    ) { if (it) 1f else 0f }
    val radius = kit.panelRadius
    val settled = !transition.isRunning && transition.currentState == editing
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp * progress)) {
        saved.forEachIndexed { index, item ->
            val address = item.str("address")
            key(address) {
                val top = if (index == 0) radius else radius * progress
                val bottom = if (index == saved.lastIndex) radius else radius * progress
                kit.Panel(shape = RoundedCornerShape(top, top, bottom, bottom)) {
                    if (index > 0 && progress < 1f) Box(Modifier.alpha(1f - progress)) { kit.Divider(100) }
                    SavedEarbud(item, connected, editing, progress, canOpen = !editing && settled)
                    AnimatedVisibility(
                        visible = editing,
                        enter = expandVertically(tween(270, easing = EaseOutCubic), expandFrom = Alignment.Top) +
                            fadeIn(tween(160, delayMillis = 85)),
                        exit = fadeOut(tween(100)) + shrinkVertically(tween(220, easing = EaseOutCubic), shrinkTowards = Alignment.Top),
                    ) {
                        val interactive = editing && settled
                        Column(if (interactive) Modifier else Modifier.clearAndSetSemantics {}) {
                            kit.Divider()
                            EarbudActions(item, env.optBoolean("allowed"), interactive) { remove(address) }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Screen.SavedEarbud(
    item: JSONObject, connected: List<String>, editing: Boolean, progress: Float, canOpen: Boolean,
) {
    val addr = item.str("address")
    val live = s.online && !s.preview && s.address.equals(addr, true)
    val linked = connected.any { it.equals(addr, true) }
    val needsPairing = !live && !linked && !item.optBoolean("paired", true)
    val summary = when {
        live -> tr("正在使用", "Active")
        linked -> tr("蓝牙已连接", "Bluetooth connected")
        needsPairing -> tr("需在系统蓝牙配对", "Pair in Bluetooth settings")
        else -> tr("未连接", "Disconnected")
    }
    val path = s.lobbyThumbnail(item)
    val open = if (!canOpen) Modifier else Modifier.clickable(role = Role.Button) {
        if (needsPairing) {
            system("bluetooth")
        } else {
            if (!live) command("selectDevice", "address" to addr)
            root(Page.Home)
        }
    }
    Row(
        Modifier.fillMaxWidth().then(open).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(lerp(72.dp, 60.dp, progress)).earbudHero(addr.lowercase()), contentAlignment = Alignment.Center) {
            key(path) { ProductImage(null, item.str("product"), path, bundled = false, scaleIcon = true) }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp * (1f - progress))) {
            kit.Label(item.str("name").removePrefix("OPPO "), size = 17, bold = true)
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val tint = if (live || linked) colors.primary else colors.muted
                Box(Modifier.size(7.dp).background(tint, CircleShape))
                kit.Label(summary, Modifier.padding(start = 6.dp), 13, tint)
            }
            AnimatedVisibility(
                visible = editing,
                enter = expandVertically(tween(200), expandFrom = Alignment.Top, clip = false) + fadeIn(tween(155, 45)),
                exit = shrinkVertically(tween(160), shrinkTowards = Alignment.Top, clip = false) + fadeOut(tween(85)),
            ) { kit.Label(addr, Modifier.padding(top = 2.dp), 12, colors.muted) }
        }
        if (progress < 1f) Box(Modifier.width(16.dp * (1f - progress)).alpha(1f - progress)) {
            Glyph(R.drawable.ic_card_go, colors.muted, 16.dp)
        }
    }
}

@Composable private fun Screen.EarbudActions(item: JSONObject, allowed: Boolean, interactive: Boolean, remove: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val iconOnly = env.optBoolean("companionSupported") && maxWidth < 270.dp * LocalDensity.current.fontScale
        EarbudActionRow(item, allowed, iconOnly, interactive, remove)
    }
}

@Composable private fun Screen.EarbudActionRow(
    item: JSONObject, allowed: Boolean, iconOnly: Boolean, interactive: Boolean, remove: () -> Unit,
) {
    val name = item.str("name")
    val addr = item.str("address")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
    ) {
        if (env.optBoolean("companionSupported")) {
            val needsPairing = !item.optBoolean("paired", true)
            val authorized = !needsPairing && item.optBoolean("companion")
            val label = when {
                needsPairing -> tr("前往配对", "Pair earbuds")
                authorized -> tr("已授权后台", "Background allowed")
                !allowed -> tr("允许附近设备", "Allow nearby devices")
                else -> tr("后台授权", "Allow background")
            }
            val grant = if (authorized) Modifier else Modifier.clip(RoundedCornerShape(14.dp))
                .clickable(enabled = interactive, role = Role.Button, onClickLabel = "$label · $name") {
                    when {
                        needsPairing -> system("bluetooth")
                        allowed -> command("companionAssociate", "address" to addr)
                        else -> command("authorize")
                    }
                }
            Row(
                Modifier.weight(1f).then(grant).heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Glyph(if (authorized) R.drawable.ic_card_check else R.drawable.ic_dash_bluetooth, colors.primary, 18.dp)
                kit.Label(label, size = 14, color = if (authorized) colors.muted else colors.primary, bold = !authorized)
            }
        }
        val label = tr("移除", "Remove")
        Row(
            Modifier.clip(RoundedCornerShape(14.dp))
                .clickable(enabled = interactive, role = Role.Button, onClick = remove)
                .semantics { contentDescription = "$label $name" }
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Glyph(R.drawable.ic_detail_delete, colors.error, if (iconOnly) 21.dp else 18.dp)
            if (!iconOnly) kit.Label(label, size = 14, color = colors.error, bold = true)
        }
    }
}
