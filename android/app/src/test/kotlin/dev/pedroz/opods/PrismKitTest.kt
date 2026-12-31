package dev.pedroz.opods

import android.app.Application
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.ComponentDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.cancel
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigationevent.findViewTreeNavigationEventDispatcherOwner
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrismKitTest {
    @get:Rule val ui = createComposeRule()

    private fun demoFrame() = json(
        "id" to 13L,
        "phase" to "preview",
        "device" to JSONArray(java.io.File(requireNotNull(System.getProperty("opods.demo"))).readText()).getJSONObject(0),
    )

    @Before fun language() { NativeLanguage.resolve("zh", "zh") }

    @Test fun prismKitRendersDashboardTabsAndThemeSettings() {
        val vm = PodsViewModel {}
        val themeUpdates = mutableListOf<Pair<String, Any>>()
        val dispatch: Dispatch = { method, args, done ->
            if (method == "theme") {
                args.keys().forEach { key ->
                    if (key != "id") themeUpdates += key to args.get(key)
                }
            }
            done(true)
        }
        vm.environment(json(ONBOARDING_COMPLETE to true, "uiStyle" to "prism", "liquidGlass" to "ultra"))
        vm.accept(demoFrame())

        ui.setContent { OPodsApp(vm, dispatch, PrismKit) }
        ui.onNodeWithText("降噪强度").assertIsDisplayed()

        // Navigate across PrismUI FloatingNavigationBar tabs
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("设备与健康").assertIsDisplayed()

        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("主题与外观").performScrollTo().performClick()

        // Verify Prism option (shown in both ThemePreview and Interface style SegmentedControl)
        // and Liquid Glass section are displayed under PrismKit
        val prismNodes = ui.onAllNodesWithText("Prism")
        assertEquals(2, prismNodes.fetchSemanticsNodes().size)
        prismNodes[0].assertIsDisplayed()
        prismNodes[1].assertIsDisplayed()
        ui.onNodeWithText("液态玻璃").performScrollTo().assertIsDisplayed()

        // Tap MD3E segment inside PrismUI SegmentedControl and verify dispatch
        ui.onNodeWithText("MD3E").performScrollTo().performClick()
        ui.runOnIdle {
            assertTrue(themeUpdates.contains("uiStyle" to "md3e"))
        }
    }

    @Test fun prismColorEditorAtLargeFontScale() {
        NativeLanguage.resolve("en", "en")
        val env = json("uiStyle" to "prism", "customColors" to listOf(0xFFABCDEFL))
        val edits = mutableListOf<String>()
        val screen = Screen(PodsState(env), PodsViewModel {}, { m, _, d -> edits += m; d(true) }, {}, {}, {})
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, 1.5f)) {
                PrismKit.Theme(Appearance(dark = true, seed = Color(DEFAULT_SEED_COLOR), style = "vivid", black = true, glass = GlassMode.Off)) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        screen.SettingsPage(Page.Theme)
                    }
                }
            }
        }
        ui.onNodeWithText("#ABCDEF").performScrollTo().performSemanticsAction(SemanticsActions.OnLongClick)
        ui.onNodeWithContentDescription("Hue").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Apply").assertIsDisplayed().assertIsEnabled()
        val layout = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText("Apply", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layout)) }
        assertEquals(1.5f, layout.single().layoutInput.density.fontScale, 0.01f)
        ui.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        ui.runOnIdle { assertTrue(edits.isEmpty()) }
    }

    @Test fun prismDialogPreviewsPredictiveBackWithoutPoppingPage() {
        val open = mutableStateOf(false)
        var dismissals = 0
        var pageBacks = 0
        lateinit var host: View
        ui.setContent {
            BackHandler { pageBacks++ }
            PrismKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                kit.Shell(emptyList(), 0, floating = false, select = {}) {
                    if (open.value) kit.Dialog("Settings", "Prism dialog", { dismissals++; open.value = false }) {
                        val view = LocalView.current
                        SideEffect { host = view }
                        Box(Modifier.size(128.dp, 48.dp).testTag("dialog-body"))
                    }
                }
            }
        }
        ui.runOnIdle { open.value = true }
        ui.mainClock.advanceTimeBy(900)
        val back = ui.runOnIdle {
            (host.findViewTreeNavigationEventDispatcherOwner() as ComponentDialog).onBackPressedDispatcher
        }
        fun width() = ui.onNodeWithTag("dialog-body").fetchSemanticsNode().boundsInRoot.width
        val full = width()
        val event = BackEventCompat(0f, 300f, 0.8f, BackEventCompat.EDGE_LEFT)
        ui.runOnIdle {
            back.dispatchOnBackStarted(event)
            back.dispatchOnBackProgressed(event)
        }
        ui.mainClock.advanceTimeBy(100)
        assertTrue(width() < full * 0.96f)
        ui.runOnIdle { back.dispatchOnBackCancelled() }
        ui.mainClock.advanceTimeBy(800)
        assertEquals(full, width(), 1f)
        ui.runOnIdle {
            back.onBackPressed()
            assertEquals(1, dismissals)
            assertEquals(0, pageBacks)
        }
    }

    @Test fun prismControlsChoiceMenusAndDockedShellWorkEndToEnd() {
        val toggled = mutableStateOf(false)
        val checked = mutableStateOf(false)
        val chosenMenu = mutableStateOf(0)
        val chosenInline = mutableStateOf(1)
        val openMenuLabel = "手势动作"
        ui.setContent {
            PrismKit.Theme(Appearance(dark = false, seed = Color(DEFAULT_SEED_COLOR), style = "tinted", black = false, glass = GlassMode.Standard)) {
                kit.Shell(
                    tabs = listOf(
                        Tab("首页", androidx.compose.ui.graphics.vector.ImageVector.Builder(
                            defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
                        ).build()),
                    ),
                    selected = 0,
                    floating = false,
                    bannerText = "已同步 PrismUI v0.2.0",
                    select = {},
                ) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        kit.Panel {
                            kit.ToggleRow("入耳检测", toggled.value, "摘下暂停播放", true, null) { toggled.value = it }
                            kit.Divider()
                            kit.CheckRow("游戏低延迟", checked.value, null, true, null) { checked.value = it }
                            kit.Divider()
                            kit.ChoiceRow(
                                title = "降噪模式",
                                items = listOf("降噪", "关闭", "通透"),
                                index = chosenInline.value,
                                enabled = true,
                                icon = null,
                                style = ChoiceStyle.Inline,
                                descriptions = emptyList(),
                            ) { chosenInline.value = it }
                            kit.Divider()
                            kit.ChoiceRow(
                                title = openMenuLabel,
                                items = listOf("播放/暂停", "下一曲", "语音助手"),
                                index = chosenMenu.value,
                                enabled = true,
                                icon = null,
                                style = ChoiceStyle.Menu,
                                descriptions = emptyList(),
                            ) { chosenMenu.value = it }
                        }
                    }
                }
            }
        }
        ui.onNodeWithText("已同步 PrismUI v0.2.0").assertIsDisplayed()
        ui.onNodeWithText("入耳检测").performClick()
        ui.onNodeWithText("游戏低延迟").performClick()
        ui.onNodeWithText("通透").performClick()
        ui.onNodeWithText(openMenuLabel).performClick()
        ui.onNodeWithText("下一曲").performClick()
        ui.runOnIdle {
            assertTrue(toggled.value)
            assertTrue(checked.value)
            assertEquals(2, chosenInline.value)
            assertEquals(1, chosenMenu.value)
        }
    }

    @Test fun prismNoiseCardSupportsDragCancelDragCommitAndTonalStrength() {
        val sent = mutableListOf<Int>()
        val options = listOf(5, 7, 4, 8, 3, 1, 2, 6)
        val vm = PodsViewModel { sent += it.getInt("value") }
        fun report(mode: Int) {
            val anc = json("value" to mode, "options" to options)
            vm.accept(json("phase" to "preview", "id" to 12L, "device" to json(
                "ready" to true, "verified" to true, "controlsReady" to true, "controls" to json("anc" to anc),
            )))
        }
        report(7)
        ui.setContent {
            val screen = Screen(vm.state.collectAsState().value, vm, { _, _, _ -> }, {}, {}, {})
            PrismKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Ultra)) {
                screen.NoiseCard()
            }
        }
        ui.onNodeWithText("智能").assertIsSelected()
        val segments = ui.onNodeWithContentDescription("降噪档位")
        segments.performTouchInput {
            down(Offset(width / 6f, center.y))
            moveTo(Offset(width * 0.85f, center.y))
            cancel()
        }
        ui.runOnIdle { assertTrue(sent.isEmpty()) }

        segments.performTouchInput {
            down(Offset(width / 6f, center.y))
            moveTo(Offset(width * 0.85f, center.y))
        }
        ui.runOnIdle { assertTrue(sent.isEmpty()) }
        segments.performTouchInput { up() }
        ui.runOnIdle {
            assertEquals(listOf(2), sent)
            report(2)
        }
        ui.onNodeWithText("人声增强").performClick()
        ui.runOnIdle { assertEquals(listOf(2, 6), sent) }
    }

    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    @Test fun prismTabletRailInputAndLicensesWorkOnWideScreen() {
        val vm = PodsViewModel {}
        vm.environment(json(ONBOARDING_COMPLETE to true, "uiStyle" to "prism", "liquidGlass" to "ultra"))
        vm.accept(demoFrame())
        val textValue = mutableStateOf("")
        ui.setContent {
            PrismKit.Theme(Appearance(true, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Ultra)) {
                Column {
                    kit.Input("预设名称", textValue.value) { textValue.value = it }
                    OPodsApp(vm, { _, _, done -> done(true) }, PrismKit)
                }
            }
        }
        assertEquals("PrismUI", licenseTitle("prismui.txt"))
        ui.onNodeWithText("预设名称").assertIsDisplayed()
        ui.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Studio")
        ui.runOnIdle { assertEquals("Studio", textValue.value) }
        ui.onNodeWithText("设置").performClick()
        // On w840dp tablet split-pane, Settings shows both the left master row and right detail header.
        val themeHeadings = ui.onAllNodesWithText("主题与外观")
        assertTrue(themeHeadings.fetchSemanticsNodes().isNotEmpty())
        themeHeadings[0].assertIsDisplayed()
    }
}
