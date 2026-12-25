package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlKeysTest {
    private fun snapshot() = JSONObject(
        """{
            "product":"067410","verified":true,"ready":true,"controlsReady":true,"initialReadsComplete":true,
            "controls":{"anc":{"value":1},"gesture.1.1.2":{"value":4}}
        }""",
    )

    private fun saved(address: String) = JSONObject()
        .put("address", address).put("product", "067410").put("lastCasePercent", 47)

    @Test fun partialAndUnverifiedSnapshotsCannotReplaceSavedKeys() {
        for (key in listOf("verified", "ready", "controlsReady", "initialReadsComplete")) {
            assertNull(ControlKeys.from(snapshot().put(key, false)))
            assertNull(ControlKeys.from(snapshot().also { it.remove(key) }))
        }
        assertNull(ControlKeys.from(snapshot().put("product", "")))
        assertNull(ControlKeys.from(snapshot().also { it.remove("controls") }))
    }

    @Test fun onlyNamesAndPresenceFlagsSurviveReload() {
        val data = snapshot()
            .put("posture", JSONObject().put("angle", 42))
            .put("peers", JSONArray().put(JSONObject().put("name", "Computer")))
            .put("bands", JSONArray().put(125))
            .put("curves", JSONArray().put(JSONObject().put("name", "Custom")))
            .put("hearing", JSONArray().put(9))
        data.getJSONObject("controls")
            .put("peer.0", JSONObject().put("value", 1))
            .put("forget.1", JSONObject().put("value", 0))
        val devices = JSONArray().put(saved("AA")).put(saved("BB"))
        assertTrue(requireNotNull(ControlKeys.from(data)).update(devices, "bb"))
        val reloaded = JSONArray(devices.toString())
        assertFalse(reloaded.getJSONObject(0).has("controlKeys"))
        val item = reloaded.getJSONObject(1)
        assertEquals(47, item.getInt("lastCasePercent"))
        assertEquals(
            """["anc","bands","curves","gesture.1.1.2","hearing","peers","posture"]""",
            item.getJSONArray("controlKeys").toString(),
        )
    }

    @Test fun valueChangesAndReconnectsDoNotRewriteUnchangedNames() {
        val devices = JSONArray().put(saved("AA"))
        val data = snapshot().put("peers", JSONArray()).put("curves", JSONArray()).put("bands", JSONArray())
        val keys = requireNotNull(ControlKeys.from(data))
        assertTrue(keys.update(devices, "AA"))
        data.getJSONObject("controls").getJSONObject("anc").put("value", 0)
        val next = requireNotNull(ControlKeys.from(data))
        assertEquals(keys, next)
        assertFalse(next.update(devices, "AA"))
        data.getJSONObject("controls").remove("anc")
        assertTrue(requireNotNull(ControlKeys.from(data)).update(devices, "AA"))
        assertEquals("""["gesture.1.1.2"]""", devices.getJSONObject(0).getJSONArray("controlKeys").toString())
    }

    @Test fun changedProductOrRemovedAddressRejectsLateUpdates() {
        val keys = requireNotNull(ControlKeys.from(snapshot()))
        val devices = JSONArray().put(saved("AA").put("product", "06E010"))
        assertFalse(keys.update(devices, "AA"))
        assertFalse(keys.update(devices, "BB"))
        assertEquals(1, devices.length())
        assertFalse(devices.getJSONObject(0).has("controlKeys"))
    }
}
