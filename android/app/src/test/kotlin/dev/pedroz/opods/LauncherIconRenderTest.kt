package dev.pedroz.opods

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconRenderTest {
    @Suppress("DEPRECATION")
    @Test fun hyperOsRecentsKeepsTheRingAndDotAndFollowsTheSelectedIcon() {
        ShadowBuild.setManufacturer("Xiaomi")
        val app = RuntimeEnvironment.getApplication()
        fun pixels(id: String): IntArray {
            val bitmap = requireNotNull(LauncherIcons.taskDescription(app, id).icon)
            return IntArray(bitmap.width * bitmap.height).also {
                bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            }
        }
        val sky = pixels("default")
        assertTrue(sky.contains(Color.rgb(0, 122, 255)))
        assertTrue(sky.contains(Color.rgb(238, 246, 255)))
        assertTrue(sky.contains(Color.rgb(158, 212, 255)))
        assertTrue(pixels("porcelain").contains(Color.rgb(250, 251, 251)))
        assertTrue(sky.contentEquals(pixels("default")))
    }

    @Test fun adaptiveIconsAreDistinctAndOpaqueAtLauncherSize() {
        val app = RuntimeEnvironment.getApplication()
        val seen = mutableSetOf<Int>()
        val size = 48
        val pixels = IntArray(size * size)
        for (choice in LauncherIcons.choices) {
            val icon = app.getDrawable(choice.resource) as AdaptiveIconDrawable
            val preview = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            LauncherIcons.drawPreview(icon, Canvas(preview), size)
            preview.getPixels(pixels, 0, size, 0, 0, size, size)
            assertTrue(choice.id, pixels.all { Color.alpha(it) == 255 })
            assertTrue(choice.id, seen.add(pixels.contentHashCode()))
            assertTrue(choice.id, pixels.any { it != pixels.first() })
            System.getenv("OPODS_CAPTURE_DIR")?.let { dir ->
                val bitmap = Bitmap.createBitmap(288, 288, Bitmap.Config.ARGB_8888)
                LauncherIcons.drawPreview(icon, Canvas(bitmap), bitmap.width)
                File(dir, "icon-${choice.id}.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
        assertEquals(LauncherIcons.choices.size, seen.size)
    }
}
