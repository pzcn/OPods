package dev.pedroz.opods

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import java.io.File
import org.json.JSONArray
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Run with OPODS_CAPTURE_DIR set to export the README screenshots from the Rust demo devices. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w410dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadmeScreenTest {
    @get:Rule val ui = createComposeRule()
    private val initialLanguage = if (NativeLanguage.english) "en" else "zh"

    @After fun restoreLanguage() { NativeLanguage.resolve(initialLanguage, initialLanguage) }

    @Test fun x3English() = show("en", clip = false)
    @Test fun x3Chinese() = show("zh", clip = false)
    @Test fun clipEnglish() = show("en", clip = true)
    @Test fun clipChinese() = show("zh", clip = true)

    private fun show(language: String, clip: Boolean) {
        NativeLanguage.resolve(language, language)
        val snapshots = JSONArray(File(requireNotNull(System.getProperty("opods.demo"))).readText())
        val vm = PodsViewModel {}
        val layouts = json("preview:x3" to listOf("anc", "dual"),
            "preview:clip2" to listOf("dual", "game", "hires", "codec", "sound"))
        vm.environment(json(ONBOARDING_COMPLETE to true, "language" to language, "dashboards" to layouts,
            "theme" to if (clip) "dark" else "light"))
        vm.accept(json("id" to 13L, "phase" to "preview", "device" to snapshots.getJSONObject(if (clip) 1 else 0)))
        ui.setContent { OPodsApp(vm, { _, _, done -> done(true) }, MiuixKit) }
        ui.onNodeWithText(if (language == "en") "Multipoint" else "多设备连接").assertIsDisplayed()
        if (clip) {
            ui.onNodeWithText(Page.Noise.title).assertDoesNotExist()
            capture("clip2", language)
        } else {
            ui.onNodeWithText(Page.Noise.title).assertIsDisplayed()
            capture("x3", language)
            ui.onNodeWithContentDescription(Page.Control.title).performClick()
            ui.onNodeWithText(if (language == "en") "Device & health" else "设备与健康").assertIsDisplayed()
            ui.runOnIdle {
                val fontScale = if (language == "zh") .95 else 1.0
                vm.environment(vm.state.value.env.merged(json("floatingBar" to false, "textScale" to fontScale)))
            }
            ui.onNodeWithText(Page.EQ.title).assertIsDisplayed()
            capture("controls", language)
        }
    }

    private fun capture(page: String, language: String) {
        val dir = System.getenv("OPODS_CAPTURE_DIR")?.let(::File) ?: return
        val suffix = if (language == "en") "-en" else ""
        ui.mainClock.advanceTimeBy(950)
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        dir.mkdirs()
        File(dir, "compose-$page$suffix.png").outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
