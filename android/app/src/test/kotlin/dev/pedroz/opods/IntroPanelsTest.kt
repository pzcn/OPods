package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w800dp-h600dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IntroPanelsTest {
    @get:Rule val ui = createComposeRule()
    private val originalEnglish = NativeLanguage.english
    private val hinge = mutableStateOf(PodsHinge(true, 386.dp, 414.dp))

    @After fun restoreLanguage() {
        NativeLanguage.resolve(if (originalEnglish) "en" else "zh", "zh")
    }

    private fun show(content: @Composable Screen.() -> Unit) {
        NativeLanguage.resolve("en", "en")
        val page = Screen(PodsState(json()), PodsViewModel {}, { _, _, done -> done(null) }, {}, {}, {})
        ui.mainClock.autoAdvance = false
        ui.setContent {
            val layout = podsLayout(800.dp, 600.dp, hinge.value)
            CompositionLocalProvider(LocalPodsLayout provides layout) {
                Md3eKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                    page.content()
                }
            }
        }
        ui.mainClock.advanceTimeBy(2200)
    }

    private fun bounds(text: String) = ui.onNodeWithText(text, useUnmergedTree = true)
        .assertIsDisplayed().fetchSemanticsNode().boundsInRoot

    @Test fun nestedDialogUsesTheWindowHingeEvenInACompactPane() {
        ui.setContent {
            val window = podsLayout(800.dp, 600.dp, hinge.value)
            CompositionLocalProvider(LocalWindowPodsLayout provides window, LocalPodsLayout provides PodsLayout()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.dialogPane().size(420.dp, 400.dp).testTag("dialog"))
                }
            }
        }
        val dialog = ui.onNodeWithTag("dialog")
        assertTrue(dialog.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left > 414f)
        ui.runOnIdle { hinge.value = PodsHinge(false, 280.dp, 300.dp) }
        assertTrue(dialog.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.bottom < 280f)
    }

    @Test fun welcomeKeepsItsStepWhenTheHingeMoves() {
        show { ConnectionPage(Page.Welcome) }
        assertTrue(bounds("OPods").right < 386f)
        assertTrue(bounds("Get started").left > 414f)
        ui.onNodeWithText("Get started").performClick()
        ui.mainClock.advanceTimeBy(1000)
        assertTrue(bounds("Appearance").left > 414f)
        ui.onNodeWithText("Continue").performClick()
        ui.mainClock.advanceTimeBy(1000)
        ui.onNodeWithText("Sound waves").performClick()
        ui.mainClock.advanceTimeBy(300)
        ui.onNodeWithText("Sound waves").assertIsSelected()
        ui.runOnIdle { hinge.value = PodsHinge(false, 280.dp, 300.dp) }
        ui.mainClock.advanceTimeBy(96)
        assertTrue(bounds("Playback effects").top > 300f)
        assertTrue(bounds("Continue").top > 300f)
        ui.onNodeWithText("Sound waves").assertIsSelected()
    }

    @Test fun tabletopAboutKeepsTheLogoAboveScrollingLinks() {
        hinge.value = PodsHinge(false, 280.dp, 300.dp)
        val scroll = ScrollState(0)
        show { AboutScreen(scroll) }
        val logo = bounds("OPods")
        assertTrue(logo.bottom < 280f)
        assertTrue(bounds("Project homepage").top > 300f)
        ui.runOnIdle {
            assertTrue(scroll.maxValue in 1 until Int.MAX_VALUE)
            scroll.dispatchRawDelta(scroll.maxValue.toFloat())
        }
        ui.mainClock.advanceTimeBy(96)
        assertEquals(logo, bounds("OPods"))
        assertTrue(bounds("HeyMelody for Windows").top > 300f)
    }
}
