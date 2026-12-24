package dev.pedroz.opods

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.json.JSONObject

internal enum class Page(val zh: String, val en: String) {
    Home("仪表盘", "Dashboard"), Control("控制", "Controls"), Settings("设置", "Settings"),
    Welcome("OPods", "OPods"), Guide("使用指南", "Quick guide"), Lobby("我的耳机", "My earbuds"),
    Connect("连接与后台", "Connection"), Theme("外观", "Appearance"), Icons("应用图标", "App icon"),
    Backup("备份与恢复", "Backup and restore"), About("关于", "About"), Notices("通知", "Notifications"),
    Actions("快捷操作", "Quick actions"), LiveSettings("实时通知", "Live updates"), Debug("调试设置", "Debug settings"),
    Unlock("功能解锁", "Feature unlock"), Features("隐藏功能", "Hidden features"), Device("耳机详情", "Device details"), Board("编辑仪表盘", "Edit dashboard"),
    Noise("降噪控制", "Noise control"), Gestures("耳机手势", "Gestures"), EQ("均衡器与音效", "Equalizer"),
    Peers("多设备连接", "Multipoint"), Power("电量与续航", "Battery history"), Listening("听音健康", "Listening health"),
    Posture("颈椎健康", "Neck health"), Mobility("活动度检测", "Mobility"), Golden("黄金听感", "Golden Sound"),
    White("白噪音", "White noise"), Quick("快捷控制", "Quick control"), Model("耳机模型", "Earbud model"),
    Effects("播放动效", "Playback effects"), Licenses("开源许可", "Licenses");
    val title get() = tr(zh, en)
}

internal class Screen(
    val s: PodsState, val vm: PodsViewModel, private val dispatch: Dispatch,
    val go: (Page) -> Unit, val root: (Page) -> Unit, val back: () -> Unit,
) {
    val env get() = s.env
    fun request(method: String, args: JSONObject = JSONObject(), done: (Any?) -> Unit = {}) {
        if (method.startsWith("whiteNoise")) {
            args.put("deviceKey", s.deviceId.uppercase()).put("session", s.session)
        }
        dispatch(method, args.put("id", s.session), done)
    }
    fun command(method: String, vararg args: Pair<String, Any?>) = request(method, json(*args))
    fun write(key: String, v: Int, args: JSONObject = JSONObject()) = vm.change(s, key, v, args)
    fun system(target: String) = command("settings", "target" to target)
    fun message(text: String) = vm.notify(text)
}

@Composable internal fun OPodsApp(vm: PodsViewModel, dispatch: Dispatch, renderer: PodsKit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val env = state.env
    val context = LocalContext.current
    val dark = when (env.str("theme")) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val accent = env.optInt("accent").takeIf { it != 0 && env.optBoolean("dynamic") }
        ?: env.optInt("seedColor", 0xFF006D61.toInt())
    val density = LocalDensity.current
    val scale = if (env.optBoolean("textScaleEnabled")) env.optDouble("textScale", 1.0).toFloat() else density.fontScale
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    LaunchedEffect(vm) {
        vm.notices.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }
    CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
        renderer.Theme(Appearance(dark, Color(accent), env.str("colorStyle"), env.optBoolean("pureBlack"), env.str("fontFamily"))) {
            Navigation(vm, dispatch, state)
        }
    }
}

@Composable private fun Navigation(vm: PodsViewModel, dispatch: Dispatch, s: PodsState) {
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
    val expired = shortcutDevice != s.deviceId || shortcutSession != s.session
    val page = Page.valueOf(stack.last())
    fun root(p: Page) { auto = false; stack = listOf(p.name) }
    fun back() {
        if (stack.size > 1) stack = stack.dropLast(1)
        else if (page != Page.Home) root(Page.Home)
    }
    val screen = Screen(s, vm, dispatch, { p ->
        if (p == Page.Lobby) auto = false
        if (p.name != stack.last()) stack = stack + p.name
    }, ::root, ::back)
    LaunchedEffect(vm) {
        vm.shortcuts.collect { target ->
            val current = vm.state.value
            if (current.env.optBoolean(ONBOARDING_COMPLETE)) {
                shortcutDevice = current.deviceId
                shortcutSession = current.session
                shortcut = current.shortcut(target).orEmpty()
                root(if (shortcut.isEmpty()) Page.Lobby else Page.Home)
                if (shortcut.isNotEmpty()) stack = stack + Page.Quick.name
            }
        }
    }
    LaunchedEffect(page, auto) { screen.command("lobby", "visible" to (page == Page.Lobby), "automatic" to auto) }
    LaunchedEffect(page, s.online, auto) {
        if (page == Page.Lobby && auto && s.online) root(Page.Home)
    }
    LaunchedEffect(s.deviceId, s.ready) {
        if (s.ready && !s.preview) screen.command("status")
    }
    val tabs = listOf(Page.Home, Page.Control, Page.Settings)
    val main = stack.size == 1 && page in tabs || page == Page.Board
    val floating = main && s.env.optBoolean("floatingBar", true)
    val canBack = stack.size > 1 || main && page != Page.Home
    BackHandler(enabled = canBack) { back() }
    val holder = rememberSaveableStateHolder()
    val tabIcons = listOf(R.drawable.ic_dash_grid, R.drawable.ic_dash_sliders, R.drawable.ic_dash_settings)
    kit.Frame(
        title = if (page == Page.Home) "OPods" else page.title,
        back = if (!main && canBack) ::back else null,
        actions = {
            if (page == Page.Lobby) HeaderAction(Page.Settings.title) { screen.go(Page.Settings) }
        },
        tabs = if (main) tabs.mapIndexed { i, p -> Tab(p.title, ImageVector.vectorResource(tabIcons[i])) } else emptyList(),
        selected = tabs.indexOf(page).coerceAtLeast(0), floating = floating,
        select = { root(tabs[it]) }
    ) { padding ->
        val dir = LocalLayoutDirection.current
        val edgeInsets = PaddingValues(
            start = padding.calculateStartPadding(dir), end = padding.calculateEndPadding(dir),
        )
        Box(Modifier.fillMaxSize().padding(edgeInsets).imePadding(), contentAlignment = Alignment.TopCenter) {
            AnimatedContent(page to stack.size, Modifier.fillMaxSize(), contentKey = { it.first },
                transitionSpec = {
                    val (from, before) = initialState
                    val (to, after) = targetState
                    when {
                        from == Page.Board || to == Page.Board ->
                            (fadeIn(tween(190)) + scaleIn(tween(240), initialScale = .96f)) togetherWith fadeOut(tween(130))
                        from in tabs && to in tabs && before == after -> {
                            val direction = if (tabs.indexOf(to) > tabs.indexOf(from)) 1 else -1
                            slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { direction * it } togetherWith
                                slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -direction * it }
                        }
                        after < before -> (slideInHorizontally(tween(240)) { -it / 5 } + fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(240)) { it } + fadeOut(tween(220)))
                        else -> (slideInHorizontally(tween(280)) { it } + fadeIn(tween(190))) togetherWith
                            (slideOutHorizontally(tween(250)) { -it / 5 } + fadeOut(tween(180)))
                    }.using(null)
                }, label = "Navigation") { (destination, depth) ->
                holder.SaveableStateProvider(destination.name) {
                    val primary = depth == 1 && destination in tabs || destination == Page.Board
                    val dashboard = destination == Page.Home && s.deviceId.isNotBlank()
                    val overlay = primary && destination == Page.Home && s.env.optBoolean("floatingBar", true)
                    // Retain the outgoing page's measurements as the scaffold changes bars.
                    val measured = PaddingValues(top = if (primary) 0.dp else padding.calculateTopPadding(),
                        bottom = if (overlay) 0.dp else padding.calculateBottomPadding())
                    var lastInsets by remember { mutableStateOf(measured) }
                    val leaving = destination != page
                    if (!leaving && lastInsets != measured) SideEffect { lastInsets = measured }
                    val pageInsets = if (leaving) lastInsets else measured
                    val margin = if (dashboard) 0.dp else 16.dp
                    val scroll = rememberScrollState()
                    val dockHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 83.dp
                    val bottom = if (overlay) dockHeight + 24.dp else 12.dp
                    val top = if (primary && !dashboard) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp
                    val refreshable = destination == Page.Home || destination == Page.Control
                    Box(Modifier.fillMaxSize().padding(pageInsets)) {
                        if (destination == Page.Board) {
                            Box(Modifier.fillMaxSize().padding(top = top + 8.dp), contentAlignment = Alignment.TopCenter) {
                                screen.Dashboard(destination)
                            }
                        } else kit.Refresh(refreshable, s.device.optBoolean("refreshing"), {
                            if (s.ready) screen.command("refresh")
                        }) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                Column(Modifier.widthIn(max = 600.dp).fillMaxSize().verticalScroll(scroll)
                                    .padding(start = margin, end = margin, top = if (dashboard) 0.dp else top + 8.dp, bottom = bottom),
                                    verticalArrangement = Arrangement.spacedBy(if (destination == Page.Control) 10.dp else 9.dp)) {
                                    with(screen) {
                                        if (primary && !dashboard) PodsHeader(destination)
                                        if (destination == Page.Control || destination == Page.Quick && !expired)
                                            SessionBar(showStatus = !primary)
                                        PageBody(destination, expired, shortcut)
                                    }
                                }
                                if (primary && s.env.optBoolean("floatingBar", true) && scroll.canScrollForward) {
                                    val fade = if (destination == Page.Home) dockHeight + 16.dp else 23.dp
                                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(fade)
                                        .background(Brush.verticalGradient(listOf(Color.Transparent, colors.surface))))
                                }
                            }
                        }
                        if (leaving) Box(Modifier.matchParentSize().clickable(enabled = false) {})
                    }
                }
            }
        }
    }
}

@Composable private fun Screen.PageBody(page: Page, expired: Boolean, shortcut: String) {
    when (page) {
        Page.Welcome, Page.Guide, Page.Lobby, Page.Connect -> ConnectionPage(page)
        Page.Home, Page.Board, Page.Device, Page.Model -> Dashboard(page)
        Page.Quick -> if (expired) Hint(tr("耳机连接已变化", "Earbuds changed")) else Controls(page, shortcut)
        Page.Control, Page.Noise, Page.Gestures, Page.EQ, Page.Peers -> Controls(page, shortcut)
        Page.Unlock, Page.Features, Page.Debug -> DebugPage(page)
        Page.Golden -> GoldenPage()
        Page.White -> WhitePage()
        Page.Power, Page.Listening, Page.Posture, Page.Mobility -> HealthPage(page)
        else -> SettingsPage(page)
    }
}

@Composable private fun HeaderAction(title: String, click: () -> Unit) {
    kit.Label(title, Modifier.clickable(onClick = click).padding(horizontal = 12.dp, vertical = 14.dp), 15, colors.primary, true)
}

@Composable internal fun Screen.SessionBar(showStatus: Boolean) {
    val running = tasks.firstOrNull(s::canStop)
    if (running != null) kit.Action(tr("停止", "Stop") + " · " + controlName(running), Modifier.fillMaxWidth(), primary = true) {
        write(running, 0)
    }
    if (s.device.optBoolean("findPhone")) kit.Action(tr("停止手机响铃", "Silence phone")) { command("silence") }
    if (showStatus && (!s.ready || s.preview || s.device.optBoolean("refreshing"))) {
        val msg = when {
            s.preview -> tr("模拟耳机", "Simulated earbuds")
            s.online -> tr("正在同步耳机设置…", "Syncing settings…")
            s.phase in listOf("connecting", "identifying", "reconnecting") -> tr("连接中…", "Connecting…")
            else -> tr("耳机离线", "Offline")
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            kit.Label(msg, Modifier.weight(1f), 14, colors.muted)
            if (s.preview) HeaderAction(tr("退出演示", "Exit demo")) { command("endPreview"); root(Page.Lobby) }
            else if (!s.online && s.saved != null) HeaderAction(tr("重新连接", "Reconnect")) { command("selectDevice", "address" to s.selected) }
        }
    }
}
