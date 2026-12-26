package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h720dp-xhdpi")
class ControlLayoutTest {
    @get:Rule val ui = createComposeRule()

    @Test fun narrowMaterialEqualizer() = checkBands(Md3eKit)
    @Test fun narrowMiuixEqualizer() = checkBands(MiuixKit)

    private fun checkBands(renderer: PodsKit) {
        val bands = listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
        val gain = mutableStateOf(0)
        ui.setContent {
            renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false)) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                    Box(Modifier.width(250.dp)) {
                        InteractiveCurveEditor(bands, List(bands.size) { gain.value }, -6..6, 2, {}, { _, _ -> })
                    }
                }
            }
        }
        val canvas = ui.onNodeWithContentDescription(tr("均衡器曲线画布", "Equalizer curve canvas"))
        val before = canvas.fetchSemanticsNode().boundsInRoot
        ui.runOnIdle { gain.value = -6 }
        val after = canvas.fetchSemanticsNode().boundsInRoot
        assertEquals("Changing the sign must not move the drag surface", before, after)
        val labels = listOf("32", "64", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
        val bounds = labels.map { ui.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        bounds.forEachIndexed { i, label ->
            assertTrue(label.width > 0 && label.left >= after.left && label.right <= after.right)
            assertTrue("Frequency labels overlap", bounds.take(i).none { it.overlaps(label) })
        }
    }
}
