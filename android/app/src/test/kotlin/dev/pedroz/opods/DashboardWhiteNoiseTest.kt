package dev.pedroz.opods

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DashboardWhiteNoiseTest {
    private val data = json(
        "deviceKey" to "AA",
        "selectedTrackId" to "rain",
        "tracks" to listOf(
            json("id" to "rain", "name" to "Rain", "downloaded" to true),
            json("id" to "sea", "name" to "Sea", "downloaded" to false),
            json("id" to "incomplete"),
        ),
    )

    private fun state(payload: JSONObject = data, phase: String = "connected") = PodsState(
        frame = json("id" to 31L, "phase" to phase, "address" to "aa", "whiteNoise" to payload),
    )

    @Test fun onlyCurrentConnectedEarbudsExposePlayback() {
        assertEquals(WhiteNoiseAction.Play, state().dashboardNoise()?.action)
        assertNull(state(phase = "idle").dashboardNoise())
        assertNull(state(data.put("deviceKey", "PREVIEW:X3"), "preview").dashboardNoise())
        assertNull(state(data.put("deviceKey", "BB")).dashboardNoise())
        assertNull(state(JSONObject()).dashboardNoise())
    }

    @Test fun missingOrBusyCloudTrackCannotStartOrReplaceADownload() {
        for (id in listOf("missing", "incomplete", "")) {
            assertNull(state(data.put("selectedTrackId", id)).dashboardNoise()?.action)
        }
        assertEquals(WhiteNoiseAction.Download, state(data.put("selectedTrackId", "sea")).dashboardNoise()?.action)
        assertNull(state(data.put("downloadingId", "rain")).dashboardNoise()?.action)
    }

    @Test fun aManualDownloadCannotBeCancelledByThePlayer() {
        data.put("selectedTrackId", "sea").put("downloadingId", "sea")
        val manual = state().dashboardNoise()!!
        assertTrue(manual.downloading)
        assertFalse(manual.cancellingDownload)
        assertNull(manual.action)
        data.put("selectedTrackId", "rain")
        val cached = state().dashboardNoise()!!
        assertEquals("Rain", cached.name)
        assertFalse(cached.downloading)
        assertEquals(WhiteNoiseAction.Play, cached.action)
    }

    @Test fun activeAndPendingTracksOverrideTheDefaultAndCanAlwaysBeStopped() {
        data.put("pendingPlayId", "sea").put("downloadingId", "sea")
        val pending = state().dashboardNoise()!!
        assertEquals("Sea", pending.name)
        assertTrue(pending.cancellingDownload)
        assertEquals(WhiteNoiseAction.Stop, pending.action)
        data.put("downloadingId", JSONObject.NULL)
        val preparing = state().dashboardNoise()!!
        assertFalse(preparing.cancellingDownload)
        assertEquals(WhiteNoiseAction.Stop, preparing.action)
        data.put("pendingPlayId", JSONObject.NULL).put("playing", true).put("activeTrackId", "sea").put("timerEndsAt", 12345L)
        val playing = state().dashboardNoise()!!
        assertEquals("Sea", playing.name)
        assertEquals(12345L, playing.endsAt)
        assertEquals(WhiteNoiseAction.Stop, playing.action)
        data.remove("tracks")
        assertEquals(WhiteNoiseAction.Stop, state().dashboardNoise()?.action)
    }
}
