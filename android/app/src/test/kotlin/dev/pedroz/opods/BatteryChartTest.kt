package dev.pedroz.opods

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatteryChartTest {
    @get:Rule val ui = createComposeRule()

    private fun render(chart: BatteryHistory) {
        NativeLanguage.resolve("zh", "zh")
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false)) {
                BatteryChart(chart)
            }
        }
        ui.mainClock.advanceTimeBy(600)
    }

    @Test fun hiddenCaseOnlyReadingsDoNotStealTheEarbudCursor() {
        fun row(fresh: List<Boolean>, mode: String) = json(
            "time" to 1_750_000_000_000L, "session" to 1L, "elapsed" to 0L,
            "mode" to mode, "levels" to listOf(42, 65, 50), "fresh" to fresh,
        )
        val chart = batteryHistory(listOf(
            row(listOf(true, true, false), "call"), row(listOf(false, false, true), "idle"),
        ), 6, 1_750_000_000_000L)
        render(chart)
        ui.onNodeWithText("左耳 42%").assertIsDisplayed()
        ui.onNodeWithText("通话", substring = true).assertIsDisplayed()
        ui.onNodeWithText("充电盒").performClick()
        ui.onNodeWithText("充电盒 50%").assertIsDisplayed()
        ui.onNodeWithText("佩戴待机", substring = true).assertIsDisplayed()
        ui.onNodeWithText("充电盒").performClick()
        ui.onNodeWithText("左耳 42%").assertIsDisplayed()
    }

    @Test fun selectingADotKeepsTheTraceAndNeverBridgesAnEndRecord() {
        val now = 1_750_000_000_000L
        fun row(minute: Int, level: Int, mode: String) = json(
            "time" to now - (20 - minute) * 60_000L, "session" to 1L, "elapsed" to minute * 60_000L,
            "mode" to mode, "levels" to listOf(level, 65, 50), "fresh" to listOf(true, false, true),
        )
        val history = batteryHistory(listOf(
            row(0, 88, "normal"), row(10, 64, "call"), row(10, 64, "end"), row(20, 42, "normal"),
        ), 6, now)
        var passes = 0
        val readings = object : List<BatteryReading> by history.readings {
            override fun iterator(): Iterator<BatteryReading> {
                passes++
                return history.readings.iterator()
            }
        }
        // Zoom to the 20 minute fixture so each segment spans half of the plot.
        val chart = BatteryHistory(readings.first().time, history.end, readings)
        render(chart)
        ui.onNodeWithText("左耳 42%").assertIsDisplayed()
        // The first half is linked. The second half has only an isolated endpoint.
        fun traceY(color: Int): Int {
            val image = ui.onRoot().captureToImage().asAndroidBitmap()
            val x = image.width / 3
            val y = (0 until image.height).firstOrNull { image.getPixel(x, it) == color }
            assertTrue((0 until image.height).none { image.getPixel(image.width * 3 / 4, it) == color })
            return y ?: -1
        }
        val left = 0xFF2964CC.toInt()
        val case = 0xFF128062.toInt()
        val y = traceY(left)
        assertTrue(y >= 0)
        assertEquals(-1, traceY(case))
        val initialPasses = ui.runOnIdle { passes }
        ui.onRoot().performTouchInput { click(Offset(center.x, y.toFloat())) }
        ui.onNodeWithText("左耳 64%").assertIsDisplayed()
        ui.onNodeWithText("通话", substring = true).assertIsDisplayed()
        assertEquals(y, traceY(left))
        ui.runOnIdle { assertEquals("Moving the cursor must not rescan the traces", initialPasses, passes) }
        ui.onNodeWithText("充电盒").performClick()
        ui.onNodeWithText("充电盒 50%").assertIsDisplayed()
        assertTrue(traceY(case) >= 0)
    }
}
