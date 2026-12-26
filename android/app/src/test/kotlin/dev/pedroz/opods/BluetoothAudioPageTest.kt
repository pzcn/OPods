package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BluetoothAudioPageTest {
    @get:Rule val ui = createComposeRule()
    private val english = NativeLanguage.english
    private val aac = AudioFormatInfo("aac", "AAC", rate = 2, bits = 1, channel = 2)
    private val ldac = AudioFormatInfo("ldac", "LDAC", rate = 8, bits = 2, channel = 2, ldac = true)
    private val live = AudioPanelState("AA:00:00:00:00:FF", connected = true, current = aac,
        choices = listOf(aac, ldac, ldac.copy(rate = 2, bits = 1)), access = AudioAccess.SHIZUKU, canWrite = true)

    @Before fun language() { NativeLanguage.resolve("zh", "zh") }
    @After fun restore() { NativeLanguage.resolve(if (english) "en" else "zh", "zh") }

    @Test fun readOnlyParametersKeepEachAdvertisedCombinationSeparate() {
        assertEquals(listOf("96 kHz · 24 位 · 立体声", "48 kHz · 16 位 · 立体声"),
            live.choices.filter { it.ldac }.map { it.capabilitySummary() })
        assertNull(AudioFormatInfo("sbc", "SBC").capabilitySummary())
    }

    @Test fun onlyCurrentDeviceCanExposeSystemAudio() {
        val frame = json("id" to 1L, "phase" to "connected", "address" to live.address.lowercase())
        val state = PodsState(frame = frame)
        assertSame(live, state.audioForDevice(live))
        assertNull(state.audioForDevice(live.copy(address = "AA:00:00:00:00:01")))
        assertNull(state.copy(env = json("selectedDevice" to "AA:00:00:00:00:01")).audioForDevice(live))
        assertNull(state.copy(frame = frame.merged(json("phase" to "idle"))).audioForDevice(live))
        assertNull(state.copy(frame = frame.merged(json("phase" to "preview"))).audioForDevice(live))
    }

    @Test fun previewRouteShowsOnlyReportedCodec() {
        val vm = PodsViewModel {}
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to false))
        vm.accept(json("id" to 1L, "phase" to "preview",
            "device" to json("controls" to json("codec" to json("value" to 8)))))
        ui.setContent { OPodsApp(vm, { _, _, done -> done(true) }, MiuixKit) }
        ui.onNodeWithText("控制").performClick()
        ui.onNodeWithText("蓝牙音频").performScrollTo().performClick()
        ui.onNodeWithText("耳机上报").assertIsDisplayed()
        ui.onNodeWithText("LHDC V5").assertIsDisplayed()
        ui.onNodeWithText("音频偏好").assertDoesNotExist()
        ui.onNodeWithContentDescription("刷新音频参数").assertDoesNotExist()
    }

    @Test fun leMediaHidesClassicCodecAndPreferences() {
        val state = mutableStateOf(live.copy(access = AudioAccess.COMPANION))
        ui.setContent {
            Md3eKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false)) {
                AudioFormatCard(state.value, reported = "LHDC")
            }
        }
        ui.onNodeWithText("后台伴随").assertIsDisplayed()
        ui.onNodeWithText("AAC").assertIsDisplayed()
        ui.onNodeWithText("48 kHz").assertIsDisplayed()
        ui.onNodeWithText("LHDC").assertDoesNotExist()
        ui.runOnIdle { state.value = live.copy(le = true) }
        ui.onNodeWithText("LE Audio").assertIsDisplayed()
        for (label in listOf("AAC", "48 kHz", "LHDC", "Shizuku")) ui.onNodeWithText(label).assertDoesNotExist()
    }

    @Test fun miuixStagesOneSupportedRequest() = stageAndReset(MiuixKit)

    @Config(qualifiers = "w340dp-h640dp-xhdpi")
    @Test fun md3eStagesOneSupportedRequest() = stageAndReset(Md3eKit)

    private fun stageAndReset(renderer: PodsKit) {
        val state = mutableStateOf(live)
        val requests = mutableListOf<AudioPreference>()
        var resets = 0
        ui.setContent {
            renderer.Theme(Appearance(renderer === Md3eKit, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                Column(Modifier.fillMaxSize().background(colors.surface).verticalScroll(rememberScrollState())
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AudioFormatCard(state.value, reported = "LHDC")
                    AudioPreferenceEditor(state.value, true, {
                        requests += it
                        state.value = live.copy(preference = it, result = AudioResult.FALLBACK)
                    }, { resets++ })
                }
            }
        }
        fun choose(row: String, option: String) {
            ui.onNodeWithText(row).performScrollTo().performClick()
            ui.mainClock.advanceTimeBy(450)
            ui.onNodeWithText("取消").assertDoesNotExist()
            ui.onAllNodesWithText(option).onLast().performClick()
            ui.mainClock.advanceTimeBy(450)
        }
        ui.onNodeWithText("Shizuku").assertIsDisplayed()
        ui.onNodeWithText("跟随系统").assertExists()
        ui.onNodeWithText("应用").assertDoesNotExist()
        choose("编码", "LDAC")
        choose("采样率", "96 kHz")
        choose("位深", "24 位")
        choose("LDAC 音质", "自适应")
        ui.onNodeWithText("重连时自动应用").performScrollTo().performClick()
        ui.runOnIdle { assertTrue(requests.isEmpty()) }
        ui.onNodeWithText("应用").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(AudioPreference("ldac", rate = 8, bits = 2, quality = 1003, auto = true), requests.single()) }
        ui.onNodeWithText("系统采用了其他参数", substring = true).assertExists()
        ui.onNodeWithText("AAC").performScrollTo().assertIsDisplayed()
        System.getenv("OPODS_CAPTURE_DIR")?.let { path ->
            ui.mainClock.advanceTimeBy(450)
            val name = if (renderer === Md3eKit) "audio-md3e" else "audio-miuix"
            val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
            java.io.File(path, "$name.png").outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        choose("编码", "跟随系统")
        ui.onNodeWithText("清除偏好").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(1, requests.size)
            assertEquals(1, resets)
        }
    }
}
