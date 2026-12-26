package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h568dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsLayoutTest {
    @get:Rule val ui = createComposeRule()
    private val previousEnglish = NativeLanguage.english
    @Before fun english() { NativeLanguage.resolve("en", "en") }
    @After fun restore() { NativeLanguage.resolve(if (previousEnglish) "en" else "zh", "zh") }

    private fun show(renderer: PodsKit, page: Page, dispatch: Dispatch) {
        val env = json("notifActions" to listOf("anc", "game", "spatial"), "customColors" to listOf(0xFFABCDEFL))
        val screen = Screen(PodsState(env), PodsViewModel {}, dispatch, {}, {}, {})
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, 1.5f)) {
                renderer.Theme(Appearance(false, Color(0xff006d61), "vivid", false, GlassMode.Off)) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        screen.SettingsPage(page)
                    }
                }
            }
        }
    }

    @Test fun miuixReorderHasAccessibleAlternativeToDragging() {
        val changes = mutableListOf<List<String>>()
        show(MiuixKit, Page.Actions) { method, args, done ->
            if (method == "notification") changes += args.getJSONArray("notifActions").strings()
            done(true)
        }
        val row = ui.onNode(hasText(controlName("game")) and isToggleable()).performScrollTo()
        val actions = row.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        val moveUp = actions.single { it.label == "Move up" }
        ui.runOnIdle { assertTrue(moveUp.action()) }
        ui.runOnIdle { assertEquals(listOf(listOf("game", "anc", "spatial")), changes) }
    }

    @Test fun md3eColorEditorAtLargeScale() = checkColorEditor(Md3eKit)
    @Test fun miuixColorEditorAtLargeScale() = checkColorEditor(MiuixKit)

    private fun checkColorEditor(renderer: PodsKit) {
        val edits = mutableListOf<String>()
        show(renderer, Page.Theme) { method, _, done -> edits.add(method); done(true) }
        ui.onNodeWithText("#ABCDEF").performScrollTo().performSemanticsAction(SemanticsActions.OnLongClick)
        ui.onNodeWithContentDescription("Hue").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Delete color").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Apply").performScrollTo().assertIsDisplayed().assertIsEnabled()
        val layout = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText("Apply", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layout)) }
        assertEquals(1.5f, layout.single().layoutInput.density.fontScale, .01f)
        ui.onNodeWithText("Cancel").performScrollTo().assertIsDisplayed().performClick()
        ui.runOnIdle { assertTrue(edits.isEmpty()) }
    }
}
