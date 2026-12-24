package dev.pedroz.opods

import android.app.Application
import androidx.compose.ui.geometry.Offset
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
@Config(sdk = [35], application = Application::class)
class NoiseCardTest {
    @get:Rule val ui = createComposeRule()
    private val sent = mutableListOf<Int>()
    private val options = listOf(5, 7, 4, 8, 3, 1, 2, 6)

    private fun show() {
        NativeLanguage.resolve("zh", "zh")
        val vm = PodsViewModel { sent.add(it.getInt("value")) }
        val anc = json("value" to 7, "options" to options)
        vm.accept(json("phase" to "preview", "id" to 12L, "device" to json(
            "ready" to true, "verified" to true, "controlsReady" to true, "controls" to json("anc" to anc))))
        val screen = Screen(vm.state.value, vm, { _, _, _ -> }, {}, {}, {})
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(0xff006d61), "vivid", false, "")) {
                screen.NoiseCard()
            }
        }
    }

    @Test fun railOrdersOnlySupportedManualModes() {
        assertEquals(listOf(2, 1, 3, 8, 4), noiseStops(options))
        assertEquals(listOf(6, 1, 5), noiseStops(listOf(5, 1, 6)))
        assertEquals(listOf(2, 1), noiseStops(listOf(10, 1, 2)))
    }

    @Test fun onlyReleasedHorizontalDragCommits() {
        show()
        val slider = ui.onNodeWithContentDescription("降噪档位")
        slider.performTouchInput {
            down(center)
            moveTo(Offset(width * .1f, center.y))
            cancel()
        }
        slider.performTouchInput {
            down(center)
            moveTo(Offset(width * .9f, center.y))
        }
        ui.runOnIdle { assertTrue(sent.isEmpty()) }
        slider.performTouchInput { up() }
        ui.runOnIdle { assertEquals(listOf(4), sent) }
    }

    @Test fun voiceBoostIsReachableFromModeList() {
        show()
        ui.onNodeWithText("降噪控制").performClick()
        ui.onNodeWithText("人声增强").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf(6), sent) }
    }
}
