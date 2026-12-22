package dev.pedroz.opods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicMeterTest {
    private fun musicLevels(fft: ByteArray, rate: Int) = MusicSpectrum().levels(fft, rate)

    // A sample rate of 51.2 kHz gives exactly 50 Hz bins.
    private fun note(hz: Int, magnitude: Int = 42) = ByteArray(1024).apply {
        this[hz / 50 * 2] = magnitude.toByte()
    }

    @Test fun silenceAndPackedDcNyquistDoNotMoveTheFog() {
        val fft = ByteArray(1024)
        fft[0] = 127
        fft[1] = -128
        val silent = listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.5)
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
        assertEquals(listOf(0.0, overall, shifted[2], 0.0), shifted.take(4))
        assertEquals(shifted, musicLevels(fft.copyOf(512), 48_000_000))
    }

    @Test fun equalAmplitudeTonesHaveTheSameOverallLevelButDistinctBands() {
        fun tone(hz: Int) = musicLevels(note(hz), 51_200_000).take(4)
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
        for (i in 0..3) assertTrue(loud[i] > quiet[i] && loud[i] < 1.0)
        assertTrue(loud.all { it in 0.0..1.0 })
    }

    @Test fun firstAttackAndEqualVolumeNoteChangesTriggerButSustainedNotesDoNot() {
        val spectrum = MusicSpectrum()
        val low = note(350)
        val high = note(1_800)
        assertTrue(spectrum.levels(low, 51_200_000)[4] > 0.8)
        repeat(12) { assertEquals(0.0, spectrum.levels(low, 51_200_000)[4], 0.0) }
        assertTrue(spectrum.levels(high, 51_200_000)[4] > 0.8)
        assertEquals(0.0, spectrum.levels(high, 51_200_000)[4], 0.0)
        assertEquals(0.0, spectrum.levels(ByteArray(1024), 51_200_000)[4], 0.0)
    }

    @Test fun toneFollowsMelodicDirectionAndReturnsToNeutralForBroadbandNoise() {
        val spectrum = MusicSpectrum()
        fun position(hz: Int): Double {
            val fft = note(hz)
            repeat(12) { spectrum.levels(fft, 51_200_000) }
            return spectrum.levels(fft, 51_200_000)[5]
        }
        assertTrue(position(300) < 0.25)
        assertTrue(position(1_800) > 0.8)
        val diffuse = ByteArray(1024) { 23 }
        repeat(20) { spectrum.levels(diffuse, 51_200_000) }
        assertEquals(0.5, spectrum.levels(diffuse, 51_200_000)[5], 0.001)
        assertEquals(0.5, position(100), 0.001)
        assertEquals(0.5, position(8_000), 0.001)
    }

    @Test fun normalizingSustainedBassLeavesRoomForTheNextKick() {
        val spectrum = MusicSpectrum()
        val bed = note(100, 64)
        val initial = spectrum.levels(bed, 51_200_000)[0]
        repeat(100) { spectrum.levels(bed, 51_200_000) }
        val settled = spectrum.levels(bed, 51_200_000)[0]
        assertTrue(initial > settled)
        assertEquals(0.5, settled, 0.01)
        val kick = spectrum.levels(note(100, 120), 51_200_000)
        assertTrue(kick[0] > settled + 0.1)
        assertTrue(kick[4] > 0.6)
        assertEquals(0.0, spectrum.levels(note(100, 121), 51_200_000)[4], 0.0)
    }
}
