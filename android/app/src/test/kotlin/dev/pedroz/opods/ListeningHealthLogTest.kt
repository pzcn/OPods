package dev.pedroz.opods

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListeningHealthLogTest {
    @Test fun minimumCallVolumeIsNotMute() {
        assertEquals(20, listeningVolumePct(1, 5, false))
        assertEquals(0, listeningVolumePct(1, 5, true))
        assertEquals(0, listeningVolumePct(0, 15, false))
        assertEquals(0, listeningVolumePct(5, 0, false))
    }

    @Test fun systemVolumeUsesInclusiveUpperLimitsAndIgnoresSilence() {
        for (pct in 1..20) assertEquals(ListeningVolumeBand.LOW, ListeningVolumeBand.fromPercent(pct))
        for (pct in 21..50) assertEquals(ListeningVolumeBand.MODERATE, ListeningVolumeBand.fromPercent(pct))
        for (pct in 51..100) assertEquals(ListeningVolumeBand.HIGH, ListeningVolumeBand.fromPercent(pct))
        for (pct in listOf(-1, 0, 101)) assertNull(ListeningVolumeBand.fromPercent(pct))
    }

    @Test fun localMidnightSplitsPlaybackEvenWithFractionalOffset() {
        val midnight = Instant.parse("2026-12-24T18:15:00Z").epochSecond
        val rows = mutableListOf<Pair<Long, Int>>()
        listeningHours(midnight - 15, midnight + 3605, ZoneId.of("Asia/Kathmandu")) { hour, secs ->
            rows.add(hour to secs)
        }
        assertEquals(listOf(midnight - 3600 to 15, midnight to 3600, midnight + 3600 to 5), rows)
    }

    @Test fun delayedTickAndVolumeChangesCountEachSecondOnce() {
        val timer = ListeningTimeline()
        val rows = mutableListOf<Pair<Long, Int>>()
        fun sample(ms: Long, pct: Int) = timer.advance(ms, ms + 100_000L, pct) { a, b, value ->
            rows.add((b / 1000L - a / 1000L) to value)
        }
        sample(0, 0)
        sample(600, 10)
        sample(1200, 20)
        sample(181200, 80)
        sample(191200, 0)
        sample(193200, 60)
        assertEquals(listOf(1L to 20, 180L to 80, 2L to 60), rows)
    }

    @Test fun clearResetsActiveSegmentAndClockChangesDoNotChangeDuration() {
        val timer = ListeningTimeline()
        val rows = mutableListOf<Long>()
        fun sample(elapsed: Long, wall: Long) = timer.advance(elapsed, wall, 50) { start, end, _ ->
            rows.add(end - start)
        }
        sample(100, 50_000)
        sample(20_100, 70_000)
        rows.clear()
        sample(30_100, 40_000)
        assertEquals(listOf(10_000L), rows)
    }
}
