package dev.pedroz.opods

import android.app.Application
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.VolumeShaper
import android.os.Looper
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.util.DataSource
import java.time.Duration
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [WhiteNoiseTimerTest.Player::class])
class WhiteNoiseTimerTest {
    // Inspect the exact platform curve and run the fallback on an unsupported output.
    @Implements(MediaPlayer::class)
    class Player : ShadowMediaPlayer() {
        lateinit var curve: VolumeShaper.Configuration
        @Implementation
        protected fun createVolumeShaper(configuration: VolumeShaper.Configuration): VolumeShaper {
            curve = configuration
            throw UnsupportedOperationException()
        }
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val buds = "AA:BB:CC:DD:EE:01"
    private val manager = WhiteNoiseManager
    private lateinit var player: Player
    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    private fun state() = manager.snapshot(app, buds)
    private fun output(expected: Float) {
        assertEquals(expected, player.leftVolume, .002f)
        assertEquals(expected, player.rightVolume, .002f)
    }

    @Before fun start() {
        val file = app.filesDir.resolve("white_noise/official_23.mp3")
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(2048))
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(file.absolutePath), ShadowMediaPlayer.MediaInfo(180_000, 0))
        ShadowMediaPlayer.setCreateListener { _, shadow -> player = shadow as Player }
        manager.attach(app, buds)
        manager.setVolume(app, .8f, buds)
        manager.setTimer(app, 1, buds)
        manager.play(app, "23", buds)
        advance(0)
        assertTrue(state().getBoolean("playing"))
    }

    @After fun finish() {
        manager.resetSession()
        ShadowMediaPlayer.setCreateListener(null)
    }

    @Test fun nativeCurveKeepsTheFullLevelUntilTheFinalThirtySeconds() {
        for (minutes in listOf(1, 15, 180)) {
            manager.setTimer(app, minutes, buds)
            val curve = player.curve
            val times = curve.times
            val gains = curve.volumes
            assertEquals(minutes * 60_000L, curve.duration)
            assertEquals(0f, times.first(), 0f)
            assertEquals(1f, times.last(), 0f)
            assertEquals(30_000f, (1f - times[1]) * curve.duration, 1f)
            assertEquals(1f, gains[0], 0f)
            assertEquals(1f, gains[1], 0f)
            assertEquals(0f, gains.last(), 0f)
            for (i in 2..times.lastIndex) {
                assertTrue(times[i] > times[i - 1])
                assertTrue(gains[i] < gains[i - 1])
            }
        }
    }

    @Test fun fadeMultipliesVolumeAndFocusWithoutMovingTheDeadline() {
        val deadline = state().getLong("timerEndsAt")
        val audio = shadowOf(app.getSystemService(AudioManager::class.java))
        val listener = requireNotNull(audio.lastAudioFocusRequest).listener
        advance(30_000)
        output(.8f)
        advance(15_000)
        output(.4f)
        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        output(.1f)
        manager.setVolume(app, .6f, buds)
        output(.075f)
        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        output(.3f)
        manager.setBackgroundMode(app, true, buds)
        output(.35f)
        assertEquals(.70, state().getDouble("volume"), .001)
        assertEquals(deadline, state().getLong("timerEndsAt"))
        advance(14_999)
        assertTrue(state().getBoolean("playing"))
        output(0f)
        advance(1)
        assertFalse(state().getBoolean("playing"))
        assertEquals(0L, state().getLong("timerEndsAt"))
    }

    @Test fun cancellationAndExtensionClearPreviousFadesAndStops() {
        advance(45_000)
        output(.4f)
        manager.setTimer(app, 0, "other")
        output(.4f)
        manager.setTimer(app, 1, buds)
        output(.8f)
        advance(45_000)
        output(.4f)
        manager.setTimer(app, 0, buds)
        output(.8f)
        advance(30_000)
        assertTrue(state().getBoolean("playing"))
        assertEquals(0L, state().getLong("timerEndsAt"))
        output(.8f)
    }

    @Test fun elapsedTimeIncludesSleepAndOldCallbacksCannotStopANewPlayer() {
        advance(30_000)
        ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(15))
        advance(100)
        assertEquals(.4f, player.leftVolume, .01f)
        manager.playbackChanged(buds, playingOnBuds = false, inCall = true)
        assertFalse(state().getBoolean("playing"))
        manager.play(app, "23", buds)
        advance(30_000)
        assertTrue(state().getBoolean("playing"))
        output(.8f)
        manager.stop()
        assertFalse(state().getBoolean("playing"))
    }
}
