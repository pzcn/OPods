package dev.pedroz.opods

import android.app.Application
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NestedBackTest {
    @get:Rule val ui = createComposeRule()
    private val vm = PodsViewModel {}
    private val calls = mutableListOf<String>()
    private lateinit var dispatcher: OnBackPressedDispatcher
    private val english = NativeLanguage.english

    @After fun restoreLanguage() {
        NativeLanguage.resolve(if (english) "en" else "zh", "zh")
    }

    private fun launch(renderer: PodsKit) {
        NativeLanguage.resolve("zh", "zh")
        ui.setContent {
            dispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, { method, _, done -> calls += method; done(true) }, renderer)
        }
    }

    private fun preview(edge: Int = BackEventCompat.EDGE_LEFT) {
        val event = BackEventCompat(0f, 300f, .72f, edge)
        ui.runOnIdle {
            dispatcher.dispatchOnBackStarted(event)
            dispatcher.dispatchOnBackProgressed(event)
        }
        ui.mainClock.advanceTimeBy(100)
    }

    @Test fun editingProgressMovesRowsWithoutSelectingOrDeletingEarbuds() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "enabled" to true, "allowed" to true,
            "savedDevices" to listOf(json("address" to "AA", "name" to "Enco X3"),
                json("address" to "BB", "name" to "Enco Clip2"))))
        launch(MiuixKit)
        val second = ui.onNodeWithText("Enco Clip2")
        fun y() = second.fetchSemanticsNode().positionInRoot.y
        val normal = y()
        ui.onNodeWithContentDescription("编辑耳机列表").performClick()
        val expanded = y()
        preview()
        assertTrue(y() > normal && y() < expanded)
        second.assertHasNoClickAction()
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        assertEquals(expanded, y(), 1f)
        ui.onNodeWithContentDescription("移除 Enco Clip2").assertIsDisplayed()
        preview(BackEventCompat.EDGE_RIGHT)
        ui.runOnIdle { dispatcher.onBackPressed() }
        assertEquals(normal, y(), 1f)
        second.assertHasClickAction()
        assertTrue(calls.none { it == "selectDevice" || it == "removeDevice" })
    }

    @Test fun onboardingPreviewStaysInsideGuideThenStepsBackWithoutApplyingSettings() {
        vm.environment(json(ONBOARDING_COMPLETE to false, "audioAllowed" to true, "liquidGlass" to "off"))
        launch(Md3eKit)
        ui.onNodeWithText("开始使用").performClick()
        ui.mainClock.advanceTimeBy(4600)
        ui.onNodeWithText("自由流动").performClick()
        preview()
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        ui.onNodeWithText("自由流动").assertIsSelected()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("下一步").performClick()
        ui.onNodeWithText("自定义首页").assertIsDisplayed()
        preview()
        ui.onNodeWithText("添加耳机").assertExists()
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        ui.onNodeWithText("自定义首页").assertIsDisplayed()
        preview(BackEventCompat.EDGE_RIGHT)
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.onNodeWithText("添加耳机").assertIsDisplayed()
        preview()
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        ui.onNodeWithText("添加耳机").assertIsDisplayed()
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.onNodeWithText("权限与服务").assertIsDisplayed()
        preview(BackEventCompat.EDGE_NONE)
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.onNodeWithText("自由流动").assertIsSelected()
        preview()
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.onNodeWithText("开始使用").assertIsDisplayed()
        assertEquals(1, calls.count { it == "playbackEffect" })
        assertTrue(calls.none { it == "completeOnboarding" || it == "requestMusicAccess" })
    }

    @Test fun standaloneGuideReturnsToSettingsOnlyFromItsFirstSlide() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "savedDevices" to emptyList<String>()))
        launch(Md3eKit)
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("使用指南").performScrollTo().performClick()
        ui.onNodeWithText("下一步").performClick()
        preview(BackEventCompat.EDGE_RIGHT)
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        ui.onNodeWithText("自定义首页").assertIsDisplayed()
        preview(BackEventCompat.EDGE_NONE)
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.onNodeWithText("添加耳机").assertIsDisplayed()
        ui.runOnIdle { dispatcher.onBackPressed() }
        ui.onNodeWithText("关于").assertExists()
        ui.onNodeWithText("下一步").assertDoesNotExist()
    }
}
