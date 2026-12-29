package dev.pedroz.opods

import android.app.Application
import android.content.res.Configuration
import android.graphics.Color as RGB
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w738dp-h754dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdaptiveNavigationTest {
    @get:Rule val ui = createComposeRule()
    private val folded = mutableStateOf(false)
    private lateinit var dispatcher: OnBackPressedDispatcher

    private fun launch(renderer: PodsKit, floating: Boolean = true, direction: LayoutDirection = LayoutDirection.Ltr) {
        NativeLanguage.resolve("zh", "zh")
        val vm = PodsViewModel {}
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to floating))
        val devices = JSONArray(File(requireNotNull(System.getProperty("opods.demo"))).readText())
        vm.accept(json("id" to 13L, "phase" to "preview", "device" to devices.getJSONObject(0)))
        val dispatch: Dispatch = { _, _, done -> done(true) }
        ui.setContent {
            dispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            val config = LocalConfiguration.current
            val active = if (folded.value) Configuration(config).apply {
                screenWidthDp = 390
                smallestScreenWidthDp = 390
            } else config
            CompositionLocalProvider(LocalConfiguration provides active, LocalLayoutDirection provides direction) {
                Box(Modifier.width(active.screenWidthDp.dp).fillMaxSize()) { OPodsApp(vm, dispatch, renderer) }
            }
        }
        settle()
    }

    private fun settle() {
        ui.mainClock.advanceTimeBy(850)
        ui.waitForIdle()
    }

    private fun capture(name: String) {
        val dir = System.getenv("OPODS_CAPTURE_DIR") ?: return
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun foldGlowCrossesTheGutter() = checkFoldGlow(MiuixKit, LayoutDirection.Ltr)
    @Test fun foldGlowCrossesTheGutterInRtl() = checkFoldGlow(Md3eKit, LayoutDirection.Rtl)

    private fun checkFoldGlow(renderer: PodsKit, direction: LayoutDirection) {
        launch(renderer, direction = direction)
        val frame = ui.onRoot().captureToImage().asAndroidBitmap()
        // This profile is mdpi. Sample both pane boundaries and the 16 dp margin inside the list.
        val panes = podsLayout(frame.width.dp, frame.height.dp)
        val edge = panes.leadingWidth.value.toInt()
        val stack = edge + panes.gutter.value.toInt()
        fun pixel(x: Int) = frame.getPixel(
            if (direction == LayoutDirection.Rtl) frame.width - 1 - x else x, frame.height / 2,
        )
        fun delta(a: Int, b: Int) = maxOf(abs(RGB.red(a) - RGB.red(b)), abs(RGB.green(a) - RGB.green(b)),
            abs(RGB.blue(a) - RGB.blue(b)))
        val surface = pixel(frame.width - 8)
        assertTrue("Glow missing at the outside edge", delta(pixel(8), surface) > 8)
        assertTrue("Empty gutter", delta(pixel(frame.width / 2), surface) > 5)
        assertTrue("Opaque sheet under the cards", delta(pixel(stack + 8), surface) > 4)
        for (boundary in listOf(edge, stack)) {
            assertTrue("Hard seam at $boundary", delta(pixel(boundary - 1), pixel(boundary)) <= 3)
        }
    }

    @Test fun dashboardKeepsTheSameOverviewThroughDetailsAndPredictiveBack() {
        launch(MiuixKit)
        fun overview() = listOf("切换耳机", "左耳", "右耳").map { name ->
            val node = ui.onNodeWithContentDescription(name, useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode()
            node.id to node.boundsInRoot
        }
        val original = overview()
        val card = ui.onNodeWithText("LHDC V5").performScrollTo()
        val cardTop = card.fetchSemanticsNode().boundsInRoot.top
        val before = ui.onRoot().captureToImage().asAndroidBitmap()
        card.performClick()
        settle()
        val info = ui.onNodeWithText("产品 ID").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(info.boundsInRoot.left > before.width / 2)
        assertTrue(overview() == original)
        ui.onNodeWithContentDescription("设置").assertIsDisplayed()
        ui.onNodeWithText("降噪强度").assertDoesNotExist()
        val after = ui.onRoot().captureToImage().asAndroidBitmap()
        // Compare clear background beside the hinge, away from the rotating model.
        for (x in listOf(8, before.width / 2 - 12, before.width / 2)) {
            assertTrue(before.getPixel(x, before.height / 2) == after.getPixel(x, after.height / 2))
        }
        capture("fold-dashboard-earbud-info")
        ui.onNodeWithText("功能解锁").performScrollTo().performClick()
        settle()
        ui.onNodeWithText("我已知晓风险并自愿承担后果").assertExists()
        assertTrue(overview() == original)
        ui.runOnIdle { dispatcher.onBackPressed() }
        settle()
        val gesture = BackEventCompat(738f, 320f, .65f, BackEventCompat.EDGE_RIGHT)
        fun peek() {
            ui.runOnIdle {
                dispatcher.dispatchOnBackStarted(gesture)
                dispatcher.dispatchOnBackProgressed(gesture)
            }
            ui.mainClock.advanceTimeBy(100)
            assertTrue(overview() == original)
        }
        peek()
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        settle()
        ui.onNodeWithText("功能解锁").assertIsDisplayed()
        assertTrue(overview() == original)
        peek()
        ui.runOnIdle { dispatcher.onBackPressed() }
        settle()
        assertTrue(overview() == original)
        assertTrue(abs(card.fetchSemanticsNode().boundsInRoot.top - cardTop) <= 1f)
    }

    @Test fun materialDashboardDetailSurvivesFoldingAndReturnsToTheCardPane() {
        launch(Md3eKit)
        ui.onNodeWithText("LHDC V5").performScrollTo().performClick()
        settle()
        ui.onNodeWithText("产品 ID").assertIsDisplayed()
        ui.onNodeWithContentDescription("切换耳机").assertIsDisplayed()
        ui.runOnIdle { folded.value = true }
        settle()
        ui.onNodeWithText("产品 ID").assertIsDisplayed()
        ui.onNodeWithContentDescription("切换耳机").assertDoesNotExist()
        ui.runOnIdle { folded.value = false }
        settle()
        ui.onNodeWithContentDescription("切换耳机").assertIsDisplayed()
        ui.onNodeWithText("产品 ID").assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").performClick()
        settle()
        ui.onNodeWithText("白噪音").assertExists()
        ui.onNodeWithText("产品 ID").assertDoesNotExist()
    }

    @Test fun squareSettingsKeepsListWhileOpeningAndReturningFromNestedDetails() {
        launch(MiuixKit)
        capture("fold-dashboard")
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
        ui.onNodeWithContentDescription("设置").performClick()
        settle()
        capture("fold-settings")
        val list = ui.onNodeWithText("播放动效").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val detail = ui.onNodeWithText("应用图标").assertIsDisplayed()
        assertTrue(list.right < detail.fetchSemanticsNode().boundsInRoot.left)
        detail.performClick()
        settle()
        ui.onNodeWithText("播放动效").assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").performClick()
        settle()
        ui.onNodeWithText("界面风格").assertIsDisplayed()
        ui.onNodeWithText("播放动效").performClick()
        settle()
        ui.onNodeWithText("随声波动").assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").performClick()
        settle()
        ui.onNodeWithText("界面风格").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w1220dp-h820dp-land-mdpi")
    fun tabletRailAndControlDetailsShareTheWindow() {
        launch(Md3eKit, floating = false)
        capture("tablet-dashboard")
        val rail = ui.onNodeWithText("控制").assertIsDisplayed()
        assertTrue(rail.fetchSemanticsNode().boundsInRoot.right < 104f)
        rail.performClick()
        settle()
        capture("tablet-controls")
        val left = ui.onNodeWithText("设备与健康").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val right = ui.onNodeWithText("降噪强度").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(left.right < right.left)
        ui.onNodeWithText("设置").performClick()
        settle()
        ui.onNodeWithText("应用图标").assertIsDisplayed()
    }

    @Test fun foldKeepsActiveDetailAndPredictiveBackMovesOnlyTheDetail() {
        launch(MiuixKit)
        ui.onNodeWithContentDescription("设置").performClick()
        settle()
        ui.onNodeWithText("播放动效").performClick()
        settle()
        ui.runOnIdle { folded.value = true }
        settle()
        ui.onNodeWithText("随声波动").assertIsDisplayed()
        ui.onNodeWithText("语言").assertDoesNotExist()
        ui.runOnIdle { folded.value = false }
        settle()
        val language = ui.onNodeWithText("语言").assertIsDisplayed()
        val before = language.fetchSemanticsNode().boundsInRoot
        val gesture = BackEventCompat(738f, 320f, .65f, BackEventCompat.EDGE_RIGHT)
        fun peek() {
            ui.runOnIdle {
                dispatcher.dispatchOnBackStarted(gesture)
                dispatcher.dispatchOnBackProgressed(gesture)
            }
            ui.mainClock.advanceTimeBy(100)
            assertTrue(language.fetchSemanticsNode().boundsInRoot == before)
        }
        peek()
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        settle()
        ui.onNodeWithText("随声波动").assertIsDisplayed()
        peek()
        ui.runOnIdle { dispatcher.onBackPressed() }
        settle()
        ui.onNodeWithText("应用图标").assertIsDisplayed()
        ui.runOnIdle { dispatcher.onBackPressed() }
        settle()
        ui.onNodeWithText("降噪强度").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w834dp-h1130dp-mdpi")
    fun portraitTabletKeepsBottomNavigation() {
        launch(MiuixKit)
        capture("tablet-portrait")
        val dock = ui.onNodeWithContentDescription("控制").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(dock.top > 900f)
    }
}
