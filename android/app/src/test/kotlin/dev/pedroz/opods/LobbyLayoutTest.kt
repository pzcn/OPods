package dev.pedroz.opods

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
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
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h568dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LobbyLayoutTest {
    @get:Rule val ui = createComposeRule()
    private val originalEnglish = NativeLanguage.english

    @After fun restoreLanguage() {
        NativeLanguage.resolve(if (originalEnglish) "en" else "zh", "zh")
    }

    @Test fun miuixEditKeepsActionsSeparate() = edit(MiuixKit)
    @Test fun expressiveEditKeepsActionsSeparate() = edit(Md3eKit)

    @Test fun onlyConfirmedMissingBondsOpenBluetoothSettings() {
        NativeLanguage.resolve("en", "en")
        val vm = PodsViewModel {}
        val calls = mutableListOf<String>()
        vm.environment(json(
            ONBOARDING_COMPLETE to true, "enabled" to true, "allowed" to true,
            "companionSupported" to true, "liquidGlass" to "off",
            "savedDevices" to listOf(
                json("address" to "00:11:22:33:44:55", "name" to "Restored", "paired" to false),
                json("address" to "00:11:22:33:44:66", "name" to "Unknown"),
            ),
        ))
        ui.setContent {
            OPodsApp(vm, { method, args, done ->
                if (method == "settings") calls += args.getString("target")
                if (method == "selectDevice" || method == "companionAssociate") calls += method
                done(true)
            }, MiuixKit)
        }
        ui.onNodeWithText("Disconnected").assertExists()
        ui.onNodeWithText("Pair in Bluetooth settings").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Edit earbuds").performScrollTo().performClick()
        ui.onNodeWithText("Pair earbuds").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("bluetooth", "bluetooth"), calls) }
    }

    private fun edit(renderer: PodsKit) {
        NativeLanguage.resolve("en", "en")
        val first = "00:11:22:33:44:55"
        val second = "00:11:22:33:44:66"
        val vm = PodsViewModel {}
        val calls = mutableListOf<Pair<String, String>>()
        val settings = json(
            ONBOARDING_COMPLETE to true, "textScale" to 1.5, "enabled" to true, "allowed" to true,
            "companionSupported" to true, "liquidGlass" to "off",
            "savedDevices" to listOf(
                json("address" to first, "name" to "OPPO Enco X3", "companion" to true),
                json("address" to second, "name" to "OPPO Enco Clip2"),
            ),
        )
        vm.environment(settings)
        lateinit var back: OnBackPressedDispatcher
        ui.setContent {
            back = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            OPodsApp(vm, { method, args, done ->
                if (args.has("address")) calls += method to args.getString("address")
                done(true)
            }, renderer)
        }
        val edit = ui.onNodeWithContentDescription("Edit earbuds")
        val editBounds = edit.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val settingsBounds = ui.onNodeWithContentDescription("Settings").fetchSemanticsNode().boundsInRoot
        assertTrue(settingsBounds.right <= editBounds.left)
        assertEquals(settingsBounds.center.y, editBounds.center.y, 1f)
        ui.onNodeWithText("Add earbuds").performScrollTo().performClick()
        edit.performScrollTo().performClick()
        ui.onNodeWithContentDescription("Done editing").assertIsDisplayed()
        ui.onNodeWithText("Close list").assertDoesNotExist()
        ui.onNodeWithText("Bluetooth settings").assertDoesNotExist()
        ui.onNodeWithText("Background allowed").assertHasNoClickAction()
        val grant = ui.onNodeWithText("Allow background").performScrollTo().assertIsDisplayed()
        val remove = ui.onNodeWithContentDescription("Remove OPPO Enco Clip2")
        remove.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        assertTrue(grant.fetchSemanticsNode().boundsInRoot.right <= remove.fetchSemanticsNode().boundsInRoot.left)
        assertReadable("Allow background")
        grant.performClick()
        remove.performClick()
        ui.onNodeWithText("Remove earbuds?").assertIsDisplayed()
        assertReadable("Remove earbuds?")
        assertReadable("Cancel")
        ui.onNodeWithText("Cancel").performClick()
        ui.runOnIdle { assertEquals(listOf("companionAssociate" to second), calls) }
        remove.performClick()
        ui.onNodeWithText("Remove").performClick()
        // A refreshed device list must not leave a pending removal behind.
        ui.onNodeWithContentDescription("Remove OPPO Enco X3").performScrollTo().performClick()
        ui.onNodeWithText("Remove earbuds?").assertIsDisplayed()
        ui.runOnIdle {
            vm.environment(json(ONBOARDING_COMPLETE to true, "savedDevices" to listOf(
                json("address" to second, "name" to "OPPO Enco Clip2"),
            )))
        }
        ui.onNodeWithText("Remove earbuds?").assertDoesNotExist()
        ui.onNodeWithText(second).assertExists()
        ui.runOnIdle {
            assertEquals(listOf("companionAssociate" to second, "removeDevice" to second), calls)
            back.onBackPressed()
        }
        edit.assertExists()
        ui.onNodeWithText("Add earbuds").assertExists()
        ui.onNodeWithText(second).assertDoesNotExist()
    }

    private fun assertReadable(label: String) {
        val layout = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layout)) }
        val text = layout.single()
        assertEquals(label, 1.5f, text.layoutInput.density.fontScale, .01f)
        assertTrue(label, !text.didOverflowHeight && (0 until text.lineCount).none(text::isLineEllipsized))
    }
}
