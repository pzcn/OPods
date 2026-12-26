package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.After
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
class AdvancedSettingsTest {
    @get:Rule val ui = createComposeRule()
    private val english = NativeLanguage.english
    private val state = mutableStateOf(PrivilegeState())
    private val actions = mutableListOf<PrivilegeAction>()

    @Before fun language() { NativeLanguage.resolve("zh", "zh") }
    @After fun restore() { NativeLanguage.resolve(if (english) "en" else "zh", "zh") }

    private fun capture(name: String) {
        val directory = System.getenv("OPODS_CAPTURE_DIR") ?: return
        ui.mainClock.advanceTimeBy(500)
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(directory, "$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun generalOpensAdvancedSettingsWithoutEarbuds() {
        val vm = PodsViewModel {}
        vm.environment(json(ONBOARDING_COMPLETE to true))
        ui.setContent { OPodsApp(vm, { _, _, done -> done(true) }, MiuixKit) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("通用").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("高级设置").performScrollTo().performClick()
        ui.onNodeWithText("授权方式").assertIsDisplayed()
        ui.onNodeWithText("相机快门").performScrollTo().assertIsDisplayed().assertHasNoClickAction()
        ui.onNodeWithText("未激活").assertIsDisplayed()
        ui.onNodeWithText("测试快门").assertDoesNotExist()
        capture("advanced-settings")
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("备份与恢复").performScrollTo().assertIsDisplayed()
    }

    private fun show(renderer: PodsKit, scale: Float = 1f) {
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                    Column(Modifier.fillMaxSize().background(colors.surface).verticalScroll(rememberScrollState())
                        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AdvancedSettingsContent(state.value) { actions += it }
                    }
                }
            }
        }
    }

    @Test fun methodSelectionDoesNotActivateTheShutter() {
        show(Md3eKit)
        ui.onNodeWithText("未激活").assertIsDisplayed()
        ui.onNodeWithText("Root").performClick()
        ui.runOnIdle {
            assertEquals(listOf(PrivilegeAction.SELECT_ROOT), actions)
            state.value = state.value.copy(method = PrivilegeMethod.ROOT)
        }
        ui.onNodeWithText("授权").performClick()
        ui.runOnIdle {
            assertEquals(PrivilegeAction.AUTHORIZE, actions.last())
            state.value = state.value.copy(busy = true)
        }
        ui.onNodeWithText("授权").assertIsNotEnabled()
        ui.onNodeWithText("未激活").assertIsDisplayed()
        ui.runOnIdle { state.value = state.value.copy(busy = false, status = AccessStatus.UNAVAILABLE) }
        ui.onNodeWithText("Root 不可用或未授权").assertExists()
        ui.onNodeWithText("未激活").assertIsDisplayed()
        ui.onNodeWithText("Shizuku").performClick()
        ui.runOnIdle { assertEquals(PrivilegeAction.SELECT_SHIZUKU, actions.last()) }
    }

    @Test fun bothProvidersActivateTheSameReadOnlyRow() {
        show(MiuixKit)
        for (method in PrivilegeMethod.entries) {
            ui.runOnIdle { state.value = PrivilegeState(method, AccessStatus.READY) }
            val label = ui.onNodeWithText("相机快门").assertIsDisplayed().assertHasNoClickAction()
            val status = ui.onNodeWithText("已激活").assertIsDisplayed().assertHasNoClickAction()
            val left = label.fetchSemanticsNode().boundsInRoot
            val right = status.fetchSemanticsNode().boundsInRoot
            assertTrue(left.right <= right.left && left.center.y in right.top..right.bottom)
            ui.onNodeWithText("测试快门").assertDoesNotExist()
            ui.onNodeWithText("拍照").assertDoesNotExist()
            capture("advanced-active-" + method.name.lowercase())
            ui.runOnIdle { state.value = state.value.copy(status = AccessStatus.UNAVAILABLE) }
            ui.onNodeWithText("已激活").assertDoesNotExist()
            ui.onNodeWithText("未激活").assertIsDisplayed()
        }
        ui.runOnIdle { assertTrue(actions.isEmpty()) }
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun largeEnglishStatusLabelsFitWithoutAToggle() {
        NativeLanguage.resolve("en", "en")
        state.value = PrivilegeState(status = AccessStatus.READY)
        show(Md3eKit, 1.5f)
        for (label in listOf("Camera shutter", "Active")) {
            val layout = mutableListOf<TextLayoutResult>()
            ui.onNodeWithText(label, useUnmergedTree = true).performScrollTo()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layout)) }
            val text = layout.single()
            assertTrue(label, !text.didOverflowHeight)
            assertEquals(text.layoutInput.text.length, text.getLineEnd(text.lineCount - 1))
            for (line in 0 until text.lineCount) {
                assertTrue(label, !text.isLineEllipsized(line))
                assertTrue(label, text.getLineRight(line) - text.getLineLeft(line) <= text.size.width + 1f)
            }
        }
        ui.onNodeWithText("Test shutter").assertDoesNotExist()
        capture("advanced-status-en")
        ui.onNodeWithText("Disconnect").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(listOf(PrivilegeAction.DISCONNECT), actions)
            state.value = PrivilegeState()
        }
        ui.onNodeWithText("Inactive").performScrollTo().assertIsDisplayed()
    }
}
