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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class MobilityScreenTest {
    @get:Rule val ui = createComposeRule()

    @Test fun onlyTheMatchingDirectionCanSupplyAnAngleOrPeak() {
        assertEquals(listOf(2, 1, 3, 4, 5, 6), MobilityDirection.entries.map { it.step })
        val live = json("step" to 2, "angle" to -12.0, "code" to 0)
        val report = json("activeStep" to 2, "liveRange" to live, "peakAngle" to 68.0)
        val forward = MobilityDirection.Forward
        assertEquals(12.0, forward.angle(report))
        assertEquals(68.0, forward.peak(report))
        assertNull(MobilityDirection.Backward.angle(report))
        assertNull(MobilityDirection.Backward.peak(report))
        live.put("step", 1)
        assertNull(forward.angle(report))
        assertEquals(68.0, forward.peak(report))
        live.put("step", 2).put("code", 3)
        assertNull(forward.angle(report))
        live.put("code", 0).put("angle", 181)
        assertNull(forward.angle(report))
        assertNull(forward.peak(report.put("peakAngle", 181)))
    }

    @Test fun flexionAndExtensionSendDistinctCommandsAndSaveTheCorrectPeaks() {
        NativeLanguage.resolve("zh", "zh")
        val writes = mutableListOf<Int>()
        val vm = PodsViewModel { writes.add(it.getInt("value")) }
        var saved: JSONObject? = null
        val dispatch: Dispatch = { method, payload, done ->
            if (method == "saveMobility") saved = payload
            done(true)
        }
        fun report(step: Int, peak: Double? = null) {
            val posture = json("activeStep" to step, "peakAngle" to peak,
                "liveRange" to json("code" to 0, "angle" to 12, "step" to step))
            val control = json("value" to step, "options" to (0..6).toList())
            val device = json("verified" to true, "ready" to true, "controlsReady" to true,
                "controls" to json("postureDetect" to control), "posture" to posture,
                "parts" to listOf(json("wear" to 7), json("wear" to 7)))
            vm.accept(json("phase" to "connected", "address" to "AA", "id" to 42L, "device" to device))
        }
        vm.environment(json("selectedDevice" to "AA", "savedDevices" to listOf(json("address" to "AA"))))
        report(0)
        ui.setContent {
            val state = vm.state.collectAsState().value
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Screen(state, vm, dispatch, {}, {}, {}).HealthPage(Page.Mobility)
                }
            }
        }
        fun measure(label: String, step: Int, peak: Int) {
            ui.onNodeWithText(label).performScrollTo().performClick()
            ui.runOnIdle {
                assertEquals(step, writes.last())
                report(step, peak.toDouble())
            }
            ui.onNodeWithText("峰值 $peak°").assertExists()
            val finish = ui.onNodeWithText("结束检测").performScrollTo()
            if (step == 2) {
                // A final Bluetooth report and a tap can share the same main-loop
                // turn, before Compose has rendered the latest peak.
                val click = requireNotNull(finish.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
                ui.runOnIdle {
                    report(step, 73.0)
                    assertTrue(click())
                }
            } else finish.performClick()
            ui.runOnIdle { report(0) }
        }
        measure("低头前屈", 2, 68)
        measure("仰头后伸", 1, 37)
        ui.onNodeWithText("保存记录").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(listOf(2, 0, 1, 0), writes)
            val record = requireNotNull(saved)
            assertEquals(73, record.getInt("forward"))
            assertEquals(37, record.getInt("backward"))
            assertFalse(record.has("leftTilt"))
        }
    }
}
