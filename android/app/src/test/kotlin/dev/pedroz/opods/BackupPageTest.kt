package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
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
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h720dp-xhdpi")
class BackupPageTest {
    @get:Rule val ui = createComposeRule()
    private val appearance = Appearance(false, Color(DEFAULT_SEED_COLOR), "vivid", false, GlassMode.Off)

    @Before fun language() { NativeLanguage.resolve("zh", "zh") }

    @Test fun miuixBackupAndServerForm() = checkBackupPage(MiuixKit)
    @Test fun md3eBackupAndServerForm() = checkBackupPage(Md3eKit)

    private fun checkBackupPage(renderer: PodsKit) {
        val calls = mutableListOf<String>()
        val vm = PodsViewModel {}
        val page = androidx.compose.runtime.mutableStateOf(Page.Backup)
        val screen = Screen(vm.state.value, vm, { method, _, done ->
            calls += method
            done(false) // Simulate cancelling the system file picker.
        }, { page.value = it }, {}, { page.value = Page.Backup })
        ui.setContent {
            renderer.Theme(appearance) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (page.value == Page.BackupServer) screen.BackupServerPage() else screen.BackupPage()
                }
            }
        }
        ui.onNodeWithText("本地备份").assertIsDisplayed()
        ui.onNodeWithText("创建备份").performClick()
        ui.onNodeWithText("从文件恢复").performClick()
        ui.onNodeWithText("恢复备份").assertDoesNotExist()
        ui.onNodeWithText("WebDAV").assertIsDisplayed()
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodes(hasText("服务器设置") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        }
        // No cloud actions or credentials on the main page without an account.
        ui.onNodeWithText("立即备份").assertDoesNotExist()
        ui.onNodeWithText("云端备份").assertDoesNotExist()
        ui.onNodeWithContentDescription("登录密码").assertDoesNotExist()
        ui.onNodeWithText("服务器设置").performClick()
        ui.onNodeWithText("本地备份").assertDoesNotExist()
        ui.waitUntil(timeoutMillis = 5_000) {
            ui.onAllNodesWithContentDescription("WebDAV 目录地址").fetchSemanticsNodes().isNotEmpty()
        }
        val url = ui.onNodeWithContentDescription("WebDAV 目录地址")
        val login = ui.onNodeWithContentDescription("登录密码")
        val passphrase = ui.onNodeWithContentDescription("备份密码")
        val save = ui.onNodeWithText("测试并保存")
        val passwordField = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
        save.assertIsNotEnabled()
        url.performTextReplacement("https://example.invalid/dav/")
        ui.onNodeWithContentDescription("用户名").performTextReplacement("listener")
        login.assert(passwordField).performTextReplacement("example-login")
        passphrase.assert(passwordField).performTextReplacement("example-backup")
        save.performScrollTo().assertIsDisplayed().assertIsEnabled()
        url.performScrollTo().performTextReplacement("https://another.invalid/dav/")
        login.assertTextEquals("")
        save.assertIsNotEnabled()
        ui.runOnIdle { assertEquals(listOf("backupExport", "backupInspect"), calls) }
    }

    @Test fun cloudBackupUsesAnchoredMenu() {
        val entry = requireNotNull(DavFile.from("OPods-20261222-120000-deadbeef.opods"))
        val selected = androidx.compose.runtime.mutableStateOf<DavFile?>(null)
        val actions = mutableListOf<String>()
        ui.setContent {
            Md3eKit.Theme(appearance) {
                CloudBackupRow(entry, true, selected.value == entry, { selected.value = it },
                    { actions += "download" }, { actions += "delete" })
            }
        }
        ui.onNode(hasClickAction()).performClick()
        ui.mainClock.advanceTimeBy(350)
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.onNodeWithText("删除备份").assertIsDisplayed()
        ui.onNodeWithText("下载并恢复").assertIsDisplayed().performClick()
        ui.mainClock.advanceTimeBy(250)
        ui.onNodeWithText("删除备份").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("download"), actions) }
    }

    @Test fun miuixRestoreDefaultsToMergeAndRequiresConfirmationToReplace() = checkRestore(MiuixKit)
    @Test fun md3eRestoreDefaultsToMergeAndRequiresConfirmationToReplace() = checkRestore(Md3eKit)

    private fun checkRestore(renderer: PodsKit) {
        val requests = mutableListOf<Boolean>()
        ui.setContent {
            renderer.Theme(appearance) {
                RestoreDialog(1_700_000_000_000L, dismiss = {}) { requests += it }
            }
        }
        ui.onNodeWithText("冲突时保留本机记录", substring = true).assertIsDisplayed()
        ui.onNodeWithText("恢复").performClick()
        ui.runOnIdle { assertEquals(listOf(false), requests) }
        ui.onNodeWithText("覆盖").performClick()
        ui.onNodeWithText("用备份替换本机数据。").assertIsDisplayed()
        ui.onNodeWithText("恢复").performClick()
        ui.onNodeWithText("覆盖本机数据？").assertIsDisplayed()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("恢复").performClick()
        ui.runOnIdle { assertEquals(listOf(false), requests) }
        ui.onNodeWithText("覆盖恢复").performClick()
        ui.runOnIdle { assertEquals(listOf(false, true), requests) }
    }
}
