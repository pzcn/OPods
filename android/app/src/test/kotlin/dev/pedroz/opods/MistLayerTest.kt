package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MistLayerTest {
    @get:Rule val ui = createComposeRule()
    private val originalEnglish = NativeLanguage.english

    @After fun restoreLanguage() {
        NativeLanguage.resolve(if (originalEnglish) "en" else "zh", "zh")
    }

    @Test fun allMaterialsCompileWithoutFallingBackToRaster() {
        val resources = RuntimeEnvironment.getApplication().resources
        for (style in MistStyle.entries) createMistShader(resources, style)
    }

    @Test fun previewChangesOnlyTheSelectedStyleAndRetainsEachTuning() {
        NativeLanguage.resolve("zh", "zh")
        val env = mutableStateOf(json("playbackEffects" to true, "musicReactive" to true,
            "audioAllowed" to true, "mistStyle" to 2, "mistStrength2" to 3, "mistStrength3" to 8))
        val vm = PodsViewModel {}
        val calls = mutableListOf<String>()
        val dispatch: Dispatch = { method, args, done ->
            calls += method
            env.value = env.value.merged(args)
            done(true)
        }
        ui.mainClock.autoAdvance = false
        ui.setContent {
            val screen = Screen(PodsState(env.value), vm, dispatch, {}, {}, {})
            MiuixKit.Theme(Appearance(true, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    screen.SettingsPage(Page.Effects)
                }
            }
        }
        ui.mainClock.advanceTimeBy(256)
        ui.onNodeWithText("极光").assertIsSelected()
        ui.onNodeWithText("30%").assertExists()
        for (name in listOf("漫雾", "潮汐", "星云")) {
            ui.onNodeWithText(name).performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(240)
            ui.onNodeWithText(name).assertIsSelected()
        }
        ui.onNodeWithText("80%").assertExists()
        ui.runOnIdle {
            assertEquals(MistStyle.Nebula, env.value.mistStyle())
            assertEquals(List(3) { "playbackEffect" }, calls)
        }
    }
}
