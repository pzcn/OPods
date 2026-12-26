package dev.pedroz.opods

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WhiteNoiseQueueTest {
    @Test fun stopCancelsAutoplayButKeepsManualDownloads() {
        val queue = WhiteNoiseQueue()
        val play = requireNotNull(queue.begin("22", true))
        queue.cancelPlayback()
        assertFalse(queue.finish(play))
        val cache = requireNotNull(queue.begin("22", false))
        queue.cancelPlayback()
        assertTrue(queue.finish(cache))
    }

    @Test fun reconnectAndTrackSwitchRejectLateDownloadCompletion() {
        val queue = WhiteNoiseQueue()
        val old = requireNotNull(queue.begin("22", true))
        queue.clear()
        val fresh = requireNotNull(queue.begin("22", true))
        assertFalse(queue.finish(old))
        val next = requireNotNull(queue.begin("23", true))
        assertFalse(queue.finish(fresh))
        assertTrue(queue.finish(next))
        assertFalse(queue.finish(next))
    }

    @Test fun choosingAnotherDefaultKeepsThePreviewAndRejectsStaleCacheCompletions() {
        val queue = WhiteNoiseQueue()
        val preview = requireNotNull(queue.begin("22", true))
        queue.select("23")
        val first = requireNotNull(queue.begin("23", false))
        queue.select("24")
        val latest = requireNotNull(queue.begin("24", false))
        assertFalse(queue.finish(first))
        assertSame(preview, queue.current)
        assertTrue(preview.autoPlay)
        assertFalse(preview.selectDefault)
        assertTrue(queue.finish(preview))
        assertSame(latest, queue.current)
        assertFalse(latest.autoPlay)
        assertTrue(queue.finish(latest))
    }

    @Test fun previewAndDefaultShareOneDownloadEvenWhenPlaybackStops() {
        for (previewFirst in listOf(true, false)) {
            val queue = WhiteNoiseQueue()
            val request = requireNotNull(queue.begin("22", previewFirst))
            queue.select("22")
            assertNull(queue.begin("22", !previewFirst, selectDefault = false))
            assertNull(queue.begin("22", false))
            assertTrue(request.autoPlay)
            queue.cancelPlayback()
            assertSame(request, queue.current)
            assertFalse(request.autoPlay)
            assertTrue(queue.finish(request))
        }
    }

    @Test fun switchingDevicesInvalidatesBothRequestsEvenForTheSameDefault() {
        val queue = WhiteNoiseQueue()
        val preview = requireNotNull(queue.begin("22", true))
        val cache = requireNotNull(queue.begin("24", false))
        queue.clear()
        val next = requireNotNull(queue.begin("24", false))
        assertFalse(queue.finish(preview))
        assertFalse(queue.finish(cache))
        assertTrue(queue.finish(next))
    }
}
