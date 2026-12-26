package dev.pedroz.opods

import android.app.Application
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import org.json.JSONArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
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
class AudioMotionTest {
    @get:Rule val ui = createComposeRule()

    private fun change(block: () -> Unit) = ui.runOnUiThread {
        block()
        Snapshot.sendApplyNotifications()
    }

    @Test fun eqInterpolatesOnlyCompatibleCurvesAndNeverLagsBehindDragging() {
        val bands = mutableStateOf(listOf(125, 500, 2000))
        val gains = mutableStateOf(listOf(-6, 0, 6))
        val dragging = mutableStateOf(false)
        lateinit var displayed: State<FloatArray>
        ui.setContent { displayed = animatedEqGains(bands.value, gains.value, -6..6, dragging.value) }
        ui.mainClock.autoAdvance = false
        fun check(vararg values: Float) = ui.runOnIdle { assertArrayEquals(values, displayed.value, .001f) }
        check(-6f, 0f, 6f)
        change { gains.value = listOf(6, 0, -6) }
        ui.mainClock.advanceTimeBy(128)
        ui.runOnIdle {
            val gain = displayed.value[0]
            assertTrue("Expected a mid-transition gain, got $gain", gain > -6f && gain < 6f)
        }
        change {
            dragging.value = true
            gains.value = listOf(3, 1, -4)
        }
        ui.mainClock.advanceTimeByFrame()
        check(3f, 1f, -4f)
        change {
            dragging.value = false
            gains.value = listOf(0, 0, 0)
        }
        ui.mainClock.advanceTimeBy(320)
        check(0f, 0f, 0f)
        change {
            bands.value = listOf(80, 320, 1000)
            gains.value = listOf(4, -2, 1)
        }
        ui.mainClock.advanceTimeByFrame()
        check(4f, -2f, 1f)
    }

    @Test fun onlyNewGoldenResultsExpandAndRecompositionDoesNotReplay() {
        fun result() = JSONArray("[[-35,-19,-11,-19,-25,-35],[-25,-11,3,7,-5,-19]]")
        val gains = mutableStateOf(result())
        val reveal = mutableStateOf(false)
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false)) {
                Radar(gains.value, reveal = reveal.value)
            }
        }
        ui.mainClock.autoAdvance = false
        fun image() = ui.onRoot().captureToImage().asAndroidBitmap()
        val saved = image()
        change { reveal.value = true }
        ui.mainClock.advanceTimeBy(160)
        assertFalse(saved.sameAs(image()))
        ui.mainClock.advanceTimeBy(480)
        assertTrue(saved.sameAs(image()))
        change { gains.value = result() }
        ui.mainClock.advanceTimeBy(100)
        assertTrue(saved.sameAs(image()))
    }
}
