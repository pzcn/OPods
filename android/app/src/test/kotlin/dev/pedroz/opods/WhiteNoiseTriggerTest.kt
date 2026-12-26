package dev.pedroz.opods

import android.app.Application
import android.content.Context
import android.media.AudioManager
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
    @Test fun cachedAndImportedDefaultsDoNotDownloadOrInterruptPlayback() {
        val app = RuntimeEnvironment.getApplication()
        val buds = "AA:BB:CC:DD:EE:05"
        val dir = app.filesDir.resolve("white_noise").apply { mkdirs() }
        val active = dir.resolve("official_24.mp3").apply { writeBytes(ByteArray(2048)) }
        dir.resolve("official_23.mp3").writeBytes(ByteArray(2048))
        dir.resolve("local.mp3").writeBytes(ByteArray(2048))
        app.getSharedPreferences(WhiteNoiseManager.PREFS, Context.MODE_PRIVATE).edit()
            .putString("customTracks", """[{"id":"custom_1","fileName":"local.mp3","name":"Test"}]""").apply()
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(active.absolutePath), ShadowMediaPlayer.MediaInfo(60_000, 0))
        try {
            WhiteNoiseManager.attach(app, buds)
            WhiteNoiseManager.play(app, "24", buds)
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            for (id in listOf("23", "custom_1")) {
                WhiteNoiseManager.setSelectedTrack(app, buds, id)
                val state = WhiteNoiseManager.snapshot(app, buds)
                assertEquals(id, state.getString("selectedTrackId"))
                assertTrue(state.isNull("downloadingId"))
                assertTrue(state.isNull("pendingPlayId"))
                assertTrue(state.getBoolean("playing"))
                assertEquals("24", state.getString("activeTrackId"))
            }
            WhiteNoiseManager.setSelectedTrack(app, "OTHER", "23")
            WhiteNoiseManager.setSelectedTrack(app, buds, "")
            WhiteNoiseManager.setSelectedTrack(app, buds, "missing")
            assertEquals("custom_1", WhiteNoiseManager.snapshot(app, buds).getString("selectedTrackId"))
        } finally {
            WhiteNoiseManager.resetSession()
        }
    }

    @Test fun earbudsAndCallsInterruptThePhonePlayerWithoutChangingItsDefault() {
        val app = RuntimeEnvironment.getApplication()
        val audio = app.getSystemService(AudioManager::class.java)
        val buds = "AA:BB:CC:DD:EE:03"
        val other = "AA:BB:CC:DD:EE:04"
        val file = app.filesDir.resolve("white_noise/official_24.mp3")
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(2048))
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(file.absolutePath), ShadowMediaPlayer.MediaInfo(60_000, 0))
        fun playing(): Boolean {
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            return WhiteNoiseManager.snapshot(app, buds).getBoolean("playing")
        }
        try {
            WhiteNoiseManager.attach(app, buds)
            WhiteNoiseManager.play(app, "24", buds)
            WhiteNoiseManager.playbackChanged(other, playingOnBuds = true, inCall = false)
            assertTrue(playing())
            WhiteNoiseManager.playbackChanged(buds, playingOnBuds = true, inCall = false)
            assertFalse(playing())
            WhiteNoiseManager.onEarbudTrigger(app, buds, "toggle")
            assertFalse(playing())
            WhiteNoiseManager.playbackChanged(buds, playingOnBuds = false, inCall = false)
            assertFalse(playing())
            WhiteNoiseManager.play(app, "24", buds)
            assertTrue(playing())
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            assertTrue(app.zenCallActive())
            WhiteNoiseManager.playbackChanged(buds, playingOnBuds = false, inCall = true)
            WhiteNoiseManager.play(app, "23", buds)
            assertFalse(playing())
            assertEquals("24", WhiteNoiseManager.snapshot(app, buds).getString("selectedTrackId"))
            audio.mode = AudioManager.MODE_NORMAL
            assertFalse(playing())
        } finally {
            audio.mode = AudioManager.MODE_NORMAL
            WhiteNoiseManager.resetSession()
        }
    }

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
