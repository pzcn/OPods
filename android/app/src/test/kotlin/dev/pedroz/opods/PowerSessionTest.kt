package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PowerSessionTest {
    private val session = PowerSession("A", 42)
    private val snap = JSONObject("""{
      "parts":[{"percent":80,"wear":3},{"percent":79,"charging":true,"wear":0},{}],
      "controls":{"anc":{"value":5},"codec":{"value":3}},
      "capabilities":[4,8]
    }""")
    private fun frame(source: String = "query") = JSONObject()
        .put("parts", snap.getJSONArray("parts"))
        .put("fresh", JSONArray("[true,true,false]")).put("source", source)

    @Test fun repeatedReadingsCountButContextChangesDoNotInventReadings() {
        val first = session.sample(snap, "playing", 1000, 101000, frame())!!
        assertEquals("anc", first.getString("mode"))
        assertEquals("[true,false]", first.getJSONArray("active").toString())
        assertEquals("[80,79,null]", first.getJSONArray("levels").toString())
        assertEquals(3, first.getInt("codec"))
        assertNull(session.sample(snap, "playing", 1100, 101100))
        val paused = session.sample(snap, "idle", 1200, 101200)!!
        assertEquals("idle", paused.getString("mode"))
        assertEquals("anc", paused.getString("target"))
        assertEquals("[false,false]", modelInput(paused).getJSONArray("fresh").toString())
        val report = session.sample(snap, "idle", 301000, 401000, frame("push"))!!
        val input = modelInput(report)
        assertEquals("[true,true]", input.getJSONArray("fresh").toString())
        assertEquals("[80,79]", input.getJSONArray("levels").toString())
        assertEquals(301000L, input.getLong("t"))
        assertEquals(300000L, session.diagnostics().getJSONArray("intervals").getLong(0))
        assertEquals(1, session.diagnostics().getJSONArray("pushes").getInt(0))
        assertEquals(1, session.diagnostics().getJSONArray("queries").getInt(0))
    }

    @Test fun identifiesOtherPlayerAndCallWithoutCountingBoxedBuds() {
        snap.put("peers", JSONArray("""[{"connected":true,"playing":true,"local":false}]"""))
        snap.getJSONObject("controls").getJSONObject("anc").put("value", 1)
        assertEquals("normal", session.sample(snap, "idle", 1, 1)!!.getString("mode"))
        assertEquals("call", session.sample(snap, "call", 2, 2)!!.getString("mode"))
        snap.getJSONArray("parts").getJSONObject(0).put("wear", 0)
        assertEquals("unknown", session.sample(snap, "playing", 3, 3)!!.getString("mode"))
        assertEquals("end", session.sample(snap, "end", 4, 4)!!.getString("mode"))
    }

    @Test fun onboardPlaybackCountsOnceWithoutCreatingBatteryReadings() {
        snap.put("zenFile", JSONObject("""{"id":-1,"valid":true}"""))
        assertEquals("idle", session.sample(snap, "idle", 1, 1, frame())!!.getString("mode"))
        val zen = JSONObject().put("value", 1)
        snap.getJSONObject("controls").put("offlineZen", zen)
        val started = session.sample(snap, "idle", 2, 2)!!
        assertEquals("anc", started.getString("mode"))
        assertEquals("[false,false,false]", started.getJSONArray("fresh").toString())
        assertNull(session.sample(snap, "playing", 3, 3))
        assertEquals("call", session.sample(snap, "call", 4, 4)!!.getString("mode"))
        zen.put("value", 0)
        assertEquals("idle", session.sample(snap, "idle", 5, 5)!!.getString("mode"))
        assertEquals(1L, session.diagnostics().getJSONArray("lastRead").getLong(0))
    }

    @Test fun interpolationOnlyAccumulatesPlaybackUntilEachEarChangesLevel() {
        val right = snap.getJSONArray("parts").getJSONObject(1)
        right.put("charging", false).put("wear", 3)
        fun sample(min: Int, audio: String, report: Boolean = true): List<Long> {
            session.sample(snap, audio, min * 60_000L, min * 60_000L, if (report) frame() else null)
            val played = session.diagnostics().getJSONArray("playedMs")
            return List(2) { played.getLong(it) / 60_000L }
        }
        assertEquals(listOf(0L, 0L), sample(0, "playing"))
        assertEquals(listOf(6L, 6L), sample(6, "playing"))
        assertEquals(listOf(9L, 9L), sample(9, "idle", false))
        assertEquals(listOf(9L, 9L), sample(15, "playing", false))
        right.put("percent", 69)
        assertEquals(listOf(12L, 0L), sample(18, "playing"))
        assertEquals(listOf(14L, 2L), sample(20, "call", false))
        assertEquals(listOf(14L, 2L), sample(26, "playing", false))
        assertEquals(listOf(0L, 0L), sample(40, "playing"))
    }

    @Test fun stalePredictionsExpireWithoutInventingNewSamples() {
        val estimate = JSONObject("""{"minutes":[180,95],"diagnostics":{"lastRead":[1,600001]}}""")
        assertFalse(expireMinutes(estimate, 900001))
        assertTrue(expireMinutes(estimate, 900002))
        assertEquals("[null,95]", estimate.getJSONArray("minutes").toString())
        assertFalse(expireMinutes(estimate, 900003))
    }

    @Test fun missingAncReadingsNeverMixWithConfirmedPlayback() {
        val controls = snap.getJSONObject("controls")
        controls.remove("anc")
        fun mode() = session.sample(snap, "playing", 1000L, 1000L, frame())!!.getString("mode")
        snap.remove("capabilities")
        assertEquals("unknown", mode())
        snap.put("controlsReady", true)
        assertEquals("normal", mode())
        snap.put("capabilities", JSONArray("[4,8]"))
        assertEquals("unknown", mode())
        controls.put("anc", JSONObject())
        snap.put("capabilities", JSONArray("[4]"))
        assertEquals("unknown", mode())
        controls.put("anc", JSONObject().put("value", 2))
        assertEquals("anc", mode())
        for (adaptive in 10..13) {
            controls.put("anc", JSONObject().put("value", adaptive))
            assertEquals("anc", mode())
        }
        controls.put("anc", JSONObject().put("value", 99))
        assertEquals("unknown", mode())
        controls.put("anc", JSONObject().put("value", 1))
        assertEquals("normal", mode())
    }

    @Test fun catalogWithoutAncModesCanLearnDespiteTheGenericCapabilityBit() {
        snap.getJSONObject("controls").remove("anc")
        fun profile() = session.sample(snap, "playing", 1000L, 1000L, frame())!!.getString("target")
        assertEquals("unknown", profile())
        snap.put("hasAncModes", false)
        assertEquals("normal", profile())
        snap.put("hasAncModes", true)
        assertEquals("unknown", profile())
        snap.getJSONObject("controls").put("anc", JSONObject().put("value", 5))
        assertEquals("anc", profile())
    }

    @Test fun noAncDeviceAndMissingEarPreserveIndependentSources() {
        snap.put("capabilities", JSONArray("[4]")).remove("controls")
        snap.getJSONArray("parts").put(1, JSONObject())
        val sample = session.sample(snap, "playing", 1000, 1000, frame("fast"))!!
        assertEquals("normal", sample.getString("mode"))
        val input = modelInput(sample)
        assertTrue(input.getJSONArray("levels").isNull(1))
        assertEquals("[true,false]", input.getJSONArray("supplemental").toString())
        val resumed = session.sample(snap, "unknown", 2000, 2000)!!
        assertEquals("unknown", resumed.getString("mode"))
        assertEquals("[true,false]", modelInput(resumed).getJSONArray("supplemental").toString())
    }
}
