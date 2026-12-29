package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.After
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
class ConnectionPageTest {
    @get:Rule val ui = createComposeRule()
    private val previousEnglish = NativeLanguage.english
    private val state = mutableStateOf(PodsState(json(
        "savedDevices" to listOf(
            json("address" to "AA", "name" to "First"),
            json("address" to "BB", "name" to "Second"),
            json("address" to "CC", "name" to "Third", "paired" to false),
        ),
        "allowed" to true, "enabled" to true,
        "selectedDevice" to "AA", "connectedAddresses" to listOf("aa", "BB"),
    )))

    @After fun restoreLanguage() {
        NativeLanguage.resolve(if (previousEnglish) "en" else "zh", "zh")
    }

    private fun show(renderer: PodsKit, language: String, page: Page = Page.Lobby) {
        NativeLanguage.resolve(language, language)
        val vm = PodsViewModel {}
        ui.setContent {
            renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Screen(state.value, vm, { _, _, done -> done(true) }, {}, {}, {}).ConnectionPage(page)
                }
            }
        }
    }

    @Test fun pickerSelectionCannotMoveTheBadgeAheadOfTheLiveSession() {
        show(MiuixKit, "zh")
        ui.onNodeWithText("使用中").assertDoesNotExist()
        ui.onAllNodesWithText("蓝牙已连接").assertCountEquals(2)
        ui.onNode(hasText("Third") and hasText("需在系统蓝牙配对")).assertIsDisplayed()
        ui.runOnIdle {
            state.value = state.value.update(json("id" to 1L, "phase" to "connected", "address" to "aa"))
                .update(json("connectedAddresses" to listOf("AA", "bb"), "selectedDevice" to "BB"))
        }
        ui.onNode(hasText("First") and hasText("使用中")).assertIsDisplayed()
        ui.onNode(hasText("Second") and hasText("蓝牙已连接")).assertIsDisplayed()
        ui.runOnIdle {
            state.value = state.value.update(json("id" to 2L, "phase" to "connected", "address" to "bb"))
        }
        val first = ui.onNode(hasText("First") and hasText("蓝牙已连接")).fetchSemanticsNode()
        val second = ui.onNode(hasText("Second") and hasText("使用中")).fetchSemanticsNode()
        assertTrue(first.positionInRoot.y < second.positionInRoot.y)
        ui.onNodeWithContentDescription("编辑耳机列表").performClick()
        ui.onNodeWithContentDescription("移除 Second").assertIsDisplayed()
        ui.onNodeWithText("使用中").assertIsDisplayed()
    }

    @Test fun md3eShowsOnlyRealSessionsInUse() {
        show(Md3eKit, "en")
        fun publish(phase: String, id: Long) = ui.runOnIdle {
            state.value = state.value.update(json("id" to id, "phase" to phase, "address" to "AA"))
        }
        publish("preview", 1L)
        ui.onNodeWithText("In use").assertDoesNotExist()
        publish("connected", 0L)
        ui.onNodeWithText("In use").assertDoesNotExist()
        publish("connected", 2L)
        ui.onNode(hasText("First") and hasText("In use")).assertIsDisplayed()
        ui.onNode(hasText("Second") and hasText("Bluetooth connected")).assertIsDisplayed()
        publish("idle", 0L)
        ui.onNodeWithText("In use").assertDoesNotExist()
        ui.onAllNodesWithText("Bluetooth connected").assertCountEquals(2)
    }

    @Test fun connectionMenuKeepsStatusWithoutInstructionalSubtitles() {
        show(MiuixKit, "zh", Page.Connect)
        ui.onNodeWithText("自动连接").assertIsDisplayed()
        ui.onNodeWithText("系统蓝牙电量补充").assertIsDisplayed()
        ui.onNodeWithText("自动跟随系统当前使用的耳机并同步状态").assertDoesNotExist()
        ui.onNodeWithText("同步前先显示系统上报的电量").assertDoesNotExist()
        ui.onNodeWithText("避免后台服务被系统休眠中断").assertDoesNotExist()
        ui.onNode(hasText("录音权限") and hasText("未授权")).assertExists()
    }
}
