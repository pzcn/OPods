package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PostureCalibrationTest {
    @get:Rule val ui = createComposeRule()
    private val originalEnglish = NativeLanguage.english
    private val writes = mutableListOf<Int>()
    private val vm = PodsViewModel { writes.add(it.getInt("value")) }

    @After fun restoreLanguage() {
        NativeLanguage.resolve(if (originalEnglish) "en" else "zh", "zh")
    }

    private fun report(
        active: Boolean = false, code: Int? = null, result: String = "", session: Long = 42L,
        worn: Boolean = true, id: Long = 1, reason: String = "postureCalibrating", failed: Boolean = false,
        step: Int = 0, completed: JSONObject? = null,
    ) {
        val control = json("value" to if (active) 1 else 0, "options" to listOf(0, 1))
        val posture = json("calibrating" to active, "calibrationCode" to code, "calibrated" to true,
            "activeStep" to step, "completedRange" to completed)
        val op = json("key" to "postureCalibrate", "value" to 1, "id" to id,
            "status" to if (failed) "failed" else "accepted", "reason" to reason)
        val device = json("verified" to true, "ready" to true, "controlsReady" to true,
            "controls" to json("postureCalibrate" to control,
                "postureDetect" to json("value" to step, "options" to (0..6).toList())), "posture" to posture,
            "parts" to listOf(json("wear" to 7), json("wear" to if (worn) 7 else 1)),
            "opOutcomes" to listOf(op), "result" to result)
        vm.accept(json("phase" to "connected", "address" to "AA", "id" to session, "device" to device))
    }

    private fun open(renderer: PodsKit = Md3eKit, page: Page = Page.Posture) {
        NativeLanguage.resolve("zh", "zh")
        report(code = 0, result = "postureCalibrated", id = 0)
        ui.setContent {
            val state = vm.state.collectAsState().value
            renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Off)) {
                val screen = Screen(state, vm, { _, _, done -> done(true) }, {}, {}, {})
                if (page != Page.Posture) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) { screen.HealthPage(page) }
                } else screen.Setting("postureCalibrate")
            }
        }
        if (page == Page.Mobility) return
        ui.onNodeWithText("水平校准").performClick()
        ui.onNodeWithText("开始校准").performClick()
    }

    @Test fun guidedAssessmentStartsWithCalibrationAndNeverSendsDirectionZeroForPreparation() {
        open(page = Page.MobilityFull)
        ui.onNodeWithText("向左转头").assertDoesNotExist()
        ui.mainClock.advanceTimeBy(3200)
        ui.runOnIdle { report(active = true) }
        ui.onNodeWithText("正在校准").assertIsDisplayed()
        ui.runOnIdle { report(code = 0, result = "postureCalibrated") }
        ui.onNodeWithText("完成").performClick()
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.onNodeWithText("开始 · 向左转头").assertIsDisplayed().assertIsEnabled().performClick()
        ui.runOnIdle { assertEquals(listOf(1, 5), writes) }
    }

    @Test fun singleMeasurementCalibratesBeforeSendingTheChosenDirection() {
        open(MiuixKit, Page.Mobility)
        val direction = ui.onNodeWithText("低头前屈")
        direction.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performScrollTo().assertIsEnabled().performClick()
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle { assertEquals(emptyList<Int>(), writes) }
        direction.performScrollTo().performClick()
        ui.onNodeWithText("开始校准").performClick()
        ui.mainClock.advanceTimeBy(3200)
        ui.runOnIdle { report(active = true) }
        ui.onNodeWithText("正在校准").assertIsDisplayed()
        ui.runOnIdle { report(code = 0, result = "postureCalibrated") }
        ui.runOnIdle { assertEquals(listOf(1), writes) }
        ui.onNodeWithText("开始 · 低头前屈").performClick()
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(1, 2), writes) }
        ui.runOnIdle { report(step = 2) }
        ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
        ui.runOnIdle { report(completed = json("step" to 2, "code" to 0, "angle" to 90)) }
        ui.onNodeWithText("重新校准并重测").performScrollTo().performClick()
        ui.onNodeWithText("开始校准").performClick()
        ui.mainClock.advanceTimeBy(3200)
        ui.runOnIdle { report(code = 0, id = 2, result = "postureCalibrated", reason = "postureCalibrated") }
        ui.onNodeWithText("开始 · 低头前屈").performClick()
        ui.runOnIdle { report(step = 2, id = 2) }
        ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
        ui.runOnIdle { report(id = 2, completed = json("step" to 2, "code" to 0, "angle" to 43)) }
        ui.onNodeWithText("向右转头").performScrollTo().performClick()
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(1, 2, 0, 1, 2, 0, 6), writes) }
    }

    @Test fun countdownActiveAndSuccessStayInsideDialogUntilDone() {
        open()
        fun inDialog(text: String) = ui.onNode(hasText(text) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        inDialog("3 秒后开始")
        ui.mainClock.advanceTimeBy(3200)
        inDialog("等待耳机响应")
        ui.runOnIdle {
            assertEquals(listOf(1), writes)
            report(active = true, result = "postureCalibrating")
        }
        inDialog("正在校准")
        ui.runOnIdle { report(code = 0, result = "postureCalibrated") }
        inDialog("校准完成")
        inDialog("完成").performClick()
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(1), writes) }
    }

    @Test fun refusalOverridesOldSuccessAndRetryCanFinishBeforeAck() {
        open(MiuixKit)
        ui.mainClock.advanceTimeBy(3200)
        ui.runOnIdle { report(code = 0, reason = "rejected", failed = true) }
        ui.onNodeWithText(failureLabel("rejected")).assertIsDisplayed()
        ui.onNodeWithText("重试").performClick()
        ui.mainClock.advanceTimeBy(3200)
        ui.onNodeWithText("等待耳机响应").assertIsDisplayed()
        ui.runOnIdle { report(code = 0, id = 2, result = "postureCalibrated", reason = "postureCalibrated") }
        ui.onNodeWithText("校准完成").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(1, 1), writes) }
    }

    @Test fun cancelBeforeAckStopsThePendingTask() {
        open()
        ui.mainClock.advanceTimeBy(3200)
        ui.onNodeWithText("取消").performClick()
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(1, 0), writes) }
    }

    @Test fun timeoutAfterAckDoesNotReuseAnEarlierCalibration() {
        open()
        ui.mainClock.advanceTimeBy(3200)
        ui.runOnIdle { report(active = true, result = "postureCalibrating") }
        ui.onNodeWithText("正在校准").assertIsDisplayed()
        ui.runOnIdle { report(result = "timeout") }
        ui.onNodeWithText(failureLabel("postureCalibrationTimeout")).assertIsDisplayed()
        ui.onNodeWithText("重试").assertIsEnabled()
        ui.runOnIdle { assertEquals(listOf(1), writes) }
    }

    @Test fun lostWearOrChangingSessionDuringCountdownCannotSendAStart() {
        open()
        ui.runOnIdle { report(worn = false) }
        ui.mainClock.advanceTimeBy(1200)
        ui.onNodeWithText("重试").assertIsNotEnabled()
        ui.runOnIdle { report() }
        ui.onNodeWithText("重试").performClick()
        ui.runOnIdle { report(session = 43L) }
        ui.mainClock.advanceTimeBy(3400)
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(emptyList<Int>(), writes) }
    }
}
