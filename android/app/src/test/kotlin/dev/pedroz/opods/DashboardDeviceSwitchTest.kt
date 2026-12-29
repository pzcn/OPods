package dev.pedroz.opods

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardDeviceSwitchTest {
    @get:Rule val ui = createComposeRule()

    @Test fun switchOnDashboard() = checkSwitch(MiuixKit)

    @Config(qualifiers = "w1120dp-h800dp-land-mdpi")
    @Test fun switchOnSplitDashboard() = checkSwitch(Md3eKit)

    private fun checkSwitch(renderer: PodsKit) {
        NativeLanguage.resolve("zh", "zh")
        val vm = PodsViewModel {}
        val cards = listOf("codec", "batteryTrend")
        fun select(address: String) = vm.environment(json(
            ONBOARDING_COMPLETE to true, "selectedDevice" to address, "playbackEffects" to false,
            "savedDevices" to listOf(json("address" to "AA"), json("address" to "BB")),
            "dashboards" to json("AA" to cards, "BB" to cards),
        ))
        fun frame(address: String, model: String, ready: Boolean, vararg levels: Int) = json(
            "id" to if (address == "AA") 11L else 12L, "phase" to "connected", "address" to address,
            "playing" to !ready, "device" to json(
                "model" to "OPPO $model", "firmware" to "$address-01", "verified" to true, "ready" to true,
                "controlsReady" to ready, "parts" to levels.map { json("percent" to it) },
            ),
        )
        val history = HealthHistory(power = listOf(json("time" to System.currentTimeMillis() - 1000L,
            "levels" to listOf(71, 72, 73), "fresh" to listOf(true, true, true))))
        val dispatch: Dispatch = { method, args, done ->
            if (method == "powerHistory") done(if (args.str("address") == "AA") history else HealthHistory())
            else done(true)
        }
        select("AA")
        vm.accept(frame("AA", "Alpha", true, 81, 82, 83))
        ui.setContent { OPodsApp(vm, dispatch, renderer) }
        val historyLabel = ui.onNodeWithContentDescription("充电盒 最近一次电量 73%", useUnmergedTree = true)
        historyLabel.assertExists()
        ui.onNodeWithText("固件 AA-01").assertIsDisplayed()
        ui.onNodeWithText("83%").assertIsDisplayed()
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle {
                select("BB")
                vm.accept(frame("BB", "Pending", false, 41, 42))
            }
            ui.mainClock.advanceTimeBy(64)
            // Only the old title and model may remain during the outgoing fade.
            ui.onNodeWithText("Alpha").assertIsDisplayed()
            ui.onNodeWithText("正在同步…").assertIsDisplayed()
            ui.onNodeWithText("正在播放").assertDoesNotExist()
            for (value in listOf("81%", "82%", "83%", "上次", "固件 AA-01")) {
                ui.onNodeWithText(value).assertDoesNotExist()
            }
            historyLabel.assertDoesNotExist()
            ui.onNodeWithText("41%").assertIsDisplayed()
            ui.onNodeWithText("固件 BB-01").assertIsDisplayed()

            // The target can finish identification before its model fades in.
            ui.runOnIdle { vm.accept(frame("BB", "Beta", true, 41, 42, 43)) }
            ui.mainClock.advanceTimeBy(360)
            ui.onNodeWithText("Beta").assertIsDisplayed()
            ui.onNodeWithContentDescription("OPPO Beta").assertIsDisplayed()
            ui.onNodeWithText("Alpha").assertDoesNotExist()
            ui.onNodeWithContentDescription("OPPO Alpha").assertDoesNotExist()
            ui.onNodeWithText("Pending").assertDoesNotExist()
            ui.onNodeWithText("正在同步…").assertDoesNotExist()
            ui.onNodeWithText("已连接").assertIsDisplayed()
            ui.onNodeWithText("43%").assertIsDisplayed()
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }
}
