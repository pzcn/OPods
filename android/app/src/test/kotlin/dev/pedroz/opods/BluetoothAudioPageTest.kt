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
import org.json.JSONObject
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
            "device" to json("model" to "OPPO Enco X3", "controls" to json("codec" to json("value" to 8)))))
        ui.setContent { OPodsApp(vm, { _, _, done -> done(true) }, MiuixKit) }
        ui.onNodeWithText("控制").performClick()
        ui.onNodeWithText("蓝牙音频").assertDoesNotExist()
        ui.onNodeWithText("连接与查找").assertDoesNotExist()
        ui.onNodeWithText("Enco X3").performClick()
        ui.onNodeWithText("蓝牙协议").assertIsDisplayed()
        ui.onNodeWithText("蓝牙地址").assertDoesNotExist()
        ui.onNodeWithText("耳机上报").assertIsDisplayed()
        ui.onNodeWithText("LHDC V5").assertIsDisplayed()
        ui.onNodeWithText("自定义蓝牙协议").assertDoesNotExist()
        ui.onNodeWithContentDescription("刷新音频参数").assertDoesNotExist()
    }

    @Test fun earbudInfoGroupsActiveFormatAndBothCodecControlsAboveAdvanced() {
        val state = mutableStateOf(live.copy(current = ldac))
        val device = json("model" to "OPPO Enco X3", "firmware" to "123.4.5", "product" to "060001",
            "ready" to true, "verified" to true, "controlsReady" to true,
            "controls" to json("earbudCodec" to json("value" to 3, "options" to listOf(2, 3))))
        val pods = PodsState(frame = json("id" to 1L, "phase" to "connected", "address" to live.address, "device" to device))
        val screen = Screen(pods, PodsViewModel {}, { _, _, done -> done(true) }, {}, {}, {})
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                Column(Modifier.fillMaxSize().background(colors.surface).verticalScroll(rememberScrollState())
                    .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    screen.EarbudInfo(pods.audioForDevice(state.value))
                }
            }
        }
        val labels = listOf("型号", "固件版本", "蓝牙地址", "蓝牙协议", "当前编码 · A2DP", "96 kHz",
            "自定义蓝牙协议", "耳机端编码", "手机端编码", "硬件信息", "进阶配置", "功能解锁")
        val positions = labels.map { ui.onNodeWithText(it).fetchSemanticsNode().positionInRoot.y }
        assertTrue(positions.zipWithNext().all { (a, b) -> a < b })
        ui.onNodeWithText(live.address).assertIsDisplayed()
        capture("earbud-info-ldac")
        ui.runOnIdle { state.value = live.copy(le = true) }
        ui.onNodeWithText("LE Audio").assertIsDisplayed()
        for (label in listOf("自定义蓝牙协议", "耳机端编码", "跟随系统")) ui.onNodeWithText(label).assertDoesNotExist()
        ui.runOnIdle { state.value = live.copy(canWrite = false, access = AudioAccess.BASIC) }
        ui.onNodeWithText("耳机端编码").assertExists()
        ui.onNodeWithText("可选编码").assertExists()
        ui.onNodeWithText("跟随系统").assertDoesNotExist()
        ui.onNodeWithText("AAC · LDAC").assertExists()
        val options = live.choices.filter { it.ldac }.map { requireNotNull(it.capabilitySummary()) }
        options.forEach { ui.onNodeWithText(it).assertDoesNotExist() }
        ui.onNodeWithText("可选编码").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(400)
        // Both codecs advertise 48 kHz. Only LDAC also advertises the 96 kHz combination.
        fun group(name: String) = ui.onNode(hasText(name) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        group("LDAC").assertTextEquals("LDAC", *options.toTypedArray())
        group("AAC").assertTextEquals("AAC", requireNotNull(aac.capabilitySummary()))
        ui.onNodeWithText("完成").performClick()
        ui.mainClock.advanceTimeBy(400)
        options.forEach { ui.onNodeWithText(it).assertDoesNotExist() }
    }

    private fun capture(name: String) {
        val path = System.getenv("OPODS_CAPTURE_DIR") ?: return
        ui.mainClock.advanceTimeBy(450)
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(path, "$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun colorPickerAppearsOnlyWithArtworkChoicesAndShowsTheSelectionOnce() {
        val product = "067410"
        val white = "https://example.com/white.png"
        val black = "https://example.com/black.png"
        val choices = listOf(
            json("image" to "", "name" to "无效配色"),
            json("image" to white, "name" to "白色"), json("image" to black, "name" to "黑色"),
        )
        fun pods(art: JSONObject) = PodsState(
            env = json("artwork" to json(ArtworkResolver.cacheKey(product, 3) to art)),
            frame = json("id" to 8L, "phase" to "connected", "address" to live.address,
                "device" to json("product" to product, "color" to 3, "model" to "OPPO Enco X3")),
        )
        val state = mutableStateOf(pods(json()))
        val requests = mutableListOf<JSONObject>()
        val vm = PodsViewModel {}
        val dispatch: Dispatch = { method, args, done ->
            if (method == "artworkSelect") requests += args
            done(true)
        }
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Screen(state.value, vm, dispatch, {}, {}, {}).EarbudInfo(null)
                }
            }
        }
        ui.onNodeWithText("选择耳机配色").assertDoesNotExist()
        ui.onNodeWithText("耳机配色").assertDoesNotExist()
        ui.runOnIdle { state.value = pods(json("status" to "choose", "choices" to choices)) }
        ui.onNodeWithText("选择耳机配色").assertIsDisplayed().performClick()
        ui.mainClock.advanceTimeBy(400)
        ui.onNodeWithText("无效配色").assertDoesNotExist()
        ui.onNodeWithText("黑色").performClick()
        ui.runOnIdle {
            val request = requests.single()
            assertEquals(product, request.str("product"))
            assertEquals(3, request.getInt("color"))
            assertEquals(black, request.str("image"))
            state.value = pods(json("status" to "ready", "choices" to choices, "selectedImage" to black, "colorName" to "黑色"))
        }
        ui.mainClock.advanceTimeBy(400)
        ui.onNodeWithText("耳机配色").assertIsDisplayed()
        ui.onNodeWithText("黑色").assertIsDisplayed()
        ui.onNodeWithText("白色").assertDoesNotExist()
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
                    kit.Panel {
                        AudioPreferenceEditor(state.value, true, {
                            requests += it
                            state.value = live.copy(preference = it, result = AudioResult.FALLBACK)
                        }, { resets++ })
                    }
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
        choose("手机端编码", "LDAC")
        choose("采样率", "96 kHz")
        choose("位深", "24 位")
        choose("LDAC 音质", "自适应")
        ui.onNodeWithText("重连时自动应用").performScrollTo().performClick()
        ui.runOnIdle { assertTrue(requests.isEmpty()) }
        ui.onNodeWithText("应用").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(AudioPreference("ldac", rate = 8, bits = 2, quality = 1003, auto = true), requests.single()) }
        ui.onNodeWithText("系统采用了其他参数", substring = true).assertExists()
        ui.onNodeWithText("AAC").performScrollTo().assertIsDisplayed()
        capture(if (renderer === Md3eKit) "audio-md3e" else "audio-miuix")
        choose("手机端编码", "跟随系统")
        ui.onNodeWithText("清除偏好").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(1, requests.size)
            assertEquals(1, resets)
        }
    }
}
