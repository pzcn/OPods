package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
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
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdvancedSettingsTest {
    @get:Rule val ui = createComposeRule()
    private val english = NativeLanguage.english
    private val state = mutableStateOf(PrivilegeState())
    private val actions = mutableListOf<PrivilegeAction>()

    @Before fun language() { NativeLanguage.resolve("zh", "zh") }
    @After fun restore() { NativeLanguage.resolve(if (english) "en" else "zh", "zh") }

    private fun capture(name: String) {
        val directory = System.getenv("OPODS_CAPTURE_DIR") ?: return
        ui.mainClock.advanceTimeBy(500)
        val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(directory, "$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun generalOpensAdvancedSettingsWithoutEarbuds() {
        val vm = PodsViewModel {}
        vm.environment(json(ONBOARDING_COMPLETE to true))
        ui.setContent { OPodsApp(vm, { _, _, done -> done(true) }, MiuixKit) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("通用").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("高级设置").performScrollTo().performClick()
        ui.onNodeWithText("授权方式").assertIsDisplayed()
        ui.onNodeWithText("相机快门").performScrollTo().assertIsDisplayed().assertHasNoClickAction()
        ui.onNodeWithText("未激活").assertIsDisplayed()
        ui.onNodeWithText("测试快门").assertDoesNotExist()
        capture("advanced-settings")
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("备份与恢复").performScrollTo().assertIsDisplayed()
    }

    private fun show(renderer: PodsKit, scale: Float = 1f, dark: Boolean = false, native: Boolean = false) {
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                renderer.Theme(Appearance(dark, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)) {
                    Column(Modifier.fillMaxSize().background(colors.surface).verticalScroll(rememberScrollState())
                        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        AdvancedSettingsContent(state.value, nativeSupported = native) { actions += it }
                    }
                }
            }
        }
    }

    @Test fun methodSelectionDoesNotActivateTheShutter() {
        show(Md3eKit)
        ui.onNodeWithText("未激活").assertIsDisplayed()
        ui.onNodeWithText("Root").performClick()
        ui.runOnIdle {
            assertEquals(listOf(PrivilegeAction.SELECT_ROOT), actions)
            state.value = state.value.copy(method = PrivilegeMethod.ROOT)
        }
        ui.onNodeWithText("授权").performClick()
        ui.runOnIdle {
            assertEquals(PrivilegeAction.AUTHORIZE, actions.last())
            state.value = state.value.copy(busy = true)
        }
        ui.onNodeWithText("授权").assertIsNotEnabled()
        ui.onNodeWithText("未激活").assertIsDisplayed()
        ui.runOnIdle { state.value = state.value.copy(busy = false, status = AccessStatus.UNAVAILABLE) }
        ui.onNodeWithText("Root 不可用或未授权").assertExists()
        ui.onNodeWithText("未激活").assertIsDisplayed()
        ui.onNodeWithText("Shizuku").performClick()
        ui.runOnIdle { assertEquals(PrivilegeAction.SELECT_SHIZUKU, actions.last()) }
    }

    @Test fun bothProvidersActivateTheSameReadOnlyRow() {
        show(MiuixKit)
        for (method in PrivilegeMethod.entries) {
            ui.runOnIdle { state.value = PrivilegeState(method, AccessStatus.READY) }
            val label = ui.onNodeWithText("相机快门").assertIsDisplayed().assertHasNoClickAction()
            val status = ui.onNodeWithText("已激活").assertIsDisplayed().assertHasNoClickAction()
            val left = label.fetchSemanticsNode().boundsInRoot
            val right = status.fetchSemanticsNode().boundsInRoot
            assertTrue(left.right <= right.left && left.center.y in right.top..right.bottom)
            ui.onNodeWithText("测试快门").assertDoesNotExist()
            ui.onNodeWithText("拍照").assertDoesNotExist()
            capture("advanced-active-" + method.name.lowercase())
            ui.runOnIdle { state.value = state.value.copy(status = AccessStatus.UNAVAILABLE) }
            ui.onNodeWithText("已激活").assertDoesNotExist()
            ui.onNodeWithText("未激活").assertIsDisplayed()
        }
        ui.runOnIdle { assertTrue(actions.isEmpty()) }
    }

    @Test fun batterySyncRequiresNoSeparateGrant() {
        show(MiuixKit)
        ui.onNodeWithText("系统耳机控制").assertDoesNotExist()
        val toggle = ui.onNodeWithText("同步耳机信息到系统")
        toggle.performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("左右耳和充电盒", substring = true).assertExists()
        ui.onNodeWithText("请先在 Shizuku 中授权").assertDoesNotExist()
        toggle.performClick()
        ui.runOnIdle {
            assertEquals(listOf(PrivilegeAction.TOGGLE_BATTERY), actions)
            state.value = state.value.copy(batterySync = true, batteryStatus = BatterySyncStatus.NEEDS_SHIZUKU)
        }
        ui.onNodeWithText("请先在 Shizuku 中授权").assertIsDisplayed()
        ui.runOnIdle { state.value = state.value.copy(method = PrivilegeMethod.ROOT, status = AccessStatus.READY) }
        ui.onNodeWithText("已激活").assertIsDisplayed()
        ui.onNodeWithText("请切换到 Shizuku 并授权").assertIsDisplayed()
        capture("advanced-battery-root")
        toggle.performClick()
        ui.runOnIdle { assertEquals(List(2) { PrivilegeAction.TOGGLE_BATTERY }, actions) }
    }

    @Test fun nativeControlsAreOptInAndExplainPendingRemoval() {
        show(MiuixKit, native = true)
        val toggle = ui.onNodeWithText("系统耳机控制")
        ui.onNodeWithText("请先开启耳机信息同步").performScrollTo().assertIsDisplayed()
        // Miuix exposes the label separately from its disabled switch.
        toggle.performScrollTo().performTouchInput { click() }
        ui.runOnIdle {
            assertTrue(actions.isEmpty())
            state.value = PrivilegeState(status = AccessStatus.READY, batterySync = true)
        }
        toggle.performScrollTo().assertIsEnabled().performClick()
        ui.runOnIdle {
            assertEquals(listOf(PrivilegeAction.TOGGLE_NATIVE_CONTROLS), actions)
            state.value = state.value.copy(nativeControls = true, nativeControlStatus = NativeControlStatus.CONFLICT)
        }
        ui.onNodeWithText("保留原设置", substring = true).performScrollTo().assertIsDisplayed()
        ui.runOnIdle { state.value = PrivilegeState(nativeControlStatus = NativeControlStatus.PENDING_REMOVAL) }
        ui.onNodeWithText("移除系统控件", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun batterySyncShowsReadbackResults() {
        state.value = PrivilegeState(status = AccessStatus.READY, batterySync = true)
        show(Md3eKit, dark = true)
        for ((result, message) in listOf(
            BatterySyncStatus.NEEDS_SHIZUKU to "请检查 Shizuku 版本和蓝牙特权",
            BatterySyncStatus.WAITING to "等待耳机上报电量",
            BatterySyncStatus.SYNCING to "正在同步电量…",
            BatterySyncStatus.SYNCED to "系统已确认\n左 80% · 右 70% · 盒 60%",
            BatterySyncStatus.PARTIAL to "系统仅确认了部分电量\n左 80% · 右 70%",
            BatterySyncStatus.DENIED to "系统拒绝写入电量",
            BatterySyncStatus.UNSUPPORTED to "当前系统或 Shizuku 版本不支持",
            BatterySyncStatus.FAILED to "未能确认同步结果",
        )) {
            val levels = when (result) {
                BatterySyncStatus.SYNCED -> listOf(80, 70, 60)
                BatterySyncStatus.PARTIAL -> listOf(80, 70, null)
                else -> emptyList()
            }
            ui.runOnIdle { state.value = state.value.copy(batteryStatus = result, batteryReadback = levels) }
            ui.onNodeWithText(message).performScrollTo().assertIsDisplayed()
            if (result == BatterySyncStatus.SYNCED) capture("advanced-battery-ok")
            if (result == BatterySyncStatus.PARTIAL) capture("advanced-battery-partial")
        }
        ui.onNodeWithText("同步耳机信息到系统").performClick()
        ui.runOnIdle {
            assertEquals(listOf(PrivilegeAction.TOGGLE_BATTERY), actions)
            state.value = state.value.copy(batterySync = false)
        }
        ui.onNodeWithText("未能确认同步结果").assertDoesNotExist()
        ui.onNodeWithText("关闭后停止同步", substring = true).assertExists()
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun showsOnlyConfirmedMetadataAndChargingComponents() {
        state.value = PrivilegeState(status = AccessStatus.READY, batterySync = true,
            batteryStatus = BatterySyncStatus.SYNCED, batteryReadback = listOf(90, 90, 50),
            bluetoothReadback = mapOf(BluetoothField.LEFT_CHARGING to "true",
                BluetoothField.RIGHT_CHARGING to "false", BluetoothField.MODEL to "OPPO Enco Clip2",
                BluetoothField.MAIN_ICON to "content://test/main.png", BluetoothField.FIRMWARE to "1.0.0"))
        show(Md3eKit, dark = true)
        ui.onNodeWithText("系统已确认\n左 90%⚡︎ · 右 90% · 盒 50%\n型号 · 固件 · 设备图").performScrollTo().assertIsDisplayed()
        capture("advanced-bluetooth")
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun batterySyncEnglishFitsLargeText() {
        NativeLanguage.resolve("en", "en")
        state.value = PrivilegeState(status = AccessStatus.READY, batterySync = true,
            batteryStatus = BatterySyncStatus.DENIED)
        show(Md3eKit, 1.5f)
        for (label in listOf("Sync earbuds with Android", "Android rejected the battery update")) {
            assertFits(label)
        }
        capture("advanced-battery-en")
        ui.onNodeWithText("Android may keep the last values.", substring = true).performScrollTo().assertIsDisplayed()
        ui.runOnIdle { assertTrue(actions.isEmpty()) }
    }

    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    @Test fun largeEnglishStatusLabelsFitWithoutAToggle() {
        NativeLanguage.resolve("en", "en")
        state.value = PrivilegeState(status = AccessStatus.READY)
        show(Md3eKit, 1.5f)
        for (label in listOf("Camera shutter", "Active")) assertFits(label)
        ui.onNodeWithText("Test shutter").assertDoesNotExist()
        capture("advanced-status-en")
        ui.onNodeWithText("Disconnect").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(listOf(PrivilegeAction.DISCONNECT), actions)
            state.value = PrivilegeState()
        }
        ui.onNodeWithText("Inactive").performScrollTo().assertIsDisplayed()
    }

    private fun assertFits(label: String) {
        val layout = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(label, useUnmergedTree = true).performScrollTo()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layout)) }
        val text = layout.single()
        assertTrue(label, !text.didOverflowHeight)
        assertEquals(text.layoutInput.text.length, text.getLineEnd(text.lineCount - 1))
        for (line in 0 until text.lineCount) {
            assertTrue(label, !text.isLineEllipsized(line))
            assertTrue(label, text.getLineRight(line) - text.getLineLeft(line) <= text.size.width + 1f)
        }
    }
}
