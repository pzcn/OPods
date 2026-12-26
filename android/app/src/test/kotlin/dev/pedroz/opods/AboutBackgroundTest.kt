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

    @Test fun aboutMistFadesToWhiteAndReturns() = checkAboutMist(dark = false)
    @Test fun aboutMistFadesToBlackAndReturns() = checkAboutMist(dark = true)

    private fun checkAboutMist(dark: Boolean) {
        val plain = if (dark) RGB.BLACK else RGB.WHITE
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
                        Md3eKit.Theme(Appearance(dark, seed, style, false, GlassMode.Off)) {
                            page.AboutScreen(scrolls[i])
                        }
                    }
                }
            }
        }

        fun sample(collapsed: Boolean = false): IntArray {
            val frame = ui.onRoot().captureToImage()
            // The 16dp gutter stays uncovered even after cards have moved over the logo.
            fun gutter(i: Int) = IntArray(10 * 160).also {
                frame.readPixels(it, startX = i * frame.width / pages.size + 2, startY = frame.height / 2 - 80,
                    width = 10, height = 160)
            }
            val normal = gutter(0)
            if (collapsed) assertTrue("Residual colour in collapsed pane 0", normal.all { it == plain })
            for (i in 1 until pages.size) {
                val other = gutter(i)
                if (collapsed) assertTrue("Residual colour in collapsed pane $i", other.all { it == plain })
                assertTrue("About mist follows settings in pane $i", normal.indices.all {
                    abs(RGB.red(normal[it]) - RGB.red(other[it])) <= 1 &&
                        abs(RGB.green(normal[it]) - RGB.green(other[it])) <= 1 &&
                        abs(RGB.blue(normal[it]) - RGB.blue(other[it])) <= 1
                })
            }
            return normal
        }

        fun scrollTo(fraction: Float) {
            ui.runOnIdle {
                scrolls.forEach {
                    assertTrue(it.maxValue in 1 until Int.MAX_VALUE)
                    val target = (it.maxValue * fraction).toInt()
                    it.dispatchRawDelta((target - it.value).toFloat())
                    assertEquals(target, it.value)
                }
            }
            ui.mainClock.advanceTimeBy(48)
        }

        fun colour(pixels: IntArray) = pixels.sumOf { RGB.blue(it) - RGB.red(it) }
        fun checkDrift(): Int {
            val before = sample()
            ui.mainClock.advanceTimeBy(1600)
            val after = sample()
            assertTrue("About mist froze", before.indices.count { before[it] != after[it] } > before.size / 100)
            return colour(after)
        }

        ui.mainClock.advanceTimeBy(2000)
        val initial = checkDrift()
        scrollTo(.25f)
        val early = colour(sample())
        scrollTo(.60f)
        val late = colour(sample())
        assertTrue("Expected a gradual fade: $initial, $early, $late", initial > early && early > late && late > 0)
        scrollTo(1f)
        sample(collapsed = true)
        ui.mainClock.advanceTimeBy(512)
        sample(collapsed = true)
        scrollTo(.25f)
        val returning = colour(sample())
        assertTrue(returning > late)
        scrollTo(0f)
        assertTrue(colour(sample()) > returning)
        assertTrue(checkDrift() > 0)
    }
}
