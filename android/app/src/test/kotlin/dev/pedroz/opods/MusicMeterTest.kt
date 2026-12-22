package dev.pedroz.opods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicMeterTest {
    // At 51.2 kHz a 1024-sample FFT gives exactly 50 Hz per bin.
    private fun note(hz: Int, magnitude: Int = 42) = ByteArray(1024).apply {
        this[hz / 50 * 2] = magnitude.toByte()
    }

    private fun active(levels: List<Double>) = levels.indices.filter { levels[it] > 0.0 }

    @Test fun silenceQuantizationNoiseAndPackedDcNyquistDoNotMoveTheFog() {
        val spectrum = MusicSpectrum()
        val fft = ByteArray(1024) { if (it % 2 == 0) 1 else -1 }
        fft[0] = 127
        fft[1] = -128
        val silent = List(16) { 0.0 }
        assertEquals(silent, spectrum.levels(fft, 48_000_000))
        assertEquals(silent, spectrum.levels(ByteArray(0), 48_000_000))
        assertEquals(silent, spectrum.levels(note(100), 0))
        assertEquals(silent, spectrum.levels(note(14_050), 51_200_000))
    }

    @Test fun bassBinsStaySeparateAtCommonPlaybackRates() {
        for (rate in listOf(44_100_000, 48_000_000)) {
            val spectrum = MusicSpectrum()
            for (bin in 1..4) {
                val fft = ByteArray(1024)
                fft[2 * bin] = -28
                assertEquals(listOf(bin - 1), active(spectrum.levels(fft, rate)))
            }
        }
    }

    @Test fun sameFrequencyMapsToSameBandAcrossCaptureSizesAndRates() {
        val spectrum = MusicSpectrum()
        val fft = note(200)
        // Fourth bin: 187.5 Hz at 48 kHz, 375 Hz at 96 kHz or half the capture size.
        assertEquals(listOf(3), active(spectrum.levels(fft, 48_000_000)))
        assertEquals(listOf(5), active(spectrum.levels(fft, 96_000_000)))
        assertEquals(listOf(5), active(spectrum.levels(fft.copyOf(512), 48_000_000)))
    }

    @Test fun simultaneousBassVocalsAndTrebleStayIndependentBetweenSamples() {
        val spectrum = MusicSpectrum()
        val chord = note(100).apply {
            this[2 * (1000 / 50)] = -80
            this[2 * (14_000 / 50) + 1] = 25
        }
        val levels = spectrum.levels(chord, 51_200_000)
        val next = spectrum.levels(note(500), 51_200_000)
        assertEquals(16, levels.size)
        assertEquals(listOf(1, 8, 15), active(levels))
        assertTrue(levels[8] > levels[1] && levels[1] > levels[15])
        assertEquals(listOf(6), active(next))
        assertEquals(List(16) { 0.0 }, spectrum.levels(ByteArray(1024), 51_200_000))
    }

    @Test fun bothComplexComponentsContributeWithoutClipping() {
        val fft = ByteArray(1024)
        fft[2] = 3
        fft[3] = -4
        val quiet = MusicSpectrum().levels(fft, 44_100_000)
        fft[2] = -5
        fft[3] = 0
        assertEquals(quiet, MusicSpectrum().levels(fft, 44_100_000))
        val loud = MusicSpectrum().levels(ByteArray(1024) { -128 }, 44_100_000)
        assertTrue(loud.all { it > quiet.first() && it < 1.0 })
    }

    @Test fun normalizingSustainedBassLeavesRoomForTheNextKickAndOtherBands() {
        val spectrum = MusicSpectrum()
        val bed = note(100, 64)
        val initial = spectrum.levels(bed, 51_200_000)[1]
        repeat(100) { spectrum.levels(bed, 51_200_000) }
        val settled = spectrum.levels(bed, 51_200_000)[1]
        assertTrue(initial > settled)
        assertEquals(0.5, settled, 0.01)
        val kick = spectrum.levels(note(100, 120), 51_200_000)
        assertTrue(kick[1] > settled + 0.1)
        assertTrue(spectrum.levels(note(4_000, 64), 51_200_000)[12] > 0.8)
    }
}
