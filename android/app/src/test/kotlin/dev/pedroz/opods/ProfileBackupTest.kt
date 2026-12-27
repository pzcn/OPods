package dev.pedroz.opods

import android.app.Application
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ProfileBackupTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val noise get() = app.getSharedPreferences(WhiteNoiseManager.PREFS, Context.MODE_PRIVATE)
    private val a = "AA:BB:CC:DD:EE:01"
    private val b = "AA:BB:CC:DD:EE:02"

    private fun profile(id: Long, name: String) = json(
        "profileId" to id, "name" to name, "createdAt" to 1_700_000_000_000L,
        "gains" to JSONArray("[[-128,0,1,2,3,4],[0,-1,-2,-3,-4,127]]"), "earScan" to "0a0b",
    )

    private fun snapshot() = JSONObject(ProfileBackup.export(app).toString())

    @Test fun illustratedIconRestoresWithoutOverridingACustomIconOnMerge() {
        val holiday = snapshot().put("appIcon", "christmas")
        ProfileBackup.restore(app, holiday, replace = true)
        assertEquals("christmas", snapshot().getString("appIcon"))
        val music = snapshot().put("appIcon", "vinyl")
        ProfileBackup.restore(app, music, replace = false)
        assertEquals("christmas", snapshot().getString("appIcon"))
        ProfileBackup.restore(app, music, replace = true)
        assertEquals("vinyl", snapshot().getString("appIcon"))
    }

    @Test fun onlyPortableFieldsTravelAndReplacingDoesNotClearOtherStores() {
        val empty = snapshot()
        val device = json("address" to a.lowercase(), "name" to "耳机", "product" to "06E010", "color" to 0,
            "controlKeys" to listOf("anc"), "lastCasePercent" to 67, "companion" to true, "paired" to true)
        app.prefs().edit().putString("savedDevices", JSONArray().put(device).toString())
            .putString("theme", "dark").putString("dashboard", "[\"game\"]").apply()
        DeviceStore.saveDashboard(app, a, JSONArray("[\"anc\",\"wear\"]"))
        GoldenStore.save(app, a, profile(0xffffffffL, "Studio"))
        noise.edit().putFloat("volume", 0.05f).putBoolean("gesture_$a", false).putString("selected_$a", "22")
            .putString("catalog", "private").putString("customTracks", "local").apply()
        val copy = snapshot()
        assertEquals(4, copy.getJSONArray("savedDevices").getJSONObject(0).length())
        assertEquals(a, copy.getString("selectedDevice"))
        assertEquals(3, copy.getJSONObject("whiteNoise").length())
        assertFalse(copy.toString().contains("private"))
        ProfileBackup.restore(app, empty, replace = true)
        assertEquals(0, DeviceStore.savedDevices(app).length())
        assertNull(DeviceStore.selectedAddress(app))
        assertEquals(0, DeviceStore.dashboards(app).length())
        assertEquals("[]", GoldenStore.list(app, a))
        assertFalse(noise.contains("gesture_$a"))
        assertEquals("private", noise.getString("catalog", null))
        assertEquals("local", noise.getString("customTracks", null))
        assertEquals("dark", app.prefs().getString("theme", null))

        ProfileBackup.restore(app, copy, replace = true)
        assertEquals(a, DeviceStore.selectedAddress(app))
        assertEquals(listOf("anc", "wear"), DeviceStore.dashboards(app).getJSONArray(a).strings())
        assertEquals("game", DeviceStore.dashboards(app).getJSONArray("default").getString(0))
        val restored = JSONArray(GoldenStore.list(app, a)).getJSONObject(0)
        assertEquals(0xffffffffL, restored.getLong("id"))
        assertEquals("0a0b", restored.getString("earScan"))
        assertEquals(0.05f, noise.getFloat("volume", 0f), 0f)
        assertFalse(noise.getBoolean("gesture_$a", true))
        assertEquals("22", noise.getString("selected_$a", null))
    }

    @Test fun backgroundPlaybackPreferencesRoundTripAndRemainOptionalInOlderBackups() {
        noise.edit().putFloat("volume", 0.85f).apply()
        val older = snapshot()
        noise.edit().putBoolean("backgroundMode", true).putFloat("backgroundVolume", 0f)
            .putString("catalog", "local").putString("customTracks", "local").apply()
        val copy = snapshot()
        assertEquals(setOf("volume", "backgroundMode", "backgroundVolume"),
            copy.getJSONObject("whiteNoise").keys().asSequence().toSet())

        noise.edit().putBoolean("backgroundMode", false).remove("backgroundVolume").apply()
        ProfileBackup.restore(app, copy, replace = false)
        assertFalse(noise.getBoolean("backgroundMode", true))
        assertEquals(0f, noise.getFloat("backgroundVolume", -1f), 0f)
        ProfileBackup.restore(app, copy, replace = true)
        assertTrue(noise.getBoolean("backgroundMode", false))
        assertEquals(0f, noise.getFloat("backgroundVolume", -1f), 0f)

        ProfileBackup.restore(app, older, replace = false)
        assertTrue(noise.getBoolean("backgroundMode", false))
        assertEquals(0f, noise.getFloat("backgroundVolume", -1f), 0f)
        ProfileBackup.restore(app, older, replace = true)
        assertFalse(noise.contains("backgroundMode"))
        assertFalse(noise.contains("backgroundVolume"))
        assertEquals(0.85f, noise.getFloat("volume", 0f), 0f)
        assertEquals("local", noise.getString("catalog", null))
        assertEquals("local", noise.getString("customTracks", null))
    }

    @Test fun mergingTwiceKeepsLocalSelectionAndConflictsWithoutDuplicatingRecords() {
        val empty = snapshot()
        DeviceStore.upsertDevice(app, b, "Second")
        DeviceStore.upsertDevice(app, a, "From backup")
        DeviceStore.saveDashboard(app, a, JSONArray("[\"game\"]"))
        DeviceStore.saveDashboard(app, b, JSONArray("[\"wear\"]"))
        GoldenStore.save(app, a, profile(1, "Old"))
        GoldenStore.save(app, a, profile(2, "Additional"))
        noise.edit().putFloat("volume", 0.3f).putBoolean("gesture_$a", false).apply()
        val copy = snapshot()
        ProfileBackup.restore(app, empty, replace = true)
        DeviceStore.upsertDevice(app, a, "Local")
        DeviceStore.saveDashboard(app, a, JSONArray("[\"anc\"]"))
        GoldenStore.save(app, a, profile(1, "New"))
        noise.edit().putFloat("volume", 0.9f).apply()
        repeat(2) { ProfileBackup.restore(app, copy, replace = false) }
        assertEquals(listOf("Local", "Second"), DeviceStore.savedDevices(app).objects().map { it.getString("name") })
        assertEquals(a, DeviceStore.selectedAddress(app))
        assertEquals("anc", DeviceStore.dashboards(app).getJSONArray(a).getString(0))
        assertEquals("wear", DeviceStore.dashboards(app).getJSONArray(b).getString(0))
        assertEquals(listOf("New", "Additional"), JSONArray(GoldenStore.list(app, a)).objects().map { it.getString("name") })
        assertEquals(0.9f, noise.getFloat("volume", 0f), 0f)
        assertFalse(noise.getBoolean("gesture_$a", true))
    }

    @Test fun malformedFieldsRejectTheEntireProfileBeforeWriting() {
        DeviceStore.upsertDevice(app, a, "Local")
        GoldenStore.save(app, a, profile(1, "Local"))
        fun reject(change: (JSONObject) -> Unit) {
            val copy = snapshot()
            copy.getJSONArray("savedDevices").getJSONObject(0).put("name", "Changed")
            change(copy)
            assertThrows(IllegalArgumentException::class.java) { ProfileBackup.restore(app, copy, replace = true) }
            assertEquals("Local", DeviceStore.savedDevices(app).getJSONObject(0).getString("name"))
        }
        reject { it.put("selectedDevice", b) }
        reject { it.put("appIcon", "unknown") }
        reject { it.getJSONArray("savedDevices").getJSONObject(0).put("paired", true) }
        reject { it.getJSONArray("savedDevices").put(json("address" to a, "name" to "Duplicate")) }
        reject { it.getJSONObject("whiteNoise").put("customTracks", "[]") }
        reject { it.getJSONObject("whiteNoise").put("volume", 1.1) }
        reject { it.getJSONObject("whiteNoise").put("volume", 0) }
        reject { it.getJSONObject("whiteNoise").put("backgroundMode", "true") }
        reject { it.getJSONObject("whiteNoise").put("backgroundVolume", "0.7") }
        reject { it.getJSONObject("whiteNoise").put("backgroundVolume", -0.1) }
        reject { it.getJSONObject("whiteNoise").put("backgroundVolume", 1.1) }
        reject { it.getJSONObject("golden").getJSONArray(a).getJSONObject(0)
            .getJSONArray("gains").getJSONArray(0).put(0, -129) }
    }
}
