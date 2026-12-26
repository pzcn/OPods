package dev.pedroz.opods

import android.app.Application
import android.graphics.BitmapFactory
import android.graphics.Color as RGB
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h568dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassWordmarkTest {
    @get:Rule val ui = createComposeRule()

    @Test fun handwritingWithoutBackdrop() = checkSignature(MiuixKit, dark = false)
    @Test fun handwritingInDarkMaterialTheme() = checkSignature(Md3eKit, dark = true)

    @Test fun hdrAddsEqualGainToAllChannelsWithoutChangingSdrPixels() {
        val resources = RuntimeEnvironment.getApplication().resources
        val bitmap = BitmapFactory.decodeResource(resources, R.drawable.opods_signature)
        val original = bitmap.copy(bitmap.config!!, false)
        bitmap.addSignatureHighlights()
        val gain = checkNotNull(bitmap.gainmap)
        assertTrue(gain.ratioMax.first() > 1f)
        assertTrue(gain.ratioMax.all { it == gain.ratioMax.first() })
        assertTrue(gain.ratioMin.all { it == 1f })
        assertTrue(bitmap.sameAs(original))
    }

    private fun frame(index: Int) = ui.onAllNodesWithText("OPods")[index].assertIsDisplayed().captureToImage()

    private fun ImageBitmap.neutralPixels(): IntArray {
        val pixels = IntArray(width * height)
        readPixels(pixels)
        val tint = pixels.maxOf {
            val r = RGB.red(it)
            val g = RGB.green(it)
            val b = RGB.blue(it)
            maxOf(r, g, b) - minOf(r, g, b)
        }
        assertTrue("Unexpected color on a neutral background, channel spread = $tint", tint <= 3)
        return IntArray(pixels.size) { RGB.red(pixels[it]) }
    }

    private fun checkSignature(renderer: PodsKit, dark: Boolean) {
        ui.mainClock.autoAdvance = false
        ui.setContent {
            renderer.Theme(Appearance(dark, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Off)) {
                Column(Modifier.background(Color.Gray)) {
                    GlassWordmark(200.dp, 1600, animate = true)
                    GlassWordmark(200.dp, 1600, animate = false)
                }
            }
        }
        ui.mainClock.advanceTimeBy(320)
        val early = frame(0)
        val partial = early.neutralPixels()
        val complete = frame(1).neutralPixels()
        fun IntArray.highlights(third: Int) = indices.count {
            it % early.width * 3 / early.width == third && this[it] > 180
        }
        assertTrue(partial.highlights(0) > 0)
        assertEquals(0, partial.highlights(2))
        for (third in 0..2) assertTrue("Missing highlight in third $third", complete.highlights(third) > 0)

        ui.mainClock.advanceTimeBy(1600)
        val finished = frame(0)
        val written = finished.neutralPixels()
        // Position-dependent dithering can differ slightly between the two rows.
        val meanSquareError = complete.indices.sumOf {
            val delta = (complete[it] - written[it]).toDouble()
            delta * delta
        } / complete.size
        assertTrue("Animated and static wordmarks differ, mean squared error = $meanSquareError", meanSquareError < 1.0)
        ui.mainClock.advanceTimeBy(800)
        assertTrue(finished.asAndroidBitmap().sameAs(frame(0).asAndroidBitmap()))
    }

    @Test fun glassStrokesStayVisibleAndTransmitTheirBackground() {
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Off)) {
                Column {
                    for (background in listOf(Color.Black, Color.Gray, Color.White)) {
                        GlassWordmark(200.dp, 1600, Modifier.background(background), animate = false)
                    }
                }
            }
        }
        val first = frame(0)
        val black = first.neutralPixels()
        val gray = frame(1).neutralPixels()
        val white = frame(2).neutralPixels()
        for (pixels in listOf(black, gray, white)) {
            val background = pixels.first()
            val contrast = pixels.count { abs(it - background) > 16 }
            assertTrue("Insufficient contrast against $background", contrast > pixels.size / 100)
        }

        // Compare the same stroke on black and white. Require visible neighbours a few pixels
        // away in all four directions so antialiased outlines cannot masquerade as clear glass.
        val w = first.width
        val inset = w / 100
        fun ink(i: Int) = black[i] > 8 || white[i] < 247
        val clear = black.indices.count { i ->
            i % w in inset until w - inset && i / w in inset until first.height - inset &&
                ink(i) && ink(i - inset) && ink(i + inset) && ink(i - inset * w) && ink(i + inset * w) &&
                white[i] - black[i] > 24
        }
        assertTrue("Expected light through the stroke interiors, got $clear pixels", clear > black.size / 100)
    }
}
