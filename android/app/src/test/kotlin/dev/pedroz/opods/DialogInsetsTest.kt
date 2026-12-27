package dev.pedroz.opods

import android.app.Application
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
class DialogInsetsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun regularDialog() = checkDialog(MiuixKit, GlassMode.Off)
    @Test fun glassDialog() = checkDialog(MiuixKit, GlassMode.Standard)
    @Test fun liquidDialog() = checkDialog(MiuixKit, GlassMode.Ultra)
    @Test fun materialDialog() = checkDialog(Md3eKit, GlassMode.Off)

    @Test fun veryShortWindowKeepsBothInputAndActionsReachable() {
        ui.setContent {
            Md3eKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false)) {
                Box(Modifier.fillMaxWidth().height(148.dp)) {
                    DialogBody(
                        actions = { Box(Modifier.fillMaxWidth().height(104.dp).testTag("actions")) },
                        heading = { Spacer(Modifier.height(84.dp)) },
                    ) {
                        Box(Modifier.fillMaxWidth().height(60.dp).testTag("input"))
                    }
                }
            }
        }
        ui.onNodeWithTag("input").assertIsDisplayed()
        ui.onNodeWithTag("actions").performScrollTo().assertIsDisplayed()
        ui.onNodeWithTag("input").performScrollTo().assertIsDisplayed()
    }

    private fun checkDialog(renderer: PodsKit, mode: GlassMode) {
        lateinit var host: View
        var bottom = 0f
        val open = mutableStateOf(false)
        ui.setContent {
            renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, mode)) {
                kit.Shell(emptyList(), 0, true, select = {}) {
                    if (!open.value) return@Shell
                    kit.Dialog("Settings", null, {}, actions = {
                        val view = LocalView.current
                        SideEffect { host = view }
                        Box(Modifier.fillMaxWidth().height(48.dp).testTag("last-action")
                            .onGloballyPositioned { bottom = it.boundsInWindow().bottom })
                    }) {
                        Spacer(Modifier.height(940.dp))
                        Box(Modifier.fillMaxWidth().height(48.dp).testTag("last-content"))
                    }
                }
            }
        }
        ui.runOnIdle { open.value = true }
        ui.mainClock.advanceTimeBy(900)
        fun gap(nav: Int, gesture: Int, ime: Int): Float {
            ui.runOnIdle {
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, nav))
                    .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0, 0, 0, gesture))
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, ime))
                    .setVisible(WindowInsetsCompat.Type.ime(), ime > 0)
                    .build()
                ViewCompat.dispatchApplyWindowInsets(host, insets)
            }
            ui.mainClock.advanceTimeBy(450)
            ui.onNodeWithTag("last-action").assertIsDisplayed()
            val before = ui.runOnIdle { bottom }
            val lastContent = ui.onNodeWithTag("last-content")
            if (nav == 0) lastContent.assertIsNotDisplayed()
            lastContent.performScrollTo().assertIsDisplayed()
            ui.runOnIdle { assertEquals(before, bottom, 1f) }
            ui.onNodeWithTag("last-action").assertIsDisplayed()
            return ui.runOnIdle {
                assertTrue(bottom > 0f)
                host.rootView.height - bottom
            }
        }
        val base = gap(0, 0, 0)
        assertTrue("Missing bottom padding: $base px", base >= 16f)
        assertEquals(base + 64f, gap(42, 64, 0), 2f)
        assertEquals(base + 100f, gap(100, 48, 0), 2f)
        assertEquals(base + 400f, gap(64, 64, 400), 2f)
    }
}
