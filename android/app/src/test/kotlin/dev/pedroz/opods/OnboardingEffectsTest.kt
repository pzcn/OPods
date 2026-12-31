package dev.pedroz.opods

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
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
class OnboardingEffectsTest {
    @get:Rule val ui = createComposeRule()
    private val vm = PodsViewModel {}
    private val permissions = mutableListOf<(Any?) -> Unit>()
    private val effects = mutableListOf<Pair<Boolean, Boolean>>()
    private val styles = mutableListOf<Int>()
    private val originalEnglish = NativeLanguage.english

    @After fun restoreLanguage() {
        NativeLanguage.resolve(if (originalEnglish) "en" else "zh", "zh")
    }

    private fun launch(allowed: Boolean = false, renderer: PodsKit = Md3eKit): StateRestorationTester {
        NativeLanguage.resolve("zh", "zh")
        vm.environment(json(ONBOARDING_COMPLETE to false, "liquidGlass" to "off",
            "audioAllowed" to allowed, "musicReactive" to false, "playbackEffects" to true))
        val dispatch: Dispatch = { method, args, done ->
            when (method) {
                "requestMusicAccess" -> permissions.add(done)
                "playbackEffect" -> {
                    styles.add(args.getInt("mistStyle"))
                    effects.add(args.getBoolean("playbackEffects") to args.getBoolean("musicReactive"))
                    done(true)
                }
                "completeOnboarding" -> {
                    vm.environment(json(ONBOARDING_COMPLETE to true))
                    done(true)
                }
                else -> done(true)
            }
        }
        val restoration = StateRestorationTester(ui)
        restoration.setContent { OPodsApp(vm, dispatch, renderer) }
        return restoration
    }

    private fun personalize() {
        ui.onNodeWithText("开始使用").performClick()
        ui.onNodeWithText("界面外观").assertIsDisplayed()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("播放动效").assertIsDisplayed()
        ui.onNodeWithText("自由流动").assertIsSelected()
        ui.onNodeWithText("随声波动").performClick()
    }

    @Test fun onlyConfirmingSoundWavesRequestsAccess() {
        launch()
        personalize()
        ui.onNodeWithText("随声波动").assertIsSelected()
        ui.onNodeWithText("继续时申请录音权限", substring = true).assertExists()
        ui.runOnIdle { assertTrue(permissions.isEmpty() && effects.isEmpty()) }
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("等待授权…").assertIsNotEnabled()
        ui.onNodeWithText("添加耳机").assertDoesNotExist()
        ui.runOnIdle {
            assertTrue(effects.isEmpty())
            permissions.single()(true)
        }
        ui.onNodeWithText("添加耳机").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(true to true), effects) }
    }

    @Test fun denialFallsBackToAmbientAndBackReflectsTheAppliedChoice() {
        launch()
        personalize()
        ui.onNodeWithText("继续").performClick()
        ui.runOnIdle { permissions.single()(false) }
        ui.onNodeWithText("已使用「自由流动」", substring = true).assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("自由流动").assertIsSelected()
        ui.onNodeWithText("关闭").performClick()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("已使用「自由流动」", substring = true).assertDoesNotExist()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("关闭").assertIsSelected()
        ui.runOnIdle {
            assertEquals(1, permissions.size)
            assertEquals(listOf(true to false, false to false), effects)
        }
    }

    @Test fun defaultAmbientAndStyleSurviveRecreationWithoutPermission() {
        val restoration = launch()
        ui.onNodeWithText("开始使用").performClick()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("自由流动").assertIsSelected()
        ui.onNodeWithText("星云").performClick()
        restoration.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("自由流动").assertIsSelected()
        ui.onNodeWithText("星云").assertIsSelected()
        ui.onNodeWithText("继续").performClick()
        ui.runOnIdle {
            assertTrue(permissions.isEmpty())
            assertEquals(listOf(true to false), effects)
            assertEquals(listOf(MistStyle.Nebula.id), styles)
        }
    }

    @Test fun delayedGrantCannotOverrideANewerSelection() {
        launch()
        personalize()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("自由流动").performClick()
        ui.runOnIdle { permissions.single()(true) }
        ui.onNodeWithText("自由流动").assertIsSelected()
        ui.onNodeWithText("继续").performClick()
        ui.runOnIdle { assertEquals(listOf(true to false), effects) }
    }

    @Test fun existingPermissionNeedsNoDialog() {
        launch(allowed = true, renderer = MiuixKit)
        personalize()
        ui.onNodeWithText("继续时申请录音权限", substring = true).assertDoesNotExist()
        ui.onNodeWithText("继续").performClick()
        ui.onNodeWithText("添加耳机").assertIsDisplayed()
        ui.runOnIdle {
            assertTrue(permissions.isEmpty())
            assertEquals(listOf(true to true), effects)
        }
    }

    @Test fun skippingEffectsDoesNotChangeSettingsOrRequestPermission() {
        launch()
        personalize()
        ui.onNodeWithText("潮汐").performClick()
        ui.onNodeWithText("跳过").performClick()
        ui.onNodeWithText("添加耳机").assertIsDisplayed()
        ui.runOnIdle { assertTrue(permissions.isEmpty() && effects.isEmpty()) }
    }
}
