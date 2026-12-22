package dev.pedroz.opods

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Test

class ListeningObserverTest {
    @Test fun musicElsewhereIsNotEarbudPlaybackOrKnownStandby() {
        val normal = AudioManager.MODE_NORMAL
        assertEquals("playing", listeningState(normal, musicActive = true, mediaHere = true))
        assertEquals("unknown", listeningState(normal, musicActive = true, connected = true))
        assertEquals("unknown", listeningState(normal))
        assertEquals("idle", listeningState(normal, connected = true))
        assertEquals("idle", listeningState(normal, connected = true, mediaHere = true))
    }

    @Test fun callsRequireBothCommunicationModeAndMatchingRoute() {
        for (mode in listOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)) {
            assertEquals("call", listeningState(mode, callHere = true))
            assertEquals("unknown", listeningState(mode, connected = true))
            assertEquals("unknown", listeningState(mode, musicActive = true, mediaHere = true))
        }
        assertEquals("unknown", listeningState(AudioManager.MODE_RINGTONE, callHere = true))
        assertEquals("idle", listeningState(AudioManager.MODE_NORMAL, callHere = true, connected = true))
    }
}
