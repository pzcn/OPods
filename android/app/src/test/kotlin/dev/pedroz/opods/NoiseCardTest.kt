package dev.pedroz.opods

import android.app.Application
import androidx.compose.runtime.collectAsState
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
    private val x4 = listOf(5, 7, 4, 8, 3, 10, 11, 12, 13, 1, 2)
    private val vm = PodsViewModel { sent.add(it.getInt("value")) }

    private fun report(mode: Int, available: List<Int> = options) {
        val anc = json("value" to mode, "options" to available)
        vm.accept(json("phase" to "preview", "id" to 12L, "device" to json(
            "ready" to true, "verified" to true, "controlsReady" to true, "controls" to json("anc" to anc))))
    }

    private fun show() {
        NativeLanguage.resolve("zh", "zh")
        report(7)
        ui.setContent {
            val screen = Screen(vm.state.collectAsState().value, vm, { _, _, _ -> }, {}, {}, {})
            MiuixKit.Theme(Appearance(false, Color(0xff006d61), "vivid", false)) {
                screen.NoiseCard()
            }
        }
    }

    @Test fun familyEntryPreservesTheHeadsetSetting() {
        assertEquals(5, noiseTarget(5, options, 8))
        assertEquals(8, noiseTarget(5, options - 5, 8))
        assertEquals(7, noiseTarget(5, options - 5, null))
        assertEquals(2, noiseTarget(2, options, null))
        assertEquals(6, noiseTarget(2, options - 2, null))
        assertEquals(null, noiseTarget(10, options, null))
        assertEquals(10, noiseTarget(10, x4, 13))
        assertEquals(12, noiseTarget(10, x4 - 10, 7))
        assertEquals(13, noiseTarget(10, x4 - 10, 13))
        assertEquals(7, noiseTarget(5, x4 - 5, 13))
    }

    @Test fun onlyReleasedHorizontalDragCommits() {
        show()
        val segments = ui.onNodeWithContentDescription("降噪档位")
        segments.performTouchInput {
            down(Offset(width / 6f, center.y))
            moveTo(Offset(width * .85f, center.y))
            cancel()
        }
        segments.performTouchInput {
            down(Offset(width / 6f, center.y))
            moveTo(Offset(width * .85f, center.y))
        }
        ui.runOnIdle { assertTrue(sent.isEmpty()) }
        segments.performTouchInput { up() }
        ui.runOnIdle { assertEquals(listOf(2), sent) }
    }

    @Test fun switchingFamiliesReplacesOnlyTheSecondRow() {
        show()
        ui.onNodeWithText("智能").assertIsSelected()
        ui.onNodeWithText("降噪").performClick()
        ui.onNodeWithText("深度").performClick()
        ui.runOnIdle {
            assertEquals(listOf(4), sent)
            report(1)
        }
        ui.onNodeWithText("降噪强度").assertDoesNotExist()
        ui.onNodeWithText("通透").performClick()
        ui.runOnIdle {
            assertEquals(listOf(4, 2), sent)
            report(2)
        }
        ui.onNodeWithText("通透模式").assertExists()
        ui.onNodeWithText("标准").assertIsSelected()
        ui.onNodeWithText("人声增强").performClick()
        ui.runOnIdle { assertEquals(listOf(4, 2, 6), sent) }
    }

    @Test fun detailsFadeOutInsteadOfDisappearingOnTheFirstFrame() {
        show()
        ui.onNodeWithText("降噪强度").assertExists()
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { report(1) }
        ui.mainClock.advanceTimeBy(80)
        ui.onNodeWithText("降噪强度").assertExists()
        ui.mainClock.advanceTimeBy(220)
        ui.onNodeWithText("降噪强度").assertDoesNotExist()
        ui.mainClock.autoAdvance = true
    }

    @Test fun unknownModesAreNeverOfferedBesideAdaptiveOrInThePicker() {
        show()
        ui.onNodeWithText("自适应").assertDoesNotExist()
        ui.runOnIdle { report(1, listOf(1, 2, 5, 10, 99)) }
        ui.onNodeWithText("自适应").performClick()
        ui.runOnIdle { report(10, listOf(1, 2, 5, 10, 99)) }
        ui.onNodeWithText("自适应降噪范围").assertDoesNotExist()
        ui.onNodeWithText("模式 99").assertDoesNotExist()
        ui.onNodeWithText("降噪控制").performClick()
        ui.onNodeWithText("模式 99").assertDoesNotExist()
        ui.onNode(hasText("关闭") and hasAnyAncestor(isDialog())).performClick()
        ui.runOnIdle { assertEquals(listOf(10, 1), sent) }
    }

    @Test fun unknownCurrentDoesNotSelectOffAndOnlyKnownTargetsCanBeSent() {
        show()
        ui.runOnIdle { report(99, listOf(99)) }
        ui.onNodeWithText("暂无可用模式").assertIsDisplayed()
        ui.onNodeWithText("模式 99").assertDoesNotExist()
        ui.runOnIdle { report(99, listOf(99, 1, 2, 5)) }
        ui.onNodeWithText("关闭").assertIsNotSelected().performClick()
        ui.runOnIdle { assertEquals(listOf(1), sent) }
        assertEquals(null, noiseTarget(99, listOf(99)))
    }

    @Test fun adaptiveLevelsOnlyAppearUnderAdaptiveAndKeepTheirModeIds() {
        show()
        ui.runOnIdle { report(7, x4) }
        for (id in 11..13) ui.onNodeWithText("模式 $id").assertDoesNotExist()
        ui.onNodeWithText("更少噪音").assertDoesNotExist()
        ui.onNodeWithText("自适应").performClick()
        ui.runOnIdle { report(13, x4) }
        ui.onNodeWithText("自适应").assertIsSelected()
        ui.onNodeWithText("自适应降噪范围").assertIsDisplayed()
        ui.onNodeWithText("降噪强度").assertDoesNotExist()
        ui.onNodeWithText("更多噪音").assertIsSelected()
        for ((id, text) in listOf(11 to "更少噪音", 12 to "标准", 13 to "更多噪音")) {
            ui.onNodeWithText(text).performClick()
            ui.runOnIdle { report(id, x4) }
            ui.onNodeWithText(text).assertIsSelected()
        }
        ui.onNodeWithText("关闭").performClick()
        ui.runOnIdle {
            assertEquals(listOf(10, 11, 12, 13, 1), sent)
            report(1, x4)
        }
        ui.onNodeWithText("自适应降噪范围").assertDoesNotExist()
        ui.onNodeWithText("标准").assertDoesNotExist()
    }

    @Test fun adaptiveRangeUsesOnlyReportedChoicesAndNamesThemInThePicker() {
        show()
        ui.runOnIdle { report(11, listOf(1, 2, 5, 10, 11, 13)) }
        ui.onNodeWithText("更少噪音").assertIsSelected()
        ui.onNodeWithText("标准").assertDoesNotExist()
        ui.onNodeWithText("降噪控制").performClick()
        ui.onNodeWithText("自适应 · 更多噪音").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf(13), sent) }
    }

    @Test fun voiceBoostIsReachableFromModeList() {
        show()
        ui.onNodeWithText("降噪控制").performClick()
        ui.onNodeWithText("人声增强").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf(6), sent) }
    }
}
