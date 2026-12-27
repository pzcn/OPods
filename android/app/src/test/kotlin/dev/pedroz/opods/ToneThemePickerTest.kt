package dev.pedroz.opods

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h620dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToneThemePickerTest {
    @get:Rule val ui = createComposeRule()
    private val applied = mutableListOf<Int>()
    private val asset = OfficialTones.Asset("https://iot-earbuds-cn.heytapimage.com/earbuds/12.bin", 123, "a".repeat(64))
    private val tone = OfficialTones.Tone("067410", 3, "zh-CN", 12, "喵言喵语", asset, null)

    @Before fun language() { NativeLanguage.resolve("zh", "zh") }

    private fun waitFor(text: String) {
        ui.waitUntil(5_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun selectingAThemeDoesNotInstallItUntilApply() {
        ui.setContent {
            Md3eKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false)) {
                ToneChoices("提示音主题", 1, "默认", canEdit = true, restore = false, load = { listOf(tone) },
                    close = {}, restoreDefault = { applied += 1 }, install = { applied += it.id })
            }
        }
        waitFor(tone.title)
        ui.onNodeWithText("应用到耳机").assertIsNotEnabled()
        ui.onNodeWithText(tone.title).performClick().assertIsSelected()
        ui.onNodeWithContentDescription("试听 " + tone.title).assertDoesNotExist()
        assertEquals(emptyList<Int>(), applied)
        ui.onNodeWithText("应用到耳机").performClick()
        assertEquals(listOf(tone.id), applied)
    }

    @Test fun unavailableCatalogStillAllowsAdvertisedDefaultWithoutNetwork() {
        ui.setContent {
            MiuixKit.Theme(Appearance(true, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                ToneChoices("提示音主题", tone.id, tone.title, canEdit = true, restore = true,
                    load = { throw java.io.IOException() }, close = {}, restoreDefault = { applied += 1 },
                    install = { applied += it.id })
            }
        }
        waitFor("重试")
        ui.onNodeWithText("默认").performClick()
        assertEquals(emptyList<Int>(), applied)
        ui.onNodeWithText("恢复默认").performClick()
        assertEquals(listOf(1), applied)
    }
}
