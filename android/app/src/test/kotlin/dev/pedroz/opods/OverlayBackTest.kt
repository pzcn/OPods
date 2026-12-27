package dev.pedroz.opods

import android.app.Application
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.findViewTreeNavigationEventDispatcherOwner
import org.junit.Assert.assertEquals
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
class OverlayBackTest {
    @get:Rule val ui = createComposeRule()

    @Test fun materialDialogPreviewsWithoutPoppingThePage() = checkDialog(Md3eKit)
    @Test fun miuixDialogCancelsOrDismissesWithoutPoppingThePage() = checkDialog(MiuixKit)

    @Test fun popupInsideDialogClosesByItself() {
        var dismissals = 0
        val open = mutableStateOf(false)
        lateinit var popup: View
        ui.setContent {
            Md3eKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                kit.Dialog("Settings", null, { dismissals++ }) {
                    Box(Modifier.size(128.dp, 48.dp).testTag("anchor")) {
                        AnchoredActionPopup(open.value, { open.value = false }) {
                            val view = LocalView.current
                            SideEffect { popup = view }
                            Box(Modifier.size(120.dp, 48.dp).testTag("choice"))
                        }
                    }
                }
            }
        }
        ui.runOnIdle { open.value = true }
        ui.mainClock.advanceTimeBy(500)
        val input = DirectNavigationEventInput()
        val choice = ui.onNodeWithTag("choice")
        val full = choice.fetchSemanticsNode().boundsInRoot.width
        ui.runOnIdle {
            val owner = requireNotNull(popup.findViewTreeNavigationEventDispatcherOwner())
            owner.navigationEventDispatcher.addInput(input)
            val event = NavigationEvent(swipeEdge = NavigationEvent.EDGE_RIGHT, progress = .7f)
            input.backStarted(event)
            input.backProgressed(event)
        }
        ui.mainClock.advanceTimeBy(100)
        assertTrue(choice.fetchSemanticsNode().boundsInRoot.width < full * .96f)
        ui.runOnIdle { input.backCompleted() }
        ui.mainClock.advanceTimeBy(500)
        choice.assertDoesNotExist()
        ui.onNodeWithTag("anchor").assertExists()
        ui.runOnIdle { assertEquals(0, dismissals) }
    }

    private fun checkDialog(renderer: PodsKit) {
        val open = mutableStateOf(false)
        var dismissals = 0
        var pageBacks = 0
        lateinit var host: View
        lateinit var page: OnBackPressedDispatcher
        ui.setContent {
            page = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            BackHandler { pageBacks++ }
            renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                kit.Shell(emptyList(), 0, true, select = {}) {
                    if (open.value) kit.Dialog("Settings", null, { dismissals++; open.value = false }) {
                        val view = LocalView.current
                        SideEffect { host = view }
                        Box(Modifier.size(128.dp, 48.dp).testTag("dialog-body"))
                    }
                }
            }
        }
        ui.runOnIdle { open.value = true }
        ui.mainClock.advanceTimeBy(900)
        val back = ui.runOnIdle {
            (host.findViewTreeNavigationEventDispatcherOwner() as ComponentDialog).onBackPressedDispatcher
        }
        fun width() = ui.onNodeWithTag("dialog-body").fetchSemanticsNode().boundsInRoot.width
        fun preview() {
            val event = BackEventCompat(0f, 300f, .8f, BackEventCompat.EDGE_LEFT)
            ui.runOnIdle {
                back.dispatchOnBackStarted(event)
                back.dispatchOnBackProgressed(event)
            }
            ui.mainClock.advanceTimeBy(100)
        }
        val full = width()
        preview()
        if (renderer === Md3eKit) assertTrue(width() < full * .96f)
        ui.runOnIdle { back.dispatchOnBackCancelled() }
        ui.mainClock.advanceTimeBy(800)
        assertEquals(full, width(), 1f)
        if (renderer === Md3eKit) {
            fun keyboard(height: Int) {
                ui.runOnIdle {
                    val ime = WindowInsetsCompat.Type.ime()
                    ViewCompat.dispatchApplyWindowInsets(host, WindowInsetsCompat.Builder()
                        .setInsets(ime, Insets.of(0, 0, 0, height)).setVisible(ime, height > 0).build())
                }
                ui.mainClock.advanceTimeBy(400)
            }
            keyboard(400)
            preview()
            assertEquals(full, width(), 1f)
            ui.runOnIdle { back.dispatchOnBackCancelled() }
            keyboard(0)
        }
        preview()
        ui.runOnIdle {
            assertEquals(0, dismissals)
            back.onBackPressed()
        }
        ui.mainClock.advanceTimeBy(800)
        ui.onNodeWithTag("dialog-body").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(1, dismissals)
            assertEquals(0, pageBacks)
            page.onBackPressed()
            assertEquals(1, pageBacks)
        }
    }
}
