package dev.pedroz.opods

import android.app.Application
import android.graphics.Color as RGB
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w960dp-h600dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutBackgroundTest {
    @get:Rule val ui = createComposeRule()

    @Test fun aboutKeepsTheSameDriftWhilePlaybackIsOffOrReactiveAndAfterScrolling() {
        val settings = listOf(
            json("playbackEffects" to true, "mistStyle" to 0),
            json("playbackEffects" to false, "mistStyle" to 1),
            json("playbackEffects" to true, "musicReactive" to true, "mistStyle" to 2),
        )
        val pages = settings.map { Screen(PodsState(it), PodsViewModel {}, { _, _, done -> done(null) }, {}, {}, {}) }
        val scrolls = List(pages.size) { ScrollState(0) }
        ui.mainClock.autoAdvance = false
        ui.setContent {
            // Equal-width panes share a clock, so each sample sees the same mist phase.
            Row(Modifier.fillMaxSize()) {
                pages.forEachIndexed { i, page ->
                    val seed = if (i == 0) Color(DEFAULT_SEED_COLOR) else Color(0xFFED344F)
                    val style = if (i == 0) "vivid" else "tinted"
                    Box(Modifier.weight(1f)) {
                        Md3eKit.Theme(Appearance(false, seed, style, false, GlassMode.Off)) {
                            page.AboutScreen(scrolls[i])
                        }
                    }
                }
            }
        }

        fun sample(): IntArray {
            val frame = ui.onRoot().captureToImage()
            // The 16dp gutter stays uncovered even after cards have moved over the logo.
            fun gutter(i: Int) = IntArray(10 * 160).also {
                frame.readPixels(it, startX = i * frame.width / pages.size + 2, startY = frame.height / 2 - 80,
                    width = 10, height = 160)
            }
            val normal = gutter(0)
            assertTrue(normal.sumOf { RGB.blue(it) - RGB.red(it) } > 0)
            for (i in 1 until pages.size) {
                val other = gutter(i)
                assertTrue("About mist follows settings in pane $i", normal.indices.all {
                    abs(RGB.red(normal[it]) - RGB.red(other[it])) <= 1 &&
                        abs(RGB.green(normal[it]) - RGB.green(other[it])) <= 1 &&
                        abs(RGB.blue(normal[it]) - RGB.blue(other[it])) <= 1
                })
            }
            return normal
        }

        ui.mainClock.advanceTimeBy(2000)
        sample()
        ui.runOnIdle {
            scrolls.forEach {
                assertTrue(it.maxValue > 0)
                it.dispatchRawDelta(it.maxValue.toFloat())
                assertEquals(it.maxValue, it.value)
            }
        }
        ui.mainClock.advanceTimeBy(512)
        val before = sample()
        ui.mainClock.advanceTimeBy(1600)
        val after = sample()
        assertTrue("About mist froze under the cards", before.indices.count { before[it] != after[it] } > before.size / 100)
    }
}
