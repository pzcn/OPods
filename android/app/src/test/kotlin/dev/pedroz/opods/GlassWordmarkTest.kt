package dev.pedroz.opods

import android.app.Application
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Color as RGB
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h568dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassWordmarkTest {
    @get:Rule val ui = createComposeRule()

    @Test fun handwritingWithoutBackdrop() = checkSignature(MiuixKit, dark = false)
    @Test fun handwritingInDarkMaterialTheme() = checkSignature(Md3eKit, dark = true)

    @Config(qualifiers = "w600dp-h960dp-xhdpi")
    @Test fun tabletKeepsBothCapitalsWhileWritingLowercaseLetters() {
        ui.mainClock.autoAdvance = false
        ui.setContent {
            MiuixKit.Theme(Appearance(true, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Off)) {
                GlassWordmark(BrandSize.Regular.wordmark, 2000, Modifier.background(Color.Gray), animate = true)
            }
        }
        // The final contour starts at about 41% of the path. Check the O, the P stem
        // and its bowl separately, away from the lowercase o at their right edge.
        for (time in listOf(1050L, 1350L, 1750L, 2250L, 3400L)) {
            ui.mainClock.advanceTimeBy(time - ui.mainClock.currentTime)
            val image = frame(0)
            val pixels = image.neutralPixels()
            for (region in listOf(5..72, 80..99, 111..137)) {
                val highlights = pixels.indices.count {
                    (it % image.width) * 328 / image.width in region && pixels[it] > 180
                }
                assertTrue("Missing stroke at $time ms in $region ($highlights highlights)", highlights > 20)
            }
        }
    }

    @Test fun hidingTheHeaderPausesTheLightWithoutReplayingTheWriting() {
        val visible = mutableStateOf(true)
        ui.mainClock.autoAdvance = false
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Off)) {
                GlassWordmark(200.dp, 1600, Modifier.background(Color.Gray), animate = true, visible = visible.value)
            }
        }
        ui.mainClock.advanceTimeBy(2700)
        ui.runOnIdle { visible.value = false }
        ui.mainClock.advanceTimeBy(96)
        val paused = frame(0).asAndroidBitmap()
        ui.mainClock.advanceTimeBy(1200)
        assertTrue(paused.sameAs(frame(0).asAndroidBitmap()))
        ui.runOnIdle { visible.value = true }
        ui.mainClock.advanceTimeBy(16)
        assertTrue(paused.sameAs(frame(0).asAndroidBitmap()))
        ui.mainClock.advanceTimeBy(1200)
        assertTrue(!paused.sameAs(frame(0).asAndroidBitmap()))
    }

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
        val static = frame(1)
        val complete = static.neutralPixels()
        fun IntArray.highlights(third: Int) = indices.count {
            it % early.width * 3 / early.width == third && this[it] > 180
        }
        assertTrue(partial.highlights(0) > 0)
        assertEquals(0, partial.highlights(2))
        for (third in 0..2) assertTrue("Missing highlight in third $third", complete.highlights(third) > 0)

        ui.mainClock.advanceTimeBy(1600)
        val written = frame(0).neutralPixels()
        ui.mainClock.advanceTimeBy(1600)
        val later = frame(0).neutralPixels()
        ui.mainClock.advanceTimeBy(5200)
        val resting = frame(0).neutralPixels()
        assertTrue(static.asAndroidBitmap().sameAs(frame(1).asAndroidBitmap()))
        for (pixels in listOf(later, resting)) {
            // A neutral, motionless background isolates the light from mist animation.
            val moving = written.indices.count { abs(written[it] - pixels[it]) > 5 }
            assertTrue("Missing or excessive reflected light ($moving)", moving in 60..written.size / 12)
            for (third in 0..2) assertTrue(pixels.highlights(third) >= complete.highlights(third) * .95)
            // The pen never restarts and the light stays inside the original strokes.
            assertTrue(complete.indices.none { complete[it] > 190 && pixels[it] < 170 })
            for (y in 0 until early.height) for (x in 0 until early.width) {
                if (y < 4 || y >= early.height - 4 || x < 4 || x >= early.width - 4) {
                    val i = y * early.width + x
                    assertEquals(written[i], pixels[i])
                }
            }
        }
    }

    @Config(sdk = [30, 35])
    @Test fun refractionMovesBackgroundStripesOnlyInsideTheLettering() {
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Ultra)) {
                Column {
                    repeat(2) { row ->
                        val backdrop = rememberLayerBackdrop(backgroundColor = Color.Black)
                        Box {
                            Canvas(Modifier.matchParentSize().layerBackdrop(backdrop)) {
                                drawRect(Color.Blue)
                                for (x in 0 until size.width.toInt() step 16) {
                                    drawRect(Color.Red, Offset(x.toFloat(), 0f), Size(8f, size.height))
                                }
                            }
                            GlassWordmark(200.dp, 1600, animate = false, backdrop = if (row == 0) null else backdrop)
                        }
                    }
                }
            }
        }
        val control = frame(0)
        val w = control.width
        val flat = IntArray(w * control.height)
        val glass = IntArray(flat.size)
        control.readPixels(flat)
        frame(1).readPixels(glass)

        // Neutral highlights can desaturate a stripe, but cannot turn red into blue or vice versa.
        fun hue(pixel: Int) = RGB.red(pixel) - RGB.blue(pixel)
        val redToBlue = flat.indices.count { hue(flat[it]) > 32 && hue(glass[it]) < -32 }
        val blueToRed = flat.indices.count { hue(flat[it]) < -32 && hue(glass[it]) > 32 }
        assertTrue("No stripe displacement ($redToBlue / $blueToRed)", minOf(redToBlue, blueToRed) > flat.size / 1000)

        // Exclude antialiased edges and shadows by sampling clear areas of the control.
        fun clear(i: Int) = abs(hue(flat[i])) == 255
        val leaks = flat.indices.count { i ->
            i % w in 2 until w - 2 && i / w in 2 until control.height - 2 &&
                clear(i) && clear(i - 2) && clear(i + 2) && clear(i - 2 * w) && clear(i + 2 * w) &&
                flat[i] != glass[i]
        }
        assertEquals("Refraction escaped the lettering", 0, leaks)
    }

    @Test fun lensShaderBindsAndNormalsPointOutFromBothSidesOfTheO() {
        // Validate shader inputs even when the Compose test host has a software window.
        val resources = RuntimeEnvironment.getApplication().resources
        val shader = RuntimeShader(resources.openRawResource(R.raw.signature_lens).bufferedReader().use { it.readText() })
        val field = BitmapFactory.decodeResource(resources, R.drawable.opods_normals)
        shader.setInputBuffer("normals", BitmapShader(field, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setFloatUniform("fieldScale", 3f, 3f)
        shader.setFloatUniform("reach", 46f)
        RenderEffect.createRuntimeShaderEffect(shader, "mist")
        // The left upright crosses (12, 65) in the 328 x 108 viewport. Red encodes the
        // horizontal normal and blue encodes the radial distance, both at 3x resolution.
        fun sample(x: Int) = field.getPixel(x * 3, 65 * 3)
        assertTrue(RGB.blue(sample(12)) < 12)
        assertTrue(RGB.red(sample(7)) < 64)
        assertTrue(RGB.red(sample(17)) > 192)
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
