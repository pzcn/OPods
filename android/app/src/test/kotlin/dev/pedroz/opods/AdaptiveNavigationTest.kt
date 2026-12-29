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
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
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

    private fun launch(renderer: PodsKit, floating: Boolean = true) {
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
            CompositionLocalProvider(LocalConfiguration provides active) {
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

    @Test fun foldDashboardGlowReachesTheOuterEdgeButFadesIntoTheGutter() {
        launch(MiuixKit)
        val frame = ui.onRoot().captureToImage().asAndroidBitmap()
        // This square profile is mdpi. Sample clear background on either side of the product.
        val edge = podsLayout(frame.width.dp, frame.height.dp).leadingWidth.value.toInt()
        val y = frame.height / 2
        val surface = frame.getPixel(frame.width / 2, y)
        fun tint(x: Int): Int {
            val color = frame.getPixel(x, y)
            return maxOf(abs(RGB.red(color) - RGB.red(surface)), abs(RGB.green(color) - RGB.green(surface)),
                abs(RGB.blue(color) - RGB.blue(surface)))
        }
        assertTrue("Glow missing at the outer edge", tint(8) > 8)
        assertTrue("Hard seam beside the cards", tint(edge - 2) <= 2)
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
