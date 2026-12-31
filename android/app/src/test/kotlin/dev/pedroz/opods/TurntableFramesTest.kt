package dev.pedroz.opods

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import kotlin.math.PI
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TurntableFramesTest {
    @get:Rule val ui = createComposeRule()

    // Clip2 timing with synthetic independent rectangles. No device assets are bundled.
    private fun reel(views: Int = 180, payload: ByteArray = ByteArray(8)): ByteArray {
        val data = ByteBuffer.allocate(44 + views * (24 + payload.size)).order(LITTLE_ENDIAN)
        fun tag(name: String) { data.put(name.toByteArray(Charsets.US_ASCII)) }
        fun value(n: Int) { repeat(3) { data.put((n ushr (8 * it)).toByte()) } }
        tag("RIFF")
        data.putInt(data.capacity() - 8)
        tag("WEBP")
        tag("VP8X")
        data.putInt(10).putInt(18)
        value(7)
        value(7)
        tag("ANIM")
        data.putInt(6).putInt(0).putShort(0)
        repeat(views) { i ->
            tag("ANMF")
            data.putInt(16 + payload.size)
            value(i % 2) // Alternating x = 0 and x = 2
            value(1)
            value(3)
            value(3)
            value(33)
            data.put(2).put(payload)
        }
        return data.array()
    }

    @Test fun clip2ShowsEveryViewOncePerTurnOnBothRefreshRates() {
        val frames = TurntableFrames(reel())
        assertEquals(9.0, 1.0 / frames.spinRate, 1e-8)
        assertEquals(14.0, 1.0 / HOME_MESH_SPIN, 1e-8)
        for (hz in listOf(60, 120)) {
            var angle = 0.0
            var previous = 0
            var changes = 0
            var last = 0L
            for (i in 1..hz * 9) {
                val now = i * 1_000_000_000L / hz
                angle += spinStep(1.0, (now - last) * 1e-9, frames.spinRate)
                val index = frames.index(angle)
                if (index != previous) {
                    assertEquals((previous + 1) % frames.count, index)
                    changes++
                    previous = index
                }
                last = now
            }
            assertEquals(180, changes)
            assertEquals(0, previous)
        }
    }

    @Test fun prefetchFollowsDragDirectionAndSkipsJumps() {
        val frames = TurntableFrames(reel())
        assertEquals(179, frames.index(-2 * PI / 180))
        assertEquals(0, frames.nextIndex(178, 179))
        assertEquals(1, frames.nextIndex(179, 0))
        assertEquals(178, frames.nextIndex(0, 179))
        assertNull(frames.nextIndex(-1, 0))
        assertNull(frames.nextIndex(12, 12))
        assertNull(frames.nextIndex(12, 55))
        assertThrows(IllegalArgumentException::class.java) { TurntableFrames(reel().dropLast(1).toByteArray()) }
    }

    private fun redFrame(): ByteArray {
        val source = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.RED)
        val out = ByteArrayOutputStream()
        assertTrue(source.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out))
        val bytes = out.toByteArray()
        // Skia can include a VP8X header and an ICC profile. An ANMF holds only the image chunk.
        var offset = 12
        val input = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN)
        while (offset + 8 <= bytes.size && String(bytes, offset, 4, Charsets.US_ASCII) != "VP8L") {
            val length = input.getInt(offset + 4)
            offset += 8 + length + (length and 1)
        }
        check(offset + 8 <= bytes.size) { bytes.take(64).joinToString { "%02X".format(it) } }
        val length = input.getInt(offset + 4)
        return bytes.copyOfRange(offset, offset + 8 + length + (length and 1))
    }

    @Test fun croppedFramesKeepTheirMarginsOnDisplayAndInSavedStills() {
        val frames = TurntableFrames(reel(2, redFrame()))
        val image = frames.decode(1, frames.sampleSize(8))
        val still = image.snapshot()
        assertSame(still, image.snapshot())
        assertEquals(8, still.width)
        assertEquals(Color.TRANSPARENT, still.getPixel(1, 3))
        assertEquals(Color.RED, still.getPixel(2, 3))
        assertEquals(Color.TRANSPARENT, still.getPixel(6, 3))
        val target = Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888)
        image.draw(Canvas(target), 24f, 16f, Paint(Paint.FILTER_BITMAP_FLAG))
        assertEquals(Color.RED, target.getPixel(9, 6))
        assertEquals(Color.TRANSPARENT, target.getPixel(6, 6))
        assertEquals(Color.TRANSPARENT, target.getPixel(17, 6))
        val scaled = frames.decode(0, frames.sampleSize(4)).snapshot()
        assertEquals(4, scaled.width)
        assertEquals(Color.RED, scaled.getPixel(0, 1))
        assertEquals(Color.TRANSPARENT, scaled.getPixel(3, 1))
    }

    @Test fun switchingEarbudsWaitsForTheLiveModelAndNavigatesOnce() {
        val english = NativeLanguage.english
        NativeLanguage.resolve("zh", "zh")
        val file = RuntimeEnvironment.getApplication().filesDir.resolve("artwork/067410_1.model.webp")
        file.parentFile!!.mkdirs()
        file.writeBytes(reel(180, redFrame()))
        val key = HeroModelMemory.key("AA", "067410", 1)
        val paths = listOf(file.absolutePath)
        HeroModelMemory.put(key, paths, 0, PI / 2, HOME_MESH_SPIN, null)
        val vm = PodsViewModel {}
        val device = json("address" to "AA", "name" to "Test buds", "model" to "Test buds",
            "product" to "067410", "color" to 1)
        vm.environment(json(ONBOARDING_COMPLETE to true, "selectedDevice" to "AA", "savedDevices" to listOf(device)))
        vm.accept(json("id" to 1L, "phase" to "connected", "address" to "AA", "device" to device))
        val visits = mutableListOf<Boolean>()
        lateinit var dispatcher: androidx.activity.OnBackPressedDispatcher
        ui.mainClock.autoAdvance = false
        try {
            ui.setContent {
                dispatcher = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                OPodsApp(vm, { method, args, done ->
                    if (method == "lobby") visits += args.getBoolean("visible")
                    done(if (method == "modelFetch") paths else true)
                }, MiuixKit)
            }
            ui.mainClock.advanceTimeBy(80)
            val switch = ui.onNodeWithContentDescription("切换耳机").assertIsDisplayed()
            // The placeholder photo disappears only after the WebP decoder supplies a frame.
            ui.waitUntil(5000) {
                ui.mainClock.advanceTimeByFrame()
                ui.onAllNodesWithContentDescription("Test buds", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
            }
            // Back during the turn cancels the pending navigation, not the activity.
            switch.performClick()
            ui.mainClock.advanceTimeBy(48)
            ui.runOnUiThread { dispatcher.onBackPressed() }
            ui.mainClock.advanceTimeBy(350)
            ui.runOnIdle { assertEquals(listOf(false), visits) }
            switch.performClick()
            ui.mainClock.advanceTimeBy(64)
            switch.performClick()
            ui.mainClock.advanceTimeBy(64)
            ui.runOnIdle { assertEquals(listOf(false), visits) }
            ui.mainClock.advanceTimeBy(700)
            ui.runOnIdle {
                assertEquals(listOf(false, true), visits)
                assertEquals(0.0, requireNotNull(HeroModelMemory.get(key)).angle, 1e-6)
            }
        } finally {
            ui.mainClock.autoAdvance = true
            HeroModelMemory.clear()
            NativeLanguage.resolve(if (english) "en" else "zh", "zh")
            file.delete()
        }
    }
}
