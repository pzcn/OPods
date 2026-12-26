package dev.pedroz.opods

import android.app.Application
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class NoiseStrengthShortcutTest {
    @get:Rule val ui = createComposeRule()
    private val writes = mutableListOf<Int>()
    private val vm = PodsViewModel { writes += it.getInt("value") }

    private fun report(mode: Int, options: List<Int> = listOf(1, 2, 5, 3, 4), busy: Boolean = false) {
        val anc = json("value" to mode, "options" to options)
        vm.accept(json("phase" to "preview", "id" to 12L, "device" to json(
            "ready" to true, "verified" to true, "controlsReady" to true,
            "busy" to if (busy) "anc" else null, "controls" to json("anc" to anc))))
    }

    private fun show(mode: Int, renderer: PodsKit, home: Boolean = true) {
        NativeLanguage.resolve("zh", "zh")
        report(mode)
        ui.setContent {
            val screen = Screen(vm.state.collectAsState().value, vm, { _, _, _ -> }, {}, {}, {})
            renderer.Theme(Appearance(false, Color(0xff006d61), "", false, GlassMode.Off)) {
                screen.NoiseCard(compactHeading = home)
            }
        }
    }

    @Test fun transparencyToExplicitLevelSendsOnlyOneRequest() {
        show(2, MiuixKit)
        ui.onNodeWithText("选择降噪强度").performTouchInput { click() }
        ui.onNodeWithText("轻度").assertExists()
        ui.onNodeWithText("智能").assertDoesNotExist()
        ui.runOnIdle { assertTrue(writes.isEmpty()) }
        ui.onNodeWithText("深度").performClick()
        ui.runOnIdle {
            assertEquals(listOf(4), writes)
            report(4)
        }
        ui.onNodeWithText("选择降噪强度").assertDoesNotExist()
        ui.onNodeWithText("深度").assertIsSelected()
    }

    @Config(qualifiers = "w280dp-h620dp-xhdpi")
    @Test fun narrowShortcutClosesWhenBusyAndHidesWithoutMultipleLevels() {
        show(1, Md3eKit)
        ui.onNodeWithContentDescription("选择降噪强度").performClick()
        ui.onNodeWithText("深度").assertExists()
        ui.runOnIdle { report(1, busy = true) }
        ui.onNodeWithText("深度").assertDoesNotExist()
        ui.onNodeWithContentDescription("选择降噪强度").assertDoesNotExist()
        ui.runOnIdle { report(1, options = listOf(1, 5, 4)) }
        ui.onNodeWithContentDescription("选择降噪强度").assertDoesNotExist()
        ui.runOnIdle { assertTrue(writes.isEmpty()) }
    }

    @Test fun controlPageKeepsExistingModePicker() {
        show(1, Md3eKit, home = false)
        ui.onNodeWithText("选择降噪强度").assertDoesNotExist()
        ui.onNodeWithText("降噪控制").performClick()
        ui.onNodeWithText("深度").performClick()
        ui.runOnIdle { assertEquals(listOf(4), writes) }
    }
}
