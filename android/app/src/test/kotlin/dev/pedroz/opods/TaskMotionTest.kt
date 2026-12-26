package dev.pedroz.opods

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h600dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TaskMotionTest {
    @get:Rule val ui = createComposeRule()

    @Test fun pendingCommandsDoNotAdvertisePlayback() {
        fun state(actual: Int, pending: Int? = null, side: String = "", leftWorn: Boolean = false): PodsState {
            val device = json(
                "verified" to true, "controls" to json("ring" to json("value" to actual)),
                "pendingOps" to listOfNotNull(pending?.let { json("key" to "ring", "value" to it) }),
                "parts" to listOf(json("wear" to if (leftWorn) 2 else 1), json("wear" to 1)),
            )
            return PodsState(frame = json("phase" to "connected", "address" to "AA", "id" to 1L,
                "ringSide" to side, "device" to device))
        }
        val starting = state(0, pending = 1)
        assertTrue(starting.canStop("ring"))
        assertEquals(FinderSignal.Idle, starting.finderSignal)
        assertEquals(FinderSignal.Both, state(1).finderSignal)
        assertEquals(FinderSignal.Idle, state(1, pending = 0).finderSignal)
        assertEquals(FinderSignal.Left, state(0, side = "left").finderSignal)
        assertEquals(FinderSignal.Idle, state(0, side = "left", leftWorn = true).finderSignal)
        assertEquals(FinderSignal.Right, state(0, side = "right", leftWorn = true).finderSignal)
    }

    @Test fun wavesStayOnTheRingingSideAndDisappearOnStop() {
        val signal = mutableStateOf(FinderSignal.Idle)
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false)) {
                FinderIllustration(signal.value, leftWorn = false, rightWorn = false, height = 194.dp)
            }
        }
        // Only the sound waves reach the outer fifth on each side of the 320 x 194 illustration.
        fun capture(next: FinderSignal): Bitmap {
            ui.runOnIdle { signal.value = next }
            ui.mainClock.advanceTimeBy(180)
            return ui.onRoot().captureToImage().asAndroidBitmap()
        }
        fun Bitmap.wing(left: Boolean): Bitmap {
            val w = width / 5
            return Bitmap.createBitmap(this, if (left) 0 else width - w, 0, w, height)
        }
        val idle = capture(FinderSignal.Idle)
        val right = capture(FinderSignal.Right)
        assertTrue(idle.wing(true).sameAs(right.wing(true)))
        assertFalse(idle.wing(false).sameAs(right.wing(false)))
        val left = capture(FinderSignal.Left)
        assertFalse(idle.wing(true).sameAs(left.wing(true)))
        assertTrue(idle.wing(false).sameAs(left.wing(false)))
        assertTrue(idle.sameAs(capture(FinderSignal.Idle)))
    }

    @Test fun mobilityHoldsTheTargetUntilResetAndOnlyPreviewsReturnOnTheirOwn() {
        val phase = mutableStateOf(MobilityPhase.Ready)
        ui.mainClock.autoAdvance = false
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false)) {
                MobilityIllustration(MobilityDirection.Forward, phase.value, height = 194.dp)
            }
        }
        fun pose(next: MobilityPhase, millis: Long = 64L): Bitmap {
            ui.runOnIdle {
                phase.value = next
                Snapshot.sendApplyNotifications()
            }
            ui.mainClock.advanceTimeBy(millis)
            return ui.onRoot().captureToImage().asAndroidBitmap()
        }
        val neutral = pose(MobilityPhase.Ready)
        assertTrue(neutral.sameAs(pose(MobilityPhase.Ready, 900)))
        val moving = pose(MobilityPhase.Move, mobilityMotionMillis / 2)
        val target = pose(MobilityPhase.Move, mobilityMotionMillis / 2 + 64)
        assertFalse(neutral.sameAs(moving))
        assertFalse(moving.sameAs(target))
        assertFalse(neutral.sameAs(target))
        assertTrue(target.sameAs(pose(MobilityPhase.Move, mobilityMotionMillis)))
        assertTrue(target.sameAs(pose(MobilityPhase.Hold, 900)))
        val returning = pose(MobilityPhase.Reset, mobilityResetMillis / 2)
        assertFalse(target.sameAs(returning))
        assertFalse(neutral.sameAs(returning))
        assertTrue(neutral.sameAs(pose(MobilityPhase.Reset, mobilityResetMillis / 2 + 64)))

        // Compare the head without the preview's arrow.
        fun Bitmap.head() = Bitmap.createBitmap(this, width * 5 / 16, 0, width * 3 / 8, height)
        val preview = pose(MobilityPhase.Preview, 1_150).head()
        assertFalse(neutral.head().sameAs(preview))
        assertTrue(neutral.head().sameAs(pose(MobilityPhase.Preview, 1_250).head()))
        assertTrue(neutral.head().sameAs(pose(MobilityPhase.Preview, 1_150).head()))
    }
}
