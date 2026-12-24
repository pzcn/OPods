package dev.pedroz.opods

import android.app.Application
import androidx.compose.ui.graphics.asAndroidBitmap
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComposeScreenTest {
    @get:Rule val ui = createComposeRule()
    private val writes = mutableListOf<Pair<String, Int>>()
    private val vm = PodsViewModel { writes += it.getString("key") to it.getInt("value") }
    private val dispatch: Dispatch = { method, _, done ->
        if (method == "completeOnboarding") vm.environment(json(ONBOARDING_COMPLETE to true))
        if (method == "preview") vm.accept(demoFrame())
        if (method == "endPreview") vm.accept(json("phase" to "idle", "id" to 0L))
        done(true)
    }

    private fun demoFrame(clip: Boolean = false) = json("id" to 13L, "phase" to "preview",
        "device" to org.json.JSONArray(java.io.File(requireNotNull(System.getProperty("opods.demo"))).readText())
            .getJSONObject(if (clip) 1 else 0))

    @Before fun language() { NativeLanguage.resolve("zh", "zh") }

    private fun capture(name: String) {
        val directory = System.getenv("OPODS_CAPTURE_DIR") ?: return
        ui.mainClock.advanceTimeBy(420)
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(directory, "$name.png").outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun welcomeToDemoAndSettings() {
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        capture("welcome")
        ui.onNodeWithText("开始使用").performScrollTo().performClick()
        ui.onNodeWithText("进入我的耳机").performScrollTo().performClick()
        ui.onNodeWithText("Enco X3").performScrollTo().performClick()
        ui.onNodeWithText("模拟耳机").assertExists()
        capture("dashboard")
        ui.onNodeWithContentDescription("设置").performClick()
        capture("settings")
        ui.onNodeWithText("连接与后台").performScrollTo().performClick()
        ui.onNodeWithText("自动连接").assertExists()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("应用图标").assertExists()
    }

    @Test fun clipDashboardShowsSupportedCards() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "theme" to "dark"))
        vm.accept(demoFrame(clip = true))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("降噪档位").assertDoesNotExist()
        ui.onNodeWithText("佩戴检测").assertIsDisplayed()
        capture("clip-dark")
        ui.onNodeWithText("低延迟模式").performClick()
        ui.runOnIdle { assertEquals(listOf("game" to 1), writes) }
        ui.onNodeWithText("多设备连接").performScrollTo().performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.runOnIdle { assertEquals(listOf("game" to 1), writes) }
        ui.onNodeWithContentDescription("多设备连接").performTouchInput { click() }
        ui.runOnIdle { assertEquals(listOf("game" to 1, "dual" to 0), writes) }
        ui.onNodeWithContentDescription("退出演示").performClick()
        ui.onNodeWithText("Enco X3").assertExists()
    }

    @Test fun customFinderCardConfirmsAndStopsWhenLeaving() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "dashboards" to json("preview:x3" to listOf("finder", "fit"))))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("降噪档位").assertDoesNotExist()
        ui.onNodeWithText("查找耳机").performClick()
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle { assertEquals(emptyList<Pair<String, Int>>(), writes) }
        ui.onNodeWithText("查找耳机").performClick()
        ui.onNodeWithText("确认").performClick()
        ui.runOnIdle { assertEquals(listOf("ring" to 1), writes) }
        ui.onNodeWithContentDescription("设置").performClick()
        ui.runOnIdle { assertEquals(listOf("ring" to 1, "ring" to 0), writes) }
    }

    @Test fun dashboardRemembersOnlyTheCurrentDevicesCaseReading() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("60%").assertIsDisplayed()
        fun withoutCase(clip: Boolean) = demoFrame(clip).also {
            it.getJSONObject("device").getJSONArray("parts").remove(2)
        }
        ui.runOnIdle { vm.accept(withoutCase(false)) }
        ui.onNodeWithText("上次").assertIsDisplayed()
        ui.onNodeWithText("60%").assertIsDisplayed()
        ui.runOnIdle { vm.accept(withoutCase(true)) }
        ui.onNodeWithText("上次").assertDoesNotExist()
        ui.onNodeWithText("60%").assertDoesNotExist()
        ui.onNodeWithText("充电盒").performClick()
        ui.onNodeWithText("电量与续航").assertExists()
    }

    @Test fun clipControlsAndEqualizer() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame(clip = true))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("刷新耳机设置").assertExists()
        capture("controls")
        ui.onNodeWithText("均衡器与音效").performScrollTo().performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("刷新耳机设置").assertExists()
    }

    @Test fun manualUnlockIsSeparateFromReportCollection() {
        val commands = mutableListOf<String>()
        vm.environment(json(ONBOARDING_COMPLETE to true, FEATURE_UNLOCK_ACCEPTED to true))
        vm.accept(demoFrame())
        ui.setContent {
            OPodsApp(vm, { method, _, done -> commands += method; done(null) }, MiuixKit)
        }
        ui.onNodeWithContentDescription("控制").performClick()
        ui.onNodeWithText("OPPO Enco X3").performClick()
        ui.onNodeWithText("功能解锁").performScrollTo().performClick()
        ui.onNodeWithText("重置手动选项").performScrollTo().assertIsDisplayed()
        org.junit.Assert.assertFalse(commands.any { it == "discover" || it == "featureSelection" })
    }

    @Test fun darkModeWithStandardNavigationAndLargeText() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to false, "theme" to "dark",
            "textScaleEnabled" to true, "textScale" to 1.2))
        vm.accept(demoFrame(clip = true))
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithText("OPPO Enco Clip2").assertIsDisplayed()
        ui.onNodeWithText("96%").assertIsDisplayed()
        capture("clip-large")
        ui.onNodeWithContentDescription("编辑").performClick()
        ui.onNodeWithText("保存布局").performScrollTo().assertIsDisplayed()
    }

    @Test fun x3ControlsExposeOnlySupportedPages() {
        vm.environment(json(ONBOARDING_COMPLETE to true))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.onNodeWithContentDescription("控制").performClick()
        for (page in listOf(Page.Golden, Page.Gestures, Page.Posture, Page.Listening, Page.Power, Page.White)) {
            ui.onNodeWithText(page.title).performScrollTo().performClick()
            ui.onNodeWithContentDescription("返回").performClick()
        }
        ui.onNodeWithText("刷新耳机设置").assertExists()
    }

    @Test fun shortcutStillRequiresConfirmation() {
        vm.environment(json(ONBOARDING_COMPLETE to true, "floatingBar" to false, "theme" to "dark"))
        vm.accept(demoFrame())
        ui.setContent { OPodsApp(vm, dispatch, MiuixKit) }
        ui.runOnIdle { vm.accept(json("shortcut" to "find")) }
        ui.onNodeWithText("快捷控制").assertExists()
        ui.onNodeWithText("确认").assertDoesNotExist()
        ui.onNodeWithText("查找耳机").performClick()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("确认").assertDoesNotExist()
        ui.runOnIdle { vm.accept(demoFrame().put("id", 92L)) }
        ui.onNodeWithText("耳机连接已变化").assertExists()
        ui.onNodeWithText("查找耳机").assertDoesNotExist()
    }
}
