package dev.pedroz.opods

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhiteNoiseQueueTest {
    @Test fun stopCancelsAutoplayButKeepsManualDownloads() {
        val queue = WhiteNoiseQueue()
        val play = queue.begin("22", true)
        queue.cancelPlayback()
        assertFalse(queue.finish(play))
        val cache = queue.begin("22", false)
        queue.cancelPlayback()
        assertTrue(queue.finish(cache))
    }

    @Test fun reconnectAndTrackSwitchRejectLateDownloadCompletion() {
        val queue = WhiteNoiseQueue()
        val old = queue.begin("22", true)
        queue.clear()
        val fresh = queue.begin("22", true)
        assertFalse(queue.finish(old))
        val next = queue.begin("23", true)
        assertFalse(queue.finish(fresh))
        assertTrue(queue.finish(next))
        assertFalse(queue.finish(next))
    }
}
