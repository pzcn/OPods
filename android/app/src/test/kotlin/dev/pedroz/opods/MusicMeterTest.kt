package dev.pedroz.opods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicMeterTest {
    @Test fun silenceAndPackedDcNyquistDoNotMoveTheFog() {
        val fft = ByteArray(1024)
        fft[0] = 127
        fft[1] = -128
        val silent = listOf(0.0, 0.0, 0.0, 0.0)
        assertEquals(silent, musicLevels(fft, 48_000_000))
        assertEquals(silent, musicLevels(ByteArray(0), 48_000_000))
        assertEquals(silent, musicLevels(fft, 0))
    }

    @Test fun bassRangeFollowsSamplingRateAndCaptureSize() {
        val fft = ByteArray(1024)
        fft[8] = -28 // fourth bin at 48 kHz is 187.5 Hz
        val (bass, overall) = musicLevels(fft, 48_000_000)
        assertTrue(bass > 0 && overall > 0)
        val shifted = musicLevels(fft, 96_000_000)
        assertTrue(shifted[2] > 0)
        assertEquals(listOf(0.0, overall, shifted[2], 0.0), shifted)
        assertEquals(shifted, musicLevels(fft.copyOf(512), 48_000_000))
    }

    @Test fun equalAmplitudeTonesHaveTheSameOverallLevelButDistinctBands() {
        // Synthetic 50 Hz bins expose the cutoffs exactly without any spectral leakage.
        fun tone(hz: Int) = musicLevels(ByteArray(1024).apply { this[hz / 50 * 2] = 42 }, 51_200_000)
        val bass = tone(200)
        val mid = tone(250)
        val high = tone(2_550)
        assertTrue(bass[0] > 0 && mid[2] > 0 && high[3] > 0)
        assertEquals(listOf(bass[0], bass[1], 0.0, 0.0), bass)
        assertEquals(listOf(0.0, bass[1], mid[2], 0.0), mid)
        assertEquals(listOf(0.0, bass[1], 0.0, high[3]), high)
        assertEquals(mid, tone(2_500))
        assertEquals(high, tone(14_000))
        assertEquals(listOf(0.0, 0.0, 0.0, 0.0), tone(14_050))
    }

    @Test fun bothComplexComponentsContributeWithoutClipping() {
        val fft = ByteArray(1024)
        fft[2] = 3
        fft[3] = -4
        val quiet = musicLevels(fft, 44_100_000)
        fft[2] = -5
        fft[3] = 0
        assertEquals(quiet, musicLevels(fft, 44_100_000))
        val loud = musicLevels(ByteArray(1024) { -128 }, 44_100_000)
        for (i in loud.indices) assertTrue(loud[i] > quiet[i] && loud[i] < 1.0)
    }
}
