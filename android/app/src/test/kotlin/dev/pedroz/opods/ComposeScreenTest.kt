package dev.pedroz.opods

import android.app.Application
import androidx.activity.BackEventCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComposeScreenTest {
    @get:Rule val ui = createComposeRule()
    private val writes = mutableListOf<Pair<String, Int>>()
    private val vm = PodsViewModel { writes += it.getString("key") to it.getInt("value") }
    private val dispatch: Dispatch = { method, _, done ->
        if (method == "completeOnboarding") vm.environment(json(ONBOARDING_COMPLETE to true))
        if (method == "preview") vm.accept(demoFrame())
        if (method == "endPreview") vm.accept(json("phase" to "idle", "id" to 0L))
        done(true)
    }

    private fun demoFrame(clip: Boolean = false) = json("id" to 13L, "phase" to "preview",
        "device" to org.json.JSONArray(java.io.File(requireNotNull(System.getProperty("opods.demo"))).readText())
            .getJSONObject(if (clip) 1 else 0))

    @Before fun language() { NativeLanguage.resolve("zh", "zh") }

    private fun capture(name: String, settle: Boolean = true, node: SemanticsNodeInteraction? = null) {
        val directory = System.getenv("OPODS_CAPTURE_DIR") ?: return
        if (settle) ui.mainClock.advanceTimeBy(950)
        val image = (node ?: ui.onRoot()).captureToImage().asAndroidBitmap()
        java.io.File(directory, "$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    // Dialogs have a separate window. Robolectric cannot PixelCopy those via captureToImage().
    private fun captureDialog(name: String) {
        val directory = System.getenv("OPODS_CAPTURE_DIR") ?: return
        ui.mainClock.advanceTimeBy(950)
        val image = ui.runOnIdle {
            requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog().window).decorView.drawToBitmap()
        }
        java.io.File(directory, "$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun dockAnimatesThePageAndPreservesTabState() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
        val record = System.getenv("OPODS_MOTION") == "true"
        var frameIndex = 0
        fun frames(count: Int) {
            repeat(count) {
                ui.mainClock.advanceTimeBy(32)
                if (record) capture("motion-" + (frameIndex++).toString().padStart(3, '0'), settle = false)
            }
        }
        fun mode(value: Int) {
            val next = demoFrame()
            next.getJSONObject("device").getJSONObject("controls").getJSONObject("anc").put("value", value)
            ui.runOnIdle { vm.accept(next) }
        }
        ui.mainClock.autoAdvance = false
        try {
            if (record) {
                frames(12)
                mode(2)
                frames(19)
                mode(1)
                frames(17)
                mode(7)
                frames(21)
            }
            ui.onNodeWithContentDescription("控制").performClick()
            frames(4)
            val mid = ui.onNodeWithText("设备与健康").fetchSemanticsNode().positionInRoot.x
            frames(10)
            val end = ui.onNodeWithText("设备与健康").fetchSemanticsNode().positionInRoot.x
            ui.onNodeWithText("耳机控制").assertDoesNotExist()
            org.junit.Assert.assertTrue("Control page must move into the viewport", mid > end + 10f)
            ui.onNodeWithContentDescription("设置").performClick()
            frames(16)
            ui.onNodeWithContentDescription("仪表盘").performClick()
            frames(if (record) 24 else 16)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
    }

    @Test fun onboardingThemeChangesStayOnTheSameStep() {
        var env = json(ONBOARDING_COMPLETE to false, "accent" to 0xff917587.toInt(), "uiStyle" to "miuix")
        vm.environment(env)
        val edit: Dispatch = { method, args, done ->
            if (method == "theme") {
                env = env.merged(args)
                if (args.has("seed")) env.put("seedColor", args.getLong("seed"))
                if (args.has("value")) env.put("theme", args.getString("value"))
                vm.environment(env)
            }
            done(true)
        }
        ui.setContent { OPodsApp(vm, edit, MiuixKit) }
        ui.onNodeWithText("开始使用").performClick()
        ui.onNodeWithText("界面外观").assertIsDisplayed()
        capture("setup-appearance")
        ui.onNodeWithText("M3E").performClick()
        // Switching the renderer replaces the entire card, including its semantics.
        ui.mainClock.advanceTimeBy(300)
        capture("setup-switch")
        ui.onNodeWithText("M3E").assertIsSelected()
        ui.onNodeWithText("界面外观").assertIsDisplayed()
        ui.onNodeWithText("深色").performClick()
        ui.onNodeWithText("跟随系统配色").performScrollTo().performClick()
        ui.onNodeWithText("翠青").performScrollTo().performClick()
        ui.onNodeWithText("翠青").assertIsSelected()
        capture("setup-material")
        ui.onNodeWithText("自定义").assertDoesNotExist()
        ui.onNodeWithText("恢复默认主题").assertDoesNotExist()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("播放动效").assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("M3E").assertIsSelected()
        ui.onNodeWithText("翠青").assertIsSelected()
        ui.runOnIdle {
            assertEquals("dark", env.str("theme"))
            assertEquals(false, env.optBoolean("dynamic"))
        }
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun narrowSetupKeepsEffectsReadableAndActionsReachable() {
        vm.environment(json(ONBOARDING_COMPLETE to false, "liquidGlass" to "standard", "textScale" to 1.35))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("开始使用").performClick()
        ui.onNodeWithText("岩灰").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("继续").assertIsDisplayed().performClick()
        for (label in listOf("关闭", "自由流动", "随声波动")) {
            val result = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            ui.onNodeWithText(label, useUnmergedTree = true).performScrollTo()
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) {
                    org.junit.Assert.assertTrue(it(result))
                }
            org.junit.Assert.assertFalse(label, result.single().isLineEllipsized(0))
        }
        ui.onNodeWithText("星云").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("继续").assertIsDisplayed().performClick()
        ui.onNodeWithText("稍后添加").assertIsDisplayed()
        ui.onNodeWithText("允许访问附近的设备").assertIsDisplayed()
    }

    @Test fun nearbyPermissionCanBeDeniedAndPairingCanResumeFromSystemSettings() {
        var env = json(ONBOARDING_COMPLETE to false, "allowed" to false)
        val targets = mutableListOf<String>()
        val setup: Dispatch = { method, args, done ->
            if (method == "settings") targets += args.str("target")
            done(env)
        }
        fun refresh(vararg pairs: Pair<String, Any?>) {
            ui.runOnIdle {
                env = env.merged(json(*pairs))
                vm.environment(env)
            }
        }
        vm.environment(env)
        ui.setContent { OPodsApp(vm, setup, Md3eKit) }
        ui.onNodeWithText("开始使用").performClick()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("跳过").performClick()
        ui.onNodeWithText("允许访问附近的设备").performClick()
        ui.onNodeWithText("应用权限详情").performClick()
        refresh("allowed" to true, "enabled" to false)
        ui.onNodeWithText("蓝牙已关闭").assertIsDisplayed()
        ui.onNodeWithText("前往系统蓝牙设置").performClick()
        refresh("enabled" to true)
        ui.onNodeWithText("没有已配对的耳机").assertIsDisplayed()
        refresh("devices" to listOf(json("name" to "Enco Air4", "address" to "CC")))
        ui.onNodeWithText("添加 Enco Air4").assertIsDisplayed()
        ui.onNodeWithText("稍后添加").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf("app", "bluetooth"), targets) }
    }

    @Test fun setupAllowsNearbyAccessOnlyOnTapAndRequiresSuccessfulAdd() {
        var env = json(ONBOARDING_COMPLETE to false, "api" to 35, "companionSupported" to true)
        val attempts = mutableListOf<String>()
        val calls = mutableListOf<String>()
        val devices = listOf(json("address" to "AA", "name" to "Enco X3", "suggested" to true),
            json("address" to "BB", "name" to "Enco Clip2"))
        vm.environment(env)
        val setup: Dispatch = { method, args, done ->
            calls += method
            when (method) {
                "authorize" -> {
                    env = env.merged(json("allowed" to true, "enabled" to true, "devices" to devices,
                        "connectedAddresses" to listOf("BB")))
                    vm.environment(env)
                    done(env)
                }
                "addDevice" -> {
                    attempts += args.str("address")
                    if (attempts.size == 1) done(null) else {
                        env = env.merged(json("savedDevices" to listOf(devices.first()), "selectedDevice" to "AA"))
                        vm.environment(env)
                        done(env)
                    }
                }
                "completeOnboarding" -> {
                    env = env.merged(json(ONBOARDING_COMPLETE to true))
                    vm.environment(env)
                    done(env)
                }
                else -> done(true)
            }
        }
        ui.setContent { OPodsApp(vm, setup, MiuixKit) }
        ui.onNodeWithText("开始使用").performClick()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("添加耳机").assertIsDisplayed()
        ui.runOnIdle { assertEquals(0, calls.count { it == "authorize" }) }
        ui.onNodeWithText("允许访问附近的设备").performClick()
        ui.onNodeWithText("Enco Clip2").assertIsSelected()
        ui.onNodeWithText("系统蓝牙已连接").assertIsDisplayed()
        ui.onNodeWithText("添加 Enco Clip2").assertIsDisplayed()
        capture("setup-devices")
        ui.onNodeWithText("Enco X3").performClick()
        ui.onNodeWithText("添加 Enco X3").performClick()
        ui.onNodeWithText("添加耳机").assertIsDisplayed()
        ui.runOnIdle { assertEquals(false, env.optBoolean(ONBOARDING_COMPLETE)) }
        ui.onNodeWithText("添加 Enco X3").performClick()
        ui.onNodeWithText("已添加耳机").assertIsDisplayed()
        ui.onNodeWithText("通知权限").assertIsDisplayed()
        ui.onNodeWithText("关联伴随设备").assertIsDisplayed()
        capture("setup-added")
        ui.runOnIdle {
            assertEquals(true, env.optBoolean(ONBOARDING_COMPLETE))
            assertEquals(listOf("AA", "AA"), attempts)
            assertEquals(0, calls.count { it == "authorizeNotifications" || it == "companionAssociate" })
        }
        ui.onNodeWithText("进入仪表盘").performClick()
        ui.onNodeWithContentDescription("仪表盘").assertExists()
    }

    @Test @Config(qualifiers = "w738dp-h754dp-xhdpi")
    fun unfoldedSetupKeepsVisualOnLeftAndEffectsOnRight() {
        vm.environment(json(ONBOARDING_COMPLETE to false, "theme" to "dark", "liquidGlass" to "standard"))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("开始使用").performClick()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("随声波动").performClick()
        ui.onNodeWithText("极光").performClick().assertIsSelected()
        val visual = ui.onNodeWithText("OPods").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val button = ui.onNodeWithText("继续").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue(visual.right < button.left)
        capture("setup-book")
    }

    @Test fun welcomeToDemoAndSettings() {
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("OPods").assertIsDisplayed().assertWidthIsEqualTo(222.dp)
        ui.onNodeWithText("简体中文").assertDoesNotExist()
        ui.onNodeWithText("从备份恢复").assertDoesNotExist()
        capture("welcome")
        ui.onNodeWithText("开始使用").performClick()
        ui.onNodeWithText("界面外观").assertIsDisplayed()
        capture("welcome-appearance")
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("播放动效").assertIsDisplayed()
        ui.onNodeWithText("自由流动").assertIsSelected()
        capture("welcome-effects")
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("添加耳机").assertIsDisplayed()
        ui.onNodeWithText("允许访问附近的设备").assertIsDisplayed()
        capture("welcome-add")
        ui.onNodeWithText("稍后添加").performClick()
        ui.onNodeWithText("OPods").assertIsDisplayed()
        ui.onNodeWithText("添加耳机").assertExists()
        ui.onNodeWithText("模拟体验").assertDoesNotExist()
        capture("lobby")
        ui.runOnIdle { vm.accept(demoFrame()) }
        ui.onNodeWithText("模拟预览").assertExists()
        capture("dashboard")
        ui.onNodeWithContentDescription("设置").performClick()
        capture("settings")
        ui.onNodeWithText("连接与后台").performScrollTo().performClick()
        ui.onNodeWithText("自动连接").assertExists()
        ui.onNodeWithText("录音权限").performScrollTo().assertExists()
        ui.onNodeWithText("已管理设备").assertDoesNotExist()
        ui.onNodeWithContentDescription("刷新").assertDoesNotExist()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("应用图标").assertDoesNotExist()
        ui.onNodeWithText("主题与外观").performScrollTo().performClick()
        ui.onNodeWithText("震动反馈").assertDoesNotExist()
        ui.onNodeWithText("应用图标").performScrollTo().performClick()
        ui.onNodeWithText("科技").assertExists()
        ui.onNodeWithText("节日").assertExists()
    }

    @Test fun appIconPickerUpdatesPreviewAndSelection() = checkIconPicker(MiuixKit, false)

    @Config(qualifiers = "w320dp-h620dp-xhdpi")
    @Test fun appIconPickerFitsLargeEnglishLabels() = checkIconPicker(Md3eKit, true)

    private fun checkIconPicker(renderer: PodsKit, english: Boolean) {
        if (english) NativeLanguage.resolve("en", "en")
        try {
            var env = json(ONBOARDING_COMPLETE to true, "appIcon" to "default",
                "textScale" to if (english) 1.3 else 1.0, "theme" to if (english) "dark" else "light")
            val selected = mutableListOf<String>()
            vm.environment(env)
            ui.setContent {
                OPodsApp(vm, { method, args, done ->
                    if (method == "setAppIcon") {
                        selected += args.getString("icon")
                        env = env.merged(json("appIcon" to selected.last()))
                        vm.environment(env)
                    }
                    done(true)
                }, renderer)
            }
            ui.onNodeWithContentDescription(Page.Settings.title).performClick()
            ui.onNodeWithText(Page.Theme.title).performScrollTo().performClick()
            ui.onNodeWithText(Page.Icons.title).performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(600)
            ui.onNodeWithText(tr("默认", "Default")).assertIsSelected()
            val prefix = if (english) "icons-en" else "icons-zh"
            ui.onNodeWithText(tr("赛博朋克", "Cyberpunk")).performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(500)
            ui.onNodeWithText(tr("赛博朋克", "Cyberpunk")).assertIsSelected()
            capture("$prefix-tech")
            ui.onNodeWithText(tr("盛夏", "Summer")).performScrollTo()
            val holiday = ui.onNodeWithText(tr("新春", "Lunar New Year"))
            holiday.performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(500)
            holiday.assertIsDisplayed().assertIsSelected()
            capture("$prefix-holidays")
            ui.onNodeWithText(tr("当前图标 · 新春", "Current · Lunar New Year")).performScrollTo().assertIsDisplayed()
            ui.onNodeWithText(tr("默认", "Default")).assertIsNotSelected()
            ui.onNodeWithContentDescription(tr("返回", "Back")).performClick()
            ui.mainClock.advanceTimeBy(500)
            ui.onNodeWithText(tr("新春", "Lunar New Year")).assertExists()
            ui.runOnIdle { assertEquals(listOf("cyberpunk", "spring"), selected) }
        } finally {
            NativeLanguage.resolve("zh", "zh")
        }
    }

    @Test fun clipDashboardShowsSupportedCards() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "theme" to "dark"))
        vm.accept(demoFrame(clip = true))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("降噪控制").assertDoesNotExist()
        for (name in listOf("佩戴检测", "掉落检测", "贴合度检测", "耳机手势")) {
            ui.onNodeWithText(name).assertDoesNotExist()
        }
        for (name in listOf("今日听音", "电量变化", "白噪音")) ui.onNodeWithText(name).assertExists()
        capture("clip-dark")
        // Bring the bottom rows clear of the floating navigation bar.
        ui.onRoot().performTouchInput { swipeUp() }
        ui.onNodeWithText("游戏低延迟").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("game" to 1), writes) }
        ui.onNodeWithText("多设备连接").performScrollTo().performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.runOnIdle { assertEquals(listOf("game" to 1), writes) }
        ui.onNodeWithText("Laptop").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("game" to 1, "peer.1" to 1), writes) }
        ui.onNodeWithContentDescription("退出演示").performScrollTo().performClick()
        ui.onNodeWithText("添加耳机").assertExists()
        ui.onNodeWithText("模拟体验").assertDoesNotExist()
    }

    @Test fun dashboardMinimalDeviceShowsTwoRowsAndOpensEarbudInfo() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
            "savedDevices" to listOf(json("address" to "AA")),
            "dashboards" to json("AA" to listOf("fit", "wear", "lost", "gestures"))))
        vm.accept(json("id" to 7L, "address" to "AA", "phase" to "connected",
            "whiteNoise" to sampleWhiteNoise(deviceKey = "AA"),
            "device" to json("model" to "OPPO Enco W11", "verified" to true, "ready" to true,
                "controlsReady" to true, "initialReadsComplete" to true,
                "parts" to listOf(json("percent" to 81), json("percent" to 82)))))
        ui.setContent {
            OPodsApp(vm, { method, _, done -> done(if (method.endsWith("History")) HealthHistory() else true) }, MiuixKit)
        }
        fun position(title: String) = ui.onNodeWithText(title).fetchSemanticsNode().positionInRoot
        checkUsageRows(358)
        val info = position("耳机信息")
        val white = position("白噪音")
        assertEquals(info.y, white.y, 1f)
        org.junit.Assert.assertTrue(info.x < white.x && position("电量变化").y < info.y)
        capture("minimal-dashboard")
        ui.onNodeWithText("耳机信息").performClick()
        ui.onNodeWithText("型号").assertIsDisplayed()
        ui.onNodeWithText("蓝牙协议").assertIsDisplayed()
    }

    @Test fun x3DashboardKeepsNeckHealthFirstAmongPairedExtras() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onRoot().performTouchInput { swipeUp() }
        ui.onNodeWithText("查找耳机").performScrollTo()
        val rows = listOf("LHDC V5" to "白噪音", "颈椎健康" to "空间音频",
            "游戏低延迟" to "Hi-Res 模式", "音效" to "查找耳机")
        fun y(title: String) = ui.onNodeWithText(title).fetchSemanticsNode().positionInRoot.y
        org.junit.Assert.assertTrue(y("多设备连接") < y("今日听音") && y("今日听音") < y("电量变化"))
        var previous = y("电量变化")
        for ((left, right) in rows) {
            val a = ui.onNodeWithText(left).fetchSemanticsNode().positionInRoot
            val b = ui.onNodeWithText(right).fetchSemanticsNode().positionInRoot
            assertEquals(left, a.y, b.y, 1f)
            org.junit.Assert.assertTrue(left, a.x < b.x && a.y > previous)
            previous = a.y
        }
        capture("x3-dashboard-rows")
    }

    @Test fun dashboardCardsCoverTheStationaryModel() = checkDashboardOverlap(MiuixKit, floating = true)

    @Test fun md3eDashboardCardsCoverTheStationaryModel() = checkDashboardOverlap(Md3eKit, floating = false)

    private fun checkDashboardOverlap(renderer: PodsKit, floating: Boolean) {
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to floating,
            "theme" to if (floating) "light" else "dark"))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, renderer) }
        val prefix = if (floating) "dashboard-cover" else "dashboard-cover-md3e"
        fun y(label: String) = ui.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        fun scrollBy(pixels: Float) {
            ui.onNode(hasScrollAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) {
                check(it(0f, pixels))
            }
            ui.waitForIdle()
        }
        val title = y("Enco X3")
        val ring = y("L")
        val first = y("降噪控制")
        capture("$prefix-start")
        scrollBy(260f)
        assertEquals(title, y("Enco X3"), 1f)
        assertEquals(ring, y("L"), 1f)
        assertEquals(first - 260f, y("降噪控制"), 1f)
        org.junit.Assert.assertTrue(y("降噪控制") < ring)
        capture("$prefix-mid")
        ui.onNodeWithText("电量变化").performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.mainClock.advanceTimeBy(480)
        assertEquals(title, y("Enco X3"), 1f)
        assertEquals(first - 260f, y("降噪控制"), 1f)
        ui.onNodeWithText("通透").performClick()
        ui.runOnIdle { assertEquals(listOf("anc" to 2), writes) }
        scrollBy(420f)
        ui.onNodeWithText("Enco X3").assertIsNotDisplayed()
        capture("$prefix-top")
        scrollBy(-2000f)
        assertEquals(first, y("降噪控制"), 1f)
        assertEquals(title, y("Enco X3"), 1f)
        ui.onNodeWithContentDescription("编辑").performClick()
        ui.onNodeWithText("编辑仪表盘").assertIsDisplayed()
    }

    @Test fun editingDragsCardsWithoutOperatingTheEarbuds() {
        val layouts = mutableListOf<List<String>>()
        val resets = mutableListOf<Boolean>()
        vm.environment(json(ONBOARDING_COMPLETE to true, "dashboards" to json("preview:x3" to listOf("game", "wear", "sound"))))
        vm.accept(demoFrame())
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "dashboard") {
                    layouts += args.getJSONArray("cards").strings()
                    resets += args.getBoolean("reset")
                }
                done(true)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("编辑").performClick()
        val game = ui.onNodeWithContentDescription("长按拖动排序 · 游戏低延迟")
        ui.onNodeWithContentDescription("长按拖动排序 · 佩戴检测").assertDoesNotExist()
        val sound = ui.onNodeWithContentDescription("长按拖动排序 · 音效")
        val distance = sound.fetchSemanticsNode().positionInRoot.x - game.fetchSemanticsNode().positionInRoot.x
        game.performTouchInput {
            down(center)
            advanceEventTime(650)
            moveBy(androidx.compose.ui.geometry.Offset(distance, 0f))
            up()
        }
        ui.runOnIdle {
            assertEquals(listOf("sound", "game"), layouts.lastOrNull())
            assertEquals(emptyList<Pair<String, Int>>(), writes)
        }
        ui.onNodeWithContentDescription("恢复默认").performClick()
        ui.runOnIdle {
            assertEquals(listOf(false, true), resets)
            assertEquals(defaultDashboard(vm.state.value.dashboardCards()), layouts.last())
        }
    }

    @Test fun soundCardSelectsAPresetWithoutNavigatingAway() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "dashboards" to json("preview:x3" to listOf("sound", "spatial"))))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("音效").performClick()
        ui.onNodeWithText("高清解析").performClick()
        ui.runOnIdle { assertEquals(listOf("eq" to 1), writes) }
        ui.onNodeWithContentDescription("编辑").assertExists()
    }

    @Test fun optionalReadsKeepCachedCardSlotsWithoutEnablingMissingControls() {
        fun show(ready: Boolean, complete: Boolean, spatial: Boolean = false) {
            val controls = json(
                "game" to json("value" to 1, "options" to listOf(0, 1)),
                "wind" to json("value" to 1, "options" to listOf(0, 1)),
            )
            if (spatial) controls.put("spatial", json("value" to 1, "options" to listOf(0, 1)))
            vm.accept(json("id" to 1L, "address" to "AA", "phase" to "connected", "device" to json(
                "model" to "OPPO Enco X3", "product" to "067410", "verified" to true, "ready" to true,
                "controlsReady" to ready, "initialReadsComplete" to complete, "controls" to controls)))
        }
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
            "savedDevices" to listOf(json("address" to "AA", "controlKeys" to listOf("spatial", "game", "wind"))),
            "dashboards" to json("AA" to listOf("spatial", "game", "wind"))))
        show(false, false)
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        fun gameX() = ui.onNodeWithText(controlName("game"), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.x
        val original = gameX()
        ui.runOnIdle { show(true, false) }
        assertEquals(original, gameX(), 1f)
        ui.onNodeWithText("同步中…").assertHasNoClickAction()
        ui.runOnIdle { show(true, true, spatial = true) }
        assertEquals(original, gameX(), 1f)
        ui.onNodeWithText("同步中…").assertDoesNotExist()
        ui.runOnIdle { show(true, true) }
        org.junit.Assert.assertTrue(gameX() < original)
    }

    @Test fun bannerKeepsMessageDuringExitThenDisposes() = checkBannerExit(MiuixKit)

    @Test fun md3eBannerKeepsMessageDuringExit() = checkBannerExit(Md3eKit)

    private fun checkBannerExit(renderer: PodsKit) {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, renderer) }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnUiThread { vm.notify("动画测试消息") }
            ui.mainClock.advanceTimeBy(2250)
            val label = ui.onNodeWithText("动画测试消息")
            val width = label.fetchSemanticsNode().boundsInRoot.width
            ui.mainClock.advanceTimeBy(224)
            assertEquals(width, label.fetchSemanticsNode().boundsInRoot.width, 1f)
            ui.mainClock.advanceTimeBy(300)
            label.assertDoesNotExist()
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun spatialCardPopupFitsCompactContent() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "dashboards" to json("preview:x3" to listOf("sound", "spatial"))))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("空间音频").performClick()
        ui.mainClock.advanceTimeBy(300)
        val option = ui.onNode(hasText("头部追踪") and hasAnyAncestor(isPopup())).assertIsDisplayed()
        capture("spatial-popup")
        val rowWidthDp = option.fetchSemanticsNode().boundsInRoot.width / ui.density.density
        org.junit.Assert.assertTrue("Spatial popup row should hug short text (was ${rowWidthDp}dp)", rowWidthDp < 185f)
        ui.mainClock.autoAdvance = false
        try {
            ui.onNode(hasText("关闭") and hasAnyAncestor(isPopup())).performClick()
            ui.runOnUiThread {
                vm.accept(demoFrame().apply {
                    getJSONObject("device").put("pendingOps", org.json.JSONArray().put(json("key" to "spatial", "value" to 0)))
                })
            }
            ui.mainClock.advanceTimeBy(48)
            ui.onNode(isPopup(), useUnmergedTree = true).assertExists()
            ui.mainClock.advanceTimeBy(220)
            ui.onNode(isPopup(), useUnmergedTree = true).assertDoesNotExist()
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.runOnIdle { assertEquals(listOf("spatial" to 0), writes) }
    }

    @Test fun miuixFitMenuShowsOnlyUsefulTaskState() = checkFitMenu(MiuixKit)
    @Test fun md3eFitMenuShowsOnlyUsefulTaskState() = checkFitMenu(Md3eKit)

    private fun checkFitMenu(renderer: PodsKit) {
        fun state(active: Boolean = false): PodsState {
            val control = json("value" to 0, "options" to listOf(0, 1))
            val device = json("verified" to true, "ready" to true, "controlsReady" to true,
                "controls" to json("fit" to json("value" to if (active) 1 else 0, "options" to listOf(0, 1)),
                    "personal" to control, "postureCalibrate" to control))
            vm.accept(json("id" to 13L, "phase" to "connected", "address" to "AA", "device" to device))
            return vm.state.value
        }
        val current = mutableStateOf(state())
        ui.setContent {
            renderer.Theme(liquidAppearance.copy(glass = GlassMode.Off)) {
                val screen = Screen(current.value, vm, dispatch, {}, {}, {})
                Column {
                    screen.Setting("fit")
                    screen.Setting("personal")
                    screen.Setting("postureCalibrate")
                }
            }
        }
        ui.onAllNodesWithText("请佩戴双耳").assertCountEquals(0)
        ui.onNodeWithText("耳塞贴合度检测").assertIsEnabled().performClick()
        ui.onNodeWithText("请佩戴双耳").assertDoesNotExist()
        ui.onNodeWithText("轻旋耳塞使其贴合耳道，保持安静。").assertExists()
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle { current.value = state(active = true) }
        ui.onNode(hasText("耳塞贴合度检测") and hasText("停止")).assertIsEnabled()
    }

    @Test fun customFinderCardConfirmsAndStopsWhenLeaving() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "dashboards" to json("preview:x3" to listOf("finder", "fit"))))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("降噪控制").assertDoesNotExist()
        ui.onNodeWithText("贴合度检测").assertDoesNotExist()
        ui.onNodeWithText("查找耳机").performClick()
        ui.onNodeWithText("请先摘下两只耳机").assertExists()
        ui.onNodeWithText("双耳响铃").assertIsNotEnabled()
        capture("finder-worn")
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle { assertEquals(emptyList<Pair<String, Int>>(), writes) }

        fun updateWear(left: Int?, right: Int?, charging: Boolean = false) {
            val frame = demoFrame()
            val parts = frame.getJSONObject("device").getJSONArray("parts")
            parts.getJSONObject(0).put("wear", left).put("charging", charging)
            parts.getJSONObject(1).put("wear", right).put("charging", false)
            ui.runOnIdle { vm.accept(frame) }
        }
        updateWear(2, 1)
        ui.onNodeWithText("查找耳机").performClick()
        ui.onNodeWithText("请先摘下两只耳机").assertExists()
        ui.onNodeWithText("双耳响铃").assertIsNotEnabled()
        updateWear(1, null)
        ui.onNodeWithText("双耳响铃").assertIsNotEnabled()
        updateWear(1, 1, charging = true)
        ui.onNodeWithText("双耳响铃").assertIsNotEnabled()
        updateWear(1, 1)
        ui.onNodeWithText("点击响铃").assertDoesNotExist()
        ui.onNodeWithText("响铃时请勿佩戴耳机").assertExists()
        capture("finder-unworn")
        ui.onNodeWithText("双耳响铃").assertIsEnabled().performClick()
        ui.runOnIdle { assertEquals(listOf("ring" to 1), writes) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.runOnIdle { assertEquals(listOf("ring" to 1, "ring" to 0), writes) }
    }

    @Test fun md3eFinderOnlyRingsBothAndStopsOnTap() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        fun frame(value: Int) = demoFrame().also {
            val device = it.getJSONObject("device")
            for (i in 0..1) device.getJSONArray("parts").getJSONObject(i).put("wear", 1).put("charging", false)
            device.getJSONObject("controls").getJSONObject("ring").put("value", value)
        }
        vm.accept(frame(0))
        ui.setContent { OPodsApp(vm, dispatch, Md3eKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onRoot().performTouchInput { swipeUp() }
        ui.onNodeWithText("查找耳机").performScrollTo().performClick()
        ui.onNodeWithText("点击响铃").assertDoesNotExist()
        capture("finder-md3e")
        ui.onNodeWithText("双耳响铃").performClick()
        ui.runOnIdle { vm.accept(frame(1)) }
        ui.onNodeWithText("查找耳机").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("ring" to 1, "ring" to 0), writes) }
    }

    @Test fun controlRowsHideNoisySubtitles() {

        val frame = demoFrame()
        val controls = frame.getJSONObject("device").getJSONObject("controls")
        controls.put("hires", json("value" to 1, "options" to listOf(0, 1)))
        controls.put("codec", json("value" to 8, "options" to emptyList<Int>()))
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(frame)
        vm.accept(json("id" to frame.optLong("id"), "whiteNoise" to sampleWhiteNoise(selected = "22", playing = false)))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("白噪音").performScrollTo().assertExists()
        ui.onNodeWithText("冰岛").assertDoesNotExist()
        ui.onNodeWithText("Hi-Res 模式").performScrollTo().assertExists()
        ui.onNodeWithText("LHDC V5").assertDoesNotExist()
        ui.onNodeWithText("查找耳机").performScrollTo().assertExists()
        ui.onNodeWithText("佩戴中无法响铃，请先摘下").assertDoesNotExist()
        ui.onNodeWithText("摘下双耳后响铃").assertDoesNotExist()
        capture("control-clean")
    }

    @Test fun dashboardRemembersOnlyTheCurrentDevicesCaseReading() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("60%").assertIsDisplayed()
        fun withoutCase(clip: Boolean) = demoFrame(clip).also {
            it.getJSONObject("device").getJSONArray("parts").remove(2)
        }
        ui.runOnIdle { vm.accept(withoutCase(false)) }
        ui.onNodeWithText("上次").assertIsDisplayed()
        ui.onNodeWithText("60%").assertIsDisplayed()
        ui.runOnIdle { vm.accept(withoutCase(true)) }
        ui.onNodeWithText("上次").assertDoesNotExist()
        ui.onNodeWithText("60%").assertDoesNotExist()
        ui.onNodeWithText("充电盒").performClick()
        ui.onNodeWithText("电量与续航").assertExists()
        ui.onNodeWithText("连接 6 小时").assertIsSelected()
    }

    @Test fun presetOnlyDeviceKeepsMasterTuningWithoutAnEqualizerPage() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        val frame = demoFrame()
        val device = frame.getJSONObject("device")
        device.put("controls", json("eq" to device.getJSONObject("controls").getJSONObject("eq")))
        listOf("bands", "curves", "golden", "hearing").forEach { device.remove(it) }
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("大师调音").assertExists()
        ui.onNodeWithText("均衡器与音效").assertDoesNotExist()
    }

    @Test fun clipControlsAndEqualizer() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame(clip = true))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("Enco Clip2").assertExists()
        ui.onNodeWithContentDescription("刷新耳机设置").assertDoesNotExist()
        ui.onNodeWithText("颈椎健康").assertDoesNotExist()
        capture("controls")
        ui.onNodeWithText("均衡器与音效").performScrollTo().performClick()
        ui.onNodeWithText("内置预设").assertDoesNotExist()
        ui.onNodeWithText("Hi-Res 模式").assertDoesNotExist()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("Enco Clip2").assertExists()
    }

    @Test fun editingEarbudsMovesRowsWithoutDuplicatingOrOpeningThem() {
        val calls = mutableListOf<String>()
        vm.environment(json(
            ONBOARDING_COMPLETE to true, "enabled" to true, "allowed" to true, "companionSupported" to true,
            "savedDevices" to listOf(
                json("address" to "00:11:22:33:44:55", "name" to "Enco X3", "companion" to true),
                json("address" to "AA:BB:CC:DD:EE:FF", "name" to "Enco Clip2"),
            ),
        ))
        ui.setContent { OPodsApp(vm, { method, _, done -> calls += method; done(null) }, MiuixKit) }
        val second = ui.onNodeWithText("Enco Clip2")
        fun y() = second.fetchSemanticsNode().positionInRoot.y
        val start = y()
        capture("earbuds-list")
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithContentDescription("编辑耳机列表").performClick()
            ui.mainClock.advanceTimeBy(96)
            val mid = y()
            capture("earbuds-expanding", settle = false)
            second.assertHasNoClickAction()
            ui.onNodeWithContentDescription("移除 Enco Clip2").assertDoesNotExist()
            ui.mainClock.advanceTimeBy(340)
            org.junit.Assert.assertTrue(start < mid && mid < y())
            capture("earbuds-editing", settle = false)
            ui.onNodeWithContentDescription("移除 Enco Clip2").assertIsDisplayed()
            ui.onNodeWithContentDescription("完成编辑").performClick()
            ui.mainClock.advanceTimeBy(80)
            second.assertHasNoClickAction()
            ui.onNodeWithContentDescription("移除 Enco Clip2").assertDoesNotExist()
            ui.mainClock.advanceTimeBy(300)
            assertEquals(start, y(), 1f)
            second.assertHasClickAction()
            org.junit.Assert.assertFalse(calls.any { it == "selectDevice" || it == "removeDevice" })
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun miuixCompanionAccessFromEarbudInfo() = companionAccess(MiuixKit, "miuix")

    @Test fun md3eCompanionAccessFromEarbudInfo() = companionAccess(Md3eKit, "md3e")

    private fun companionAccess(renderer: PodsKit, style: String) {
        val address = "AA:BB:CC:DD:EE:FF"
        val calls = mutableListOf<Pair<String, String>>()
        fun settings(associated: Boolean = false) = json(
            ONBOARDING_COMPLETE to true, "companionSupported" to true, "enabled" to true, "allowed" to true,
            "selectedDevice" to address.lowercase(), "autoConnect" to true,
            "savedDevices" to listOf(
                json("address" to "11:22:33:44:55:66", "companion" to true),
                json("address" to address, "name" to "OPPO Enco X3", "companion" to associated),
            ),
        )
        vm.environment(settings())
        vm.accept(demoFrame().put("phase", "connected").put("address", address))
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method in setOf("authorize", "settings", "companionAssociate", "companionSync")) {
                    calls += method to args.str("address", args.str("target"))
                }
                done(null)
            }, renderer)
        }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("Enco X3").performClick()
        ui.onNodeWithText("蓝牙地址").assertIsDisplayed()
        capture("earbud-info-$style")
        val entry = ui.onNodeWithText("后台伴随")
        entry.performScrollTo().assertIsDisplayed()
        capture("companion-$style")
        ui.runOnIdle { vm.accept(demoFrame()) }
        entry.assertDoesNotExist()
        ui.runOnIdle {
            vm.accept(json("id" to 0L, "phase" to "idle"))
            vm.environment(settings().put("companionSupported", false))
        }
        entry.assertDoesNotExist()
        ui.runOnIdle { vm.environment(settings().put("allowed", false).put("enabled", false)) }
        entry.performScrollTo().performClick()
        ui.runOnIdle { vm.environment(settings().put("enabled", false)) }
        entry.performScrollTo().performClick()
        ui.runOnIdle { vm.environment(settings()) }
        entry.performScrollTo().performClick()
        // A cancelled system dialog leaves access unchanged until a real association is reported.
        entry.assertHasClickAction()
        ui.runOnIdle { vm.environment(settings(associated = true)) }
        entry.assertHasNoClickAction()
        capture("companion-granted-$style")
        ui.runOnIdle { vm.environment(settings(associated = true).put("autoConnect", false)) }
        entry.performScrollTo().performClick()
        ui.onNodeWithText("自动连接").assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(listOf("authorize" to "", "settings" to "bluetooth", "companionAssociate" to address), calls)
        }
    }

    @Test fun manualUnlockIsSeparateFromReportCollection() {
        val commands = mutableListOf<String>()
        vm.environment(json(ONBOARDING_COMPLETE to true, FEATURE_UNLOCK_ACCEPTED to true))
        vm.accept(demoFrame())
        ui.setContent {
            OPodsApp(vm, { method, _, done -> commands += method; done(null) }, MiuixKit)
        }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("Enco X3").performClick()
        ui.onNodeWithText("产品 ID").assertExists()
        ui.onNodeWithText("蓝牙协议").assertIsDisplayed()
        capture("earbud-info")
        ui.onNodeWithText("功能解锁").performScrollTo().performClick()
        ui.onNodeWithText("重置手动选项").performScrollTo().assertIsDisplayed()
        org.junit.Assert.assertFalse(commands.any { it == "discover" || it == "featureSelection" })
    }

    @Test fun darkModeWithStandardNavigationAndLargeText() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to false, "theme" to "dark",
            "textScaleEnabled" to true, "textScale" to 1.2))
        vm.accept(demoFrame(clip = true))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("Enco Clip2").assertIsDisplayed()
        ui.onNodeWithText("96%").assertIsDisplayed()
        capture("clip-large")
        ui.onNodeWithContentDescription("编辑").performClick()
        ui.onNodeWithText("完成").assertIsDisplayed()
        capture("editor")
        ui.onNodeWithContentDescription("移除 佩戴检测").assertDoesNotExist()
        ui.onNodeWithContentDescription("添加 佩戴检测").assertDoesNotExist()
        ui.onNodeWithContentDescription("移除 听音与电量").performScrollTo().performClick()
        ui.onNodeWithContentDescription("移除 听音与电量").assertDoesNotExist()
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(vm.state.value.dashboardCards().size)
        ui.onNodeWithContentDescription("添加 听音与电量").assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription("移除 听音与电量").performScrollTo().assertIsDisplayed()
        ui.runOnIdle { assertEquals(emptyList<Pair<String, Int>>(), writes) }
    }

    @Test fun x3ControlsExposeOnlySupportedPages() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        for (page in listOf(Page.Golden, Page.Gestures, Page.Posture, Page.Listening, Page.Power, Page.White)) {
            val bounds = ui.onNodeWithText(page.title).performScrollTo().fetchSemanticsNode().boundsInRoot
            if (bounds.bottom > 1440f) {
                ui.onRoot().performTouchInput { swipeUp(startY = centerY, endY = centerY - 280f) }
            } else if (bounds.top < 240f) {
                ui.onRoot().performTouchInput { swipeDown(startY = centerY, endY = centerY + 280f) }
            }
            ui.onNodeWithText(page.title).performClick()
            if (page == Page.Golden || page == Page.White || page == Page.Gestures) capture(page.name.lowercase())
            ui.onNodeWithContentDescription("返回").performClick()
        }
        ui.onNodeWithText("Enco X3").assertExists()
    }

    private val liquidAppearance = Appearance(false, Color(0xff006d61), "vivid", false)

    @Test fun miuixSingleFeedbackForRowAndThumb() = checkSwitchFeedback(MiuixKit, GlassMode.Off)
    @Test fun glassSingleFeedbackForRowAndThumb() = checkSwitchFeedback(MiuixKit, GlassMode.Ultra)
    @Test fun md3eSingleFeedbackForRowAndThumb() = checkSwitchFeedback(Md3eKit, GlassMode.Off)

    private fun checkSwitchFeedback(renderer: PodsKit, glass: GlassMode) {
        val checked = mutableStateOf(false)
        val recorded = RecordedFeedback()
        ui.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recorded) {
                CompositionLocalProvider(LocalHapticFeedback provides rememberAppHaptics()) {
                    renderer.Theme(liquidAppearance.copy(glass = glass)) {
                        kit.Toggle("Switch", checked.value) { checked.value = it }
                    }
                }
            }
        }
        val label = ui.onNodeWithText("Switch", useUnmergedTree = true)
        label.performTouchInput { click() }
        ui.runOnIdle { assertEquals(true, checked.value) }
        ui.onAllNodes(isToggleable(), useUnmergedTree = true).onLast().performTouchInput { click() }
        ui.runOnIdle {
            assertEquals(false, checked.value)
            recorded.enabled = false
        }
        label.performTouchInput { click() }
        ui.runOnIdle {
            assertEquals(true, checked.value)
            assertEquals(listOf(HapticFeedbackType.ToggleOn, HapticFeedbackType.ToggleOff), recorded.events)
        }
    }

    @Test fun md3eLanguageMenuAtRowEnd() = checkLanguageMenu()

    @Config(qualifiers = "w1200dp-h830dp-land-xhdpi")
    @Test fun md3eLanguageMenuStaysInsideCenteredPanel() = checkLanguageMenu()

    @Config(qualifiers = "w844dp-h490dp-land-xhdpi")
    @Test fun md3eLanguageMenuOpensAboveOnShortScreens() = checkLanguageMenu(short = true)

    private fun checkLanguageMenu(short: Boolean = false) {
        val languages = mutableListOf<String>()
        val env = json(ONBOARDING_COMPLETE to true, "floatingBar" to !short)
        if (!short) env.put("language", "system")
        vm.environment(env)
        vm.accept(demoFrame())
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "language") languages += args.getString("value")
                done(true)
            }, Md3eKit)
        }
        if (short) ui.onNodeWithText("设置").performClick()
        else ui.onNodeWithContentDescription("设置").performClick()
        val row = ui.onNodeWithText("语言")
        row.performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(480)
        checkMenuPosition(row, above = short)
        ui.onNodeWithText("English").performClick()
        ui.mainClock.advanceTimeBy(400)
        ui.onNode(isPopup()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("en"), languages) }
    }

    @Test fun md3eDeviceAndNotificationMenusFollowTheSelectedRow() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to false, "liveSupported" to true,
            "live" to true, "promotable" to true, "liveOptions" to json("pin" to "connected")))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, Md3eKit) }
        fun select(title: String, choice: String) {
            val row = ui.onNodeWithText(title)
            row.performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(480)
            checkMenuPosition(row)
            ui.onNode(hasText(choice) and hasAnyAncestor(isPopup())).performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(400)
            ui.onNode(isPopup()).assertDoesNotExist()
        }
        ui.onNodeWithText("控制").performClick()
        select("大师调音", "丹拿特调")
        ui.onNodeWithText("设置").performClick()
        ui.onNodeWithText("实时通知").performScrollTo().performClick()
        select("常驻显示", "佩戴期间")
        select("常驻内容", "仅图标")
    }

    private fun checkMenuPosition(row: SemanticsNodeInteraction, above: Boolean? = null) {
        // A popup has its own window. Comparing boundsInRoot would lose the popup offset.
        val anchor = row.fetchSemanticsNode()
        val menu = ui.onNode(isPopup()).fetchSemanticsNode()
        val end = anchor.positionOnScreen.x + anchor.size.width
        val right = menu.positionOnScreen.x + menu.size.width
        val debug = "row ${anchor.positionOnScreen} ${anchor.size}, popup ${menu.positionOnScreen} ${menu.size}"
        assertEquals(debug, end, right, 2f)
        if (above != null) {
            val y = anchor.positionOnScreen.y + if (above) -menu.size.height else anchor.size.height
            assertEquals(debug, y, menu.positionOnScreen.y, 2f)
        }
    }

    @Test fun miuixCameraSwitchAloneOpensGestures() = checkCameraSwitch(MiuixKit)

    @Test fun md3eCameraSwitchAloneOpensGestures() = checkCameraSwitch(Md3eKit)

    private fun checkCameraSwitch(renderer: PodsKit) {
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to false))
        val frame = demoFrame()
        frame.getJSONObject("device").put("controls", json(
            "camera" to json("value" to 0, "options" to listOf(0, 1)),
        ))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, renderer) }
        ui.onNodeWithText("控制").performClick()
        ui.onNodeWithText("遥控拍照").assertDoesNotExist()
        ui.onNodeWithText("耳机手势").performScrollTo().performClick()
        ui.onNodeWithText("暂无可用的手势设置").assertDoesNotExist()
        ui.onNodeWithText("遥控拍照").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("camera" to 1), writes) }
    }

    @Test fun gestureActionsUseMiuixDropdown() = checkGestureMenu(MiuixKit)

    @Test fun gestureActionsUseMiuixDropdownWithoutGlass() = checkGestureMenu(MiuixKit, glass = false)

    @Config(qualifiers = "w340dp-h640dp-xhdpi")
    @Test fun gestureActionsUseMd3eDropdown() = checkGestureMenu(Md3eKit)

    private fun checkGestureMenu(renderer: PodsKit, glass: Boolean = true) {
        val md3e = renderer === Md3eKit
        vm.environment(json(ONBOARDING_COMPLETE to true, "theme" to if (md3e) "dark" else "light",
            "textScale" to if (md3e) 1.25 else 1.0, "floatingBar" to false,
            "liquidGlass" to if (glass) "ultra" else "off"))
        val key = "gesture.2.1.2"
        val frame = demoFrame()
        frame.getJSONObject("device").getJSONObject("controls").put(key,
            json("value" to 6, "options" to listOf(0, 1, 3, 5, 6, 7, 8, 13, 17)))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, renderer) }
        ui.onNodeWithText("控制").performClick()
        ui.onNodeWithText("耳机手势").performScrollTo().performClick()
        // Binary actions also use a menu. Picking the current action must not send a command.
        ui.onAllNodesWithText("单击").onFirst().performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(480)
        ui.onNodeWithText("无操作").assertIsDisplayed()
        ui.onAllNodesWithText("播放 / 暂停").onLast().performClick()
        ui.mainClock.advanceTimeBy(400)
        ui.onNodeWithText("无操作").assertDoesNotExist()
        ui.runOnIdle { assertEquals(emptyList<Pair<String, Int>>(), writes) }
        val doubleTap = ui.onAllNodesWithText("双击").onLast()
        doubleTap.performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(480)
        // Miuix hosts its non-glass popup in a window-sized dialog. Measure the menu itself.
        if (md3e) checkMenuPosition(doubleTap)
        ui.onNodeWithText("取消").assertDoesNotExist()
        ui.onNodeWithText("语音助手").assertIsDisplayed()
        val menu = ui.onNode(hasScrollAction() and hasAnyDescendant(hasText("语音助手")))
        val name = when {
            md3e -> "gesture-md3e"
            glass -> "gesture-miuix"
            else -> "gesture-miuix-plain"
        }
        capture(name, node = menu)
        val bounds = menu.fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("Menu should stay compact: $bounds",
            bounds.height <= 304f * ui.density.density && bounds.width < 280f * ui.density.density)
        ui.onNodeWithText("游戏模式").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(400)
        ui.onNodeWithText("语音助手").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(key to 17), writes) }
    }

    @Test fun liquidSwitchDragCommitsOnceAndIgnoresVerticalScroll() {
        val changes = mutableListOf<Boolean>()
        ui.setContent {
            MiuixKit.Theme(liquidAppearance) {
                kit.Toggle("Switch", false) { changes += it }
            }
        }
        val toggle = ui.onNode(isToggleable(), useUnmergedTree = true)
        toggle.performTouchInput { swipeUp() }
        ui.runOnIdle { assertEquals(emptyList<Boolean>(), changes) }
        toggle.performTouchInput { swipeRight() }
        ui.runOnIdle { assertEquals(listOf(true), changes) }
        toggle.performTouchInput { click() }
        ui.runOnIdle { assertEquals(listOf(true, true), changes) }
    }

    @Test fun miuixSliderPreferenceCancelsAndCommitsOnce() = checkSliderCommit(MiuixKit)

    @Test fun md3eSliderPreferenceCancelsAndCommitsOnce() = checkSliderCommit(Md3eKit)

    private fun checkSliderCommit(renderer: PodsKit) {
        val changes = mutableListOf<Int>()
        ui.setContent {
            renderer.Theme(liquidAppearance.copy(glass = GlassMode.Off)) {
                kit.Range("Gain", 0, listOf("0", "1", "2", "3"), true) { changes += it }
            }
        }
        val slider = ui.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo(0f, 0f..3f, 2)))
        // Material's accessibility bounds extend beyond the touchable track.
        val inset = if (renderer === Md3eKit) .08f else 0f
        slider.performTouchInput {
            down(centerLeft.copy(x = width * inset))
            moveTo(centerRight.copy(x = centerRight.x - width * inset))
            cancel()
        }
        ui.runOnIdle { assertEquals(emptyList<Int>(), changes) }
        slider.performTouchInput { swipeRight(startX = width * inset, endX = centerRight.x - width * inset) }
        ui.runOnIdle { assertEquals(listOf(3), changes) }
    }

    @Test fun narrowLargeTextMovesLongModesIntoOneMenu() = checkInlineMenu(MiuixKit)

    @Config(qualifiers = "w320dp-h680dp-xhdpi")
    @Test fun md3eLargeTextAnchorsInlineFallbackAtRowEnd() = checkInlineMenu(Md3eKit)

    private fun checkInlineMenu(renderer: PodsKit) {
        val changes = mutableListOf<Int>()
        ui.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(2f, 1.35f)
            ) {
                renderer.Theme(liquidAppearance.copy(glass = GlassMode.Off)) {
                    // Match the horizontal insets of the detail page hosting this control.
                    kit.Panel(Modifier.padding(horizontal = 16.dp)) {
                        kit.Choice("Spatial audio", listOf("Off", "Fixed sound field", "Head tracking"), 0,
                            style = ChoiceStyle.Inline) { changes += it }
                    }
                }
            }
        }
        ui.onNodeWithText("Head tracking").assertDoesNotExist()
        val row = ui.onNodeWithText("Spatial audio")
        row.performClick()
        if (renderer === Md3eKit) {
            ui.mainClock.advanceTimeBy(480)
            checkMenuPosition(row)
        }
        ui.onNodeWithText("Head tracking").performClick()
        ui.runOnIdle { assertEquals(listOf(2), changes) }
    }

    @Test fun spatialModeUsesNamedChoicesEvenWithOnlyTwoValues() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "liquidGlass" to "off"))
        val frame = demoFrame()
        frame.getJSONObject("device").put("controls", json(
            "spatial" to json("value" to 0, "options" to listOf(0, 1)),
            "hires" to json("value" to 0, "options" to listOf(0, 1)),
        ))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("固定声场").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("spatial" to 1), writes) }
    }

    @Test fun liquidSliderDragOnlyCommitsOnRelease() {
        val changes = mutableListOf<Int>()
        val enabled = mutableStateOf(true)
        ui.setContent {
            MiuixKit.Theme(liquidAppearance) {
                kit.Range("Gain", 0, listOf("0", "1", "2", "3"), enabled.value) { changes += it }
            }
        }
        val slider = ui.onNodeWithContentDescription("Gain")
        slider.performTouchInput { down(centerLeft); moveTo(centerRight); cancel() }
        ui.runOnIdle { assertEquals(emptyList<Int>(), changes) }
        slider.performTouchInput { down(center); down(1, centerRight); up(1); up() }
        slider.performTouchInput { down(centerLeft); moveTo(centerRight) }
        ui.runOnIdle {
            assertEquals(emptyList<Int>(), changes)
            enabled.value = false
        }
        ui.waitForIdle()
        slider.performTouchInput { up() }
        slider.assertIsNotEnabled()
        ui.runOnIdle {
            assertEquals(emptyList<Int>(), changes)
            enabled.value = true
        }
        slider.performTouchInput { swipeRight() }
        ui.runOnIdle { assertEquals(listOf(3), changes) }
    }

    private fun assertGlassLabelsFit() {
        val centers = listOf("无模糊", "磨砂玻璃", "液态玻璃").map { name ->
            val layout = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            val item = ui.onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed()
            item.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) {
                org.junit.Assert.assertTrue(it(layout))
            }
            org.junit.Assert.assertFalse(name, layout.single().isLineEllipsized(0))
            item.fetchSemanticsNode().boundsInRoot.center.y
        }
        org.junit.Assert.assertTrue(centers.max() - centers.min() < 2f)
    }

    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    @Test fun frostedGlassFitsOneRowAtLargeScale() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "liquidGlass" to "standard", "textScale" to 1.35))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("主题与外观").performScrollTo().performClick()
        ui.onNodeWithText("磨砂玻璃").performScrollTo().assertIsSelected()
        assertGlassLabelsFit()
        capture("glass-narrow")
    }

    @Test fun liquidGlassModesSwitchAndRender() {
        val modes = mutableListOf<String>()
        var current = "ultra"
        fun envJson() = json(ONBOARDING_COMPLETE to true, "liquidGlass" to current)
        vm.environment(envJson())
        vm.accept(demoFrame())
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "theme" && args.has("liquidGlass")) {
                    current = args.getString("liquidGlass")
                    modes += current
                    vm.environment(envJson())
                }
                done(true)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("主题与外观").performScrollTo().performClick()
        ui.onNodeWithText("遵循系统触感设置").assertDoesNotExist()
        ui.onNodeWithText("液态玻璃").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("磨砂玻璃").performScrollTo()
        fun rowY(text: String) = ui.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
        org.junit.Assert.assertTrue(rowY("纯黑模式") < rowY("液态玻璃") && rowY("液态玻璃") < rowY("主题色"))
        capture("appearance")
        for (mode in listOf("磨砂玻璃", "无模糊", "液态玻璃")) {
            ui.onNodeWithText(mode).performClick()
            ui.onNodeWithText(mode).assertIsSelected()
            assertGlassLabelsFit()
            if (mode == "磨砂玻璃") capture("glass-frosted")
        }
        ui.runOnIdle { assertEquals(listOf("standard", "off", "ultra"), modes) }
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("仪表盘").performClick()
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
    }

    @Test fun dashboardCanChangeNoiseAndGameBeforeOtherSettingsFinish() {
        val frame = demoFrame().put("phase", "connected").put("address", "AA")
        val device = frame.getJSONObject("device")
        device.put("controlsReady", false).put("initialReadsComplete", false)
        device.put("controls", json(
            "anc" to json("value" to 1, "options" to listOf(1, 2, 5)),
            "gaming" to json("value" to 0, "options" to listOf(0, 1)),
        ))
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
            "savedDevices" to listOf(json("address" to "AA", "controlKeys" to listOf("anc", "game", "wear"))),
            "dashboards" to json("AA" to listOf("anc", "game", "wear"))))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("正在同步…").assertIsDisplayed()
        ui.onNodeWithText("降噪").performClick()
        ui.onNodeWithText(controlName("gaming")).performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(false, vm.state.value.ready)
            assertEquals(listOf("anc" to 5, "gaming" to 1), writes)
        }
    }

    @Test fun dashboardStopsSyncingWhenCoreReadsFinishEvenForUnknownModels() {
        fun frame(verified: Boolean, coreReady: Boolean) = json(
            "id" to 13L, "phase" to "connected", "address" to "AA",
            "device" to json("model" to "Earbuds", "ready" to true, "verified" to verified,
                "controlsReady" to coreReady, "initialReadsComplete" to false),
        )
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA"))
        vm.accept(frame(verified = true, coreReady = false))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("正在同步…").assertIsDisplayed()
        ui.runOnIdle { vm.accept(frame(verified = true, coreReady = true)) }
        ui.onNodeWithText("已连接").assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(true, vm.state.value.ready)
            vm.accept(frame(verified = false, coreReady = true))
        }
        ui.onNodeWithText("正在同步…").assertDoesNotExist()
        ui.onNodeWithText("已连接").assertIsDisplayed()
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("正在同步…").assertDoesNotExist()
        ui.runOnIdle { assertEquals(false, vm.state.value.ready) }
    }

    @Test fun controlHasNoPullToRefreshAndHomePullReconnectsOnlyAnIdleSavedDevice() = checkDashboardPull(MiuixKit)

    @Test fun md3eIgnoredPullAndReconnectSettle() = checkDashboardPull(Md3eKit)

    private fun checkDashboardPull(renderer: PodsKit) {
        val calls = mutableListOf<String>()
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
            "savedDevices" to listOf(json("address" to "AA", "name" to "Saved buds"))))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, { method, args, done ->
            if (method == "selectDevice") calls += args.getString("address")
            if (method == "refresh") calls += "refresh"
            done(true)
        }, renderer) }
        fun pull() {
            ui.onRoot().performTouchInput { swipeDown(startY = height * .22f, endY = height * .84f) }
            ui.waitForIdle()
            ui.onNodeWithContentDescription("下拉刷新").assertDoesNotExist()
        }
        // Page.Control must not support pull-to-refresh at all.
        ui.onNodeWithContentDescription("控制").performClick()
        pull()
        ui.runOnIdle { assertEquals(emptyList<String>(), calls) }
        ui.onNodeWithContentDescription("仪表盘").performClick()
        ui.runOnIdle { vm.accept(demoFrame().apply { getJSONObject("device").put("activeTask", "fit") }) }
        pull()
        ui.runOnIdle {
            assertEquals(emptyList<String>(), calls)
            vm.accept(demoFrame())
        }
        pull()
        ui.runOnIdle {
            assertEquals(listOf("refresh"), calls)
            vm.accept(json("phase" to "idle", "id" to 0L))
        }
        pull()
        ui.runOnIdle {
            assertEquals(listOf("refresh", "AA"), calls)
            vm.accept(json("phase" to "connecting", "id" to 31L, "address" to "AA"))
        }
        pull()
        ui.runOnIdle { assertEquals(listOf("refresh", "AA"), calls) }
    }

    @Config(qualifiers = "w360dp-h800dp-xxhdpi")
    @Test fun offlineBatteryRingsKeepTheirFullStrokeAtAllFourEdges() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "theme" to "light", "selectedDevice" to "AA",
            "savedDevices" to listOf(json("address" to "AA", "name" to "Enco X3", "product" to "067410",
                "lastCasePercent" to 60, "controlKeys" to listOf("anc", "dual")))))
        vm.accept(json("id" to 7L, "address" to "AA", "phase" to "connected",
            "device" to json("parts" to listOf(json("percent" to 80), json("percent" to 81)))))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.runOnIdle { vm.accept(json("phase" to "idle", "id" to 0L)) }
        ui.mainClock.advanceTimeBy(550)
        ui.onAllNodesWithText("未连接").onFirst().assertExists()
        capture("rings-offline")
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        for (side in listOf("左耳", "右耳")) {
            val center = ui.onNodeWithContentDescription(side, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                fun red(radius: Int) = android.graphics.Color.red(image.getPixel(
                    center.x.toInt() + dx * radius, center.y.toInt() + dy * radius))
                // At 3x density the former 46 dp layer cut off the stroke beyond 69 px.
                org.junit.Assert.assertTrue("$side clipped at ($dx, $dy)", red(72) + 6 < red(81))
            }
        }
    }

    @Test fun dashboardCardFadesAcrossConnectionSessions() {
        val env = json("selectedDevice" to "AA")
        fun connected(id: Long) = PodsState(env, json("id" to id, "address" to "AA", "phase" to "connected",
            "device" to json("verified" to true, "ready" to true, "controlsReady" to true)))
        val state = mutableStateOf(connected(7))
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false)) {
                Column(Modifier.fillMaxSize().background(Color.Black)) {
                    Screen(state.value, vm, dispatch, {}, {}, {}).DashboardTile("game", Modifier, compact = true)
                }
            }
        }
        // Sample the plain card background away from text, switches and rounded corners.
        fun brightness(): Int {
            ui.waitForIdle()
            val image = ui.onRoot().captureToImage().asAndroidBitmap()
            return android.graphics.Color.red(image.getPixel(image.width / 2, 12))
        }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        try {
            val online = brightness()
            ui.runOnUiThread { state.value = PodsState(env) }
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            ui.mainClock.advanceTimeBy(120)
            val fading = brightness()
            ui.mainClock.advanceTimeBy(300)
            val offline = brightness()
            ui.runOnUiThread { state.value = connected(8) }
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            ui.mainClock.advanceTimeBy(120)
            val returning = brightness()
            ui.mainClock.advanceTimeBy(300)
            assertEquals(online, brightness())
            org.junit.Assert.assertTrue("Disconnect: $online -> $fading -> $offline", fading in (offline + 1) until online)
            org.junit.Assert.assertTrue("Reconnect: $offline -> $returning -> $online", returning in (offline + 1) until online)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun offlineControlPageDisablesUnavailableControlsWithoutDashes() {
        vm.environment(json(
            ONBOARDING_COMPLETE to true,
            "selectedDevice" to "AA",
            "savedDevices" to listOf(json(
                "address" to "AA",
                "name" to "OPPO Enco X3",
                "product" to "067410",
                "controlKeys" to listOf("anc", "eq", "spatial", "hires", "wear", "lost", "ring", "game", "gesture.1.1.2", "dual"),
            )),
        ))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.runOnIdle { vm.accept(json("phase" to "idle", "id" to 0L)) }
        ui.mainClock.advanceTimeBy(300)
        ui.onAllNodesWithText("未连接").onFirst().assertExists()
        ui.onNodeWithText("—").assertDoesNotExist()
        ui.onNodeWithText("大师调音").performScrollTo().assertHasNoClickAction()
        ui.onNodeWithText("Hi-Res 模式").performScrollTo().assertHasNoClickAction()
        ui.onNodeWithText("佩戴检测").performScrollTo().assertHasNoClickAction()
        ui.onNodeWithText("查找耳机").performScrollTo().assertHasNoClickAction()
        capture("control-offline")
    }

    @Test fun microphonePermissionDoesNotEnablePlaybackEffects() {
        val calls = mutableListOf<String>()
        val env = json(ONBOARDING_COMPLETE to true, "audioAllowed" to false)
        vm.environment(env)
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, { method, args, done ->
            when (method) {
                "settings" -> calls += args.getString("target")
                "requestMusicAccess", "playbackEffect" -> calls += method
            }
            done(false)
        }, MiuixKit) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("连接与后台").performScrollTo().performClick()
        ui.onNodeWithText("录音权限").performScrollTo().performClick()
        ui.onNodeWithText("录音权限未授予，可在应用权限详情中开启").assertExists()
        ui.runOnIdle { vm.environment(env.merged(json("audioAllowed" to true))) }
        ui.onNode(hasText("录音权限") and hasText("已允许")).performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("requestMusicAccess", "app"), calls) }
    }

    @Test fun tappingHeroModelZoomsInPlaceWithBlurredBackdrop() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("OPPO Enco X3").performClick()
        ui.onNodeWithContentDescription("耳机模型预览").assertIsDisplayed()
        capture("model-inspect")
        ui.onNodeWithContentDescription("关闭预览").performClick()
        ui.onNodeWithContentDescription("耳机模型预览").assertDoesNotExist()
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
    }

    @Test fun modelPinchKeepsTheProductCenteredAndResetsForANewSession() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("OPPO Enco X3").performClick()
        val preview = ui.onNodeWithContentDescription("耳机模型预览")
        preview.assertIsDisplayed()
        val photo = ui.onNode(hasContentDescription("OPPO Enco X3") and
            hasAnyAncestor(hasContentDescription("耳机模型预览")), useUnmergedTree = true)
        val before = photo.fetchSemanticsNode().boundsInRoot
        photo.performTouchInput {
            pinch(centerLeft + center * .8f, centerRight - center * .8f,
                centerLeft + center * .4f, centerRight - center * .4f)
        }
        val after = photo.fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("Pinch should enlarge the model", after.height > before.height * 1.25f)
        assertEquals(before.center.x, after.center.x, 2f)
        assertEquals(before.center.y, after.center.y, 2f)
        capture("model-pinch")
        photo.performTouchInput { doubleClick() }
        ui.mainClock.advanceTimeBy(400)
        assertEquals(before.height, photo.fetchSemanticsNode().boundsInRoot.height, 2f)
        ui.runOnIdle { vm.accept(demoFrame(clip = true).put("id", 92L)) }
        preview.assertDoesNotExist()
        ui.onNodeWithText("Enco Clip2").assertIsDisplayed()
        ui.onNodeWithText("降噪强度").assertDoesNotExist()
    }

    @Test fun predictiveBackCanCancelThenDismissModel() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
        ui.setContent {
            dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, dispatch, MiuixKit)
        }
        ui.onNodeWithContentDescription("OPPO Enco X3").performClick()
        val preview = ui.onNodeWithContentDescription("耳机模型预览")
        preview.assertIsDisplayed()
        val gesture = androidx.activity.BackEventCompat(0f, 300f, .65f, androidx.activity.BackEventCompat.EDGE_LEFT)
        ui.runOnIdle {
            dispatcher.dispatchOnBackStarted(gesture)
            dispatcher.dispatchOnBackProgressed(gesture)
        }
        ui.mainClock.advanceTimeBy(100)
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        preview.assertIsDisplayed()
        ui.runOnIdle { dispatcher.onBackPressed() }
        preview.assertDoesNotExist()
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
    }

    @Test fun shortcutDismissesModelBeforeOpeningQuickControl() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("OPPO Enco X3").performClick()
        val preview = ui.onNodeWithContentDescription("耳机模型预览")
        preview.assertIsDisplayed()
        ui.runOnIdle { vm.accept(json("shortcut" to "find")) }
        preview.assertDoesNotExist()
        ui.onNodeWithText("查找耳机").assertIsDisplayed()
        ui.runOnIdle { assertEquals(emptyList<Pair<String, Int>>(), writes) }
    }

    @Test fun subpagesAndTabsDoNotRestartLobbyDetection() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        val visibility = mutableListOf<Boolean>()
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "lobby") visibility += args.getBoolean("visible")
                done(true)
            }, MiuixKit)
        }
        openAbout()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithContentDescription("切换耳机").assertDoesNotExist()
        ui.onNodeWithContentDescription("仪表盘").performClick()
        ui.onNodeWithContentDescription("切换耳机").performClick()
        ui.runOnIdle { assertEquals(listOf(false, true), visibility) }
    }

    @Test fun selectedLobbyModelStaysVisibleAndMovesIntoDashboard() = checkLobbyModel(MiuixKit)

    @Test fun md3eLobbyModelReturnsWithGesture() = checkLobbyModel(Md3eKit)

    private fun checkLobbyModel(renderer: PodsKit) {
        // Track a unique color in the rendered overlay. Semantics bounds jump straight to the target.
        val file = java.io.File.createTempFile("lobby-model", ".png")
        try {
            val marker = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
            marker.eraseColor(android.graphics.Color.MAGENTA)
            file.outputStream().use { marker.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            kotlinx.coroutines.runBlocking { ProductBitmapCache.load(file.path) }
            val settings = json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
                "savedDevices" to listOf(json("address" to "AA", "name" to "First"),
                    json("address" to "BB", "name" to "Second", "product" to "067410", "color" to 1)),
                "artwork" to json(ArtworkResolver.cacheKey("067410", 1) to json("modelPath" to file.path)))
            vm.environment(settings)
            lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
            ui.setContent {
                dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                OPodsApp(vm, { method, args, done ->
                    if (method == "selectDevice") vm.environment(settings.merged(json("selectedDevice" to args.getString("address"))))
                    done(true)
                }, renderer)
            }
            fun modelBounds(): android.graphics.Rect {
                val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
                val bounds = android.graphics.Rect()
                val row = IntArray(bitmap.width)
                for (y in 0 until bitmap.height step 8) {
                    bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                    for (x in row.indices step 8) {
                        if (row[x] == android.graphics.Color.MAGENTA) bounds.union(x, y, x + 1, y + 1)
                    }
                }
                org.junit.Assert.assertFalse("Model disappeared or faded during transfer", bounds.isEmpty)
                return bounds
            }
            ui.mainClock.advanceTimeBy(600)
            val start = modelBounds()
            ui.mainClock.autoAdvance = false
            ui.onNodeWithText("Second").performClick()
            ui.mainClock.advanceTimeByFrame()
            assertEquals(start, modelBounds())
            // Live identification can arrive while the selected model is in flight.
            ui.runOnUiThread {
                vm.accept(json("id" to 9L, "phase" to "connected", "address" to "BB",
                    "device" to json("model" to "Second", "product" to "067410", "color" to 1)))
            }
            ui.mainClock.advanceTimeBy(160)
            val mid = modelBounds()
            ui.mainClock.advanceTimeBy(500)
            val end = modelBounds()
            org.junit.Assert.assertTrue(start.width() < mid.width() && mid.width() < end.width())
            org.junit.Assert.assertTrue(start.centerX() < mid.centerX() && mid.centerX() < end.centerX())
            org.junit.Assert.assertTrue(start.centerY() > mid.centerY() && mid.centerY() > end.centerY())
            ui.onNodeWithContentDescription("切换耳机").performClick()
            ui.mainClock.advanceTimeBy(180)
            org.junit.Assert.assertTrue(modelBounds().width() in (start.width() + 1) until end.width())
            ui.mainClock.advanceTimeBy(500)
            assertEquals(start, modelBounds())

            // Back from My earbuds must move the selected model, never slide the list sideways.
            val header = ui.onNodeWithText("我的耳机")
            val headerX = header.fetchSemanticsNode().positionInRoot.x
            fun drag(edge: Int, progress: Float, startGesture: Boolean = false): android.graphics.Rect {
                val event = androidx.activity.BackEventCompat(0f, 400f, progress, edge)
                ui.runOnUiThread {
                    if (startGesture) dispatcher.dispatchOnBackStarted(event)
                    dispatcher.dispatchOnBackProgressed(event)
                }
                ui.mainClock.advanceTimeBy(80)
                assertEquals(headerX, header.fetchSemanticsNode().positionInRoot.x, 1f)
                return modelBounds()
            }
            val left = androidx.activity.BackEventCompat.EDGE_LEFT
            val right = androidx.activity.BackEventCompat.EDGE_RIGHT
            val early = drag(left, .25f, startGesture = true)
            val late = drag(left, .75f)
            org.junit.Assert.assertTrue(start.width() < early.width() && early.width() < late.width() && late.width() < end.width())
            org.junit.Assert.assertTrue(early.centerX() < late.centerX() && early.centerY() > late.centerY())
            ui.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
            ui.mainClock.advanceTimeBy(650)
            assertEquals(start, modelBounds())
            header.assertIsDisplayed()

            val rightDrag = drag(right, .6f, startGesture = true)
            org.junit.Assert.assertTrue(rightDrag.width() in (early.width() + 1) until late.width())
            ui.runOnUiThread { dispatcher.onBackPressed() }
            var previousWidth = rightDrag.width()
            repeat(24) { frame ->
                ui.mainClock.advanceTimeByFrame()
                ui.waitForIdle()
                val width = modelBounds().width()
                org.junit.Assert.assertTrue("Model jumped on release at frame $frame: $previousWidth -> $width",
                    width >= previousWidth - 8 && width <= end.width() + 8)
                previousWidth = width
            }
            assertEquals(end, modelBounds())
            header.assertDoesNotExist()
            ui.onNodeWithContentDescription("切换耳机").assertIsDisplayed()

            // The same model must stay fully opaque offline, including after the shared overlay leaves.
            ui.runOnUiThread { vm.accept(json("phase" to "idle", "id" to 0L)) }
            ui.mainClock.advanceTimeBy(120)
            assertEquals(end, modelBounds())
            ui.mainClock.advanceTimeBy(500)
            assertEquals(end, modelBounds())
            ui.onNodeWithContentDescription("切换耳机").performClick()
            ui.mainClock.advanceTimeBy(650)
            ui.onNodeWithText("Second").performClick()
            ui.mainClock.advanceTimeBy(950)
            assertEquals(end, modelBounds())
        } finally {
            ui.mainClock.autoAdvance = true
            file.delete()
        }
    }

    @Test fun lobbyMatchesStartupPageWhenOpenedFromDashboard() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("切换耳机").performClick()
        ui.onAllNodesWithText("OPods").onFirst().assertExists()
        ui.onNodeWithText("添加耳机").assertExists()
        ui.onNodeWithText("模拟体验").assertDoesNotExist()
        ui.onNodeWithContentDescription("设置").assertExists()
    }

    @Test fun notificationAndLiveSettingsShowFlutterStylePreviewsWithoutRedundancy() {
        vm.environment(json(
            ONBOARDING_COMPLETE to true,
            "liveSupported" to true,
            "promotable" to true,
            "live" to true,
            "notifBuds" to true,
            "notifCase" to true,
            "notifWear" to true,
            "notifAnc" to true,
            "notifProgress" to true,
            "notifActions" to listOf("anc", "game", "spatial"),
        ))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("通知栏").performScrollTo().performClick()
        ui.onNodeWithText("通知预览").assertIsDisplayed()
        ui.onNodeWithText("快捷操作").assertDoesNotExist()
        ui.onNodeWithText("实时通知").assertDoesNotExist()
        capture("notices")
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("实时通知").performScrollTo().performClick()
        ui.onNodeWithText("09:41").assertIsDisplayed()
        ui.onNodeWithText("启用实时通知").assertIsDisplayed()
        ui.onNodeWithText("智能提醒").performScrollTo().assertIsDisplayed()
        capture("live-settings")
        ui.onNodeWithText("展开").performScrollTo().performClick()
        ui.onNodeWithText("点按仅演示，不会控制耳机。").performScrollTo().assertIsDisplayed()
        capture("live-settings-expanded")
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("快捷操作").performScrollTo().performClick()
        ui.onNodeWithText("操作预览").assertIsDisplayed()
        ui.onNodeWithText("显示顺序").assertIsDisplayed()
        capture("quick-actions")
    }

    @Test fun previewActionsStayInlineAndCycleWithoutChangingSettings() =
        checkLivePreviewActions(MiuixKit, english = false)

    @Config(qualifiers = "w320dp-h720dp-xhdpi")
    @Test fun previewActionsFitLargeEnglishTextOnNarrowMd3eScreens() =
        checkLivePreviewActions(Md3eKit, english = true)

    private fun checkLivePreviewActions(renderer: PodsKit, english: Boolean) {
        if (english) NativeLanguage.resolve("en", "en")
        try {
            val options = json("step" to 0, "connect" to true, "caseBattery" to false, "wear" to false,
                "anc" to false, "game" to false, "low" to false, "chargeStart" to false,
                "findBuds" to false, "findPhone" to false)
            vm.environment(json(ONBOARDING_COMPLETE to true, "liveSupported" to true, "live" to true,
                "promotable" to true, "liveOptions" to options, "textScaleEnabled" to true,
                "textScale" to if (english) 1.5 else 1.0, "theme" to if (english) "dark" else "light"))
            vm.accept(demoFrame())
            val edits = mutableListOf<String>()
            ui.setContent {
                OPodsApp(vm, { method, _, done ->
                    if (method == "notification") edits += method
                    done(true)
                }, renderer)
            }
            ui.onNodeWithContentDescription(Page.Settings.title).performClick()
            ui.onNodeWithText(Page.LiveSettings.title).performScrollTo().performClick()
            fun action(zh: String, en: String) =
                if (english) ui.onNodeWithContentDescription(en) else ui.onNodeWithText(zh)
            val expand = action("展开", "Expand")
            val next = action("下一个", "Next")
            val a = expand.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
            val b = next.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
            assertEquals(a.center.y, b.center.y, 1f)
            check(a.right <= b.left)
            val prefix = if (english) "preview-md3e" else "preview-miuix"
            capture(prefix, settle = false)
            expand.performClick()
            next.performClick()
            val replay = action("重播", "Replay")
            replay.assertIsDisplayed()
            capture("$prefix-replay")
            replay.performClick()
            next.assertIsDisplayed()
            action("收起", "Hide").performClick()
            expand.assertIsDisplayed()
            ui.runOnIdle { assertEquals(emptyList<String>(), edits) }
        } finally {
            NativeLanguage.resolve("zh", "zh")
        }
    }

    @Test fun notificationContentAndDurationWriteOnlyTheirOwnFields() {
        val edits = mutableListOf<org.json.JSONObject>()
        vm.environment(json(ONBOARDING_COMPLETE to true, "notifBuds" to true, "liveSupported" to true,
            "liveOptions" to json("duration" to 5, "screenOnly" to true)))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, { method, args, done ->
            if (method == "notification") edits += args
            done(true)
        }, MiuixKit) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("通知栏").performScrollTo().performClick()
        ui.onNodeWithText("左右耳电量").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(false, edits.single().getBoolean("notifBuds")) }
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("实时通知").performScrollTo().performClick()
        ui.onAllNodesWithText("10 秒").onFirst().performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(2, edits.size)
            val options = edits.last().getJSONObject("liveOptions")
            assertEquals(10, options.getInt("duration"))
            assertEquals(true, options.getBoolean("screenOnly"))
        }
    }

    @Test fun actionDragSurvivesRecompositionAndResetUsesActualDefaults() {
        val actions = mutableListOf<List<String>>()
        fun load(order: List<String>) = vm.environment(json(ONBOARDING_COMPLETE to true, "notifActions" to order))
        load(listOf("anc", "game", "spatial"))
        vm.accept(demoFrame())
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "notification") {
                    val order = args.getJSONArray("notifActions").strings()
                    actions += order
                    load(order)
                }
                done(true)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("快捷操作").performScrollTo().performClick()
        fun handle(id: String) = ui.onNodeWithContentDescription("拖动排序 · " + controlName(id), useUnmergedTree = true)
        val first = handle("anc")
        val step = handle("game").fetchSemanticsNode().positionInRoot.y - first.fetchSemanticsNode().positionInRoot.y
        first.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, step)) }
        ui.mainClock.advanceTimeBy(150)
        first.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, step)); up() }
        ui.runOnIdle { assertEquals(listOf(listOf("game", "spatial", "anc")), actions) }
        ui.onNodeWithContentDescription("恢复默认").performClick()
        ui.runOnIdle {
            assertEquals(QuickActions.defaults, actions.last())
            assertEquals(emptyList<Pair<String, Int>>(), writes)
        }
    }

    @Test fun holdingHiddenCardWithDividerAboveViewportDoesNotAddIt() {
        val layouts = mutableListOf<List<String>>()
        vm.environment(json(ONBOARDING_COMPLETE to true, "textScaleEnabled" to true, "textScale" to 1.5,
            "dashboards" to json("preview:x3" to listOf("game"))))
        vm.accept(demoFrame())
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "dashboard") layouts += args.getJSONArray("cards").strings()
                done(true)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("编辑").performClick()
        val cards = vm.state.value.dashboardCards()
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(cards.size)
        val last = ui.onNodeWithContentDescription("长按拖动显示 · " + cardTitle(cards.last()))
        last.assertIsDisplayed()
        ui.onNodeWithText("已隐藏 · 拖到上方显示").assertIsNotDisplayed()
        last.performTouchInput {
            down(center)
            advanceEventTime(650)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -10f))
            up()
        }
        ui.runOnIdle {
            assertEquals(emptyList<List<String>>(), layouts)
            assertEquals(emptyList<Pair<String, Int>>(), writes)
        }
    }

    @Test fun dashboardDailyCardsAndPlayback() = checkDashboardCards(MiuixKit, "dashboard-daily")

    @Config(qualifiers = "w340dp-h760dp-xhdpi")
    @Test fun md3eNarrowDashboardDailyCardsAndPlayback() = checkDashboardCards(Md3eKit, "dashboard-daily-md3e")

    private fun checkDashboardCards(renderer: PodsKit, image: String) {
        val cards = listOf("anc", "dual", "listening", "posture", "white", "codec", "game")
        val calls = mutableListOf<Pair<String, org.json.JSONObject>>()
        val device = json("model" to "OPPO Enco X3", "product" to "067410", "verified" to true, "ready" to true,
            "controlsReady" to true, "firmware" to "115.115.067",
            "parts" to listOf(json("percent" to 70, "wear" to 7), json("percent" to 75, "wear" to 7),
                json("percent" to 82)),
            "controls" to json("codec" to json("value" to 8), "postureMonitor" to json("value" to 1),
                "anc" to json("value" to 1, "options" to listOf(1, 2, 3, 4, 5, 7, 8)),
                "game" to json("value" to 0, "options" to listOf(0, 1)),
                "dual" to json("value" to 1)),
            "posture" to json("activeStep" to 0, "calibrated" to true),
            "peers" to listOf(json("name" to "Find X8", "local" to true, "connected" to true),
                json("name" to "Laptop", "connected" to true, "playing" to true)))
        val settings = json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
            "theme" to if (renderer === Md3eKit) "dark" else "light",
            "savedDevices" to listOf(json("address" to "AA", "controlKeys" to listOf("postureMonitor", "codec", "dual"))),
            "dashboards" to json("AA" to cards))
        vm.environment(settings)
        vm.accept(json("id" to 7L, "address" to "AA", "phase" to "connected", "device" to device,
            "whiteNoise" to sampleWhiteNoise(deviceKey = "AA")))
        val dispatchCards: Dispatch = { method, args, done ->
            calls.add(method to args)
            val start = args.optLong("sinceMillis")
            done(when (method) {
                "listeningHistory" -> HealthHistory(buckets = listOf(
                    json("utc" to start / 1000, "safe" to 3540, "moderate" to 1740, "loud" to 720)))
                "postureHistory" -> HealthHistory(buckets = listOf(
                    json("utc" to start / 1000, "normal" to 3600, "mild" to 600, "bad" to 300)),
                    mobility = listOf(json("time" to start - 1000)))
                else -> true
            })
        }
        ui.setContent { OPodsApp(vm, dispatchCards, renderer) }
        ui.onNodeWithText("今日听音").assertHasClickAction()
        ui.onNodeWithText("较高音量 12%", substring = true).assertExists()
        ui.onNodeWithText("今日低头 20%").assertExists()
        ui.onNodeWithText("上次检测 ", substring = true).assertExists()
        ui.onNodeWithText("LHDC V5").assertExists()
        ui.onNodeWithText("预计可播放", substring = true).assertDoesNotExist()
        ui.onNodeWithText("选择降噪强度").assertHasClickAction()
        capture("$image-top")
        // Scroll the entire tile above the floating dock before tapping the top-right control.
        ui.onNodeWithText("白噪音").performScrollTo()
        ui.onNodeWithContentDescription("播放白噪音").performClick()
        ui.runOnIdle {
            val play = calls.single { it.first == "whiteNoisePlay" }.second
            assertEquals("AA", play.getString("deviceKey"))
            assertEquals("22", play.getString("trackId"))
            assertEquals(false, play.getBoolean("selectDefault"))
            vm.accept(json("id" to 7L, "whiteNoise" to sampleWhiteNoise("AA", active = "23", playing = true, timer = 30)))
        }
        ui.onNodeWithText("夜间露营").assertExists()
        ui.onNodeWithText("剩余 ", substring = true).assertExists()
        ui.onNodeWithText("LHDC V5").performScrollTo()
        ui.onRoot().performTouchInput { swipeUp() }
        capture(image)
        ui.onNodeWithContentDescription("停止白噪音").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(1, calls.count { it.first == "whiteNoiseStop" })
            assertEquals(2, calls.count { it.second.has("sinceMillis") })
            assertEquals(0, calls.count { it.first == "powerHistory" })
            vm.accept(json("id" to 0L, "phase" to "idle"))
        }
        ui.onNodeWithContentDescription("播放白噪音").assertIsNotEnabled()
        ui.onNodeWithText("今日听音").assertHasClickAction()
    }

    @Test fun predictiveBackKeepsHistoryCardsThroughCancelAndCommit() = checkHistoryCards(MiuixKit)

    @Config(qualifiers = "w340dp-h760dp-xhdpi")
    @Test fun md3eHistoryCardsKeepTheirValuesDuringBack() = checkHistoryCards(Md3eKit)

    @Test fun dashboardUsageOpensBothDetailsAndRetainsHistory() =
        checkHistoryCards(MiuixKit, usageWidth = 358)

    @Config(qualifiers = "w340dp-h760dp-xhdpi")
    @Test fun md3eDashboardUsageOpensBothDetailsAndRetainsHistory() =
        checkHistoryCards(Md3eKit, usageWidth = 308)

    @Config(qualifiers = "w320dp-h760dp-xhdpi")
    @Test fun largeTextDashboardUsageKeepsBothTargetsFullWidth() =
        checkHistoryCards(MiuixKit, usageWidth = 288, largeText = true)

    private fun checkSingleLine(text: String, row: String? = null) {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val match = if (row == null) hasText(text) else hasText(text) and hasAnyAncestor(hasContentDescription(row))
        ui.onNode(match, useUnmergedTree = true)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) {
                check(it(layouts))
            }
        with(layouts.single()) {
            assertEquals(text, 1, lineCount)
            org.junit.Assert.assertFalse(text, isLineEllipsized(0))
            // The paragraph can span the whole column even when the text node wraps its glyphs.
            org.junit.Assert.assertTrue(text, getLineLeft(0) >= -1f && getLineRight(0) <= size.width + 1f)
        }
    }

    @Config(qualifiers = "w320dp-h760dp-xhdpi")
    @Test fun englishUsageKeepsFullChargeLegibleWithoutListeningData() {
        NativeLanguage.resolve("en", "en")
        try {
            vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA", "language" to "en",
                "savedDevices" to listOf(json("address" to "AA")), "textScale" to 1.5))
            vm.accept(json("id" to 9L, "address" to "AA", "phase" to "connected",
                "device" to json("ready" to true, "verified" to true, "controlsReady" to true)))
            val sample = json("time" to System.currentTimeMillis() - 60_000L,
                "levels" to listOf(null, null, 100), "fresh" to listOf(false, false, true))
            ui.setContent {
                OPodsApp(vm, { method, _, done ->
                    done(when (method) {
                        "powerHistory" -> HealthHistory(power = listOf(sample))
                        "listeningHistory" -> HealthHistory()
                        else -> true
                    })
                }, Md3eKit)
            }
            ui.onNodeWithText("No records yet").assertHasClickAction()
            ui.onNodeWithContentDescription("Case, last reading 100%").assertHasClickAction()
            capture("usage-english-large")
            checkSingleLine("100%")
            checkSingleLine("Battery levels")
        } finally { NativeLanguage.resolve("zh", "zh") }
    }

    private fun checkUsageRows(width: Int) {
        fun bounds(title: String) = ui.onNodeWithText(title).assertHasClickAction()
            .assertWidthIsEqualTo(width.dp).fetchSemanticsNode().boundsInRoot
        val listening = bounds("今日听音")
        val power = bounds("电量变化")
        assertEquals(listening.left, power.left, 1f)
        org.junit.Assert.assertTrue("The two tap targets must not overlap", listening.bottom <= power.top)
    }

    private fun checkHistoryCards(renderer: PodsKit, usageWidth: Int? = null, largeText: Boolean = false) {
        val now = System.currentTimeMillis()
        val today = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond()
        val reads = mutableListOf<String>()
        val data = mapOf(
            "listeningHistory" to HealthHistory(buckets = listOf(
                json("utc" to today, "safe" to 3600),
                json("utc" to today + 3600, "safe" to 3000, "moderate" to 600),
                json("utc" to today + 7200, "safe" to 840, "moderate" to 600, "loud" to 720))),
            "postureHistory" to HealthHistory(buckets = listOf(
                json("utc" to now / 1000L, "normal" to 3600, "mild" to 400))),
            "powerHistory" to HealthHistory(power = (23 downTo 0).filterNot { it in 12..16 }.map { hour ->
                val level = when (hour) {
                    in 17..23 -> 98 - (23 - hour) * 10
                    in 5..11 -> 100 - (11 - hour) * 9
                    else -> 72 + hour * 7
                }
                json("time" to now - hour * 3_600_000L - 900_000L,
                    "levels" to listOf(level, level - 4, 61 + hour),
                    "fresh" to listOf(true, true, hour % 5 == 0))
            }),
        )
        val read: Dispatch = { method, args, done ->
            if (args.has("sinceMillis")) reads += method
            // Deliberately withhold subsequent dashboard reads. No return frame should rely on them.
            if (!args.has("sinceMillis") || reads.count { it == method } == 1) done(data[method] ?: true)
        }
        val settings = json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
            "theme" to if (renderer === Md3eKit) "dark" else "light",
            "savedDevices" to listOf(json("address" to "AA")),
            "textScale" to if (largeText) 1.5 else 1.0)
        if (usageWidth == null) {
            settings.put("dashboards", json("AA" to listOf("listening", "batteryTrend", "posture", "white")))
        }
        vm.environment(settings)
        vm.accept(json("id" to 9L, "address" to "AA", "phase" to "connected", "device" to json(
            "model" to "OPPO Enco X3", "firmware" to "115.115.067",
            "verified" to true, "ready" to true, "controlsReady" to true,
            "controls" to json("postureMonitor" to json("value" to 1), "codec" to json("value" to 8),
                "game" to json("value" to 0, "options" to listOf(0, 1)))),
            "whiteNoise" to sampleWhiteNoise(deviceKey = "AA")))
        lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
        ui.setContent {
            dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, read, renderer)
        }
        fun checkCards() {
            ui.onNodeWithText("较高音量 8%", useUnmergedTree = true).assertExists()
            ui.onNodeWithText("今日低头 10%", useUnmergedTree = true).assertExists()
            ui.onNodeWithContentDescription("充电盒 最近一次电量 61%", useUnmergedTree = true).assertExists()
            assertEquals(3, reads.size)
        }
        checkCards()
        if (usageWidth != null) {
            checkUsageRows(usageWidth)
            ui.onNodeWithText("过去 24 小时").assertExists()
            checkSingleLine("充电盒", "充电盒 最近一次电量 61%")
            checkSingleLine("2 小时 36 分")
        }
        ui.onNodeWithText("今日听音").performClick()
        ui.mainClock.advanceTimeBy(480)
        ui.onNodeWithText(Page.Listening.title).assertIsDisplayed()
        ui.onNodeWithText("今日低头 10%", useUnmergedTree = true).assertDoesNotExist()
        val event = androidx.activity.BackEventCompat(0f, 360f, .82f, androidx.activity.BackEventCompat.EDGE_LEFT)
        fun peek() {
            ui.runOnIdle {
                dispatcher.dispatchOnBackStarted(event)
                dispatcher.dispatchOnBackProgressed(event)
            }
            ui.mainClock.advanceTimeBy(64)
            checkCards()
        }
        peek()
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        ui.mainClock.advanceTimeBy(500)
        peek()
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.mainClock.advanceTimeBy(440)
        checkCards()
        val suffix = when {
            largeText -> "-large"
            renderer === Md3eKit -> "-md3e"
            else -> ""
        }
        capture(if (usageWidth == null) "history-cards$suffix" else "usage-dashboard$suffix")
        ui.onNodeWithText("电量变化").performClick()
        ui.mainClock.advanceTimeBy(480)
        ui.onNodeWithText(if (largeText) "连接 6h" else "连接 6 小时").assertIsSelected()
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithContentDescription("返回").performClick()
            ui.mainClock.advanceTimeBy(96)
            checkCards()
            capture(if (usageWidth == null) "history-pop$suffix" else "usage-pop$suffix", settle = false)
        } finally { ui.mainClock.autoAdvance = true }
        ui.mainClock.advanceTimeBy(480)
        checkCards()
    }

    @Test fun dashboardShowsRollingDayAndOpensAllThreeBatterySeries() = checkBatteryTrend(MiuixKit, "battery-day")

    @Test fun earbudBatteryRecordsOnlyForActiveSession() = checkEarbudBattery(MiuixKit, Page.Power)

    @Config(qualifiers = "w320dp-h680dp-xhdpi")
    @Test fun earbudBatteryRecordsFromDashboard() = checkEarbudBattery(Md3eKit, Page.PowerDay)

    private fun checkEarbudBattery(renderer: PodsKit, page: Page) {
        val requests = mutableListOf<Long>()
        val read: Dispatch = { method, args, done ->
            if (method == "earbudBatteryHistory") requests += args.getLong("id")
            done(true)
        }
        val partial = json("health" to listOf(json("side" to "left", "healthPercent" to 96, "cycles" to 30)))
        fun state(phase: String = "connected", history: org.json.JSONObject? = null, busy: Boolean = false, id: Long = 22) =
            PodsState(frame = json("id" to id, "address" to "AA", "phase" to phase, "device" to json(
                "verified" to true, "ready" to true, "controlsReady" to true,
                "activeTask" to if (busy) "fit" else null, "earbudBattery" to history)))
        val current = mutableStateOf(state("preview", partial))
        val readOnly = mutableStateOf(false)
        val destination = mutableStateOf(page)
        val recordType = mutableStateOf("")
        ui.setContent {
            renderer.Theme(liquidAppearance.copy(glass = GlassMode.Off)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val screen = Screen(current.value, vm, read, { destination.value = it }, {}, {},
                        readOnly.value, batteryRecordType = recordType)
                    if (destination.value == Page.BatteryRecords) screen.EarbudBatteryRecords()
                    else screen.HealthPage(page)
                }
            }
        }
        ui.onNodeWithText("耳机电池记录").assertDoesNotExist()
        ui.runOnIdle { readOnly.value = true; current.value = state() }
        ui.runOnIdle { readOnly.value = false; current.value = state(busy = true) }
        ui.runOnIdle {
            assertEquals(emptyList<Long>(), requests)
            current.value = state(history = json("health" to emptyList<Any>(), "charge" to listOf(json())))
        }
        ui.onNodeWithText("耳机电池记录").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(22L), requests); current.value = state(history = partial) }
        ui.onNodeWithText("电池健康").assertExists()
        ui.onNodeWithText("96% · 循环 30 次").assertExists()
        ui.onNodeWithText("异常掉电").assertDoesNotExist()
        ui.onNodeWithText("充电记录").assertDoesNotExist()
        ui.runOnIdle {
            current.value = state(history = partial.merged(json(
                "charge" to listOf(json("side" to "right", "startPercent" to 65, "endPercent" to 98)),
                "fastDrop" to listOf(
                    json("startPercent" to 85, "endPercent" to 55, "timestampSeconds" to 1_780_000_000),
                    json("dropPercent" to 18, "durationSeconds" to 240), json("dropPercent" to 9)),
            )))
        }
        ui.onNodeWithText("24 小时").performScrollTo().performClick()
        ui.onNodeWithText("65% → 98%").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("85% → 55%").assertExists()
        ui.onNodeWithText("4 分钟").assertExists()
        ui.onNodeWithText("下降 9%").assertDoesNotExist()
        ui.onNodeWithText("查看全部 3 条").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(Page.BatteryRecords, destination.value) }
        ui.onNodeWithText("24 小时").assertDoesNotExist()
        ui.onNodeWithText("下降 9%").assertExists()
        ui.runOnIdle { current.value = state("idle", partial) }
        ui.onNodeWithText("耳机连接已变化").assertExists()
        ui.runOnIdle { destination.value = page }
        ui.onNodeWithText("耳机电池记录").assertDoesNotExist()
        ui.onNodeWithText("下降 9%").assertDoesNotExist()
        ui.runOnIdle { current.value = state(id = 23) }
        ui.runOnIdle { assertEquals(listOf(22L, 23L), requests) }
    }

    @Test fun offlineBatteryKeepsLastConnectionAfterAnOvernightGap() = checkOlderBatteryReading(10)

    @Test fun offlineBatteryKeepsLastConnectionAfterTwoDays() = checkOlderBatteryReading(48)

    private fun checkOlderBatteryReading(hoursAgo: Int) {
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA", "savedDevices" to
            listOf(json("address" to "AA", "name" to "Enco X3", "product" to "067410", "lastCasePercent" to 73))))
        val now = System.currentTimeMillis()
        val rows = listOf(
            json("time" to now - hoursAgo * HOUR_MILLIS, "levels" to listOf(69, 68, 73),
                "session" to 1, "elapsed" to 0L, "fresh" to listOf(true, true, true)),
            json("time" to now - hoursAgo * HOUR_MILLIS + 300_000L,
                "session" to 1, "elapsed" to 300_000L, "mode" to "end"),
            json("time" to now - HOUR_MILLIS, "session" to 2, "levels" to listOf(42), "fresh" to listOf(false)),
        )
        val history: Dispatch = { method, _, done ->
            done(if (method == "powerHistory") HealthHistory(power = rows) else true)
        }
        vm.accept(json("id" to 7L, "address" to "AA", "phase" to "connected", "device" to json("ready" to true)))
        ui.setContent { OPodsApp(vm, history, MiuixKit) }
        ui.runOnIdle { vm.accept(json("phase" to "idle", "id" to 0L)) }
        ui.mainClock.advanceTimeBy(500)
        ui.onNode(hasText("充电盒") and hasText("上次")).performClick()
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("连接 6 小时").assertIsSelected()
        ui.onNodeWithText("上次记录 · ", substring = true).assertIsDisplayed()
        ui.onNodeWithText("左耳 69%").assertIsDisplayed()
        ui.onNodeWithText("右耳 68%").assertIsDisplayed()
        ui.onNodeWithText("充电盒 73%").assertIsDisplayed()
        ui.onNodeWithText("5 分钟").assertIsDisplayed()
        capture("battery-gap-$hoursAgo")
        ui.onNodeWithText("24 小时").performClick()
        if (hoursAgo > 24) {
            ui.onNodeWithText("左耳 69%").assertDoesNotExist()
            ui.onNodeWithText("上次记录的电量").assertDoesNotExist()
            ui.onNodeWithText("查看过去 7 天").performClick()
            ui.onNodeWithText("7 天").assertIsSelected()
        }
        ui.onNodeWithText("左耳 69%").assertIsDisplayed()
    }

    @Config(qualifiers = "w340dp-h760dp-xhdpi")
    @Test fun narrowMd3eBatteryTrend() = checkBatteryTrend(Md3eKit, "battery-day-md3e")

    @Test fun lastBatteryCardStaysHalfWidthWithIsolatedCaseReadings() {
        val device = json("address" to "AA", "name" to "Enco X3")
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
            "savedDevices" to listOf(device), "dashboards" to json("AA" to listOf("batteryTrend"))))
        val case = json("time" to System.currentTimeMillis() - 60_000L,
            "levels" to listOf(null, null, 80), "fresh" to listOf(false, false, true))
        val dispatchCase: Dispatch = { method, _, done ->
            done(if (method == "powerHistory") HealthHistory(power = listOf(case)) else true)
        }
        vm.accept(json("id" to 9L, "address" to "AA", "phase" to "connected",
            "device" to json("ready" to true, "verified" to true, "controlsReady" to true)))
        ui.setContent { OPodsApp(vm, dispatchCase, MiuixKit) }
        ui.runOnIdle { vm.accept(json("id" to 0L, "phase" to "idle")) }
        ui.mainClock.advanceTimeBy(400)
        ui.onNodeWithContentDescription("左耳 暂无记录").assertExists()
        ui.onNodeWithContentDescription("右耳 暂无记录").assertExists()
        ui.onNodeWithContentDescription("充电盒 最近一次电量 80%").assertExists()
        ui.onNodeWithText("电量变化").assertWidthIsEqualTo(173.dp)
    }

    @Config(qualifiers = "w320dp-h760dp-xhdpi")
    @Test fun largeTextDashboardKeepsTheLastCardHalfWidth() =
        checkBatteryTrend(MiuixKit, "battery-day-large", scale = 1.5, width = 138)

    private fun checkBatteryTrend(renderer: PodsKit, image: String, scale: Double = 1.0,
                                  width: Int = if (renderer === Md3eKit) 148 else 173) {
        val now = System.currentTimeMillis()
        val dayAgo = now - DAY_MILLIS
        fun sample(minute: Int, left: Int?, right: Int?, case: Int?) = json(
            "time" to dayAgo + minute * 60_000L, "elapsed" to minute * 60_000L,
            "session" to when { minute < 500 -> 7L; minute < 1200 -> 8L; else -> 9L },
            "levels" to listOf(left, right, case), "fresh" to listOf(left != null, right != null, case != null))
        val rows = buildList {
            add(sample(-10, 98, 94, 100))
            for (i in 0..34) add(sample(75 + i * 10, 98 - i * 2, 93 - i * 2, if (i < 5) 92 else null))
            add(sample(461, null, null, 87))
            for (i in 0..18) add(sample(950 + i * 10, 100 - i, 95 - i * 2, if (i < 2) 71 else null))
            for (i in 0..17) add(sample(1230 + i * 10, 88 - i, 88 - i * 2, if (i < 2) 66 else null))
            add(sample(1410, 70, 52, 64))
        }
        val requests = mutableListOf<Long>()
        val read: Dispatch = { method, args, done ->
            if (method == "powerHistory") {
                requests += args.optLong("sinceMillis")
                done(HealthHistory(power = rows))
            } else if (method == "listeningHistory") {
                done(HealthHistory(buckets = listOf(json("utc" to args.optLong("sinceMillis") / 1000,
                    "safe" to 3540, "moderate" to 1740, "loud" to 720))))
            } else done(true)
        }
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
            "theme" to if (renderer === Md3eKit) "dark" else "light",
            "savedDevices" to listOf(json("address" to "AA")),
            "textScale" to scale, "dashboards" to json("AA" to listOf("listening", "batteryTrend", "white"))))
        vm.accept(json("id" to 9L, "address" to "AA", "phase" to "connected", "device" to json(
            "model" to "OPPO Enco X3", "product" to "067410", "verified" to true, "ready" to true,
            "parts" to listOf(json("percent" to 70, "wear" to 7), json("percent" to 52, "wear" to 7),
                json("percent" to 64)),
            "controlsReady" to true, "controls" to json("postureMonitor" to json("value" to 1))),
            "whiteNoise" to sampleWhiteNoise(deviceKey = "AA")))
        ui.setContent { OPodsApp(vm, read, renderer) }
        ui.onNodeWithText(if (scale > 1.0) "左" else "左耳").assertExists()
        ui.onNodeWithText(if (scale > 1.0) "右" else "右耳").assertExists()
        val listeningX = ui.onNodeWithText("今日听音").fetchSemanticsNode().boundsInRoot.right
        val trendX = ui.onNodeWithText("电量变化").fetchSemanticsNode().boundsInRoot.left
        org.junit.Assert.assertTrue("Both cards share the row", trendX >= listeningX)
        ui.onNodeWithText(if (scale > 1.0) "24 小时" else "过去 24 小时").assertExists()
        ui.onNodeWithText("白噪音").assertWidthIsEqualTo(width.dp)
        ui.onNodeWithContentDescription("充电盒 最近一次电量 64%").assertExists()
        ui.runOnIdle { org.junit.Assert.assertTrue(requests.single() in dayAgo..(System.currentTimeMillis() - DAY_MILLIS)) }
        capture(image)
        capture("$image-card", settle = false, node = ui.onNodeWithText("电量变化"))
        ui.onNodeWithText("电量变化").performClick()
        ui.onNodeWithText(if (scale > 1.0) "连接 6h" else "连接 6 小时").assertIsSelected()
        ui.onNodeWithText("充电盒 64%").assertExists()
        ui.onNodeWithText("3 小时").assertExists()
        ui.onNodeWithText("虚线表示重新连接", substring = true).assertExists()
        checkSingleLine("100%")
        checkSingleLine("6 小时")
        capture("$image-six-hours")
        ui.onNodeWithText("24 小时").performClick()
        ui.onNodeWithText("24 小时").assertIsSelected()
        ui.onNodeWithText("虚线表示重新连接", substring = true).assertDoesNotExist()
        ui.onNodeWithText("充电盒 64%").assertExists()
        ui.onNodeWithText("左耳 70%").assertExists()
        ui.onNodeWithText("右耳 52%").assertExists()
        ui.onNodeWithText("续航预测", substring = true).assertDoesNotExist()
        capture("$image-24h")
        ui.runOnIdle { assertEquals(0L, requests.last()) }
    }

    private fun sampleWhiteNoise(
        deviceKey: String = "PREVIEW:X3",
        selected: String = "22",
        active: String? = null,
        playing: Boolean = false,
        timer: Int = 0,
    ) = json(
        "deviceKey" to deviceKey,
        "playing" to playing,
        "activeTrackId" to (active ?: org.json.JSONObject.NULL),
        "selectedTrackId" to selected,
        "downloadingId" to org.json.JSONObject.NULL,
        "pendingPlayId" to org.json.JSONObject.NULL,
        "volume" to 0.72,
        "timerMinutes" to timer,
        "timerEndsAt" to if (playing && timer > 0) System.currentTimeMillis() + timer * 60_000L else 0L,
        "gestureEnabled" to true,
        "syncing" to false,
        "error" to org.json.JSONObject.NULL,
        "tracks" to org.json.JSONArray(listOf(
            json("id" to "22", "name" to "冰岛", "scene" to "iceland", "custom" to false, "downloaded" to true, "sizeBytes" to 1900000L),
            json("id" to "23", "name" to "夜间露营", "scene" to "camping", "custom" to false, "downloaded" to true, "sizeBytes" to 2400000L),
            json("id" to "24", "name" to "夏日海边", "scene" to "seashore", "custom" to false, "downloaded" to true, "sizeBytes" to 2100000L),
            json("id" to "25", "name" to "冥想", "scene" to "meditation", "custom" to false, "downloaded" to false, "sizeBytes" to 0L),
        )),
    )

    @Test fun whiteNoiseLibraryMiuix() = checkSoundCategories(MiuixKit, "light")

    @Config(qualifiers = "w340dp-h680dp-xhdpi")
    @Test fun whiteNoiseLibraryMd3e() = checkSoundCategories(Md3eKit, "dark")

    private fun checkSoundCategories(renderer: PodsKit, theme: String) {
        val frame = demoFrame()
        val entries = PhoneNoiseCatalog.tracks(null, true).map {
            it.put("downloaded", it.str("id") == "520")
        }
        val noise = sampleWhiteNoise(selected = "640").put("tracks", org.json.JSONArray(entries))
        val calls = mutableListOf<String>()
        vm.environment(json(ONBOARDING_COMPLETE to true, "theme" to theme, "floatingBar" to false))
        vm.accept(frame.put("whiteNoise", noise))
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                calls += method
                if (method == "whiteNoiseBackground") {
                    val copy = org.json.JSONObject(noise.toString()).put("backgroundMode", args.getBoolean("enabled"))
                    vm.accept(json("id" to frame.optLong("id"), "whiteNoise" to copy))
                }
                done(true)
            }, renderer)
        }
        ui.onNodeWithText("控制").performClick()
        ui.onNodeWithText("白噪音").performScrollTo().performClick()
        ui.onNodeWithText("背景声模式").performScrollTo().performClick()
        ui.onNodeWithText("背景声音量").performScrollTo().assertIsDisplayed()
        capture("noise-player-$theme")
        ui.onNodeWithText("林间春雨").assertExists()
        ui.onNodeWithText("音乐").performScrollTo().performClick()
        ui.onNodeWithText("林间春雨").assertDoesNotExist()
        ui.onNodeWithText("太阳黑子").assertExists()
        ui.onNodeWithText("颜色噪音").performScrollTo().performClick()
        ui.onNodeWithText("紫噪音").performScrollTo().assertIsDisplayed()
        capture("noise-library-$theme")
        ui.onNodeWithText("本地").performScrollTo().performClick()
        ui.onNodeWithText("紫噪音").assertDoesNotExist()
        ui.onNodeWithText("林间春雨").performScrollTo().assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(1, calls.count { it == "whiteNoiseBackground" })
            assertEquals(0, calls.count { it == "whiteNoiseSelect" || it == "whiteNoisePlay" || it == "whiteNoiseDownload" })
        }
    }

    @Test fun whiteNoiseKeepsDefaultInSoundsEvenWithoutFocusGesture() {
        val calls = mutableListOf<Pair<String, org.json.JSONObject>>()
        val frame = demoFrame()
        val controls = frame.getJSONObject("device").getJSONObject("controls")
        controls.keys().asSequence().filter { it.startsWith("gesture.") }.toList().forEach { k ->
            val opts = controls.getJSONObject(k).optJSONArray("options") ?: return@forEach
            val cleaned = org.json.JSONArray()
            for (i in 0 until opts.length()) if (opts.optInt(i) != 18) cleaned.put(opts.optInt(i))
            controls.getJSONObject(k).put("options", cleaned)
            if (controls.getJSONObject(k).optInt("value") == 18) controls.getJSONObject(k).put("value", 0)
        }
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(frame)
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                calls += method to args
                if (method == "whiteNoiseState") {
                    val snap = sampleWhiteNoise(selected = "22", active = null, playing = false)
                    vm.accept(json("id" to frame.optLong("id"), "whiteNoise" to snap))
                    done(snap)
                } else done(true)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("白噪音").performScrollTo().performClick()
        ui.onNodeWithText("音源").assertExists()
        ui.onNodeWithText("白噪音手势").assertDoesNotExist()
        ui.onNodeWithText("耳机专注").assertDoesNotExist()
        ui.onNodeWithText("手机播放").assertDoesNotExist()
        ui.onNodeWithText("默认白噪音").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("默认").assertExists()
        ui.onNodeWithText("未下载").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("已下载", substring = true).assertDoesNotExist()
        ui.onNodeWithText("MB", substring = true).assertDoesNotExist()
        ui.onNodeWithText("云端", substring = true).assertDoesNotExist()
        ui.onNodeWithContentDescription("更多操作", substring = true).assertDoesNotExist()
        capture("white-basic")
        ui.onNodeWithText("夏日海边").performScrollTo().performClick()
        ui.runOnIdle {
            val play = calls.last { it.first == "whiteNoisePlay" }.second
            assertEquals("24", play.getString("trackId"))
            assertEquals(false, play.getBoolean("selectDefault"))
        }
    }

    @Test fun customTimerAndSoundSelectionOnlySendConfirmedValues() {
        val calls = mutableListOf<Pair<String, org.json.JSONObject>>()
        val frame = demoFrame()
        frame.getJSONObject("device").getJSONObject("controls")
            .put("gesture.1.1.3", json("value" to 18, "options" to listOf(0, 5, 6, 18)))
        vm.environment(json(ONBOARDING_COMPLETE to true, "liquidGlass" to "off"))
        vm.accept(frame.put("whiteNoise", sampleWhiteNoise(timer = 73)))
        ui.setContent { OPodsApp(vm, { method, args, done -> calls += method to args; done(true) }, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("白噪音").performScrollTo().performClick()
        ui.onNodeWithText("自定义").performScrollTo().performClick()
        ui.onNodeWithText("自定义定时").assertExists()
        ui.onNodeWithContentDescription("73 分钟, 1 - 180").assertExists()
        capture("sleep-timer")
        ui.onNodeWithContentDescription("73 分钟, 1 - 180").performTouchInput { swipeUp() }
        ui.mainClock.advanceTimeBy(1200)
        ui.onNodeWithContentDescription("73 分钟, 1 - 180").assertDoesNotExist()
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle { assertEquals(0, calls.count { it.first == "whiteNoiseTimer" }) }
        ui.onNodeWithText("自定义").performClick()
        ui.onNodeWithText("确认").performClick()
        ui.runOnIdle { assertEquals(73, calls.single { it.first == "whiteNoiseTimer" }.second.getInt("minutes")) }
        ui.onNodeWithText("默认白噪音").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(480)
        ui.onNodeWithText("取消").assertDoesNotExist()
        ui.onNodeWithText("云端音源 · 未下载").assertDoesNotExist()
        ui.onAllNodesWithText("未下载").assertCountEquals(1)
        val menu = ui.onAllNodes(hasScrollAction() and hasAnyDescendant(hasText("冥想"))).onLast()
        capture("sound-picker", node = menu)
        ui.onAllNodesWithText("冥想").onLast().performClick()
        ui.runOnIdle {
            assertEquals("25", calls.single { it.first == "whiteNoiseSelect" }.second.getString("trackId"))
            assertEquals(0, calls.count { it.first == "whiteNoisePlay" })
        }
    }

    @Config(qualifiers = "w340dp-h640dp-xhdpi")
    @Test fun whiteNoiseMd3eCanRetryTheUncachedDefault() = checkDefaultPopup(Md3eKit)

    @Test fun whiteNoiseMiuixCanRetryTheUncachedDefault() = checkDefaultPopup(MiuixKit)

    private fun checkDefaultPopup(renderer: PodsKit) {
        val calls = mutableListOf<Pair<String, org.json.JSONObject>>()
        vm.environment(json(ONBOARDING_COMPLETE to true, "theme" to "dark", "floatingBar" to false))
        vm.accept(demoFrame().put("whiteNoise", sampleWhiteNoise(selected = "25")))
        ui.setContent { OPodsApp(vm, { method, args, done -> calls += method to args; done(true) }, renderer) }
        ui.onNodeWithText("控制").performClick()
        ui.onNodeWithText("白噪音").performScrollTo().performClick()
        val row = ui.onNodeWithText("默认白噪音")
        row.performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(480)
        if (renderer === Md3eKit) checkMenuPosition(row)
        ui.onNodeWithText("取消").assertDoesNotExist()
        ui.onNodeWithText("已下载", substring = true).assertDoesNotExist()
        ui.onAllNodesWithText("未下载").assertCountEquals(1)
        val menu = ui.onAllNodes(hasScrollAction() and hasAnyDescendant(hasText("冥想"))).onLast()
        val bounds = menu.fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue("Expected a compact menu, got $bounds",
            bounds.height <= 304f * ui.density.density && bounds.width < 280f * ui.density.density)
        capture(if (renderer === Md3eKit) "sound-menu-md3e" else "sound-menu-miuix", node = menu)
        ui.onAllNodesWithText("冥想").onLast().performClick()
        ui.runOnIdle {
            assertEquals("25", calls.single { it.first == "whiteNoiseSelect" }.second.getString("trackId"))
            assertEquals(0, calls.count { it.first == "whiteNoisePlay" || it.first == "whiteNoiseDownload" })
        }
    }

    @Test fun whiteNoiseDeletesOnlyImportedSoundsAfterLongPressAndConfirmation() {
        val calls = mutableListOf<Pair<String, org.json.JSONObject>>()
        val noise = sampleWhiteNoise()
        noise.getJSONArray("tracks").put(json("id" to "custom_1", "name" to "林间小雨",
            "custom" to true, "downloaded" to true, "sizeBytes" to 3000000L))
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame().put("whiteNoise", noise))
        ui.setContent { OPodsApp(vm, { method, args, done -> calls += method to args; done(true) }, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("白噪音").performScrollTo().performClick()
        ui.onNodeWithText("林间小雨").performScrollTo().performTouchInput { longClick() }
        ui.onNodeWithText("删除本地白噪音？").assertExists()
        ui.runOnIdle { assertEquals(0, calls.count { it.first == "whiteNoiseDelete" || it.first == "whiteNoisePlay" }) }
        ui.onNodeWithText("删除").performClick()
        ui.runOnIdle { assertEquals("custom_1", calls.single { it.first == "whiteNoiseDelete" }.second.getString("trackId")) }
    }

    private fun openVoiceCommands(
        renderer: PodsKit, frame: org.json.JSONObject, enabled: Boolean, ids: List<Int>, scale: Double = 1.0,
    ) {
        vm.environment(json(ONBOARDING_COMPLETE to true, "textScale" to scale,
            "theme" to if (renderer === Md3eKit) "dark" else "light"))
        val device = frame.obj("device")
        if (ids.isEmpty()) device.remove("voiceCommandItems") else device.put("voiceCommandItems", org.json.JSONArray(ids))
        device.obj("controls").put("voiceCommand", json("value" to if (enabled) 1 else 0, "options" to listOf(0, 1)))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, renderer) }
        ui.onNodeWithContentDescription(Page.Control.title).performClick()
        ui.onRoot().performTouchInput { swipeUp() }
        ui.onNodeWithText(tr("语音口令说明", "Voice command guide")).assertDoesNotExist()
        val link = ui.onNodeWithText(Page.VoiceCommands.title).performScrollTo()
        if (NativeLanguage.english) {
            // At 150% text size a scroll-to can leave the item underneath the floating dock.
            link.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        } else link.performClick()
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText(tr("启用语音指令", "Enable voice commands")).assertIsDisplayed()
        ui.runOnIdle { assertEquals(0, writes.size) }
    }

    @Test fun voiceCommandsUseOneEarbudSwitchOnClip2() {
        openVoiceCommands(MiuixKit, demoFrame(clip = true), false, listOf(1, 2, 3, 4, 5, 6, 9, 10))
        ui.onNodeWithText("“播放音乐”").assertExists()
        ui.onNodeWithText("“挂断电话”").assertExists()
        ui.onNodeWithText("来电时拒接电话").assertExists()
        ui.onNodeWithText("“降噪模式”").assertDoesNotExist()
        capture("voice-clip")
        ui.onNodeWithText("启用语音指令").performClick()
        ui.runOnIdle { assertEquals(listOf("voiceCommand" to 1), writes) }
        ui.onNodeWithContentDescription("返回").performClick()
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("启用语音指令").assertDoesNotExist()
        ui.onNodeWithText("快捷语音指令").performScrollTo().assertIsDisplayed()
    }

    @Test fun voiceCommandsEnabledInDarkMode() {
        openVoiceCommands(Md3eKit, demoFrame(), true, (1..13).toList() + listOf(1, 99))
        ui.onAllNodesWithText("“播放音乐”").assertCountEquals(1)
        ui.onNodeWithText("“降噪模式”").assertExists()
        capture("voice-dark")
        ui.onNodeWithText("“降噪关闭” / “关闭模式”").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("来电时拒接电话").performScrollTo().assertIsDisplayed()
        capture("voice-dark-phrases")
        ui.onRoot().performTouchInput { swipeDown(startY = height * .25f, endY = height * .92f) }
        ui.onNodeWithText("启用语音指令").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(listOf("voiceCommand" to 0), writes) }
    }

    @Config(qualifiers = "w320dp-h560dp-xhdpi")
    @Test fun voiceCommandsKeepChinesePhrasesInLargeEnglishLayout() {
        NativeLanguage.resolve("en", "en")
        try {
            openVoiceCommands(Md3eKit, demoFrame(), true, (1..13).toList(), scale = 1.5)
            capture("voice-narrow")
            ui.onNodeWithText("“播放音乐”").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("“降噪关闭” / “关闭模式”").performScrollTo().assertIsDisplayed()
            capture("voice-narrow-phrases")
            ui.onNodeWithText("Decline an incoming call").performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("Enable voice commands").performScrollTo().assertIsEnabled()
        } finally {
            NativeLanguage.resolve("zh", "zh")
        }
    }

    @Test fun voiceCommandsRequireConfirmationBeforeDisablingConversation() {
        val frame = demoFrame()
        frame.obj("device").put("voiceConversationMutex", true).obj("controls")
            .put("conversation", json("value" to 1, "options" to listOf(0, 1)))
        openVoiceCommands(Md3eKit, frame, false, emptyList())
        ui.onNodeWithText("“播放音乐”").assertDoesNotExist()
        ui.onNodeWithText("启用语音指令").performClick()
        ui.onNodeWithText("将同时关闭 对话感知").assertExists()
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle { assertEquals(0, writes.size) }
        ui.onNodeWithText("启用语音指令").performClick()
        ui.onNodeWithText("确认").performClick()
        ui.runOnIdle { assertEquals(listOf("conversation" to 0, "voiceCommand" to 1), writes) }
    }

    private fun zenFrame(
        value: Int?, worn: Boolean = true, scene: Int = -1, name: String = "", valid: Boolean = true,
    ) = demoFrame().put("whiteNoise", sampleWhiteNoise()).apply {
        val device = obj("device")
        device.put("parts", org.json.JSONArray(listOf(json("wear" to 7), json("wear" to if (worn) 7 else 1))))
        device.put("zenFile", json("id" to scene, "name" to name, "valid" to valid))
        if (value != null) device.obj("controls").put("offlineZen", json("value" to value, "options" to listOf(0, 1)))
    }

    @Test fun offlineZenUsesTheEarbudSwitchWithoutStartingPhoneAudio() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(zenFrame(0, worn = false))
        val requests = mutableListOf<String>()
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                requests += method
                dispatch(method, args, done)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("耳机专注").assertDoesNotExist()
        ui.onNodeWithText("白噪音").performScrollTo().performClick()
        ui.onNodeWithText("清晨阳光").assertExists()
        ui.onNodeWithText("长捏耳机柄 3 秒播放", substring = true).assertExists()
        ui.onNodeWithText("手机播放").assertExists()
        ui.onNodeWithText("耳机专注").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(0, writes.size)
            vm.accept(zenFrame(0))
        }
        ui.onNodeWithText("耳机专注").performClick()
        ui.runOnIdle {
            assertEquals(listOf("offlineZen" to 1), writes)
            vm.accept(zenFrame(1, worn = false))
            org.junit.Assert.assertTrue(vm.state.value.accepts("offlineZen", 0))
        }
        ui.onNodeWithContentDescription("播放").performScrollTo().performClick()
        ui.onNodeWithText("冥想").performScrollTo().performClick()
        ui.onNodeWithText("请先关闭耳机专注").assertExists()
        ui.mainClock.advanceTimeBy(2600)
        ui.onNodeWithText("耳机专注").performScrollTo().assertIsEnabled()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.runOnIdle {
            assertEquals(listOf("offlineZen" to 1, "offlineZen" to 0), writes)
            org.junit.Assert.assertFalse("whiteNoisePlay" in requests || "whiteNoiseDownload" in requests)
        }
    }

    @Config(qualifiers = "w320dp-h680dp-xhdpi")
    @Test fun offlineZenShowsOnlyTheValidStoredSceneAndNeverChangesPhoneSelection() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "liquidGlass" to "off"))
        // The earbuds can report their scene while the old phone catalog is still attached.
        vm.accept(zenFrame(null, scene = 23, name = "风吹竹林").put("whiteNoise", sampleWhiteNoise("BB")))
        ui.setContent { OPodsApp(vm, dispatch, Md3eKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("白噪音").performScrollTo().performClick()
        ui.onNodeWithText("风吹竹林").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("正在读取…").assertExists()
        ui.onNodeWithText("夜间露营").assertDoesNotExist()
        ui.runOnIdle { vm.accept(zenFrame(0, scene = 23, name = "camp.bin")) }
        ui.onNodeWithText("camp.bin").assertDoesNotExist()
        ui.onAllNodesWithText("夜间露营").assertCountEquals(2)
        capture("white-offline")
        ui.runOnIdle { vm.accept(zenFrame(0, scene = 23, name = "camp.bin", valid = false)) }
        ui.onNodeWithText("文件不完整").assertExists()
        ui.onAllNodesWithText("夜间露营").assertCountEquals(1)
        ui.runOnIdle { assertEquals(0, writes.size) }
    }

    @Test fun offlineZenDashboardTracksEarbudPushesAndStopsOnlyTheSameDevice() {
        val phone = sampleWhiteNoise("AA")
        val calls = mutableListOf<String>()
        fun show(active: Int, address: String = "AA") {
            vm.accept(zenFrame(active, scene = 23).put("phase", "connected").put("address", address)
                .put("whiteNoise", phone))
        }
        show(0)
        val state = mutableStateOf(vm.state.value)
        val record: Dispatch = { method, _, done -> calls += method; done(true) }
        ui.setContent {
            MiuixKit.Theme(liquidAppearance.copy(glass = GlassMode.Off)) {
                Screen(state.value, vm, record, {}, {}, {}).DashboardWhiteNoise(Modifier, editPreview = false)
            }
        }
        ui.onNodeWithContentDescription("播放白噪音").assertExists()
        ui.runOnIdle { show(1); state.value = vm.state.value }
        ui.onNodeWithText("耳机播放中").assertExists()
        ui.onNodeWithText("夜间露营").assertExists()
        ui.onNodeWithContentDescription("停止耳机专注").performClick()
        // A card left on screen from the previous connection must not stop a new device.
        ui.runOnIdle { show(1, "BB") }
        ui.onNodeWithContentDescription("停止耳机专注").performClick()
        ui.runOnIdle {
            assertEquals(listOf("offlineZen" to 0), writes)
            assertEquals(emptyList<String>(), calls)
        }
    }

    @Test fun whiteNoiseShowsDefaultPickerWhenFocusGestureSupported() {
        val calls = mutableListOf<Pair<String, org.json.JSONObject>>()
        val frame = demoFrame()
        val controls = frame.getJSONObject("device").getJSONObject("controls")
        controls.put("gesture.1.1.3", json("value" to 18, "options" to listOf(0, 5, 6, 18)))
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(frame)
        val snap = sampleWhiteNoise(selected = "25", active = "24", playing = true, timer = 30)
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                calls += method to args
                if (method == "whiteNoiseState") {
                    vm.accept(json("id" to frame.optLong("id"), "whiteNoise" to snap))
                    done(snap)
                } else done(true)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("白噪音").performScrollTo().performClick()
        ui.onNodeWithText("专注中").assertExists()
        ui.onNodeWithText("默认").assertExists()
        capture("white-focus-top")
        ui.onNodeWithText("白噪音手势").performScrollTo().assertExists()
        ui.onNodeWithText("默认白噪音").performScrollTo().assertExists()
        val picker = ui.onNodeWithText("默认白噪音").fetchSemanticsNode().boundsInRoot
        org.junit.Assert.assertTrue(picker.top < ui.onNodeWithText("冰岛").fetchSemanticsNode().boundsInRoot.top)
        capture("white-focus")
        ui.onNodeWithText("冰岛").performScrollTo().performClick()
        ui.runOnIdle {
            val play = calls.last { it.first == "whiteNoisePlay" }.second
            assertEquals("22", play.getString("trackId"))
            assertEquals(false, play.getBoolean("selectDefault"))
        }
        ui.onNodeWithText("配置耳机手势").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(480)
        ui.onNodeWithText("默认白噪音").assertDoesNotExist()
        ui.onNodeWithText("已绑定：左耳 · 三击").assertDoesNotExist()
        ui.onNodeWithText("管理白噪音与手势联动").assertDoesNotExist()
        ui.onNodeWithText("白噪音").assertDoesNotExist()
        ui.onAllNodesWithText("三击").onFirst().performScrollTo().assertIsDisplayed()
        capture("gestures-focus")
    }

    @Test fun themeColorsFollowTheActiveSourceAndKeepCustomSwatchesEditable() {
        var env = json(ONBOARDING_COMPLETE to true, "dynamic" to true, "accent" to 0xFFAA5588.toInt(),
            "customColors" to listOf(0xFF235789L))
        val changes = mutableListOf<org.json.JSONObject>()
        val edit: Dispatch = { method, args, done ->
            if (method == "theme") {
                changes += args
                env = env.merged(args)
                if (args.has("seed")) env.put("seedColor", args.getLong("seed"))
                if (args.has("style")) env.put("colorStyle", args.getString("style"))
                vm.environment(env)
            }
            done(true)
        }
        vm.environment(env)
        ui.setContent { OPodsApp(vm, edit, MiuixKit) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("主题与外观").performScrollTo().performClick()
        ui.onNodeWithText("晴空蓝").performScrollTo().assertIsNotSelected()
        ui.onNodeWithText("翠青").performScrollTo().performClick()
        ui.onNodeWithText("翠青").assertIsSelected().performClick()
        ui.runOnIdle {
            assertEquals(false, changes.single().getBoolean("dynamic"))
            assertEquals(0xFF006D61L, changes.single().getLong("seed"))
        }
        ui.onNodeWithText("轻柔").performScrollTo().performClick()
        ui.onNodeWithText("轻柔").assertIsSelected()
        ui.onNodeWithText("鲜明").assertIsNotSelected()
        ui.onNodeWithText("#235789").performScrollTo().performClick()
        ui.onNodeWithText("#235789").assertIsSelected().performTouchInput { longClick() }
        ui.onNodeWithText("删除主题色").performClick()
        ui.onNodeWithText("#235789").assertDoesNotExist()
        ui.onNodeWithText("晴空蓝").assertIsSelected()
        ui.onNodeWithText("轻柔").assertIsSelected()
        ui.runOnIdle { assertEquals(0, changes.last().getJSONArray("customColors").length()) }
    }

    @Test fun layoutSampleTabsStayLocalAndReflectAppearanceChanges() {
        var env = json(ONBOARDING_COMPLETE to true, "theme" to "dark", "textScale" to 1.15,
            "seedColor" to 0xFF006D61L)
        val changes = mutableListOf<org.json.JSONObject>()
        val edit: Dispatch = { method, args, done ->
            if (method == "theme") {
                changes += args
                env = env.merged(args)
                vm.environment(env)
            }
            done(true)
        }
        vm.environment(env)
        ui.setContent { OPodsApp(vm, edit, MiuixKit) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("主题与外观").performScrollTo().performClick()
        capture("theme-dark")
        ui.onNodeWithText("恢复默认主题").performScrollTo()
        ui.onNodeWithContentDescription("预览仪表盘").assertIsSelected()
        val sample = ui.onNodeWithContentDescription("预览控制").performScrollTo()
        sample.performClick()
        sample.assertIsSelected()
        ui.onNodeWithText("手势控制").assertIsDisplayed()
        ui.onNodeWithText("Aa  115%").assertIsDisplayed()
        capture("theme-layout")
        ui.runOnIdle { assertEquals(0, changes.size) }
        ui.onNodeWithText("悬浮底栏").performScrollTo().performClick()
        ui.onNodeWithText("列表图标底色").performScrollTo().performClick()
        sample.assertIsSelected()
        ui.runOnIdle {
            assertEquals(2, changes.size)
            assertEquals(false, changes[0].getBoolean("floatingBar"))
            assertEquals(false, changes[1].getBoolean("filledIcons"))
        }
        capture("theme-docked")
        ui.onNodeWithText("恢复默认主题").performScrollTo().performClick()
        ui.runOnIdle {
            val reset = changes.last()
            assertEquals(true, reset.getBoolean("floatingBar"))
            assertEquals(true, reset.getBoolean("filledIcons"))
            assertEquals(1.0, reset.getDouble("textScale"), 0.0)
        }
    }

    @Test fun settingsHidesLiveEnabledSummaryAndCustomColorOpensMiuixDialog() {
        vm.environment(json(
            ONBOARDING_COMPLETE to true,
            "liveSupported" to true,
            "live" to true,
            "promotable" to true,
        ))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("实时通知").performScrollTo().assertExists()
        ui.onNodeWithText("已开启").assertDoesNotExist()
        capture("settings-clean")
        ui.onNodeWithText("主题与外观").performScrollTo().performClick()
        ui.onNodeWithText("自定义").performScrollTo().performClick()
        ui.onNodeWithText("自定义主题色").assertExists()
        capture("color-picker-dialog")
        ui.onNode(hasSetTextAction()).performTextReplacement("12")
        ui.onNodeWithText("应用").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("#00A2FA")
        ui.onNodeWithText("应用").assertIsEnabled()
        ui.onNodeWithText("取消").performClick()
    }

    @Config(qualifiers = "w320dp-h620dp-xhdpi")
    @Test fun styleCardsFitLargeTextAndKeepTheWholePreviewClickable() {
        val changes = mutableListOf<String>()
        vm.environment(json(ONBOARDING_COMPLETE to true, "uiStyle" to "prism",
            "theme" to "dark", "textScale" to 1.35))
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "theme") changes += args.getString("uiStyle")
                done(true)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("主题与外观").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(600)
        ui.onNodeWithText("Prism").assertDoesNotExist()
        val material = ui.onNodeWithText("M3E").assertIsDisplayed().assertIsNotSelected()
        val miuix = ui.onNodeWithText("Miuix").assertIsDisplayed().assertIsSelected()
        org.junit.Assert.assertTrue(material.fetchSemanticsNode().boundsInRoot.right <
            miuix.fetchSemanticsNode().boundsInRoot.left)
        capture("style-cards-compact")
        miuix.performClick()
        material.performTouchInput { click(center) }
        ui.runOnIdle { assertEquals(listOf("md3e"), changes) }
    }

    @Test fun md3eThemeSwitchesLiveHidesGlassAndRendersPages() {
        var env = json(ONBOARDING_COMPLETE to true, "uiStyle" to "miuix", "liquidGlass" to "ultra")
        vm.environment(env)
        vm.accept(demoFrame())
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "theme") {
                    if (args.has("uiStyle")) env = env.merged(json("uiStyle" to args.getString("uiStyle")))
                    if (args.has("textScale")) env = env.merged(json("textScale" to args.getDouble("textScale")))
                    vm.environment(env)
                }
                done(true)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("主题与外观").performScrollTo().performClick()
        ui.onNodeWithText("界面风格").assertExists()
        ui.onNodeWithText("Miuix").assertIsSelected()
        ui.onNodeWithText("Prism").assertDoesNotExist()
        ui.onNodeWithText("M3E").assertIsNotSelected()
        capture("style-cards-miuix")
        capture("style-cards", node = ui.onNodeWithText("M3E").onParent())
        ui.onNodeWithText("晴空蓝").performScrollTo().assertIsSelected()
        ui.onNodeWithText("系统字体").assertDoesNotExist()
        ui.onNodeWithText("自定义字号").assertDoesNotExist()
        capture("theme-miuix-top")
        ui.onNodeWithText("液态玻璃").performScrollTo().assertExists()
        ui.onNodeWithText("字体缩放").performScrollTo().assertExists()
        capture("theme-miuix")

        ui.onRoot().performTouchInput { swipeDown(startY = height * .25f, endY = height * .92f) }
        ui.onRoot().performTouchInput { swipeDown(startY = height * .25f, endY = height * .92f) }
        ui.onNodeWithText("M3E").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(300)
        ui.onNodeWithText("M3E").assertIsSelected()
        ui.onNodeWithText("液态玻璃").assertDoesNotExist()
        capture("theme-md3e")

        ui.onNodeWithText("Prism").assertDoesNotExist()
        ui.onNodeWithText("Miuix").performClick()
        ui.mainClock.advanceTimeBy(300)
        ui.onNodeWithText("Miuix").assertIsSelected()
        ui.onNodeWithText("液态玻璃").assertExists()
        ui.onNodeWithText("M3E").performClick()
        ui.mainClock.advanceTimeBy(300)

        ui.onNodeWithContentDescription("返回").performClick()
        ui.mainClock.advanceTimeBy(450)
        ui.onNodeWithContentDescription("仪表盘").performClick()
        ui.mainClock.advanceTimeBy(450)
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
        capture("md3e-dashboard")

        ui.onNodeWithContentDescription("控制").performClick()
        ui.mainClock.advanceTimeBy(450)
        ui.onNodeWithContentDescription("切换耳机").assertDoesNotExist()
        ui.onNodeWithText("设备与健康").assertIsDisplayed()
        ui.onNodeWithText("耳机控制").assertDoesNotExist()
        ui.onNodeWithText("大师调音").performScrollTo().assertExists()
        capture("md3e-control")
    }

    @Test fun liquidHeaderRejectsCancelledAndMultiTouchClicks() {
        var clicks = 0
        ui.setContent {
            MiuixKit.Theme(liquidAppearance) {
                val backdrop = top.yukonga.miuix.kmp.blur.rememberLayerBackdrop(backgroundColor = colors.surface)
                HeaderIcon(R.drawable.ic_dash_refresh, "Refresh", backdrop) { clicks++ }
            }
        }
        val button = ui.onNodeWithContentDescription("Refresh")
        button.performTouchInput { down(center); cancel() }
        ui.runOnIdle { assertEquals(0, clicks) }
        button.performTouchInput { down(center); down(1, centerRight); up(1); up() }
        ui.runOnIdle { assertEquals(0, clicks) }
        button.performTouchInput { click() }
        ui.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun productBitmapCacheSamplesLargeArtworkAndKeepsItsAspectRatio() {
        val file = java.io.File.createTempFile("opods-art", ".png")
        try {
            val source = android.graphics.Bitmap.createBitmap(2048, 1024, android.graphics.Bitmap.Config.ARGB_8888)
            file.outputStream().use { source.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            source.recycle()
            val image = kotlinx.coroutines.runBlocking { requireNotNull(ProductBitmapCache.load(file.path)) }
            assertEquals(1024, image.width)
            assertEquals(512, image.height)
            org.junit.Assert.assertSame(image, ProductBitmapCache.peek(file.path))
            ProductBitmapCache.clear()
            org.junit.Assert.assertNull(ProductBitmapCache.peek(file.path))
            assertEquals(false, image.isRecycled)
        } finally {
            file.delete()
        }
    }

    @Test @Config(qualifiers = "w332dp-h704dp-xhdpi")
    fun dashboardForecastOpensTheSameLiveEstimateWithoutMovingTheCase() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA",
            "savedDevices" to listOf(json("address" to "AA")),
            "dashboards" to json("AA" to listOf("white"))))
        fun connected(clip: Boolean) = demoFrame(clip).put("phase", "connected").put("address", "AA").also {
            val device = it.getJSONObject("device")
            if (!clip) device.obj("controls").obj("anc").put("value", 5)
            device.put("parts", org.json.JSONArray(
                """[{"percent":60,"wear":3},{"percent":50,"wear":3},{"percent":90}]"""))
        }
        vm.accept(connected(false))
        val history: Dispatch = { method, _, done ->
            done(if (method.endsWith("History")) HealthHistory() else true)
        }
        ui.setContent { OPodsApp(vm, history, MiuixKit) }
        fun caseTop() = ui.onNodeWithText("充电盒", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val top = caseTop()
        ui.onNodeWithText("预计还能听", substring = true).assertDoesNotExist()
        val now = android.os.SystemClock.elapsedRealtime()
        val estimate = json("active" to listOf(true, true), "steps" to listOf(10, 10),
            "fullMinutes" to json("anc" to listOf(375, 390), "normal" to listOf(450, 480)),
            "diagnostics" to json("sampledAt" to now, "lastRead" to listOf(now, now),
                "levels" to listOf(60, 50), "mode" to "idle", "target" to "anc"))
        ui.runOnIdle { vm.accept(json("id" to 13L, "endurance" to estimate)) }
        ui.mainClock.advanceTimeBy(450)
        assertEquals(top, caseTop(), 1f)
        val line = ui.onNodeWithText("预计还能听", substring = true, useUnmergedTree = true)
        org.junit.Assert.assertTrue(line.fetchSemanticsNode().boundsInRoot.bottom <= top + 1f)
        ui.onNodeWithText("3 小时 15 分").assertHasClickAction().performClick()
        ui.onNodeWithText("续航预测").assertIsDisplayed()
        ui.onAllNodesWithText("3 小时 15 分").onFirst().assertIsDisplayed()
        ui.onNodeWithText("关闭降噪预计可多听 45 分钟").assertExists()
        ui.onNodeWithText("降噪或通透").assertExists()
        capture("playback-forecast")

        ui.runOnIdle { vm.accept(connected(true).put("endurance", estimate)) }
        ui.onNodeWithText("续航预测").assertExists()
        ui.onNodeWithText("满电听音时长").assertExists()
        ui.onNodeWithText("播放模式").assertDoesNotExist()
        ui.onNodeWithText("关闭降噪预计可多听", substring = true).assertDoesNotExist()
    }

    @Test fun fullBatteryLifeLight() = checkFullBatteryLife(MiuixKit)

    @Test @Config(qualifiers = "w332dp-h704dp-xhdpi")
    fun fullBatteryLifeDark() = checkFullBatteryLife(Md3eKit)

    private fun checkFullBatteryLife(renderer: PodsKit) {
        val dark = renderer === Md3eKit
        vm.environment(json(ONBOARDING_COMPLETE to true, "theme" to if (dark) "dark" else "light",
            "selectedDevice" to "AA", "savedDevices" to listOf(json("address" to "AA"))))
        val frame = demoFrame().put("phase", "connected").put("address", "AA")
        frame.getJSONObject("device").getJSONObject("controls").getJSONObject("anc").put("value", 5)
        val estimate = json("active" to listOf(false, false), "minutes" to listOf(48, 42),
            "fullMinutes" to json("anc" to listOf(345, 315), "normal" to listOf(420, 405)))
        vm.accept(frame.put("endurance", estimate))
        val start = System.currentTimeMillis() - 210 * 60_000L
        // Playback history from before ANC was enabled, also valid on the Clip2.
        val samples = (0..210 step 5).map { minute ->
            json("session" to 13, "time" to start + minute * 60_000L, "elapsed" to minute * 60_000L,
                "mode" to "normal", "active" to listOf(true, true),
                "levels" to listOf(100 - minute / 42 * 10, 100 - minute / 40 * 10, null),
                "fresh" to listOf(true, true, false))
        }
        val history: Dispatch = { method, _, done ->
            done(if (method == "powerHistory") HealthHistory(power = samples) else true)
        }
        ui.setContent { OPodsApp(vm, history, renderer) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("双耳满电约 5 小时 15 分").performScrollTo().performClick()
        ui.onNodeWithText("满电听音时长").assertIsDisplayed()
        ui.onNodeWithText("降噪或通透").assertIsDisplayed()
        ui.onNodeWithText("当前").assertIsDisplayed()
        ui.onNodeWithText("降噪关闭").assertIsDisplayed()
        ui.onNodeWithText("约 6 小时 45 分").assertIsDisplayed()
        ui.onNodeWithText("约 5 小时 15 分").assertIsDisplayed()
        ui.onNodeWithText("左耳 5 小时 45 分").assertIsDisplayed()
        ui.onNodeWithText("右耳 5 小时 15 分").assertIsDisplayed()
        capture(if (dark) "full-dark" else "full-light")
        ui.runOnIdle { vm.accept(json("id" to 13L, "endurance" to json(
            "fullMinutes" to json("anc" to listOf(345, null))))) }
        ui.onNodeWithText("左耳 约 5 小时 45 分").assertIsDisplayed()
        ui.onNodeWithText("记录中").assertIsDisplayed()
        ui.runOnIdle {
            val clip = demoFrame(clip = true).put("phase", "connected").put("address", "AA")
            vm.accept(clip.put("endurance", estimate))
        }
        ui.onNodeWithText("降噪或通透").assertDoesNotExist()
        ui.onNodeWithText("降噪关闭").assertDoesNotExist()
        ui.onNodeWithText("当前").assertDoesNotExist()
        ui.onNodeWithText("约 6 小时 45 分").assertIsDisplayed()
        ui.onNodeWithText("约 5 小时 15 分").assertDoesNotExist()
        capture(if (dark) "full-clip-dark" else "full-clip-light")
    }

    @Test fun promptToneLibraryLight() = checkToneLibrary(MiuixKit, false)

    @Test @Config(qualifiers = "w332dp-h704dp-xhdpi")
    fun promptToneLibraryDark() = checkToneLibrary(Md3eKit, true)

    private fun checkToneLibrary(renderer: PodsKit, dark: Boolean) {
        val frame = demoFrame().put("phase", "connected").put("address", "AA")
        val device = frame.getJSONObject("device").put("color", 3).put("promptVolumePercent", true)
        device.getJSONObject("controls").put("toneTheme", json("value" to 1, "options" to emptyList<Int>()))
        vm.accept(frame)
        val current = mutableStateOf(vm.state.value)
        val asset = OfficialTones.Asset("https://iot-earbuds-cn.heytapimage.com/earbuds/12.bin", 123, "a".repeat(64))
        val themes = listOf("送你的诗", "我眼中的小海豚", "喵言喵语提示音", "布韵晴-粤语女声", "布漫妮-元气女神", "布兜兜-妙趣童声")
        val tag = if (dark) "dark" else "light"
        val requests = mutableListOf<String>()
        ui.setContent {
            renderer.Theme(Appearance(dark, Color(DEFAULT_SEED_COLOR), "vivid", false)) {
                val screen = Screen(current.value, vm, dispatch, {}, {}, {})
                renderer.rememberPageBarState().Provide {
                    renderer.PageFrame(Page.Tones.title, HeaderStyle.Compact, {}, {}) { padding, modifier ->
                        Column(Modifier.fillMaxSize().background(colors.surface).then(modifier).verticalScroll(rememberScrollState()).padding(padding)
                            .padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            screen.PromptTonesPage { product, color, language ->
                                requests.add("$product/$color/$language")
                                themes.mapIndexed { index, title ->
                                    OfficialTones.Tone(product, color, language, index + 2, title, asset, asset)
                                }
                            }
                        }
                    }
                }
            }
        }
        ui.waitUntil(5_000) { ui.onAllNodesWithText(themes.first()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("40%").assertIsDisplayed()
        ui.onNodeWithText("默认").assertIsSelected()
        ui.onNodeWithContentDescription("试听 送你的诗").assertIsDisplayed()
        ui.onNodeWithText("应用到耳机").assertDoesNotExist()
        capture("tones-$tag")
        ui.onNodeWithText(themes[1]).performClick().assertIsSelected()
        ui.onNodeWithText("应用到耳机").assertIsEnabled()
        capture("tones-picked-$tag")
        ui.runOnIdle {
            assertEquals(listOf("067410/3/zh-CN"), requests)
            assertEquals(emptyList<Pair<String, Int>>(), writes)
            val pending = org.json.JSONObject(frame.toString())
            pending.getJSONObject("device").put("pendingOps", org.json.JSONArray().put(json("key" to "prompt", "value" to 5)))
            current.value = PodsState(frame = pending)
        }
        ui.onNodeWithText("应用到耳机").assertIsNotEnabled()
        ui.runOnIdle {
            val writing = org.json.JSONObject(frame.toString())
            writing.getJSONObject("device").put("toneInstall", json("id" to 3, "status" to "writing", "percent" to 42))
            vm.accept(writing)
            current.value = vm.state.value
        }
        ui.onNodeWithText("正在传输 · 42%").assertIsDisplayed()
        ui.onNodeWithText("提示音音量").assertDoesNotExist()
        ui.onNodeWithText("应用到耳机").assertDoesNotExist()
        ui.onNodeWithContentDescription("试听 送你的诗").assertIsNotEnabled()
        capture("tones-transfer-$tag")
        ui.runOnIdle {
            vm.accept(json("phase" to "idle", "id" to 0L))
            current.value = vm.state.value
        }
        ui.onNodeWithText(themes[1]).assertDoesNotExist()
        ui.onNodeWithText("耳机已断开").assertIsDisplayed()
    }

    @Test fun promptToneNameAndVolumeOnlyAppearInsideThePage() {
        val frame = demoFrame()
        frame.obj("device").put("toneName", "小海豚").put("promptVolumePercent", true)
            .obj("controls").put("toneTheme", json("value" to 16, "options" to listOf(1)))
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("多设备连接").performScrollTo()
        val entry = ui.onNodeWithText("耳机提示音").performScrollTo()
        ui.onNodeWithText("小海豚", substring = true).assertDoesNotExist()
        ui.onNodeWithText("音量 40%", substring = true).assertDoesNotExist()
        capture("tones-entry")
        entry.performClick()
        ui.onNodeWithText("40%").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("小海豚").performScrollTo().assertIsSelected()
        ui.runOnIdle { assertEquals(0, writes.size) }
    }

    @Test fun promptToneOnlyEarbudsCanRestoreTheirOwnTheme() {
        val frame = demoFrame()
        frame.getJSONObject("device").apply {
            put("toneName", "小海豚")
            getJSONObject("controls").apply {
                remove("prompt")
                put("toneTheme", json("value" to 16, "options" to listOf(1)))
            }
        }
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, Md3eKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("多设备连接").performScrollTo()
        ui.onNodeWithText("小海豚").assertDoesNotExist()
        ui.onNodeWithText("耳机提示音").performScrollTo().performClick()
        ui.onNodeWithText("提示音音量").assertDoesNotExist()
        ui.onNodeWithText("默认").performScrollTo().performClick()
        ui.onNodeWithText("恢复默认").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("toneTheme" to 1), writes) }
    }

    @Test fun peersPageCompactControls() = checkPeerControls(MiuixKit, false)

    @Test @Config(qualifiers = "w332dp-h704dp-xhdpi")
    fun peersPageLargeText() = checkPeerControls(Md3eKit, true)

    private fun checkPeerControls(renderer: PodsKit, dark: Boolean) {
        val frame = demoFrame(clip = true)
        frame.getJSONObject("device").apply {
            put("peers", org.json.JSONArray().put(json("local" to true, "connected" to true, "name" to "Magic V5"))
                .put(json("name" to "Laptop", "deviceType" to 2, "connected" to true, "playing" to true))
                .put(json("name" to "Tablet", "deviceType" to 1, "connected" to false)))
            getJSONObject("controls").apply {
                put("peer.1", json("value" to 1, "options" to listOf(0, 1)))
                put("peer.2", json("value" to 0, "options" to listOf(0, 1)))
                put("forget.2", json("value" to 0, "options" to listOf(1)))
                put("priority", json("value" to -1, "options" to listOf(-1, 0, 1, 2)))
            }
        }
        vm.environment(json(ONBOARDING_COMPLETE to true, "theme" to if (dark) "dark" else "light",
            "textScale" to if (dark) 1.25 else 1.0))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, renderer) }
        ui.onNodeWithText("多设备连接").performScrollTo().performClick()
        ui.onNodeWithContentDescription("断开 Laptop").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        ui.onNodeWithContentDescription("连接 Tablet").assertExists().assertHeightIsAtLeast(48.dp)
        capture(if (dark) "peers-dark" else "peers-light")
        ui.onNodeWithText("编辑").performClick()
        ui.onNodeWithContentDescription("断开 Laptop").assertDoesNotExist()
        ui.onNodeWithContentDescription("移除 Tablet").assertExists()
        ui.onNodeWithText("完成").performClick()
        ui.onNodeWithContentDescription("连接 Tablet").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("peer.2" to 1), writes) }
    }

    @Test fun verticalScrollOnLiquidSliderDoesNotJumpOrCommit() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "liquidGlass" to "ultra"))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithContentDescription("提示音音量").assertDoesNotExist()
        ui.onNodeWithText("多设备连接").performScrollTo()
        ui.onNodeWithText("音量 4", substring = true).assertDoesNotExist()
        ui.onNodeWithText("耳机提示音").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("提示音主题").assertDoesNotExist()
        val slider = ui.onNodeWithContentDescription("提示音音量").performScrollTo()
        capture("tones-volume")
        // Touching the far right of the slider and scrolling vertically must not jump to 10 or commit.
        slider.performTouchInput {
            down(centerRight)
            moveBy(androidx.compose.ui.geometry.Offset(0f, -80f))
        }
        ui.onNodeWithText("10").assertDoesNotExist()
        slider.performTouchInput { up() }
        ui.runOnIdle { assertEquals(emptyList<Pair<String, Int>>(), writes) }
        slider.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(9f) }
        ui.runOnIdle { assertEquals(listOf("prompt" to 10), writes) }
    }

    @Test fun unlockPageShowsSemanticMiuixBadges() {
        val frame = demoFrame()
        frame.getJSONObject("device").put("firmwareChecked", true).put(
            "discovery",
            json(
                "running" to false,
                "scannedAt" to 1234L,
                "enabled" to listOf<String>(),
                "items" to org.json.JSONArray(listOf(
                    json("key" to "voice", "status" to "ok"),
                    json("key" to "virtualBass", "status" to "timeout"),
                    json("key" to "hiddenGestures", "status" to "experimental"),
                    json("key" to "hearingAid", "status" to "unsupported"),
                    json("key" to "adaptiveEar", "status" to "unknown"),
                    json("key" to "sleep", "status" to "condition"),
                )),
            ),
        )
        vm.environment(json(ONBOARDING_COMPLETE to true, FEATURE_UNLOCK_ACCEPTED to true))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("Enco X3").performClick()
        ui.onNodeWithText("功能解锁").performScrollTo().performClick()
        ui.onNodeWithText("已响应 1").assertExists()
        ui.onNodeWithText("本地实验 1").assertExists()
        ui.onNodeWithText("不支持 1").assertExists()
        ui.onNodeWithText("未知响应 1").assertExists()
        ui.onNodeWithText("需条件 1").assertExists()
        ui.onNodeWithText("未响应 1").assertExists()
        ui.onAllNodesWithText("已响应").onFirst().assertExists()
        ui.onAllNodesWithText("未响应").onFirst().assertExists()
        capture("unlock-badges")
    }

    private fun openAbout() {
        ui.onNodeWithContentDescription("设置").performClick()
        // Scroll past the floating dock even when a single swipe cannot reach the last row.
        ui.onNodeWithText("关于").performScrollTo()
        ui.onRoot().performTouchInput { swipeUp(startY = height * .60f, endY = height * .10f) }
        ui.onNodeWithText("关于").assertIsDisplayed().performClick()
        ui.mainClock.advanceTimeBy(500)
    }

    @Test fun licenseReaderReturnsToList() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        openAbout()
        ui.onNodeWithText("开源许可").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(450)
        ui.onNodeWithText("OPods · GPL-3.0").performClick()
        ui.mainClock.advanceTimeBy(450)
        ui.waitUntil(5_000) {
            ui.onAllNodesWithText("GNU GENERAL PUBLIC LICENSE", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.mainClock.advanceTimeBy(450)
        ui.onNodeWithText("OPods · GPL-3.0").assertHasClickAction().assertIsDisplayed()
    }

    @Test fun privacyPolicyOpensOfflineFromAbout() = checkPrivacyPolicy(MiuixKit, english = false)

    @Config(qualifiers = "w320dp-h560dp-xhdpi")
    @Test fun privacyPolicyInEnglishIsReadableWithLargeText() = checkPrivacyPolicy(Md3eKit, english = true)

    private fun checkPrivacyPolicy(renderer: PodsKit, english: Boolean) {
        val links = mutableListOf<String>()
        if (english) NativeLanguage.resolve("en", "en")
        try {
            vm.environment(json(ONBOARDING_COMPLETE to true, "textScale" to if (english) 1.3 else 1.0,
                "theme" to if (english) "dark" else "light"))
            ui.setContent {
                OPodsApp(vm, { method, args, done ->
                    if (method == "openGitHub") links += args.getString("url")
                    done(true)
                }, renderer)
            }
            ui.onNodeWithContentDescription(Page.Settings.title).performClick()
            ui.onNodeWithText(Page.About.title).performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(500)
            val title = if (english) "Privacy policy" else "隐私政策"
            ui.onNodeWithText(title).performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(500)
            ui.onNodeWithText(if (english) "No account is required" else "无需注册账号", substring = true).assertIsDisplayed()
            capture(if (english) "privacy-en" else "privacy-zh")
            ui.onNodeWithText(if (english) "Local backup files are unencrypted" else "本地备份文件未加密",
                substring = true).performScrollTo().assertIsDisplayed()
            val contact = ui.onNodeWithText(if (english) "Contact the maintainer" else "联系维护者")
            contact.performScrollTo().assertIsDisplayed()
            ui.onNodeWithText(if (english) "GitHub issues are public" else "GitHub 讨论公开可见",
                substring = true).assertIsDisplayed()
            ui.runOnIdle { assertEquals(emptyList<String>(), links) }
            contact.performClick()
            ui.runOnIdle { assertEquals(listOf("https://github.com/pzcn/OPods/issues"), links) }
            ui.onNodeWithContentDescription(if (english) "Back" else "返回").performClick()
            ui.mainClock.advanceTimeBy(500)
            ui.onNodeWithText(title).assertIsDisplayed().assertHasClickAction()
        } finally {
            NativeLanguage.resolve("zh", "zh")
        }
    }

    @Test fun aboutPageRendersMiuixHeroAndCredits() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "appVersion" to "0.11.0-dev"))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        openAbout()
        ui.onNodeWithText("OPods").assertIsDisplayed().assertWidthIsEqualTo(222.dp)
        ui.onNodeWithText("0.11.0-dev").assertIsDisplayed().assertHasClickAction()
        ui.onNodeWithText("GPL-3.0", substring = true).assertDoesNotExist()
        ui.onNodeWithText("OPPO 与一加耳机伴侣").assertDoesNotExist()
        ui.onNodeWithText("项目主页").assertExists()
        ui.onNodeWithText("隐私政策").assertHasClickAction()
        ui.onNodeWithText("HeyMelody for Windows").assertHasClickAction()
        ui.onNodeWithText("swift-lee/heymelody-windows").assertExists()
        ui.onNodeWithText("InstallerX Revived").assertDoesNotExist()
        capture("about-light")
        vm.environment(json(ONBOARDING_COMPLETE to true, "appVersion" to "0.11.0-dev", "theme" to "dark"))
        ui.mainClock.advanceTimeBy(300)
        capture("about-dark")
        ui.onRoot().performTouchInput { swipeUp(startY = height * .82f, endY = height * .10f) }
        ui.mainClock.advanceTimeBy(500)
        capture("about-dark-collapsed")
        val collapsed = ui.onRoot().captureToImage().asAndroidBitmap()
        assertEquals(android.graphics.Color.BLACK, collapsed.getPixel(4, collapsed.height / 2))
        ui.onNodeWithContentDescription("返回").performClick()
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("外观").assertExists()
    }

    @Config(qualifiers = "w320dp-h560dp-xhdpi")
    @Test fun largeEnglishEqCodeDialogKeepsActionsAccessible() {
        NativeLanguage.resolve("en", "en")
        try {
            ui.setContent {
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(2f, 1.5f)
                ) {
                    Md3eKit.Theme(Appearance(true, Color(DEFAULT_SEED_COLOR), "vivid", false)) {
                        EqCodeInput(listOf(62, 250, 1000, 4000, 8000, 16000), true, {}) {}
                    }
                }
            }
            ui.onNode(hasSetTextAction()).assertIsDisplayed().performTextReplacement("03vcqt")
            ui.onNodeWithText("Preview").assertIsDisplayed().assertIsEnabled()
            ui.onNodeWithText("Cancel").assertIsDisplayed()
            captureDialog("eq-code-narrow")
        } finally {
            NativeLanguage.resolve("zh", "zh")
        }
    }

    @Test fun sharedEqIsPreviewedBeforeItCanCreateANewPreset() {
        val sent = mutableListOf<org.json.JSONObject>()
        val model = PodsViewModel { sent += it }
        model.environment(json(ONBOARDING_COMPLETE to true))
        val frame = demoFrame()
        frame.obj("device").put("bands", org.json.JSONArray(listOf(62, 250, 1000, 4000, 8000, 16000)))
        model.accept(frame)
        ui.setContent { OPodsApp(model, dispatch, Md3eKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("操控与佩戴").performScrollTo()
        ui.onNodeWithText("均衡器与音效").performScrollTo().performClick()
        ui.onNodeWithText("从分享码导入").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(400)
        ui.onNode(hasSetTextAction()).performTextReplacement("20681MQ4J")
        ui.onNodeWithText("预览").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextReplacement("03vcqt")
        captureDialog("eq-code")
        ui.onNodeWithText("预览").performClick()
        ui.mainClock.advanceTimeBy(400)
        ui.onNodeWithText("预览导入曲线").assertExists()
        ui.onNodeWithText("03VCQT").assertExists()
        ui.onNodeWithText("复制").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(0, sent.size) }
        ui.onNodeWithText("另存为新预设").performScrollTo().performClick()
        ui.runOnIdle {
            val change = sent.single()
            assertEquals("curve", change.str("key"))
            assertEquals(-1, change.number("value"))
            assertEquals(listOf(-6, -2, -1, 0, 2, 6), change.arr("gains").ints())
        }
    }

    @Test fun masterTuningOpensBubbleAndEqualizerOpensEditorPage() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("大师调音").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(250)
        // Floating dropdown bubble has no dialog "取消" button.
        ui.onNodeWithText("取消").assertDoesNotExist()
        capture("master-tuning-bubble")
        // Select a preset in the dropdown bubble, then navigate to the editor.
        ui.onNodeWithText("丹拿特调").performClick()
        ui.mainClock.advanceTimeBy(450)
        // Bring the equalizer above the floating dock, which overlays the scroll viewport.
        ui.onNodeWithText("操控与佩戴").performScrollTo()
        ui.onNodeWithText("均衡器与音效").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(400)
        ui.onNodeWithText("新建自定义曲线").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(300)
        ui.onNodeWithText("新建自定义均衡器").assertExists()
        ui.onNodeWithText("重置").assertExists()
        // Sculpt curve directly by dragging nodes on the interactive EQ canvas
        val canvas = ui.onNodeWithContentDescription("均衡器曲线画布")
        canvas.performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width * 0.08f, height * 0.18f))
            moveTo(androidx.compose.ui.geometry.Offset(width * 0.42f, height * 0.72f))
            moveTo(androidx.compose.ui.geometry.Offset(width * 0.75f, height * 0.25f))
            up()
        }
        ui.mainClock.advanceTimeBy(150)
        ui.onNodeWithText("重置").assertIsEnabled()
        ui.onNode(isDialog()).assertDoesNotExist()
        capture("equalizer-page")
        ui.onNodeWithText("重置").performClick().assertIsNotEnabled()
        ui.onNodeWithText("取消").performClick()
        ui.mainClock.advanceTimeBy(450)
        ui.onNodeWithText("新建自定义曲线").assertIsDisplayed()
        ui.onNodeWithContentDescription("均衡器曲线画布").assertDoesNotExist()
        ui.runOnIdle { org.junit.Assert.assertTrue(writes.none { it.first == "curve" }) }
    }

    @Test fun predictiveBackFromGameCanCancelAndCommitWithoutStoppingFinder() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        val calls = mutableListOf<String>()
        lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
        ui.setContent {
            dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, { method, _, done -> calls += method; done(true) }, MiuixKit)
        }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onRoot().performTouchInput { swipeUp() }
        ui.onNodeWithText("游戏模式").performClick()
        ui.onNodeWithText("低延迟模式").assertIsDisplayed()
        ui.runOnIdle { calls.clear() }
        val event = androidx.activity.BackEventCompat(0f, 300f, .7f, androidx.activity.BackEventCompat.EDGE_RIGHT)
        fun swipe() {
            ui.runOnIdle {
                dispatcher.dispatchOnBackStarted(event)
                dispatcher.dispatchOnBackProgressed(event)
            }
            ui.mainClock.advanceTimeBy(100)
        }
        swipe()
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        ui.onNodeWithText("低延迟模式").assertIsDisplayed()
        ui.runOnIdle {
            org.junit.Assert.assertFalse("refreshWear" in calls)
            org.junit.Assert.assertFalse(writes.any { it.first == "ring" })
        }
        swipe()
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("低延迟模式").assertDoesNotExist()
        ui.onNodeWithText("游戏模式").assertIsDisplayed()
    }

    @Test fun gameModeMergesControlsAndSelectsWhitelistGameSoundType() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        // Merged single "游戏模式" entry on X3 (no scattered "游戏低延迟" / "游戏音效强化" on Control page).
        ui.onNodeWithText("游戏音效强化").assertDoesNotExist()
        ui.onRoot().performTouchInput { swipeUp() }
        ui.onNodeWithText("游戏模式").performClick()
        ui.mainClock.advanceTimeBy(400)
        ui.onNodeWithText("低延迟模式").assertExists()
        ui.onNodeWithText("游戏音效强化").assertExists()
        ui.onNodeWithText("游戏音效类型").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(200)
        capture("game-mode")
        ui.onNodeWithText("射击游戏音效").performClick()
        ui.runOnIdle { assertEquals(listOf("gameSound" to 3), writes) }
    }

    @Config(qualifiers = "w390dp-h580dp-xhdpi")
    @Test fun restoredNavigationKeepsAboutAndPreviousSettingsPositions() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "appVersion" to "0.11.0-dev", "liquidGlass" to "off"))
        vm.accept(demoFrame())
        val restoration = androidx.compose.ui.test.junit4.StateRestorationTester(ui)
        restoration.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        fun top(text: String) = ui.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("关于").performScrollTo()
        ui.onRoot().performTouchInput { swipeUp() }
        val settingsY = top("关于")
        ui.onNodeWithText("关于").performClick()
        ui.onRoot().performTouchInput { swipeUp() }
        val creditsY = top("HeyMelody for Windows")
        restoration.emulateSavedInstanceStateRestore()
        assertEquals("Restored About", creditsY, top("HeyMelody for Windows"), 2f)
        ui.onNodeWithContentDescription("返回").performClick()
        assertEquals("Restored Settings", settingsY, top("关于"), 2f)
    }

    @Test fun predictiveBackPreservesScrolledPreviousPage() = checkScrolledBackPreview(floating = true)

    @Test fun predictiveButtonPreviewHasNoSideAndCancelsInPlace() =
        checkBackMotion(MiuixKit, BackEventCompat.EDGE_NONE)

    @Test fun predictiveMaterialPreviewZoomsRatherThanSliding() =
        checkBackMotion(Md3eKit, BackEventCompat.EDGE_RIGHT)

    @Test @Config(qualifiers = "w840dp-h720dp-xhdpi")
    fun predictiveWidePreviewLimitsTravelAndCommitsOnce() =
        checkBackMotion(MiuixKit, BackEventCompat.EDGE_RIGHT)

    private fun checkBackMotion(renderer: PodsKit, edge: Int) {
        vm.environment(json(ONBOARDING_COMPLETE to true, "appVersion" to "test-version"))
        vm.accept(demoFrame())
        lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
        ui.setContent {
            dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, dispatch, renderer)
        }
        openAbout()
        fun version() = ui.onNodeWithText("test-version").fetchSemanticsNode().boundsInRoot
        val before = version()
        val width = ui.onRoot().fetchSemanticsNode().boundsInRoot.width
        val slide = renderer === MiuixKit && edge == BackEventCompat.EDGE_RIGHT
        fun preview() {
            val x = if (edge == BackEventCompat.EDGE_NONE) Float.NaN else width
            val event = BackEventCompat(x, 400f, if (slide) .92f else .34f, edge)
            ui.runOnIdle {
                dispatcher.dispatchOnBackStarted(event)
                dispatcher.dispatchOnBackProgressed(event)
            }
            ui.mainClock.advanceTimeBy(64)
        }
        preview()
        val mid = version()
        if (slide) {
            val travel = before.center.x - mid.center.x
            org.junit.Assert.assertTrue("Wide window travel $travel / $width", travel in (width * .2f)..(width * .4f))
        } else {
            val scale = mid.width / before.width
            org.junit.Assert.assertTrue("Preview scale $scale", scale in 0.90f..0.99f)
            assertEquals(width / 2 + (before.center.x - width / 2) * scale, mid.center.x, 2f)
        }
        capture("back-${if (slide) "wide" else if (renderer === Md3eKit) "material" else "button"}", settle = false)
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        ui.mainClock.advanceTimeBy(650)
        assertEquals(before, version())
        preview()
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.mainClock.advanceTimeBy(450)
        ui.onNodeWithText("test-version").assertDoesNotExist()
        ui.onNodeWithText("关于").assertIsDisplayed()
    }

    @Test fun predictiveBackKeepsPositionAboveFixedDock() = checkScrolledBackPreview(floating = false)

    @Test fun predictiveBackAcceptsNewBackAfterShortcutDuringCommit() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
        ui.setContent {
            dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, dispatch, MiuixKit)
        }
        openAbout()
        val gesture = androidx.activity.BackEventCompat(0f, 400f, 0.7f, androidx.activity.BackEventCompat.EDGE_LEFT)
        ui.runOnIdle {
            dispatcher.dispatchOnBackStarted(gesture)
            dispatcher.dispatchOnBackProgressed(gesture)
        }
        ui.mainClock.advanceTimeBy(32)
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnUiThread { dispatcher.onBackPressed() }
            ui.mainClock.advanceTimeBy(240)
            ui.runOnUiThread { vm.accept(json("shortcut" to "find")) }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithText("快捷控制").assertIsDisplayed()
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.onNodeWithText("快捷控制").assertDoesNotExist()
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
    }

    @Test fun exitingFixedDockIgnoresTapOnPreviousTabPosition() = checkExitingFixedDock(MiuixKit)

    @Test fun md3eExitingFixedDockIgnoresTap() = checkExitingFixedDock(Md3eKit)

    private fun checkExitingFixedDock(renderer: PodsKit) {
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to false, "appVersion" to "0.11.0-dev"))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, renderer) }
        ui.onNodeWithText("设置").performClick()
        ui.onNodeWithText("关于").performScrollTo()
        ui.onRoot().performTouchInput { swipeUp(startY = height * .60f, endY = height * .10f) }
        ui.mainClock.advanceTimeBy(800)
        val point = ui.onNodeWithText("控制").fetchSemanticsNode().boundsInRoot.center
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithText("关于").performClick()
            ui.mainClock.advanceTimeBy(32)
            ui.onRoot().performTouchInput { click(point) }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithText("0.11.0-dev").assertIsDisplayed()
    }

    @Test fun predictiveCommitConsumesRepeatedBackThenImmediatelyAllowsNextPop() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "appVersion" to "0.11.0-dev"))
        vm.accept(demoFrame())
        lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
        ui.setContent {
            dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, dispatch, MiuixKit)
        }
        openAbout()
        val gesture = androidx.activity.BackEventCompat(0f, 400f, .72f, androidx.activity.BackEventCompat.EDGE_LEFT)
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnUiThread {
                dispatcher.dispatchOnBackStarted(gesture)
                dispatcher.dispatchOnBackProgressed(gesture)
            }
            ui.mainClock.advanceTimeBy(80)
            ui.runOnUiThread { dispatcher.onBackPressed() }
            ui.mainClock.advanceTimeBy(96)
            ui.runOnUiThread {
                org.junit.Assert.assertTrue(dispatcher.hasEnabledCallbacks())
                dispatcher.onBackPressed()
            }
            ui.mainClock.advanceTimeBy(304)
            ui.onNodeWithText("备份与恢复").assertExists()
            ui.onNodeWithText("0.11.0-dev").assertDoesNotExist()
            ui.runOnUiThread { dispatcher.onBackPressed() }
            ui.mainClock.advanceTimeBy(600)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
    }

    @Test fun predictiveBackNeverFlashesOutgoingPageDuringCommit() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "appVersion" to "0.11.0-dev"))
        vm.accept(demoFrame())
        lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
        ui.setContent {
            dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, dispatch, MiuixKit)
        }
        openAbout()
        val restingX = ui.onNodeWithText("0.11.0-dev").assertIsDisplayed().fetchSemanticsNode().positionInRoot.x
        val gesture = androidx.activity.BackEventCompat(0f, 400f, 0.7f, androidx.activity.BackEventCompat.EDGE_LEFT)
        ui.runOnIdle {
            dispatcher.dispatchOnBackStarted(gesture)
            dispatcher.dispatchOnBackProgressed(gesture)
        }
        ui.mainClock.advanceTimeBy(32)
        val startX = ui.onNodeWithText("0.11.0-dev").fetchSemanticsNode().positionInRoot.x
        org.junit.Assert.assertTrue("Outgoing page should already be shifted right (x=$startX)", startX > restingX + 50f)

        ui.mainClock.autoAdvance = false
        try {
            ui.runOnUiThread { dispatcher.onBackPressed() }
            var maxX = startX
            var disposed = false
            for (frame in 0 until 45) {
                ui.mainClock.advanceTimeByFrame()
                ui.waitForIdle()
                val nodes = ui.onAllNodesWithText("0.11.0-dev", useUnmergedTree = true).fetchSemanticsNodes()
                if (nodes.isEmpty()) {
                    disposed = true
                    break
                }
                val node = nodes.first()
                val x = node.positionInRoot.x
                org.junit.Assert.assertTrue(
                    "Frame $frame: outgoing page jumped back toward screen (x=$x < maxX=$maxX, bounds=${node.boundsInRoot})",
                    x >= maxX - 1f,
                )
                maxX = maxOf(maxX, x)
            }
            org.junit.Assert.assertTrue("Outgoing page should be disposed after commit (maxX=$maxX)", disposed)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithText("外观").assertExists()

        // Re-entering a secondary page after predictive back must slide in ON TOP of Settings (zIndex = depth).
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithText("关于").performClick()
            ui.mainClock.advanceTimeBy(120)
            ui.waitForIdle()
            capture("push-after-predictive-back-mid", settle = false)
            val versionX = ui.onNodeWithText("0.11.0-dev").assertIsDisplayed().fetchSemanticsNode().positionInRoot.x
            org.junit.Assert.assertTrue("Incoming secondary page should be mid-slide (x=$versionX)", versionX > restingX + 1f)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("0.11.0-dev").assertIsDisplayed()
    }

    @Test fun md3ePredictiveBackKeepsPositionAboveFixedDock() =
        checkScrolledBackPreview(floating = false, renderer = Md3eKit)

    private fun checkScrolledBackPreview(floating: Boolean, renderer: PodsKit = MiuixKit) {
        vm.environment(json(ONBOARDING_COMPLETE to true, "appVersion" to "0.11.0-dev", "floatingBar" to floating))
        vm.accept(demoFrame())
        lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
        ui.setContent {
            dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, dispatch, renderer)
        }
        if (floating) ui.onNodeWithContentDescription("设置").performClick()
        else ui.onNodeWithText("设置").performClick()
        ui.onRoot().performTouchInput { swipeUp(startY = height * .68f, endY = height * .14f) }
        ui.mainClock.advanceTimeBy(900)
        // Use the same text bounds throughout, even when preview semantics are hidden.
        fun rowY() = ui.onNodeWithText("备份与恢复", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        val beforeY = rowY()
        ui.onNodeWithText("关于").performClick()
        ui.mainClock.advanceTimeBy(450)
        ui.onNodeWithText("OPods").assertIsDisplayed()
        val gesture = androidx.activity.BackEventCompat(0f, 400f, 0.65f, androidx.activity.BackEventCompat.EDGE_LEFT)
        ui.runOnIdle {
            dispatcher.dispatchOnBackStarted(gesture)
            dispatcher.dispatchOnBackProgressed(gesture)
        }
        ui.mainClock.advanceTimeBy(64)
        capture(if (floating) "predictive-back-mid" else if (renderer === Md3eKit) "md3e-back-fixed" else "predictive-back-fixed", settle = false)
        if (!floating) ui.onNodeWithText("控制", useUnmergedTree = true).assertExists()
        val previewY = rowY()
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.mainClock.advanceTimeBy(400)
        val afterY = rowY()
        assertEquals("Before $beforeY preview $previewY after $afterY", beforeY, previewY, 2f)
        assertEquals("Returned page should keep scrolled position", beforeY, afterY, 2f)
    }

    @Test fun heroModelMemoryPreservesAngleAndSnapshotForInspector() {
        HeroModelMemory.clear()
        val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            val key = HeroModelMemory.key("AA:BB", "067410", 1)
            HeroModelMemory.put(key, listOf("/tmp/a.mesh"), 0, 1.75, 1.0 / 18, bmp)
            val entry = requireNotNull(HeroModelMemory.get(key))
            assertEquals(1.75, entry.angle, 1e-6)
            assertEquals(listOf("/tmp/a.mesh"), entry.paths)
            assertEquals(bmp, entry.frame)

            val inspect = ModelInspectState()
            inspect.show(null, entry.angle, entry.paths, entry.frame)
            assertEquals(1.75, inspect.initialYaw, 1e-6)
            assertEquals(listOf("/tmp/a.mesh"), inspect.initialPaths)
            assertEquals(bmp, inspect.initialSnapshot)
            inspect.finishClose()
            assertEquals(null, inspect.initialSnapshot)
            assertEquals(null, inspect.initialPaths)
        } finally {
            HeroModelMemory.clear()
            bmp.recycle()
        }
    }

    @Test fun soundWavesSkipsConfirmWhenAudioPermissionAlreadyGranted() {
        val calls = mutableListOf<String>()
        val env = json(ONBOARDING_COMPLETE to true, "audioAllowed" to true, "playbackEffects" to true, "musicReactive" to false)
        vm.environment(env)
        vm.accept(demoFrame())
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "playbackEffect" || method == "requestMusicAccess") {
                    calls += "$method:${args.optBoolean("musicReactive")}"
                }
                done(true)
            }, MiuixKit)
        }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("播放动效").performScrollTo().performClick()
        ui.onNodeWithText("随声波动").performClick()
        ui.onNodeWithText("启用随声波动？").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("playbackEffect:true"), calls) }

        vm.environment(env.merged(json("audioAllowed" to false)))
        ui.onNodeWithText("随声波动").performClick()
        ui.onNodeWithText("启用随声波动？").assertExists()
    }

    @Test fun featureUnlockDistinguishesOfficialAndOpodsAdaptedBadges() {
        vm.environment(json(ONBOARDING_COMPLETE to true, FEATURE_UNLOCK_ACCEPTED to true))
        val frame = demoFrame()
        frame.getJSONObject("device")
            .put("firmwareChecked", true)
            .put("defaultFeatures", org.json.JSONArray(listOf("spatial", "eq")))
            .put("overrideFeatures", org.json.JSONArray(listOf("bass", "posture")))
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("Enco X3").performClick()
        ui.onNodeWithText("功能解锁").performScrollTo().performClick()
        ui.onAllNodesWithText("官方适配").onFirst().assertExists()
        ui.onAllNodesWithText("OPods 适配").onFirst().assertExists()
        ui.onAllNodesWithText("官方内置").assertCountEquals(0)
        capture("unlock-badges")
    }

    @Test fun missingFeatureSourcesDoNotImplyOfficialSupport() {
        vm.environment(json(ONBOARDING_COMPLETE to true, FEATURE_UNLOCK_ACCEPTED to true))
        val frame = demoFrame()
        frame.getJSONObject("device").apply {
            remove("defaultFeatures")
            remove("overrideFeatures")
            put("firmwareChecked", true)
        }
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("Enco X3").performClick()
        ui.onNodeWithText("功能解锁").performScrollTo().performClick()
        ui.onAllNodesWithText("官方适配").assertCountEquals(0)
        ui.onAllNodesWithText("OPods 适配").assertCountEquals(0)
        ui.onAllNodesWithText("已启用").onFirst().assertExists()
    }

    @Test fun surroundOnlyProfileDoesNotLabelSpatialAudioAsOfficial() {
        vm.environment(json(ONBOARDING_COMPLETE to true, FEATURE_UNLOCK_ACCEPTED to true))
        val frame = demoFrame()
        frame.getJSONObject("device").apply {
            put("defaultFeatures", org.json.JSONArray(listOf("surround")))
            remove("overrideFeatures")
            put("capabilities", org.json.JSONArray(listOf(7)))
            getJSONObject("controls").apply {
                remove("spatial")
                put("surround", json("value" to 1, "options" to listOf(0, 1)))
            }
        }
        vm.accept(frame)
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("Enco X3").performClick()
        ui.onNodeWithText("功能解锁").performScrollTo().performClick()
        ui.onNodeWithText("环绕音效").assertExists()
        ui.onNodeWithText("官方适配").assertExists()
        ui.onNodeWithText("空间音频").assertDoesNotExist()
    }

    @Test fun aboutCardsSlideAllTheWayUpOverHeroLikeMiuix() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "appVersion" to "0.11.44"))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        openAbout()
        val initialCardY = ui.onNodeWithText("项目主页").fetchSemanticsNode().positionInRoot.y
        capture("about-top")
        ui.onRoot().performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width * .5f, height * .80f))
            moveTo(androidx.compose.ui.geometry.Offset(width * .5f, height * .64f), 200L)
            up()
        }
        ui.mainClock.advanceTimeBy(120)
        capture("about-mid")
        ui.onRoot().performTouchInput { swipeUp(startY = height * .82f, endY = height * .10f) }
        ui.mainClock.advanceTimeBy(450)
        val collapsedCardY = ui.onNodeWithText("项目主页").fetchSemanticsNode().positionInRoot.y
        org.junit.Assert.assertTrue(
            "Expected About cards to slide up over hero: initial=$initialCardY, collapsed=$collapsedCardY",
            initialCardY - collapsedCardY > 400f,
        )
        capture("about-collapsed")
        val collapsed = ui.onRoot().captureToImage().asAndroidBitmap()
        assertEquals(android.graphics.Color.WHITE, collapsed.getPixel(4, collapsed.height / 2))
    }

    @Test fun aboutVersionStillUnlocksDebugAndLicensesRemainInProjectLinks() {
        val catalog = json("source" to "heymelody", "version" to 2610130001L, "modelCount" to 137)
        vm.environment(json(ONBOARDING_COMPLETE to true, "appVersion" to "0.11.44-preview", "whitelist" to catalog))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        openAbout()
        ui.onNodeWithText("OPods").performTouchInput { click() }
        val version = ui.onNodeWithText("0.11.44-preview")
        repeat(6) { version.performTouchInput { click() } }
        ui.onNodeWithText("首次使用引导").assertDoesNotExist()
        version.performTouchInput { click() }
        ui.onNodeWithText("首次使用引导").assertIsDisplayed()
        ui.onNodeWithText("云端型号库").assertExists()
        ui.onNodeWithText("版本 2610130001").assertExists()
        ui.onNodeWithContentDescription("返回").performClick()
        version.assertIsDisplayed()
        ui.onNodeWithText("开源许可").performClick()
        ui.onNodeWithText("OPods · GPL-3.0").assertIsDisplayed()
    }

    @Config(qualifiers = "w360dp-h260dp-xhdpi")
    @Test fun aboutLinksStayReachableOnShortScreensWithLargeText() = checkShortAbout(MiuixKit, "about")

    @Config(qualifiers = "w360dp-h260dp-xhdpi")
    @Test fun aboutMd3eShortScreenShowsTitleAfterScrolling() = checkShortAbout(Md3eKit, "about-md3e")

    private fun checkShortAbout(renderer: PodsKit, capturePrefix: String) {
        vm.environment(json(ONBOARDING_COMPLETE to true, "textScaleEnabled" to true, "textScale" to 1.5,
            "theme" to "light", "liquidGlass" to "off", "appVersion" to "0.11.44-1234567"))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, renderer) }
        openAbout()
        ui.onNodeWithText("0.11.44-1234567").performScrollTo().assertIsDisplayed().assertIsEnabled()
        capture("$capturePrefix-short")
        ui.onNodeWithText("HeyMelody for Windows").performScrollTo().assertIsDisplayed()
        ui.mainClock.advanceTimeBy(300)
        capture("$capturePrefix-scrolled")
        // A transparent title still has semantics. Check the rendered glyphs.
        val title = ui.onNodeWithText("关于").captureToImage().asAndroidBitmap()
        org.junit.Assert.assertTrue("About title stayed transparent after scrolling", (0 until title.height).any { y ->
            (0 until title.width).any { x -> android.graphics.Color.red(title.getPixel(x, y)) < 90 }
        })
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("外观").assertExists()
    }

    @Test fun shortcutStillRequiresConfirmation() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to false, "theme" to "dark"))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.runOnIdle { vm.accept(json("shortcut" to "find")) }
        ui.onNodeWithText("快捷控制").assertExists()
        ui.onNodeWithText("双耳响铃").assertDoesNotExist()
        ui.onNodeWithText("查找耳机").performClick()
        ui.onNodeWithText("双耳响铃").assertExists()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("双耳响铃").assertDoesNotExist()
        ui.runOnIdle { vm.accept(demoFrame().put("id", 92L)) }
        ui.onNodeWithText("耳机连接已变化").assertExists()
        ui.onNodeWithText("查找耳机").assertDoesNotExist()
    }
}
