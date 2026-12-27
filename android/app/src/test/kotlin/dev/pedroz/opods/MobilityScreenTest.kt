package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class MobilityScreenTest {
    @get:Rule val ui = createComposeRule()

    @Test fun onlyMatchingSuccessReportsSupplySignedDegreesTruncatedTowardZero() {
        assertEquals(listOf(2, 1, 3, 4, 5, 6), MobilityDirection.entries.map { it.step })
        val live = json("step" to 2, "angle" to -12.9, "code" to 0)
        val report = json("activeStep" to 2, "liveRange" to live)
        val forward = MobilityDirection.Forward
        assertEquals(-12, forward.liveReport(report)?.reportedAngle())
        assertNull(MobilityDirection.Backward.liveReport(report))
        live.put("step", 1)
        assertNull(forward.liveReport(report))
        live.put("step", 2).put("code", 3)
        assertNull(live.reportedAngle())
        live.put("code", 0).put("angle", 181)
        assertNull(live.reportedAngle())
        live.put("code", 1).put("angle", 90)
        assertNull(live.reportedAngle())
        live.put("code", 10).put("angle", 0)
        assertNull(live.reportedAngle())
    }

    private val writes = mutableListOf<Int>()
    private val vm = PodsViewModel { writes.add(it.getInt("value")) }
    private var saved: JSONObject? = null

    private fun report(step: Int, code: Int? = 0, angle: Double = 12.0,
                       completed: JSONObject? = null) {
        val live = code?.let { json("code" to it, "angle" to angle, "step" to step) }
        val posture = json("activeStep" to step, "liveRange" to live, "completedRange" to completed)
        val control = json("value" to step, "options" to (0..6).toList())
        val device = json("verified" to true, "ready" to true, "controlsReady" to true,
            "controls" to json("postureDetect" to control), "posture" to posture,
            "parts" to listOf(json("wear" to 7), json("wear" to 7)))
        vm.accept(json("phase" to "connected", "address" to "AA", "id" to 42L, "device" to device))
    }

    private fun open(page: Page = Page.Mobility, renderer: PodsKit = MiuixKit, records: List<JSONObject> = emptyList()) {
        NativeLanguage.resolve("zh", "zh")
        val dispatch: Dispatch = { method, payload, done ->
            if (method == "saveMobility") saved = payload
            done(if (method == "postureHistory") HealthHistory(mobility = records) else true)
        }
        vm.environment(json("selectedDevice" to "AA", "savedDevices" to listOf(json("address" to "AA"))))
        report(0)
        ui.setContent {
            val state = vm.state.collectAsState().value
            renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Off)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Screen(state, vm, dispatch, {}, {}, {}).HealthPage(page)
                }
            }
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun resultGuideDoesNotGradeDuringMotionOrChangeTheRecordedAngle() {
        open()
        ui.onNodeWithText("低头前屈").performScrollTo().performClick()
        ui.runOnIdle { report(2, code = null) }
        ui.onNodeWithText("成人活动度参考").assertDoesNotExist()
        ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
        ui.runOnIdle { report(0, completed = json("step" to 2, "code" to 0, "angle" to 45)) }
        ui.onNodeWithText("参考范围内 · 40–55°").assertExists()
        ui.onNodeWithText("检测结果").assertExists()
        ui.onNodeWithText("成人活动度参考").performScrollTo().performClick()
        ui.onNodeWithText("活动度解读").assertExists()
        ui.onNodeWithText("参考区间").assertExists()
        ui.onNodeWithText("查看研究").assertHasClickAction()
        ui.onNodeWithText("60°").assertExists()
        ui.onNodeWithText("左右对称性").assertDoesNotExist()
        ui.onNodeWithText("50–59").performClick()
        ui.onNodeWithText("53°").assertExists()
        ui.onNodeWithText("60°").assertDoesNotExist()
        ui.onNodeWithText("完成").assertIsDisplayed().performClick()
        ui.onNodeWithText("保存记录").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(45, requireNotNull(saved).getInt("forward")) }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w340dp-h660dp-xhdpi")
    @Test fun historyGuideComparesOnlyMatchingPairsWithoutChangingStoredValues() {
        val record = json("rotateLeft" to 70, "rotateRight" to 81, "leftTilt" to 36, "rightTilt" to 0)
        open(Page.MobilityHistory, Md3eKit, listOf(record))
        ui.onNodeWithText("成人活动度参考").performScrollTo().performClick()
        ui.onNodeWithText("参考区间").assertExists()
        ui.onNodeWithText("查看研究").performScrollTo().assertIsDisplayed().assertHasClickAction()
        ui.onNodeWithText("转头左右相差 11° · 轻微不对称").assertExists()
        ui.onNodeWithText("侧屈左右相差", substring = true).assertDoesNotExist()
        ui.onNodeWithText("部分角度无法比较", substring = true).assertExists()
        ui.onNodeWithText("完成").assertIsDisplayed().performClick()
        ui.runOnIdle {
            assertNull(saved)
            assertEquals(0, record.getInt("rightTilt"))
            assertTrue(writes.isEmpty())
        }
    }

    @Test fun x3TimeoutAndNinetyDegreeFailureDoNotCreateReadings() {
        open()
        ui.onNodeWithText("低头前屈").performScrollTo().performClick()
        ui.runOnIdle { report(2, code = 10, angle = 0.0) }
        ui.runOnIdle {
            assertEquals(listOf(2, 0), writes)
            report(0, completed = json("step" to 2, "code" to 10, "angle" to 0))
        }
        ui.onNodeWithText("检测超时，请回正后重试。").assertExists()
        ui.onNodeWithText("保存记录").assertIsNotEnabled()
        ui.onNodeWithText("重试 · 低头前屈").performScrollTo().performClick()
        ui.runOnIdle { report(2, code = 1, angle = 90.0) }
        ui.runOnIdle {
            assertEquals(listOf(2, 0, 2, 0), writes)
            report(0, completed = json("step" to 2, "code" to 1, "angle" to 90))
        }
        ui.onNodeWithText("检测失败，请回正后重试。").assertExists()
        ui.onNodeWithText("90°").assertDoesNotExist()
        ui.onNodeWithText("保存记录").assertIsNotEnabled()
        ui.runOnIdle { assertNull(saved) }
    }

    @Test fun oneShotResultCanArriveAfterTimedStopWithoutAnyLiveReading() {
        open(Page.MobilityFull)
        ui.onNodeWithText("开始 · 向左转头").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
        ui.runOnIdle {
            assertEquals(listOf(5), writes)
            report(5, code = null)
        }
        ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
        ui.runOnIdle {
            assertEquals(listOf(5, 0), writes)
            report(0)
        }
        ui.onNodeWithText("向左转头 · 正在读取结果").assertExists()
        ui.mainClock.advanceTimeBy(450)
        ui.runOnIdle { report(0, completed = json("step" to 5, "code" to 0, "angle" to 51.0)) }
        ui.onNodeWithText("下一项 · 向右转头").assertDoesNotExist()
        ui.onNodeWithText("向左转头 · 51°").assertExists()
        ui.mainClock.advanceTimeBy(mobilityResetMillis + 100)
        ui.onNodeWithText("平视前方，等待下一项").assertExists()
        ui.runOnIdle { assertEquals(listOf(5, 0), writes) }
        ui.onNodeWithText("暂停评估").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(4200)
        ui.runOnIdle { assertEquals(listOf(5, 0), writes) }
        ui.onNodeWithText("继续评估").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(6, writes.last())
            report(6, code = null)
        }
        ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
        ui.runOnIdle { report(0, completed = json("step" to 6, "code" to 0, "angle" to 46.5)) }
        ui.onNodeWithText("向右转头 · 46°").assertExists()
        ui.onNodeWithText("保存记录").assertIsNotEnabled()
        ui.runOnIdle {
            assertNull(saved)
            assertEquals(listOf(5, 0, 6, 0), writes)
        }
    }

    @Test fun successfulNinetyDegreeFlexionRequiresConfirmationBeforeItCanBeSaved() {
        open()
        ui.onNodeWithText("低头前屈").performScrollTo().performClick()
        ui.runOnIdle { report(2, code = null) }
        ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
        ui.runOnIdle { report(0, completed = json("step" to 2, "code" to 0, "angle" to 90.0)) }
        ui.onNodeWithText("原始角度为 90.0°", substring = true).assertExists()
        ui.onNodeWithText("保存记录").assertIsNotEnabled()
        ui.onNodeWithText("保留本次读数").performScrollTo().performClick()
        ui.onNodeWithText("高于参考", substring = true).assertDoesNotExist()
        ui.onNodeWithText("保存记录").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(90, requireNotNull(saved).getInt("forward")) }
    }

    @Test fun reviewBlocksAutomaticAdvanceUntilTheUserAcceptsOrRetriesFlexion() {
        open(Page.MobilityFull)
        ui.onNodeWithText("开始 · 向左转头").performScrollTo().performClick()
        for (step in listOf(5, 6, 2)) {
            ui.runOnIdle { report(step, code = null) }
            ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
            ui.runOnIdle { report(0, completed = json("step" to step, "code" to 0, "angle" to 90.0)) }
            ui.mainClock.advanceTimeBy(4200)
        }
        ui.runOnIdle { assertEquals(listOf(5, 0, 6, 0, 2, 0), writes) }
        ui.onNodeWithText("重新检测").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(2, writes.last()) }
    }

    @Test fun missingResultTimesOutAndCannotBeRevivedByAnotherDirection() {
        open()
        ui.onNodeWithText("低头前屈").performScrollTo().performClick()
        ui.runOnIdle { report(2, angle = 19.0) }
        ui.onNodeWithText("19°").assertDoesNotExist()
        ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
        ui.runOnIdle {
            assertEquals(listOf(2, 0), writes)
            report(0, completed = json("step" to 1, "code" to 0, "angle" to 49.0))
        }
        ui.mainClock.advanceTimeBy(2200)
        ui.onNodeWithText("耳机未返回结果，请重试。").assertExists()
        ui.runOnIdle { report(0, completed = json("step" to 2, "code" to 0, "angle" to 44.0)) }
        ui.onNodeWithText("重试 · 低头前屈").assertExists()
        ui.onNodeWithText("保存记录").assertIsNotEnabled()
    }

    @Test fun errorCodesShowGuidanceAndNeverSaveASyntheticReading() {
        open()
        ui.onNodeWithText("向左转头").performScrollTo().performClick()
        ui.runOnIdle { report(5, code = 4, angle = 44.0) }
        ui.onNodeWithText("方向不符", substring = true).assertExists()
        ui.runOnIdle { assertEquals(listOf(5, 0), writes) }
        ui.runOnIdle { report(0, completed = json("step" to 2, "code" to 0, "angle" to 40)) }
        ui.onNodeWithText("重试 · 向左转头").assertExists()
        ui.onNodeWithText("保存记录").assertIsNotEnabled()
        ui.runOnIdle { assertNull(saved) }
    }

    @Test fun aTimedOutRemeasurementCannotSaveTheOldOrPartialAngle() {
        open()
        ui.onNodeWithText("低头前屈").performScrollTo().performClick()
        ui.runOnIdle { report(2, code = null) }
        ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
        ui.runOnIdle { report(0, completed = json("step" to 2, "code" to 0, "angle" to 39)) }
        ui.onNodeWithText("保存记录").assertIsEnabled()
        ui.onNode(hasText("低头前屈") and hasClickAction()).performScrollTo().performClick()
        ui.runOnIdle { report(2, angle = 23.0) }
        ui.onNodeWithText("23°").assertDoesNotExist()
        ui.onNodeWithText("结束检测").performScrollTo().performClick()
        ui.runOnIdle { report(0, completed = json("step" to 2, "code" to 10, "angle" to 0)) }
        ui.onNodeWithText("检测超时，请回正后重试。").assertExists()
        ui.onNodeWithText("重试 · 低头前屈").assertExists()
        ui.onNodeWithText("保存记录").assertIsNotEnabled()
        ui.onNodeWithText("39°").assertDoesNotExist()
        ui.onNodeWithText("23°").assertDoesNotExist()
    }

    @Test fun fullAssessmentCanCompleteSixSingleReportDirectionsWithOneSave() {
        open(Page.MobilityFull)
        ui.onNodeWithText("开始 · 向左转头").performScrollTo().performClick()
        val samples = listOf(58.7, 54.9, 40.0, 36.0, 25.0, 28.0)
        assessmentOrder.forEachIndexed { index, direction ->
            if (index != 0) ui.mainClock.advanceTimeBy(mobilityResetMillis + 2200)
            ui.runOnIdle {
                assertEquals(direction.step, writes.last())
                report(direction.step, code = null)
            }
            ui.mainClock.advanceTimeBy(mobilityMotionMillis + 200)
            ui.runOnIdle {
                assertEquals(0, writes.last())
                report(0, completed = json("step" to direction.step, "code" to 0, "angle" to samples[index]))
            }
        }
        ui.onNodeWithText("6/6 项").assertExists()
        ui.runOnIdle { assertNull(saved) }
        ui.onNodeWithText("保存记录").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(listOf(5, 0, 6, 0, 2, 0, 1, 0, 3, 0, 4, 0), writes)
            assertEquals(listOf(40.0, 36.0, 25.0, 28.0, 58.0, 54.0), mobilityKeys.map { requireNotNull(saved).getDouble(it) })
        }
    }

    @Test fun onlyOneFailedDirectionMayBeSkippedAfterThreeReports() {
        open(Page.MobilityFull)
        ui.onNodeWithText("开始 · 向左转头").performScrollTo().performClick()
        for (step in listOf(5, 6)) {
            if (step == 6) ui.mainClock.advanceTimeBy(2200)
            repeat(3) { attempt ->
                if (attempt > 0) ui.onNodeWithText("重试 · ", substring = true).performScrollTo().performClick()
                ui.runOnIdle {
                    assertEquals(step, writes.last())
                    report(step, code = 10, angle = 0.0)
                }
                ui.runOnIdle {
                    assertEquals(0, writes.last())
                    report(0, completed = json("step" to step, "code" to 10, "angle" to 0))
                }
            }
        }
        ui.onNodeWithText("已跳过").assertExists()
        ui.onNodeWithText("重试 · 向右转头").assertExists()
        ui.onNodeWithText("保存记录").assertIsNotEnabled()
        ui.runOnIdle { assertNull(saved) }
    }

    @Test fun lastReportedDegreesReplaceEarlierLargerValuesWithoutRoundingOrChangingSign() {
        open()
        fun measure(label: String, step: Int, value: Double) {
            ui.onNodeWithText(label).performScrollTo().performClick()
            ui.runOnIdle {
                assertEquals(step, writes.last())
                report(step, angle = 68.0)
            }
            ui.onNodeWithText("峰值", substring = true).assertDoesNotExist()
            val finish = ui.onNodeWithText("结束检测").performScrollTo()
            if (step == 2) {
                // A final Bluetooth report and a tap can share the same main-loop
                // turn, before Compose has rendered the latest report.
                val click = requireNotNull(finish.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
                ui.runOnIdle {
                    report(step, angle = value)
                    assertTrue(click())
                }
            } else finish.performClick()
            ui.runOnIdle {
                report(0, completed = json("step" to step, "code" to 0, "angle" to value))
            }
        }
        measure("低头前屈", 2, 31.9)
        measure("仰头后伸", 1, -37.8)
        ui.onNodeWithText("保存记录").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(listOf(2, 0, 1, 0), writes)
            val record = requireNotNull(saved)
            assertEquals(31, record.getInt("forward"))
            assertEquals(-37, record.getInt("backward"))
            assertFalse(record.has("leftTilt"))
        }
    }
}
