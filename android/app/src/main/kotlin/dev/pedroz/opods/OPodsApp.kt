package dev.pedroz.opods

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

internal enum class Page(val zh: String, val en: String) {
    Home("仪表盘", "Dashboard"), Control("控制", "Controls"), Settings("设置", "Settings"),
    Welcome("OPods", "OPods"), Guide("使用指南", "Quick guide"), Lobby("我的耳机", "My earbuds"),
    Connect("连接与后台", "Connection"), Theme("主题与外观", "Theme & appearance"), Icons("应用图标", "App icon"),
    Backup("备份与恢复", "Backup and restore"), About("关于", "About"), Notices("通知", "Notifications"),
    BackupCloud("云端备份", "Cloud backups"), BackupServer("服务器设置", "Server settings"),
    Advanced("高级设置", "Advanced settings"),
    Actions("快捷操作", "Quick actions"), LiveSettings("实时通知", "Live updates"), Debug("调试设置", "Debug settings"),
    Unlock("功能解锁", "Feature unlock"), Features("隐藏功能", "Hidden features"), Device("耳机信息", "Earbud info"), Board("编辑仪表盘", "Edit dashboard"),
    Noise("降噪控制", "Noise control"), Gestures("耳机手势", "Gestures"), EQ("均衡器与音效", "Equalizer"),
    EqEditor("编辑均衡器", "Edit EQ"), LicenseText("开源许可", "License"),
    Game("游戏模式", "Game mode"), Tones("耳机提示音", "Earbud tones"),
    VoiceCommands("快捷语音指令", "Voice commands"),
    Peers("多设备连接", "Multipoint"), Power("电量与续航", "Battery history"), Listening("听音健康", "Listening health"),
    PowerDay("电量变化", "Battery levels"),
    BatteryRecords("耳机电池记录", "Earbud battery records"),
    Posture("颈椎健康", "Neck health"), Mobility("活动度检测", "Mobility"),
    MobilityHistory("活动度记录", "Mobility history"), MobilityFull("完整评估", "Full assessment"),
    Golden("黄金听感", "Golden Sound"),
    White("白噪音", "White noise"), Quick("快捷控制", "Quick control"),
    Effects("播放动效", "Playback effects"), Licenses("开源许可", "Licenses"),
    Privacy("隐私政策", "Privacy policy");
    val title get() = tr(zh, en)
    val fullWindow get() = this == About || this == Guide || this == Welcome || this == Lobby || this == Board
}

internal class Screen(
    val s: PodsState, val vm: PodsViewModel, private val dispatch: Dispatch,
    val go: (Page) -> Unit, val root: (Page) -> Unit, val back: () -> Unit,
    val readOnly: Boolean = false,
    val dashboardData: DashboardHistories = DashboardHistories(),
    val eqEditor: EqEditorState = EqEditorState(),
    val licenseFile: MutableState<String> = mutableStateOf(""),
    val batteryRecordType: MutableState<String> = mutableStateOf(""),
) {
    // A predictive back preview gets composed and disposed even on cancellation.
    fun backPreview() = Screen(s, vm, dispatch, {}, {}, {}, readOnly = true, dashboardData = dashboardData,
        eqEditor = eqEditor, licenseFile = licenseFile, batteryRecordType = batteryRecordType)

    fun withNavigation(open: (Page) -> Unit, pop: () -> Unit) = Screen(s, vm, dispatch, open, root, pop,
        readOnly, dashboardData, eqEditor, licenseFile, batteryRecordType)

    val env get() = s.env
    fun request(method: String, args: JSONObject = JSONObject(), done: (Any?) -> Unit = {}) {
        if (readOnly) return
        if (method.startsWith("whiteNoise")) {
            args.put("deviceKey", s.deviceId.uppercase()).put("session", s.session)
        }
        dispatch(method, args.put("id", s.session), done)
    }
    fun command(method: String, vararg args: Pair<String, Any?>) = request(method, json(*args))
    fun write(key: String, v: Int, args: JSONObject = JSONObject()) {
        if (!readOnly) vm.change(s, key, v, args)
    }
    fun closeTask(key: String) {
        if (!readOnly) vm.closeTask(s, key)
    }
    fun system(target: String) = command("settings", "target" to target)
    fun message(text: String) { if (!readOnly) vm.notify(text) }
}

@Composable internal fun OPodsApp(vm: PodsViewModel, dispatch: Dispatch, renderer: PodsKit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val env = state.env
    val window = LocalActivity.current?.window
    val dark = when (env.str("theme")) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val accent = env.optInt("accent").takeIf { it != 0 && env.optBoolean("dynamic") }
        ?: env.optInt("seedColor", DEFAULT_SEED_COLOR.toInt())
    val density = LocalDensity.current
    val customScale = env.optDouble("textScale", 1.0).toFloat().coerceIn(0.85f, 1.50f)
    val scale = if (kotlin.math.abs(customScale - 1.0f) > 0.01f) customScale else density.fontScale
    val activeRenderer = InterfaceStyle.available[env.str("uiStyle")]?.renderer ?: renderer
    var bannerText by remember { mutableStateOf<String?>(null) }
    var bannerSeq by remember { mutableLongStateOf(0L) }
    if (window != null) {
        SideEffect {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    LaunchedEffect(vm) {
        vm.notices.collect { text ->
            bannerText = text
            bannerSeq++
        }
    }
    LaunchedEffect(bannerSeq) {
        if (bannerText != null) {
            delay(2400)
            bannerText = null
        }
    }
    val navigationContent = remember(vm, dispatch) {
        movableContentOf<PodsState, String?> { currentState, currentBanner ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                Navigation(vm, dispatch, currentState, currentBanner, rememberPodsViewport(maxWidth, maxHeight))
            }
        }
    }
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, scale),
        LocalHapticFeedback provides rememberAppHaptics(),
        LocalFilledIcons provides env.optBoolean("filledIcons", true),
    ) {
        activeRenderer.Theme(
            Appearance(
                dark = dark,
                seed = Color(accent),
                style = env.str("colorStyle", "vivid"),
                black = env.optBoolean("pureBlack"),
                glass = parseGlassMode(env.str("liquidGlass", "ultra")),
            ),
        ) {
            navigationContent(state, bannerText)
        }
    }
}

internal val LocalPageLeaving = staticCompositionLocalOf { false }
// Only a live detail in the dashboard's trailing pane replaces the card list.
internal val LocalDashboardDetail = compositionLocalOf { false }
internal val MiuixNavEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

private class PagePosition(
    val scroll: ScrollState,
    val bar: PageBarState,
    val bottomInset: MutableFloatState,
) {
    fun snapshot() = PagePosition(ScrollState(scroll.value), bar.snapshot(), mutableFloatStateOf(bottomInset.floatValue))
}

private data class PeekSnapshot(
    val fromPage: Page, val page: Page, val depth: Int, val position: PagePosition,
    val direction: Float, val modelReturn: LobbyModelReturn?,
) {
    val motion = when {
        modelReturn != null -> BackMotion.Model
        direction == 0f -> BackMotion.Center
        else -> BackMotion.Slide
    }
}

// Keep saveable state for tabs and the stack, including pages not currently composed.
// A page opened from the device lobby can also exist as a separate root tab.
@Composable
private fun rememberPagePositions(
    stack: List<String>, tabs: List<Page>, defaultDetail: Pair<Page, Int>?,
): Map<Pair<Page, Int>, PagePosition> {
    val routes = remember(stack, tabs, defaultDetail) {
        (tabs.map { it to 1 } + stack.mapIndexed { index, name -> Page.valueOf(name) to index + 1 } +
            listOfNotNull(defaultDetail)).distinct()
    }
    val positions = mutableMapOf<Pair<Page, Int>, PagePosition>()
    for (route in routes) key(route.first.name, route.second) {
        val scroll = rememberScrollState()
        val bar = key(kit) { kit.rememberPageBarState() }
        val bottom = rememberSaveable { mutableFloatStateOf(0f) }
        positions[route] = remember(scroll, bar, bottom) { PagePosition(scroll, bar, bottom) }
    }
    return positions
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable private fun Navigation(
    vm: PodsViewModel, dispatch: Dispatch, s: PodsState, bannerText: String?, viewport: PodsViewport,
) {
    val initial = when {
        !s.env.optBoolean(ONBOARDING_COMPLETE) -> Page.Welcome
        s.online -> Page.Home
        else -> Page.Lobby
    }
    var stack by rememberSaveable { mutableStateOf(listOf(initial.name)) }
    var auto by rememberSaveable { mutableStateOf(initial == Page.Lobby) }
    var shortcut by rememberSaveable { mutableStateOf("") }
    var shortcutDevice by rememberSaveable { mutableStateOf("") }
    var shortcutSession by rememberSaveable { mutableLongStateOf(0L) }
    var systemEntry by rememberSaveable { mutableStateOf<String?>(null) }
    val activity = LocalActivity.current
    val expired = shortcutDevice != s.deviceId || shortcutSession != s.session
    val current = Page.valueOf(stack.last())
    val tabs = listOf(Page.Home, Page.Control, Page.Settings)
    val main = stack.size == 1 && current in tabs
    val listIndex = stack.indexOfLast { it == Page.Settings.name || it == Page.Control.name }
    val list = if (listIndex >= 0 && stack.drop(listIndex + 1).none { Page.valueOf(it).fullWindow } &&
        (stack[listIndex] != Page.Control.name || s.deviceId.isNotBlank())) Page.valueOf(stack[listIndex]) else null
    // A dashboard detail uses the same width, hinge and rail as its parent, even
    // when the device stops reporting the crease as separating after unfolding.
    val dashboardRoute = s.deviceId.isNotBlank() && stack.first() == Page.Home.name && listIndex < 0 &&
        stack.none { Page.valueOf(it).fullWindow }
    val layout = viewport.layout(listDetail = list != null,
        allowRail = main || dashboardRoute || current == Page.Board || listIndex == 0 && list != null)
    val splitDashboard = dashboardRoute && layout.split
    val master = list.takeIf { layout.split || layout.tabletop }
    val masterDepth = listIndex + 1
    val dockVisible = main || splitDashboard || master != null && masterDepth == 1
    fun defaultPage(parent: Page?) = when (parent) {
        Page.Control -> s.defaultControlDetail()
        Page.Settings -> Page.Theme
        else -> null
    }
    val defaultDetail = defaultPage(master)
    // A suggested detail fills an empty pane without changing the phone's back stack.
    val visibleStack = if (defaultDetail != null && current == master) stack + defaultDetail.name else stack
    val page = Page.valueOf(visibleStack.last())
    val atDefault = defaultDetail == page && visibleStack.size == masterDepth + 1
    val backStack = if (atDefault) visibleStack.take(masterDepth - 1) else visibleStack.dropLast(1)
    val returnToSystem = systemEntry == (if (atDefault) master?.name else current.name) && activity != null
    fun root(p: Page) {
        systemEntry = null
        auto = p == Page.Lobby && page == Page.Welcome
        stack = listOf(p.name)
    }
    fun back() {
        if (returnToSystem) activity.finish()
        else if (backStack.isNotEmpty()) stack = backStack
        else if (page != Page.Home) root(Page.Home)
    }
    // Keep this device's history across detail navigation, window changes and back previews.
    val dashboardData = remember(s.deviceId, s.saved != null, s.preview) { DashboardHistories() }
    // Resizing moves Home between the animated stack and the persistent pane.
    // Keep the same model renderer, rotation and fetch effect in both placements.
    val liveDashboard = remember {
        movableContentOf<Screen, ScrollState, Dp> { owner, scroll, bottom -> owner.Dashboard(scroll, bottom) }
    }
    // Changing UI style replaces the shell while setup is open. Keep the current
    // step and any unconfirmed choices attached to the same composition.
    val liveWelcome = remember {
        movableContentOf<Screen> { owner -> owner.Welcome() }
    }
    val screen = Screen(s, vm, dispatch, { p ->
        if (p == Page.Lobby) auto = false
        if (p.name != visibleStack.last()) stack = visibleStack + p.name
    }, ::root, ::back, dashboardData = dashboardData, eqEditor = rememberEqEditorState(),
        licenseFile = rememberSaveable { mutableStateOf("") },
        batteryRecordType = rememberSaveable(s.deviceId, s.session) { mutableStateOf("") })
    LaunchedEffect(vm) {
        vm.shortcuts.collect { target ->
            val current = vm.state.value
            if (current.env.optBoolean(ONBOARDING_COMPLETE)) {
                shortcutDevice = current.deviceId
                shortcutSession = current.session
                val destination = BluetoothPanel.destination(target, current)
                shortcut = destination?.let(current::shortcut).orEmpty()
                root(when {
                    destination == "control" -> Page.Control
                    shortcut.isEmpty() -> Page.Lobby
                    else -> Page.Home
                })
                if (shortcut.isNotEmpty()) stack = stack + Page.Quick.name
                if (destination != null && destination != target && stack.last() != Page.Lobby.name) {
                    systemEntry = stack.last()
                }
            }
        }
    }
    val showLobby = page == Page.Lobby
    LaunchedEffect(showLobby, showLobby && auto) {
        screen.command("lobby", "visible" to showLobby, "automatic" to auto)
    }
    LaunchedEffect(page, s.online, auto) {
        if (page == Page.Lobby && auto && s.online) root(Page.Home)
    }
    LaunchedEffect(s.deviceId, s.ready) {
        if (s.ready && !s.preview) screen.command("status")
    }
    val floatingBar = s.env.optBoolean("floatingBar", true)
    // Give the system back gesture to Settings at the original Bluetooth entry page.
    val canBack = !returnToSystem && (stack.size > 1 || main && page != Page.Home)
    val backScope = rememberCoroutineScope()
    val backProgress = remember { Animatable(0f) }
    val material = kit === Md3eKit
    var rebound by remember { mutableStateOf<Job?>(null) }
    var backCommitting by remember { mutableStateOf(false) }
    var settledStack by remember { mutableStateOf<List<String>?>(null, referentialEqualityPolicy()) }
    val positions = rememberPagePositions(visibleStack, tabs, defaultDetail?.let { it to masterDepth + 1 })
    var peeking by remember { mutableStateOf<PeekSnapshot?>(null) }
    val previousPage = when {
        backStack.lastOrNull() == master?.name && defaultDetail != null -> defaultDetail
        backStack.isNotEmpty() -> Page.valueOf(backStack.last())
        page != Page.Home -> Page.Home
        else -> null
    }
    val previousDepth = if (previousPage == defaultDetail && master != null) masterDepth + 1 else backStack.size.coerceAtLeast(1)
    val navTransition = updateTransition(page to visibleStack.size, label = "Navigation")
    val lobbyProgress = navTransition.animateFloat(
        transitionSpec = {
            if (initialState.first == Page.Home && targetState.first == Page.Lobby)
                tween(DeviceTransitionMillis, easing = FastOutSlowInEasing)
            else snap()
        },
        label = "Earbud turn",
    ) { if (it.first == Page.Lobby) 1f else 0f }
    val latestRoute by rememberUpdatedState(stack to (page to visibleStack.size))
    LaunchedEffect(page) {
        if (!backCommitting && peeking != null && peeking?.fromPage != page) {
            peeking = null
            backProgress.snapTo(0f)
        }
    }
    fun capturePeek(edge: Int): PeekSnapshot? {
        val prev = previousPage ?: return null
        // A back between a full window and two panes cannot be previewed inside just one pane.
        if (master != null && previousDepth <= masterDepth) return null
        val position = positions[prev to previousDepth] ?: return null
        val modelReturn = if (page == Page.Lobby && prev == Page.Home) {
            // With no matching row, let a committed back use the regular lobby fade.
            val saved = s.saved ?: return null
            LobbyModelReturn(s.deviceId.lowercase(), s.lobbyThumbnail(saved))
        } else null
        return PeekSnapshot(page, prev, previousDepth, position.snapshot(), backDirection(edge, material), modelReturn)
    }
    // Consume repeated presses while the gesture owns the stack, including the last
    // frames before the destination takes over its back handler.
    BackHandler(enabled = backCommitting) { }
    PredictiveBackHandler(enabled = canBack && !backCommitting) { events ->
        val origin = stack
        rebound?.cancel()
        val speed = BackGestureSpeed()
        val animate = android.animation.ValueAnimator.areAnimatorsEnabled()
        var moved = false
        try {
            events.collect { event ->
                if (!animate || stack !== origin) return@collect
                speed.add(event)
                val p = event.progress.coerceIn(0f, 1f)
                if (p > 0.001f) {
                    if (!moved) peeking = capturePeek(event.swipeEdge)
                    moved = true
                }
                // Leave room to finish the motion after release even at maximum gesture progress.
                val motion = peeking?.motion ?: return@collect
                backProgress.snapTo(p * motion.previewLimit)
            }
            val snap = peeking
            if (moved && snap != null && stack === origin && backProgress.value > 0.005f) {
                backCommitting = true
                val duration = snap.motion.settleMillis(backProgress.value, speed.release())
                val easing = if (snap.motion == BackMotion.Center) MaterialBackEasing else MiuixNavEasing
                // Run commit & settle cleanup on backScope so flipping enabled = false
                // (from backCommitting or canBack becoming false) never cancels the settle wait.
                backScope.launch {
                    try {
                        backProgress.animateTo(1f, tween(duration, easing = easing))
                        if (stack === origin) {
                            back()
                            val committed = stack
                            settledStack = committed
                            // Keep the outgoing page offscreen until disposal. A shortcut or redirect
                            // can replace the destination before the transition ever reaches it.
                            snapshotFlow {
                                stack !== committed || (latestRoute.first === committed &&
                                    navTransition.currentState == navTransition.targetState &&
                                    navTransition.currentState == latestRoute.second)
                            }.first { it }
                            withFrameNanos { }
                        }
                    } finally {
                        settledStack = null
                        peeking = null
                        // The overlay is still drawn until the next composition. Keep its
                        // final pose through disposal. The next gesture sets its own progress.
                        if (snap.modelReturn == null) backProgress.snapTo(0f)
                        backCommitting = false
                    }
                }
            } else {
                backProgress.snapTo(0f)
                peeking = null
                if (stack === origin) back()
            }
        } catch (_: CancellationException) {
            if (!backCommitting) {
                rebound = backScope.launch {
                    backProgress.animateTo(0f, spring(1f, 520f))
                    if (!backCommitting) peeking = null
                }
            }
        }
    }
    val holder = rememberSaveableStateHolder()
    // A shortcut, device switch or reconnect invalidates the preview and any deferred navigation.
    val modelInspect = remember(page, s.deviceId, s.session, s.product, s.color) { ModelInspectState() }
    val tabIcons = listOf(R.drawable.ic_dash_grid, R.drawable.ic_dash_sliders, R.drawable.ic_dash_settings)
    val rootTabSelected = remember(stack, page, peeking) {
        val peek = peeking
        when {
            peek != null && peek.page in tabs -> tabs.indexOf(peek.page)
            page in tabs -> tabs.indexOf(page)
            else -> tabs.indexOf(Page.valueOf(stack.first())).coerceAtLeast(0)
        }
    }
    val dockPeek = remember(dockVisible, peeking, viewport.width) {
        val peek = peeking
        if (!dockVisible && peek != null && peek.depth == 1 && peek.page in tabs) {
            DockPeek(if (peek.motion == BackMotion.Slide) peek.direction else 0f, viewport.width) {
                when (peek.motion) {
                    BackMotion.Slide -> backProgress.value
                    BackMotion.Center -> ((backProgress.value - .32f) / .68f).coerceIn(0f, 1f)
                    BackMotion.Model -> ((backProgress.value - .25f) / .75f).coerceIn(0f, 1f)
                }
            }
        } else null
    }
    // Don't redraw a full-width dashboard (including its live model) inside the new detail pane.
    fun changesPaneHost(from: Page, to: Page) = layout.tablet && from != to &&
        (from in tabs || to in tabs || from.fullWindow || to.fullWindow) &&
        !(from == Page.Home && to == Page.Lobby || from == Page.Lobby && to == Page.Home)
    val navDepthProgress by navTransition.animateFloat(
        // A committed gesture has already moved the page to its final position.
        transitionSpec = {
            if (material || settledStack === stack || changesPaneHost(initialState.first, targetState.first)) snap()
            else tween(if (targetState.second < initialState.second) 320 else 340, easing = MiuixNavEasing)
        },
        label = "NavDepthProgress",
    ) { it.second.toFloat() }
    val peekLayout = peeking?.takeIf { it.page in tabs && !dockVisible }?.let {
        viewport.layout(listDetail = it.page != Page.Home, allowRail = it.depth == 1)
    }
    ModelInspectorHost(screen, modelInspect, layout, peekLayout ?: layout) {
        kit.Shell(
            tabs = tabs.mapIndexed { i, p -> Tab(p.title, ImageVector.vectorResource(tabIcons[i])) },
            selected = rootTabSelected,
            floating = floatingBar,
            select = { root(tabs[it]) },
            bannerText = bannerText,
            dockVisible = dockVisible,
            dockPeekProgress = dockPeek,
        ) { shellPadding ->
            val dir = LocalLayoutDirection.current
            val safe = WindowInsets.safeDrawing.asPaddingValues()
            val edgeInsets = PaddingValues(
                start = maxOf(shellPadding.calculateStartPadding(dir), safe.calculateStartPadding(dir)) +
                    if (dockVisible) layout.railWidth else 0.dp,
                end = maxOf(shellPadding.calculateEndPadding(dir), safe.calculateEndPadding(dir)),
            )
            @Composable
            fun DestinationContent(
                screen: Screen,
                destination: Page,
                depth: Int,
                leaving: Boolean,
                position: PagePosition,
                suggested: Boolean = destination == defaultDetail && depth == masterDepth + 1,
            ) = position.bar.Provide {
                val panes = LocalPodsLayout.current
                val primary = depth == 1 && destination in tabs
                val dashboard = destination == Page.Home && s.deviceId.isNotBlank()
                val lobbyView = destination == Page.Lobby || (destination == Page.Home && s.deviceId.isBlank())
                val bottomDock = primary && !panes.rail && !((dashboard || lobbyView) && panes.split)
                val overlay = bottomDock && floatingBar
                val destCanBack = (depth > 1 || primary && destination != Page.Home) && !suggested
                val headerStyle = when {
                    dashboard -> HeaderStyle.None
                    destination == Page.Board || destination == Page.Welcome || lobbyView -> HeaderStyle.None
                    destination in tabs -> HeaderStyle.Large
                    else -> HeaderStyle.Compact
                }
                val destTitle = when {
                    lobbyView -> "OPods"
                    destination == Page.Home -> "OPods"
                    destination == Page.EqEditor -> screen.eqEditor.title
                    destination == Page.LicenseText -> licenseTitle(screen.licenseFile.value)
                    destination == Page.BatteryRecords -> batteryRecordTitle(screen.batteryRecordType.value)
                    else -> destination.title
                }
                // The shell can still report the detail page's inset on the first return frame.
                // Measuring without the fixed dock would clamp the saved scroll to a smaller range.
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                val reserveListDock = overlay && LocalSelectedDetail.current != null
                // An exiting or previewing dock still occupies the scaffold slot. Its
                // height belongs to the root page only, never to a detail page.
                val shellBottom = when {
                    reserveListDock -> navBottom + 80.dp
                    overlay || !bottomDock -> 0.dp
                    else -> shellPadding.calculateBottomPadding()
                }
                val awaitingDock = bottomDock && !overlay && shellBottom <= navBottom
                val effectiveBottom = when {
                    leaving -> position.bottomInset.floatValue.dp
                    awaitingDock -> maxOf(shellBottom, position.bottomInset.floatValue.dp)
                    else -> shellBottom
                }
                if (!leaving && !awaitingDock) SideEffect { position.bottomInset.floatValue = shellBottom.value }

                val scroll = position.scroll
                if (destination == Page.Welcome) {
                    Box(Modifier.fillMaxSize()) {
                        liveWelcome(screen)
                        if (leaving) Box(Modifier.matchParentSize().clickable(enabled = false) {})
                    }
                } else if (destination == Page.Guide) {
                    Box(Modifier.fillMaxSize()) {
                        screen.QuickGuideScreen(onDone = screen.back)
                        if (leaving) Box(Modifier.matchParentSize().clickable(enabled = false) {})
                    }
                } else if (destination == Page.About) {
                    Box(Modifier.fillMaxSize()) {
                        screen.AboutScreen(scroll = scroll)
                        if (leaving) Box(Modifier.matchParentSize().clickable(enabled = false) {})
                    }
                } else kit.PageFrame(
                    title = destTitle,
                    headerStyle = headerStyle,
                    back = if (!primary && !lobbyView && destCanBack) screen.back else null,
                    overScroll = !(destination == Page.Home && s.deviceId.isNotBlank()),
                    actions = {
                        if (destination == Page.Device && !leaving) screen.AudioRefreshAction()
                        if (destination == Page.Actions) {
                            Box(Modifier.padding(end = 6.dp)) {
                                DetailAction(R.drawable.ic_dash_refresh, tr("恢复默认", "Reset")) {
                                    screen.command("notification", "notifActions" to QuickActions.defaults)
                                }
                            }
                        }
                        if (destination == Page.Posture && s.ready && s.device.has("posture") && s.task == null) {
                            Box(Modifier.padding(end = 6.dp)) {
                                DetailAction(R.drawable.ic_dash_refresh, tr("同步记录", "Sync history")) {
                                    screen.command("syncPosture", "since" to 0)
                                }
                            }
                        }
                        if (destination == Page.White && s.online) {
                            val syncing = s.frame.obj("whiteNoise").optBoolean("syncing")
                            Box(Modifier.padding(end = 6.dp)) {
                                DetailAction(R.drawable.ic_dash_refresh, tr("更新目录", "Sync catalog")) {
                                    if (!syncing) screen.command("whiteNoiseSync")
                                }
                            }
                        }
                    },
                ) { framePadding, scrollModifier ->
                    val dockHeight = navBottom + 80.dp
                    val bottom = when {
                        reserveListDock -> 16.dp
                        overlay -> dockHeight + 24.dp
                        !bottomDock -> navBottom + 20.dp
                        else -> 20.dp
                    }
                    val topPad = when {
                        dashboard -> 0.dp
                        destination == Page.Board || lobbyView ->
                            WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp
                        else -> framePadding.calculateTopPadding() + 4.dp
                    }
                    val surface = colors.surface
                    val listEdge = if (!reserveListDock) Modifier else Modifier.drawWithContent {
                        drawContent()
                        if (scroll.canScrollForward) {
                            drawRect(Brush.verticalGradient(listOf(Color.Transparent, surface),
                                startY = size.height - 24.dp.toPx(), endY = size.height))
                        }
                    }
                    Box(Modifier.fillMaxSize().padding(bottom = effectiveBottom).then(listEdge)) {
                        if (destination == Page.LicenseText) {
                            LicenseReader(screen.licenseFile.value, topPad, bottom, scrollModifier)
                        } else if (destination == Page.Board) {
                            Box(Modifier.fillMaxSize().padding(top = topPad), contentAlignment = Alignment.TopCenter) {
                                screen.DashboardEditor()
                            }
                        } else kit.Refresh(dashboard, s.device.optBoolean("refreshing"),
                            if (dashboard) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else topPad, {
                            val current = vm.state.value
                            if (!leaving && current.session == s.session && current.deviceId == s.deviceId) {
                                if (current.ready && current.task == null && !current.device.optBoolean("refreshing")) screen.command("refresh")
                                else if (current.canReconnect) screen.command("selectDevice", "address" to current.selected)
                            }
                        }) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                if (dashboard) {
                                    if (screen.readOnly) screen.Dashboard(scroll, bottom)
                                    else liveDashboard(screen, scroll, bottom)
                                } else if (lobbyView && (panes.split || panes.tabletop)) {
                                    screen.Lobby(scroll, topPad, bottom, hasDock = primary && panes.split && !panes.rail)
                                } else Column(
                                    Modifier.widthIn(max = 600.dp).fillMaxSize()
                                        .then(scrollModifier)
                                        .verticalScroll(scroll)
                                        .padding(start = 16.dp, end = 16.dp, top = topPad, bottom = bottom),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    with(screen) {
                                        if (destination == Page.Control || destination == Page.Quick && !expired) {
                                            SessionBar(showStatus = !primary)
                                        }
                                        PageBody(destination, expired, shortcut)
                                    }
                                }
                            }
                        }
                        if (leaving) Box(Modifier.matchParentSize().clickable(enabled = false) {})
                    }
                }
            }

            // Only standalone destinations without a persistent pane need the product fallback.
            @Composable
            fun ShowPage(screen: Screen, destination: Page, depth: Int, leaving: Boolean, position: PagePosition) {
                val panes = LocalPodsLayout.current
                val isolated = !splitDashboard && master == null && panes.separating && destination !in tabs &&
                    (!destination.fullWindow || destination == Page.Board)
                if (isolated) {
                    Box(panes.listPane().clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                        Box(Modifier.sizeIn(maxWidth = 380.dp, maxHeight = 380.dp).fillMaxSize(.8f)) {
                            if (s.deviceId.isNotBlank()) screen.ProductPhoto()
                            else Image(ImageVector.vectorResource(R.drawable.ic_opods), null, Modifier.align(Alignment.Center).size(96.dp))
                        }
                    }
                }
                Box(if (isolated) panes.detailPane() else Modifier.fillMaxSize()) {
                    val singlePane = isolated || splitDashboard
                    CompositionLocalProvider(LocalPodsLayout provides if (singlePane) PodsLayout(tablet = true) else panes) {
                        DestinationContent(screen, destination, depth, leaving, position)
                    }
                }
            }

            SharedTransitionLayout(Modifier.fillMaxSize().padding(edgeInsets).imePadding()) {
                val snap = peeking
                val returning = snap?.modelReturn?.takeIf { it.device == s.deviceId.lowercase() }
                val detailOverDashboard = splitDashboard && page != Page.Home && snap?.page != Page.Home &&
                    navTransition.currentState.first != Page.Home
                CompositionLocalProvider(LocalSharedScope provides this, LocalModelReturn provides returning,
                    LocalPodsLayout provides layout, LocalDashboardDetail provides detailOverDashboard) {
                    if (splitDashboard) {
                        // Keep one live model and backdrop outside the animated detail, including
                        // during predictive back. A header action starts at the dashboard root.
                        val home = screen.withNavigation({ target ->
                            if (target != page && snap == null && !backCommitting) {
                                if (target == Page.Lobby) auto = false
                                stack = listOf(Page.Home.name, target.name)
                            }
                        }, ::back)
                        DestinationContent(home, Page.Home, 1, false, positions.getValue(Page.Home to 1))
                    } else if (master != null) {
                        val listScreen = screen.withNavigation({ target ->
                            if (target != page && !backCommitting) {
                                if (target == Page.Lobby) auto = false
                                stack = stack.take(masterDepth) + target.name
                            }
                        }, { if (masterDepth > 1) stack = stack.take(masterDepth - 1) else root(Page.Home) })
                        val selected = Page.valueOf(visibleStack[masterDepth])
                        Box(layout.listPane()) {
                            CompositionLocalProvider(LocalSelectedDetail provides selected) {
                                DestinationContent(listScreen, master, masterDepth, false, positions.getValue(master to masterDepth))
                            }
                        }
                    }
                    val detailBounds = if (splitDashboard || master != null) layout.detailPane() else Modifier.fillMaxSize()
                    Box(detailBounds) {
                        // Keep the preview's scroll and top bar independent of the live destination.
                        if (snap != null && !(splitDashboard && snap.page == Page.Home)) {
                            val underlay = Modifier.fillMaxSize().clearAndSetSemantics {}
                            val preview = when {
                                returning != null -> underlay.graphicsLayer {
                                    alpha = ((backProgress.value - .25f) / .65f).coerceIn(0f, 1f)
                                }
                                snap.motion == BackMotion.Center -> underlay.centerBack(incoming = true) { backProgress.value }
                                else -> underlay.graphicsLayer {
                                    val parallax = minOf(size.width * .25f, 112.dp.toPx())
                                    translationX = -snap.direction * parallax * (1f - backProgress.value)
                                }.drawWithContent {
                                    drawContent()
                                    val scrimAlpha = (0.26f * (1f - backProgress.value)).coerceIn(0f, 0.26f)
                                    if (scrimAlpha > 0.002f) drawRect(Color.Black.copy(alpha = scrimAlpha))
                                }
                            }
                            val panes = peekLayout ?: layout
                            Box(preview.padding(start = peekLayout?.railWidth ?: 0.dp)) {
                                CompositionLocalProvider(LocalPageLeaving provides true, LocalPodsLayout provides panes,
                                    LocalLobbyThumbnail provides returning?.thumbnail) {
                                    val readOnly = remember(screen) { screen.backPreview() }
                                    val suggested = defaultPage(snap.page)
                                    if (suggested != null && (panes.split || panes.tabletop)) {
                                        Box(panes.listPane()) {
                                            CompositionLocalProvider(LocalSelectedDetail provides suggested) {
                                                DestinationContent(readOnly, snap.page, snap.depth, true, snap.position)
                                            }
                                        }
                                        Box(panes.detailPane()) {
                                            val bar = kit.rememberPageBarState()
                                            val position = remember(bar) { PagePosition(ScrollState(0), bar, mutableFloatStateOf(0f)) }
                                            DestinationContent(readOnly, suggested, snap.depth + 1, true, position, suggested = true)
                                        }
                                    } else ShowPage(readOnly, snap.page, snap.depth, true, snap.position)
                                }
                            }
                        }

                        navTransition.AnimatedContent(
                            Modifier.fillMaxSize(),
                            contentKey = { it.first },
                            transitionSpec = {
                                val (from, before) = initialState
                                val (to, after) = targetState
                                val z = after.toFloat()
                                if (settledStack === stack) {
                                    return@AnimatedContent ContentTransform(
                                        targetContentEnter = EnterTransition.None,
                                        initialContentExit = ExitTransition.None,
                                        targetContentZIndex = z,
                                        sizeTransform = null,
                                    )
                                }
                                val transform = when {
                                    changesPaneHost(from, to) -> fadeIn(tween(180)) togetherWith ExitTransition.None
                                    from == Page.Board || to == Page.Board ->
                                        (fadeIn(tween(190)) + scaleIn(tween(240), initialScale = .96f)) togetherWith fadeOut(tween(130))
                                    (from == Page.Lobby && to == Page.Home) || (from == Page.Home && to == Page.Lobby) ->
                                        // Clear the old header before the new title appears behind the moving model.
                                        fadeIn(tween(DeviceTransitionMillis - 110, delayMillis = 110, easing = EaseOutCubic)) togetherWith
                                            fadeOut(tween(145, easing = FastOutSlowInEasing))
                                    from == Page.Welcome || to == Page.Welcome ->
                                        fadeIn(tween(320, easing = EaseOutCubic)) togetherWith fadeOut(tween(260, easing = EaseInCubic))
                                    from in tabs && to in tabs && before == after -> {
                                        val direction = if (tabs.indexOf(to) > tabs.indexOf(from)) 1 else -1
                                        slideInHorizontally(tween(320, easing = MiuixNavEasing)) { direction * it } togetherWith
                                            slideOutHorizontally(tween(320, easing = MiuixNavEasing)) { -direction * it }
                                    }
                                    material -> {
                                        // Use the same depth cue for toolbar clicks and buttons without progress.
                                        val popping = after < before
                                        val enter = scaleIn(tween(250, easing = MaterialBackEasing),
                                            initialScale = if (popping) 1.10f else .90f) + fadeIn(tween(160, 78))
                                        val exit = scaleOut(tween(180, easing = MaterialBackEasing),
                                            targetScale = if (popping) .90f else 1.10f) + fadeOut(tween(115))
                                        enter togetherWith exit
                                    }
                                    after < before ->
                                        slideInHorizontally(tween(320, easing = MiuixNavEasing)) { -it / 4 } togetherWith
                                            slideOutHorizontally(tween(320, easing = MiuixNavEasing)) { it }
                                    else ->
                                        slideInHorizontally(tween(340, easing = MiuixNavEasing)) { it } togetherWith
                                            slideOutHorizontally(tween(340, easing = MiuixNavEasing)) { -it / 4 }
                                }
                                ContentTransform(
                                    targetContentEnter = transform.targetContentEnter,
                                    initialContentExit = transform.initialContentExit,
                                    targetContentZIndex = z,
                                    sizeTransform = null,
                                )
                            },
                        ) { (destination, depth) ->
                            if (splitDashboard && destination == Page.Home) {
                                // The cards already occupy this pane in the live dashboard.
                                Spacer(Modifier.fillMaxSize())
                                return@AnimatedContent
                            }
                            val leaving = destination != page
                            val (fromPage, fromDepth) = navTransition.currentState
                            val (toPage, toDepth) = navTransition.targetState
                            // Capture the selected row before connection updates can replace its artwork.
                            val transferring = destination == Page.Home && fromPage == Page.Lobby && toPage == Page.Home && snap == null
                            val lobbyThumbnail = remember(transferring, s.deviceId) {
                                if (transferring) s.saved?.let { s.lobbyThumbnail(it) } else null
                            }
                            val isModalPair = fromPage == Page.Board || toPage == Page.Board ||
                                fromPage == Page.Welcome || toPage == Page.Welcome ||
                                (fromPage == Page.Lobby && toPage == Page.Home) || (fromPage == Page.Home && toPage == Page.Lobby)
                            val isDepthSlide = !material && navTransition.isRunning && snap == null && settledStack !== stack &&
                                fromDepth != toDepth && !isModalPair && !changesPaneHost(fromPage, toPage)
                            val lowDepth = minOf(fromDepth, toDepth)
                            val depthSpan = (maxOf(fromDepth, toDepth) - lowDepth).coerceAtLeast(1)
                            fun slideFrac() = ((navDepthProgress - lowDepth) / depthSpan).coerceIn(0f, 1f)
                            val isTopSlidingPage = isDepthSlide && depth == maxOf(fromDepth, toDepth)
                            val isUnderlyingPage = isDepthSlide && depth == lowDepth

                            // Keep the outgoing surface in its final pose until disposal.
                            val itemMod = when {
                                returning != null && destination == Page.Lobby -> Modifier.fillMaxSize()
                                    .graphicsLayer { alpha = (1f - backProgress.value / .4f).coerceIn(0f, 1f) }
                                    .background(colors.surface)
                                snap?.motion == BackMotion.Center && destination == snap.fromPage ->
                                    Modifier.fillMaxSize().centerBack(incoming = false) { backProgress.value }
                                        .background(colors.surface)
                                snap != null && destination == snap.fromPage -> {
                                    val sign = snap.direction
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val bp = backProgress.value
                                            val limit = BackMotion.Slide.previewLimit
                                            val radius = (bp.coerceIn(0f, limit) / limit * 26f).dp
                                            // A tablet shouldn't fling a whole landscape window across the display.
                                            val travel = minOf(size.width, MaxSlideTravel.toPx())
                                            translationX = sign * bp * travel
                                            alpha = when {
                                                bp >= .999f -> 0f
                                                travel < size.width -> ((1f - bp) / (1f - limit)).coerceIn(0f, 1f)
                                                else -> 1f
                                            }
                                            clip = true
                                            shape = RoundedCornerShape(radius)
                                            shadowElevation = 20.dp.toPx() * (1f - bp)
                                        }
                                        .background(colors.surface)
                                        .drawWithContent {
                                            drawContent()
                                            val edgeW = 14.dp.toPx()
                                            val edgeAlpha = 0.14f * (1f - backProgress.value)
                                            if (edgeAlpha > 0.002f) {
                                                if (sign > 0f) {
                                                    drawRect(
                                                        Brush.horizontalGradient(
                                                            listOf(Color.Black.copy(alpha = edgeAlpha), Color.Transparent),
                                                            startX = 0f,
                                                            endX = edgeW,
                                                        ),
                                                    )
                                                } else {
                                                    drawRect(
                                                        Brush.horizontalGradient(
                                                            listOf(Color.Transparent, Color.Black.copy(alpha = edgeAlpha)),
                                                            startX = size.width - edgeW,
                                                            endX = size.width,
                                                        ),
                                                    )
                                                }
                                            }
                                        }
                                }
                                isTopSlidingPage -> Modifier
                                    .fillMaxSize()
                                    .background(colors.surface)
                                    .drawWithContent {
                                        drawContent()
                                        val edgeW = 14.dp.toPx()
                                        val edgeAlpha = (0.14f * kotlin.math.sin(slideFrac() * kotlin.math.PI).toFloat()).coerceIn(0f, 0.14f)
                                        if (edgeAlpha > 0.002f) {
                                            drawRect(
                                                Brush.horizontalGradient(
                                                    listOf(Color.Black.copy(alpha = edgeAlpha), Color.Transparent),
                                                    startX = 0f,
                                                    endX = edgeW,
                                                ),
                                            )
                                        }
                                    }
                                isUnderlyingPage -> Modifier
                                    .fillMaxSize()
                                    .background(colors.surface)
                                    .drawWithContent {
                                        drawContent()
                                        val scrimAlpha = (0.16f * slideFrac()).coerceIn(0f, 0.16f)
                                        if (scrimAlpha > 0.002f) {
                                            drawRect(Color.Black.copy(alpha = scrimAlpha))
                                        }
                                    }
                                detailOverDashboard && !navTransition.isRunning -> Modifier.fillMaxSize()
                                else -> Modifier.fillMaxSize().background(colors.surface)
                            }

                            Box(itemMod) {
                                CompositionLocalProvider(
                                    LocalAnimatedScope provides this@AnimatedContent,
                                    LocalLobbyThumbnail provides (returning?.thumbnail ?: lobbyThumbnail),
                                    LocalLobbyProgress provides lobbyProgress.takeIf {
                                        destination == Page.Home && toPage == Page.Lobby && snap == null
                                    },
                                    LocalPageLeaving provides leaving,
                                ) {
                                    holder.SaveableStateProvider(destination.name) {
                                        // A popped page can still be visible during its exit animation.
                                        val current = positions[destination to depth]
                                        val retained = remember { current }
                                        val position = current ?: retained ?: return@SaveableStateProvider
                                        // Remeasuring a departing page without its dock must not clamp its saved scroll.
                                        val displayed = remember(position, leaving) {
                                            if (leaving) position.snapshot() else position
                                        }
                                        ShowPage(screen, destination, depth, leaving, displayed)
                                    }
                                }
                            }
                        }
                        returning?.Overlay { backProgress.value }
                    }
                }
            }
        }
    }
}

@Composable private fun ModelInspectorHost(
    screen: Screen, modelInspect: ModelInspectState, layout: PodsLayout, shell: PodsLayout,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalModelInspect provides modelInspect, LocalPodsLayout provides shell,
        LocalWindowPodsLayout provides layout) {
        Box(Modifier.fillMaxSize()) {
            val blurRadius = (18f * modelInspect.expansion).dp
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (modelInspect.active) Modifier.clearAndSetSemantics {} else Modifier)
                    .then(if (blurRadius > 0.1.dp) Modifier.blur(blurRadius, BlurredEdgeTreatment.Unbounded) else Modifier),
            ) {
                content()
            }
            with(screen) { ModelInspectorOverlay(modelInspect) }
        }
    }
}

@Composable private fun Screen.PageBody(page: Page, expired: Boolean, shortcut: String) {
    when (page) {
        Page.Welcome, Page.Guide, Page.Lobby, Page.Connect -> ConnectionPage(page)
        Page.Home -> Lobby()
        Page.Device -> EarbudInfo()
        Page.EqEditor -> EqEditorPage()
        Page.BatteryRecords -> EarbudBatteryRecords()
        Page.BackupCloud -> BackupCloudPage()
        Page.BackupServer -> BackupServerPage()
        Page.Quick -> if (expired) Hint(tr("耳机连接已变化", "Earbuds changed")) else Controls(page, shortcut)
        Page.Control, Page.Noise, Page.Gestures, Page.EQ, Page.Game, Page.Tones, Page.VoiceCommands,
        Page.Peers -> Controls(page, shortcut)
        Page.Unlock, Page.Features, Page.Debug -> DebugPage(page)
        Page.Golden -> GoldenPage()
        Page.White -> WhitePage()
        Page.Power, Page.PowerDay, Page.Listening, Page.Posture, Page.Mobility, Page.MobilityHistory, Page.MobilityFull -> HealthPage(page)
        else -> SettingsPage(page)
    }
}

@Composable private fun HeaderAction(title: String, click: () -> Unit) {
    kit.Label(title, Modifier.clickable(onClick = click).padding(horizontal = 12.dp, vertical = 10.dp), 14, colors.primary, true)
}

@Composable internal fun Screen.SessionBar(showStatus: Boolean) {
    val running = tasks.firstOrNull(s::canStop)
    if (running != null) kit.Action(tr("停止", "Stop") + " · " + controlName(running), Modifier.fillMaxWidth(), primary = true) {
        write(running, 0)
    }
    if (s.device.optBoolean("findPhone")) kit.Action(tr("停止手机响铃", "Silence phone"), Modifier.fillMaxWidth()) { command("silence") }
    if (showStatus && (!s.ready || s.preview || s.device.optBoolean("refreshing"))) {
        val msg = when {
            s.preview -> tr("模拟耳机", "Simulated earbuds")
            s.syncingControls || s.device.optBoolean("refreshing") -> tr("正在同步耳机设置…", "Syncing settings…")
            s.online -> tr("已连接，暂不支持控制", "Connected · Controls unavailable")
            s.phase in listOf("connecting", "identifying", "reconnecting") -> tr("连接中…", "Connecting…")
            else -> tr("耳机未连接", "Disconnected")
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            kit.Label(msg, Modifier.weight(1f), 13, colors.muted)
            if (s.preview) HeaderAction(tr("退出演示", "Exit demo")) { command("endPreview"); root(Page.Lobby) }
            else if (!s.online && s.saved != null) HeaderAction(tr("重新连接", "Reconnect")) { command("selectDevice", "address" to s.selected) }
        }
    }
}
