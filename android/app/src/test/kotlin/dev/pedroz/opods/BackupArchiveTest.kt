package dev.pedroz.opods

import android.app.Application
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.GZIPInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BackupArchiveTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val first = "AA:BB:CC:DD:EE:01"
    private val second = "AA:BB:CC:DD:EE:02"
    private val third = "AA:BB:CC:DD:EE:03"
    private val now = System.currentTimeMillis()
    private val noise get() = app.getSharedPreferences(WhiteNoiseManager.PREFS, Context.MODE_PRIVATE)
    private val pending get() = File(app.noBackupFilesDir, "restore.pending")

    private fun clearPortableData() {
        app.prefs().edit().clear().commit()
        app.getSharedPreferences(GoldenStore.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        noise.edit().clear().commit()
        HealthBackup.restore(app,
            JSONObject("""{"listening":[],"posture":[],"mobility":[],"readings":[],"models":[]}"""), true)
    }

    @Before fun setUp() = clearPortableData()

    private fun golden(name: String, id: Int) {
        GoldenStore.save(app, first, json(
            "name" to name, "id" to id, "createdAt" to now, "earScan" to "fe03",
            "gains" to JSONArray("[[0,1,2,3,4,5],[5,4,3,2,1,0]]"),
        ))
    }

    private fun savePosture(value: Int) {
        PostureLog.saveBuckets(app, first, JSONArray().put(json("utc" to now / 1000, "normal" to value)))
    }

    private fun snapshot() = BackupArchive.read(BackupArchive.capture(app).inputStream())

    @Test fun fileRoundTripMergesOnlyMissingContentAndCanReplaceThePortableData() {
        val privateMarker = "local-private-marker"
        val dav = app.getSharedPreferences("opods.webdav.v1", Context.MODE_PRIVATE)
        dav.edit().putString("account", privateMarker).commit()
        val cached = json("name" to "耳机一", "address" to first.lowercase(), "product" to "E301",
            "color" to 2, "lastCasePercent" to 83, "controlKeys" to privateMarker, "companion" to true)
        app.prefs().edit()
            .putString(DeviceStore.KEY_DEVICES, JSONArray().put(cached).toString())
            .putString("theme", "dark").putBoolean("floatingBar", false)
            .putString("artworkKey", privateMarker).putBoolean(ONBOARDING_COMPLETE, true)
            .putString(FeatureDiscovery.storageKey(first), privateMarker).commit()
        DeviceStore.upsertDevice(app, second, "耳机二")
        DeviceStore.setSelectedAddress(app, second)
        DeviceStore.saveDashboard(app, first, JSONArray().put("power"))
        golden("档案一", 1)
        golden("档案二", 2)
        noise.edit().putFloat("volume", 0.6f).putBoolean("gesture_$first", true)
            .putString("customMedia", privateMarker).commit()
        savePosture(8)
        PostureLog.saveMobility(app, first, json("time" to now, "leftTilt" to 38.5)) {}
        ListeningHealthLog.recordSegment(app, first, now - 10_000, now, 90)

        val file = BackupArchive.capture(app)
        val text = GZIPInputStream(file.inputStream()).use { it.readBytes().decodeToString() }
        for (secret in listOf(privateMarker, "lastCasePercent", "controlKeys", ONBOARDING_COMPLETE, "companion")) {
            assertFalse(text.contains(secret))
        }
        val incoming = BackupArchive.read(file.inputStream())
        assertEquals(first, incoming.profiles.getJSONArray(DeviceStore.KEY_DEVICES).getJSONObject(0).getString("address"))
        assertEquals(10, incoming.health.getJSONArray("listening").let { rows ->
            (0 until rows.length()).sumOf { rows.getJSONArray(it).getInt(4) }
        })

        clearPortableData()
        app.prefs().edit().putString("theme", "light").putBoolean("autoConnect", false)
            .putString("artworkKey", privateMarker).commit()
        DeviceStore.upsertDevice(app, first, "本机")
        DeviceStore.upsertDevice(app, third, "本机独有")
        DeviceStore.setSelectedAddress(app, third)
        DeviceStore.saveDashboard(app, first, JSONArray().put("audio"))
        golden("本机档案", 1)
        noise.edit().putFloat("volume", 0.8f).putString("customMedia", privateMarker).commit()
        savePosture(16)
        repeat(2) { BackupArchive.restore(app, incoming, replace = false) }
        assertEquals("light", app.prefs().getString("theme", null))
        assertFalse(app.prefs().getBoolean("floatingBar", true))
        assertEquals(3, DeviceStore.savedDevices(app).length())
        assertEquals("本机", DeviceStore.savedDevices(app).getJSONObject(0).getString("name"))
        assertEquals(third, DeviceStore.selectedAddress(app))
        assertEquals("audio", DeviceStore.dashboards(app).getJSONArray(first).getString(0))
        val merged = snapshot()
        assertEquals(1, merged.health.getJSONArray("mobility").length())
        assertEquals(16, merged.health.getJSONArray("posture").getJSONArray(0).getInt(2))
        val profiles = JSONArray(GoldenStore.list(app, first))
        assertEquals(2, profiles.length())
        assertEquals("本机档案", profiles.getJSONObject(0).getString("name"))
        assertEquals(0.8f, noise.getFloat("volume", 0f), 0.001f)
        assertTrue(noise.getBoolean("gesture_$first", false))

        BackupArchive.restore(app, incoming, replace = true)
        assertEquals("dark", app.prefs().getString("theme", null))
        assertFalse(app.prefs().contains("autoConnect"))
        assertEquals(2, DeviceStore.savedDevices(app).length())
        assertFalse(DeviceStore.hasDevice(app, third))
        assertEquals(second, DeviceStore.selectedAddress(app))
        assertEquals("power", DeviceStore.dashboards(app).getJSONArray(first).getString(0))
        assertEquals("档案一", JSONArray(GoldenStore.list(app, first)).getJSONObject(1).getString("name"))
        assertEquals(0.6f, noise.getFloat("volume", 0f), 0.001f)
        assertEquals(8, snapshot().health.getJSONArray("posture").getJSONArray(0).getInt(2))
        assertEquals(privateMarker, app.prefs().getString("artworkKey", null))
        assertEquals(privateMarker, noise.getString("customMedia", null))
        assertEquals(privateMarker, dav.getString("account", null))
        assertFalse(pending.exists())
    }

    @Test fun listeningBackupPreservesLegacyMixedAndCurrentHours() {
        val data = HealthBackup.export(app)
        val rows = data.getJSONArray("listening")
        val hour = now / 3_600_000L * 3600L
        rows.put(JSONArray(listOf(first, hour - 7200, 1, 1, 1, 100, 238))) // 59 + 79 + 100
        // Two seconds at 79% before updating and one at 21% afterwards, all moderate.
        rows.put(JSONArray(listOf(first, hour - 3600, 0, 3, 0, 79, 179)))
        rows.put(JSONArray(listOf(first, hour, 1, 1, 1, 51, 73))) // 1 + 21 + 51
        HealthBackup.restore(app, data, replace = true)
        assertEquals(rows.toString(), HealthBackup.export(app).getJSONArray("listening").toString())

        rows.getJSONArray(2).put(6, 72)
        assertThrows(IllegalArgumentException::class.java) { HealthBackup.validate(data) }
        rows.getJSONArray(2).put(6, 73).put(5, 50)
        assertThrows(IllegalArgumentException::class.java) { HealthBackup.validate(data) }
    }

    @Test fun interruptedAndFailedImportsRestoreSettingsDevicesAndHistoryTogether() {
        app.prefs().edit().putString("theme", "dark").commit()
        DeviceStore.upsertDevice(app, first, "Original")
        savePosture(31)
        val original = BackupArchive.capture(app)
        clearPortableData()
        app.prefs().edit().putString("theme", "light").commit()
        DeviceStore.upsertDevice(app, second, "Other")
        savePosture(42)
        val other = snapshot()
        pending.writeBytes(original)
        assertEquals("backupRollback", assertThrows(BackupFailure::class.java) {
            BackupArchive.restore(app, other, replace = true)
        }.code)
        BackupArchive.recoverInterrupted(app)
        BackupArchive.recoverInterrupted(app)
        fun assertRestored() {
            assertFalse(pending.exists())
            assertTrue(DeviceStore.hasDevice(app, first))
            assertFalse(DeviceStore.hasDevice(app, second))
            assertEquals("dark", app.prefs().getString("theme", null))
            assertEquals(31, HealthBackup.export(app).getJSONArray("posture").getJSONArray(0).getInt(2))
        }
        assertRestored()

        // Simulate a failure in the last stage, after history and preferences were applied.
        other.profiles.put("appIcon", "invalid")
        assertEquals("backupReverted", assertThrows(BackupFailure::class.java) {
            BackupArchive.restore(app, other, replace = true)
        }.code)
        assertRestored()
    }

    @Test fun rejectLegacyJsonTruncatedDataAndInvalidHistoryBeforeChangingPreferences() {
        app.prefs().edit().putString("theme", "light").commit()
        val file = BackupArchive.capture(app)
        val root = JSONObject(GZIPInputStream(file.inputStream()).use { it.readBytes().decodeToString() })
        val old = JSONObject("""{"format":"dev.pedroz.opods.settings","version":1,"settings":{"theme":"dark"}}""")
        fun reject(bytes: ByteArray) {
            assertThrows(BackupFailure::class.java) { BackupArchive.read(bytes.inputStream()) }
        }
        reject(old.toString().encodeToByteArray())
        reject(BackupArchive.pack(old))
        reject(file.copyOf(file.size / 2))
        root.getJSONObject("health").remove("models")
        reject(BackupArchive.pack(root))
        assertEquals("light", app.prefs().getString("theme", null))
        assertFalse(pending.exists())
    }
}

class CloudArchiveTest {
    @Test fun passwordProtectsArchiveAndModifiedDataCannotBeOpened() {
        val plain = BackupArchive.pack(JSONObject("""{"settings":{"theme":"dark","haptics":false}}"""))
        val password = "test-passphrase-仅测试"
        assertThrows(IllegalArgumentException::class.java) { CloudArchive.seal(plain, "short") }
        val sealed = CloudArchive.seal(plain, password)
        assertFalse(sealed.contentEquals(CloudArchive.seal(plain, password)))
        assertArrayEquals(plain, CloudArchive.open(sealed, password))
        assertEquals("backupPassword", assertThrows(BackupFailure::class.java) {
            CloudArchive.open(sealed, "wrong-test-passphrase")
        }.code)
        val altered = sealed.clone()
        altered[altered.lastIndex] = (altered.last().toInt() xor 1).toByte()
        assertEquals("backupPassword", assertThrows(BackupFailure::class.java) {
            CloudArchive.open(altered, password)
        }.code)
        assertEquals("backupInvalid", assertThrows(BackupFailure::class.java) {
            CloudArchive.open(sealed.copyOf(10), password)
        }.code)
    }
}
