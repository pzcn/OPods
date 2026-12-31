package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupTest {
    @Test fun roundTripKeepsPreferenceTypesAndExplicitOffValues() {
        val prefs = mapOf(
            "language" to "en", "theme" to "dark", "colorStyle" to "tinted",
            "fontFamily" to "Noto Sans", "textScale" to 1.35f, "liquidGlass" to "off",
            "seedColor" to 0xff006d61.toInt(), "customColors" to "[4294967295,4278190080]",
            "live" to true, "lowThreshold" to 30, "notifActions" to "[]",
            "autoConnect" to false, "fast" to true, "notifCase" to false,
            "playbackEffects" to true, "musicReactive" to true, "mistStyle" to 2,
        )
        val options = JSONObject().put("pin", "worn").put("duration", 10).put("wear", true)
        val json = BackupCodec.encode(prefs + ("liveOptions" to options.toString()))
        assertEquals(0xff006d61L, json.getLong("seedColor"))
        assertEquals(2, json.getJSONArray("customColors").length())
        assertEquals("worn", json.getJSONObject("liveOptions").getString("pin"))
        val restored = BackupCodec.decode(json)
        assertEquals(prefs, restored - "liveOptions")
        val live = LiveOptions.fromJson(JSONObject(restored["liveOptions"] as String))
        assertEquals(10, live.duration)
        assertTrue(live.enabled("wear"))
        assertTrue(live.enabled("screenOnly"))
        assertFalse(restored.containsKey("floatingBar"))
    }

    @Test fun legacyHapticOverrideIsIgnoredInBothDirections() {
        for (value in listOf(true, false)) {
            val prefs = mapOf("theme" to "dark", "haptics" to value)
            assertFalse(BackupCodec.encode(prefs).has("haptics"))
            assertEquals(mapOf("theme" to "dark"), BackupCodec.decode(JSONObject(prefs)))
        }
    }

    @Test fun eachMotionKeepsItsOwnTuningAndOldStyleTwoBecomesAurora() {
        val settings = mutableMapOf("mistStyle" to 3)
        for (style in MistStyle.entries) {
            settings[style.strengthKey] = style.id
            settings[style.inertiaKey] = 10 - style.id
        }
        assertEquals(9, settings.size)
        assertEquals(settings, BackupCodec.decode(BackupCodec.encode(settings)))
        val old = BackupCodec.decode(json("mistStyle" to 2))
        assertEquals(MistStyle.Aurora, MistStyle.from(old["mistStyle"] as Int))
    }

    @Test fun exportUsesCurrentStyleAndNeverIncludesArtworkAccessKeys() {
        val prism = BackupCodec.encode(mapOf("uiStyle" to "prism", "whitelistAuto" to false,
            "artworkAuto" to false, "artworkKey" to "secret", "artworkSource" to "private-url"))
        assertEquals(mapOf("uiStyle" to "prism", "whitelistAuto" to false, "artworkAuto" to false),
            BackupCodec.decode(prism))
        val retired = BackupCodec.encode(mapOf("uiStyle" to "retired"))
        assertEquals(mapOf("uiStyle" to "miuix"), BackupCodec.decode(retired))
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(json("uiStyle" to "retired")) }
    }

    @Test fun appSettingsDoNotLeakPrivatePreferencesOrDuplicateDeviceRecords() {
        val localOnly = mapOf(
            "address" to "AA:BB:CC:DD:EE:FF", "savedDevices" to "sensitive",
            ONBOARDING_COMPLETE to true,
            "secret" to "key", "expEq" to true, "dashboard" to "device", "allowed" to true,
            FeatureDiscovery.storageKey("AA:BB:CC:DD:EE:FF") to "device-only report",
        )
        val bytes = BackupCodec.encode(localOnly)
        assertTrue(BackupCodec.decode(bytes).isEmpty())
        assertTrue(BackupCodec.keys.intersect(localOnly.keys).isEmpty())
        assertEquals(0, bytes.length())
    }

    @Test fun invalidFieldRejectsTheEntireDocument() {
        for ((key, value) in listOf(
            "haptics" to 1, "language" to "de", "theme" to "red", "autoConnect" to "true", "low" to 1,
            "mistStyle" to 4, "mistStyle" to -1, "mistStrength0" to 11, "mistInertia3" to -1,
            "mistStrength4" to 2, "mistInertia0" to "1", "lowThreshold" to 31, "lowThreshold" to 9, "textScale" to 0.75,
            "fontFamily" to "../font", "seedColor" to 4294967296L, "customColors" to JSONArray("[0]"),
            "notifActions" to JSONArray("""["game","game"]"""),
            "notifActions" to JSONArray("""["refresh"]"""),
            "liveOptions" to JSONObject().put("duration", 8),
            "liveOptions" to JSONObject().put("wear", "false"),
            "liveOptions" to JSONObject().put("unknown", true),
            "selectedDevice" to "AA:BB:CC:DD:EE:FF",
            ONBOARDING_COMPLETE to true,
        )) {
            val settings = JSONObject().put("dynamic", true).put(key, value)
            assertThrows(Exception::class.java) { BackupCodec.decode(settings) }
        }
    }

}
