package dev.pedroz.opods

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
class BottomNavigationFeedbackTest {
    @get:Rule val ui = createComposeRule()
    private val recorded = RecordedFeedback()

    @Test fun fixedMiuix() = checkDock(MiuixKit, false)
    @Test fun floatingMiuix() = checkDock(MiuixKit, true)
    @Test fun glassMiuix() = checkDock(MiuixKit, true, GlassMode.Standard)
    @Test fun liquidMiuix() = checkDock(MiuixKit, true, GlassMode.Ultra)
    @Test fun fixedMaterial() = checkDock(Md3eKit, false)
    @Test fun floatingMaterial() = checkDock(Md3eKit, true)

    private fun checkDock(renderer: PodsKit, floating: Boolean, glass: GlassMode = GlassMode.Off) {
        val selected = mutableIntStateOf(0)
        val enabled = mutableStateOf(true)
        val actions = mutableListOf<Int>()
        ui.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recorded) {
                CompositionLocalProvider(LocalHapticFeedback provides rememberAppHaptics(enabled.value)) {
                    renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, glass)) {
                        val tabs = listOf(
                            Tab("Home", ImageVector.vectorResource(R.drawable.ic_dash_grid)),
                            Tab("Control", ImageVector.vectorResource(R.drawable.ic_dash_sliders)),
                            Tab("Settings", ImageVector.vectorResource(R.drawable.ic_dash_settings)),
                        )
                        kit.Shell(tabs, selected.intValue, floating, select = {
                            actions += it
                            selected.intValue = it
                        }) {}
                    }
                }
            }
        }
        fun tap(title: String) {
            ui.onAllNodes(hasContentDescription(title) or hasText(title)).onFirst().performTouchInput { click() }
            ui.mainClock.advanceTimeBy(500)
        }
        tap("Control")
        tap("Control")
        ui.runOnIdle {
            assertEquals(listOf(1), actions)
            assertEquals(listOf(HapticFeedbackType.SegmentTick), recorded.events)
            selected.intValue = 0 // A redirect, not a tap.
        }
        ui.mainClock.advanceTimeBy(500)
        ui.runOnIdle {
            assertEquals(1, recorded.events.size)
            enabled.value = false
        }
        tap("Settings")
        ui.runOnIdle {
            assertEquals(listOf(1, 2), actions)
            assertEquals(1, recorded.events.size)
        }
    }

    @Test fun liquidDragOnlyTicksOnCommitAndBackIsSilent() {
        NativeLanguage.resolve("zh", "zh")
        val vm = PodsViewModel {}
        vm.environment(json(ONBOARDING_COMPLETE to true, "liquidGlass" to "ultra"))
        vm.accept(json("phase" to "preview", "id" to 1L))
        lateinit var back: OnBackPressedDispatcher
        ui.setContent {
            back = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            CompositionLocalProvider(LocalHapticFeedback provides recorded) {
                OPodsApp(vm, { _, _, done -> done(true) }, MiuixKit)
            }
        }
        val home = ui.onNodeWithContentDescription(Page.Home.title)
        val settings = ui.onNodeWithContentDescription(Page.Settings.title)
        val start = home.fetchSemanticsNode().boundsInRoot.center
        val end = settings.fetchSemanticsNode().boundsInRoot.center
        ui.onRoot().performTouchInput {
            down(start)
            moveTo(end)
            cancel()
        }
        ui.runOnIdle { assertEquals(0, recorded.events.size) }
        ui.onRoot().performTouchInput { swipe(start, end, durationMillis = 300) }
        settings.assertIsSelected()
        ui.runOnIdle {
            assertEquals(listOf(HapticFeedbackType.SegmentTick), recorded.events)
            back.onBackPressed()
        }
        home.assertIsSelected()
        ui.runOnIdle { assertEquals(1, recorded.events.size) }
    }
}
