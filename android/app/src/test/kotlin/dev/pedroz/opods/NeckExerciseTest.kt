package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NeckExerciseTest {
    @get:Rule val ui = createComposeRule()
    private val originalEnglish = NativeLanguage.english
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }

    @After fun restoreLanguage() {
        NativeLanguage.resolve(if (originalEnglish) "en" else "zh", "zh")
    }

    @Test fun eachSideGetsThreeGentleTurnsAndTiltsWithAReset() {
        assertEquals(180_000L, exerciseDurationMs)
        assertNull(neckCue(-1))
        assertNull(neckCue(exerciseDurationMs))
        val turns = listOf(MobilityDirection.TurnLeft, MobilityDirection.TurnRight)
        val tilts = listOf(MobilityDirection.TiltLeft, MobilityDirection.TiltRight)
        repeat(12) { i ->
            val start = 15_000L * i
            fun cue(offset: Long) = requireNotNull(neckCue(start + offset))
            assertEquals((if (i < 6) turns else tilts)[i % 2], cue(0).direction)
            assertEquals(NeckCue(i, MobilityPhase.Ready, 3), cue(0))
            assertEquals(NeckCue(i, MobilityPhase.Move, 4), cue(3_000))
            assertEquals(.5f, cue(5_000).fraction(start + 5_000), .001f)
            assertEquals(NeckCue(i, MobilityPhase.Hold, 5), cue(7_000))
            assertEquals(NeckCue(i, MobilityPhase.Hold, 1), cue(11_999))
            assertEquals(NeckCue(i, MobilityPhase.Reset, 3), cue(12_000))
            assertEquals(0f, cue(14_999).fraction(start + 14_999), .001f)
        }
    }

    private fun open(renderer: PodsKit, lang: String) {
        NativeLanguage.resolve(lang, lang)
        val vm = PodsViewModel { error("Exercise must not send earbud commands") }
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        ui.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Off)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        val dispatch: Dispatch = { method, _, _ -> error("Unexpected request $method") }
                        Screen(vm.state.value, vm, dispatch, {}, {}, {}).HealthPage(Page.Posture)
                    }
                }
            }
        }
        ui.onNodeWithText(tr("颈椎健康操", "Neck exercises")).performScrollTo().performClick()
        ui.onNodeWithText(tr("开始跟练", "Start")).assertIsDisplayed().assertIsEnabled()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithText(tr("开始跟练", "Start")).performClick()
        ui.mainClock.advanceTimeBy(3_500)
    }

    @Test fun offlinePracticePausesOnBackgroundAndRestartsTheCurrentMoveFromNeutral() {
        open(Md3eKit, "zh")
        ui.onNodeWithText("向左转头").assertExists()
        ui.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        ui.mainClock.advanceTimeBy(500)
        ui.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        ui.mainClock.advanceTimeBy(16_000)
        ui.onNodeWithText("已暂停").assertExists()
        ui.onNodeWithText("继续").performClick()
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("平视前方").assertExists()
        ui.mainClock.advanceTimeBy(3_000)
        ui.onNodeWithText("向左转头").assertExists()
        ui.onNodeWithText("退出").performClick()
        ui.mainClock.autoAdvance = true
        ui.onNodeWithText("退出").assertDoesNotExist()
    }

    @Test fun manualPauseAndExit() {
        open(MiuixKit, "en")
        ui.onNodeWithText("Turn left").assertExists()
        ui.onNodeWithText("Pause").performClick()
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("Paused").assertExists()
        ui.onNodeWithText("Resume").assertIsEnabled()
        ui.onNodeWithText("Exit").performClick()
        ui.mainClock.autoAdvance = true
        ui.onNodeWithText("Exit").assertDoesNotExist()
    }
}
