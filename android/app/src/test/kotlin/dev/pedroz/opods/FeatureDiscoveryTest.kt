package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureDiscoveryTest {
    private var cache: String? = null

    private fun open(product: String = "067410", firmware: String = "101.101") =
        FeatureDiscovery(product, firmware, cache) { cache = it }

    private fun scan(vararg result: Pair<String, String>, running: Boolean = false): JSONObject {
        val rows = JSONArray()
        for ((key, status) in result) rows.put(JSONObject().put("key", key).put("status", status))
        return JSONObject().put("running", running).put("items", rows)
            .put("current", if (running) result.last().first else "")
    }

    private fun FeatureDiscovery.enabled() =
        configuration().getJSONObject("probe").getJSONArray("enabled").toString()

    @Test fun publishedReportStaysStableUntilASelectionOrScanChangesIt() {
        val state = open()
        val empty = state.publishedView()
        assertSame(empty, state.publishedView())
        state.begin(JSONObject())
        assertTrue(state.publishedView().getBoolean("running"))
        state.update(scan("voice" to "ok", "dual" to "experimental", running = true))
        assertEquals("dual", state.publishedView().getString("current"))
        val result = scan("voice" to "ok", "dual" to "experimental")
        state.update(result)
        val complete = state.publishedView()
        assertNotSame(empty, complete)
        repeat(100) {
            state.update(result)
            assertSame(complete, state.publishedView())
        }
        state.select("voice", true)
        val enabled = state.publishedView()
        assertNotSame(complete, enabled)
        assertFalse(complete.has("product"))
        assertEquals(0, complete.getJSONArray("enabled").length())
        assertEquals("voice", enabled.getJSONArray("enabled").getString(0))
        result.getJSONArray("items").getJSONObject(0).put("status", "timeout")
        state.begin(json("keys" to listOf("voice")))
        state.update(scan("voice" to "unsupported"))
        assertEquals("ok", enabled.getJSONArray("items").getJSONObject(0).getString("status"))
        assertEquals("unsupported", state.publishedView().getJSONArray("items").getJSONObject(0).getString("status"))
    }

    @Test fun cacheIsIsolatedByAddressProductAndFirmware() {
        assertEquals(FeatureDiscovery.storageKey("AA:BB"), FeatureDiscovery.storageKey("aa:bb"))
        assertNotEquals(FeatureDiscovery.storageKey("AA:BB"), FeatureDiscovery.storageKey("AA:CC"))
        val state = open()
        state.begin(JSONObject())
        state.update(scan("freeTalk" to "ok"))
        state.select("freeTalk", true)
        val auto = JSONObject().put("auto", true)
        assertNull(open().begin(auto))
        assertEquals("""["freeTalk"]""", open().enabled())
        // Different product clears both scan telemetry and L4 unlocks.
        val otherProduct = open("06E010")
        assertFalse(otherProduct.hasSelection)
        assertNotNull(otherProduct.begin(auto))
        // Firmware change invalidates scan cache (auto-rescan runs), while keeping L4 unlocks.
        for (sameProduct in listOf(open(firmware = "102.102"), open(firmware = ""))) {
            assertEquals("""["freeTalk"]""", sameProduct.enabled())
            assertEquals(0, sameProduct.view().getJSONArray("items").length())
            assertNotNull(sameProduct.begin(auto))
        }
    }

    @Test fun anInterruptedScanDoesNotOverwriteCompletedResults() {
        val state = open()
        state.begin(JSONObject())
        state.update(scan("host" to "ok"))
        val saved = cache
        state.begin(JSONObject())
        state.update(scan("host" to "reading", running = true))
        assertTrue(state.view().getBoolean("running"))
        assertEquals("host", state.view().getString("current"))
        assertNull(state.begin(JSONObject()))
        assertThrows(IllegalStateException::class.java) { state.select("host", true) }
        assertEquals(saved, cache)
        val restored = open().view()
        assertFalse(restored.getBoolean("running"))
        assertEquals("ok", restored.getJSONArray("items").getJSONObject(0).getString("status"))
    }

    @Test fun oldGestureReportAddsAnIndependentOptInWithoutRescanning() {
        val old = open()
        old.begin(JSONObject())
        old.update(scan("gestures" to "experimental", "host" to "timeout"))
        old.select("gestures", true)
        val restored = open()
        assertNull(restored.begin(JSONObject().put("auto", true)))
        assertEquals("""["gestures"]""", restored.enabled())
        val hidden = restored.view().getJSONArray("items").getJSONObject(2)
        assertEquals("hiddenGestures", hidden.getString("key"))
        assertEquals("experimental", hidden.getString("status"))
        assertEquals(3, hidden.getInt("bit"))
        assertEquals(0, hidden.getInt("cmd"))
        val phoneLink = restored.view().getJSONArray("items").getJSONObject(3)
        assertEquals("phoneLinkGestures", phoneLink.getString("key"))
        assertEquals("experimental", phoneLink.getString("status"))
        restored.select("hiddenGestures", true)
        restored.select("phoneLinkGestures", true)
        restored.select("gestures", false)
        restored.begin(JSONObject().put("keys", JSONArray().put("host")))
        restored.update(scan("host" to "ok"))
        assertEquals("""["hiddenGestures","phoneLinkGestures"]""", open().enabled())
        assertEquals(4, open().view().getJSONArray("items").length())
        assertEquals(0, open(firmware = "102.102").view().getJSONArray("items").length())
    }

    @Test fun readOnlyItemsCannotBeSelected() {
        val state = open()
        state.begin(JSONObject())
        val rows = JSONArray()
            .put(JSONObject().put("key", "focusAudio").put("status", "ok").put("readOnly", true))
            .put(JSONObject().put("key", "freeTalk").put("status", "ok"))
        state.update(JSONObject().put("running", false).put("current", "").put("items", rows))
        assertThrows(IllegalArgumentException::class.java) { state.select("focusAudio", true) }
        state.select("freeTalk", true)
        assertEquals("""["freeTalk"]""", open().enabled())
    }

    @Test fun migrationPreservesExistingResultsAndAllowsDirectUnlock() {
        val state = open()
        state.begin(JSONObject())
        state.update(scan("gestures" to "unsupported"))
        assertEquals(1, open().view().getJSONArray("items").length())
        state.begin(JSONObject())
        state.update(scan("gestures" to "experimental", "hiddenGestures" to "unsupported"))
        // Advisory unlock: user can still enable unlockable keys even if probe returned unsupported.
        open().select("hiddenGestures", true)
        assertEquals("""["hiddenGestures"]""", open().enabled())
    }

    @Test fun retriesOnlyUpdateRequestedRowsAndKeepPreviousChoices() {
        val state = open()
        state.begin(JSONObject())
        state.update(scan("host" to "timeout", "cycleRight" to "ok"))
        state.select("cycleRight", true)
        val input = JSONObject().put("keys", JSONArray().put("host"))
        assertEquals("""["host"]""", state.begin(input)!!.getJSONArray("keys").toString())
        state.update(scan("host" to "reading", running = true))
        val progress = state.view().getJSONArray("items")
        assertEquals(1, progress.length())
        assertEquals("host", progress.getJSONObject(0).getString("key"))
        assertEquals("reading", progress.getJSONObject(0).getString("status"))
        state.update(scan("host" to "ok"))
        val rows = open().view().getJSONArray("items")
        assertEquals(2, rows.length())
        assertEquals("ok", rows.getJSONObject(0).getString("status"))
        assertEquals("cycleRight", rows.getJSONObject(1).getString("key"))
        assertEquals("""["cycleRight"]""", open().enabled())
        assertThrows(IllegalArgumentException::class.java) {
            state.begin(JSONObject().put("keys", JSONArray().put("bogus")))
        }
    }

    @Test fun validUnlockKeysCanBeSelectedDirectlyWhileBogusOrReadOnlyAreRejected() {
        val state = open()
        // Direct L4 toggle works even before any debug probe scan has run.
        state.selectAll(listOf("windPlus", "wind"), true)
        assertEquals("""["windPlus","wind"]""", open().enabled())
        state.selectAll(listOf("windPlus", "wind"), false)
        assertFalse(open().hasSelection)
        state.begin(JSONObject())
        state.update(scan("cycleRight" to "ok", "gestures" to "experimental",
            "host" to "unsupported", "windPlus" to "timeout", "game" to "condition", "swift" to "unknown"))
        for (key in listOf("bogus", "*", "vendorId", "focusAudio")) {
            assertThrows(IllegalArgumentException::class.java) { state.select(key, true) }
        }
        // Valid unlock keys remain selectable regardless of probe status (advisory only).
        state.select("host", true)
        state.select("cycleRight", true)
        state.select("gestures", true)
        state.select("cycleRight", false)
        assertEquals("""["host","gestures"]""", open().enabled())
        state.select("*", false)
        assertFalse(open().hasSelection)
    }

    @Test fun probeResultsNeverAutoWithdrawUserUnlocks() {
        val state = open()
        state.begin(JSONObject())
        state.update(scan("host" to "ok"))
        state.select("host", true)
        for (status in listOf("condition", "unknown", "timeout", "unsupported")) {
            state.begin(JSONObject())
            assertFalse(state.update(scan("host" to status)))
            assertTrue(open().hasSelection)
        }
        assertFalse(state.update(scan("host" to "ok")))
        assertEquals("unsupported", open().view().getJSONArray("items").getJSONObject(0).getString("status"))
    }

    @Test fun emptyReportIsCompleteAndMalformedCacheIsIgnored() {
        cache = "{"
        val state = open()
        assertEquals(0L, state.view().getLong("scannedAt"))
        state.begin(JSONObject())
        state.update(scan())
        assertTrue(open().view().getLong("scannedAt") > 0L)
        assertNull(open().begin(JSONObject().put("auto", true)))
        assertNotNull(open().begin(JSONObject()))
    }
}
