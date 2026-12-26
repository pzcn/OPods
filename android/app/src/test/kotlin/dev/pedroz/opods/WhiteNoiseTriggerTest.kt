package dev.pedroz.opods

import android.app.Application
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WhiteNoiseTriggerTest {
    @Test fun focusGestureTogglesTheSelectedSoundOnlyForTheActiveEarbuds() {
        val app = RuntimeEnvironment.getApplication()
        val buds = "AA:BB:CC:DD:EE:01"
        val other = "AA:BB:CC:DD:EE:02"
        val sound = app.filesDir.resolve("white_noise/official_23.mp3")
        sound.parentFile!!.mkdirs()
        sound.writeBytes(ByteArray(2048))
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(sound.absolutePath), ShadowMediaPlayer.MediaInfo(60_000, 0))

        fun trigger(address: String, kind: String = "toggle") {
            WhiteNoiseManager.onEarbudTrigger(app, address, kind)
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        }
        fun playing() = WhiteNoiseManager.snapshot(app, buds).getBoolean("playing")
        try {
            WhiteNoiseManager.attach(app, buds)
            WhiteNoiseManager.setSelectedTrack(app, buds, "23")
            trigger(other)
            assertFalse(playing())
            trigger(buds)
            assertTrue(playing())
            assertEquals("23", WhiteNoiseManager.snapshot(app, buds).getString("activeTrackId"))
            trigger(buds)
            assertFalse(playing())
            trigger(buds)
            trigger(buds, "stop")
            assertFalse(playing())
            WhiteNoiseManager.setGestureEnabled(app, buds, false)
            trigger(buds)
            assertFalse(playing())
        } finally {
            WhiteNoiseManager.resetSession()
        }
    }
}
