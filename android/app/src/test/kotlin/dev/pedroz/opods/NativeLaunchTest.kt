package dev.pedroz.opods

import android.app.Application
import androidx.activity.ComponentActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.json.JSONArray
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class NativeLaunchTest {
    private fun launchActivity() = Robolectric.buildActivity(MainActivity::class.java).apply {
        // Allow window attachment and recreation without waiting for the looping welcome animation.
        ReflectionHelpers.callStaticMethod<Unit>(android.animation.ValueAnimator::class.java, "setDurationScale",
            ReflectionHelpers.ClassParameter.from(Float::class.javaPrimitiveType, 0f))
        setup()
    }

    @Test fun liveCatalogReusesOnlyDetachedStatusBetweenChanges() {
        val app: Application = RuntimeEnvironment.getApplication()
        WhitelistStore.setAutoEnabled(app, false)
        val initial = requireNotNull(WhitelistStore.publishedStatus)
        assertFalse(initial.getBoolean("auto"))
        assertFalse(initial.getBoolean("loading"))
        requireNotNull(WhitelistStore.lastStatus()).put("loading", true)
        assertFalse(initial.getBoolean("loading"))
        assertSame(initial, WhitelistStore.publishedStatus)
        WhitelistStore.setAutoEnabled(app, true)
        assertTrue(requireNotNull(WhitelistStore.publishedStatus).getBoolean("auto"))
        assertFalse(initial.getBoolean("auto"))
    }

    @Test fun deviceLookupsTrackSelectionChangesAndIgnoreUnsavedEdits() {
        val app: Application = RuntimeEnvironment.getApplication()
        val saved = JSONArray().put(JSONObject.NULL).put(json("address" to ""))
            .put(json("address" to "AA", "lastCasePercent" to 63)).put(json("address" to "BB"))
        app.prefs().edit().putString(DeviceStore.KEY_DEVICES, saved.toString()).apply()
        DeviceStore.setSelectedAddress(app, "bb")
        assertTrue(DeviceStore.hasDevice(app, "aa"))
        assertEquals("BB", DeviceStore.selectedAddress(app))
        val edits = DeviceStore.savedDevices(app)
        edits.getJSONObject(2).put("lastCasePercent", 8)
        edits.remove(3)
        assertEquals("AA", DeviceStore.selectedAddress(app, edits))
        assertEquals("BB", DeviceStore.selectedAddress(app))
        assertEquals(63, DeviceStore.lastCaseBattery(app, "aa"))
        DeviceStore.setSelectedAddress(app, "aa")
        assertEquals("AA", DeviceStore.selectedAddress(app))
        DeviceStore.setSelectedAddress(app, "bb")
        app.prefs().edit().putString(DeviceStore.KEY_DEVICES, edits.toString()).apply()
        assertFalse(DeviceStore.hasDevice(app, "BB"))
        assertEquals("AA", DeviceStore.selectedAddress(app))
        assertEquals(8, DeviceStore.lastCaseBattery(app, "aa"))
        app.prefs().edit().remove(DeviceStore.KEY_DEVICES).apply()
        assertNull(DeviceStore.selectedAddress(app))
        assertNull(DeviceStore.lastCaseBattery(app, "aa"))
    }

    @Test fun preferenceEditsKeepLiveDataAndNeverReplayLaunchEvents() {
        val app: Application = RuntimeEnvironment.getApplication()
        val devices = JSONArray().put(json("address" to "AA"))
        val artwork = json("image" to "current")
        val env = json("savedDevices" to devices, "artwork" to artwork, "shortcut" to "find",
            "selectedDevice" to "AA", "theme" to "light")
        assertFalse(requireNotNull(app.updatedSettings(env, "theme")).has("haptics"))
        app.prefs().edit().putString("theme", "dark").putBoolean("dynamic", true)
            .putBoolean("haptics", false)
            .putFloat("textScale", 1.2f).putBoolean("textScaleEnabled", false)
            .putBoolean("notifCase", false).putString("notifActions", "[\"wind\"]")
            .putBoolean("fast", true).putInt("mistStyle", 3)
            .putInt(MistStyle.Drift.strengthKey, 2).putInt(MistStyle.Nebula.inertiaKey, 8).apply()
        val appearance = requireNotNull(app.updatedSettings(env, "theme"))
        assertEquals("dark", appearance.str("theme"))
        assertEquals(1.0, appearance.getDouble("textScale"), 0.0)
        assertTrue(appearance.getBoolean("dynamic"))
        assertFalse(appearance.has("haptics"))
        assertEquals("light", env.str("theme"))
        assertFalse(appearance.has("shortcut"))
        assertSame(devices, appearance.arr("savedDevices"))
        assertSame(artwork, appearance.obj("artwork"))
        val playback = requireNotNull(app.updatedSettings(appearance, "playbackEffect"))
        assertEquals(MistStyle.Nebula, playback.mistStyle())
        assertEquals(MistTuning(strength = 2), playback.tuning(MistStyle.Drift))
        assertEquals(MistTuning(inertia = 8), playback.tuning(MistStyle.Nebula))
        val notice = requireNotNull(app.updatedSettings(playback, "notification"))
        assertEquals(listOf("wind"), notice.arr("notifActions").strings())
        assertFalse(notice.getBoolean("notifCase"))
        assertTrue(requireNotNull(app.updatedSettings(notice, "fastPair")).getBoolean("fast"))
        for (event in listOf("status", "language", "artworkClear", "selectDevice", "removeDevice", "permission")) {
            assertNull(app.updatedSettings(notice, event))
        }
        assertNull(app.updatedSettings(JSONObject(), "theme"))
    }

    @Test fun removedSelectionFallsBackToARealSavedPair() {
        val app: Application = RuntimeEnvironment.getApplication()
        DeviceStore.setSelectedAddress(app, "aa")
        val saved = JSONArray().put(JSONObject.NULL).put(json("address" to "BB")).put(json("address" to "AA"))
        assertEquals("AA", DeviceStore.selectedAddress(app, saved))
        saved.remove(2)
        assertEquals("BB", DeviceStore.selectedAddress(app, saved))
        saved.remove(1)
        assertNull(DeviceStore.selectedAddress(app, saved))
    }

    @Test fun lastCaseReadingTracksChangesRemovalsAndDeviceSwitches() {
        val app: Application = RuntimeEnvironment.getApplication()
        val first = json("address" to "AA", "lastCasePercent" to 64)
        val second = json("address" to "BB")
        fun store(vararg devices: JSONObject) {
            app.prefs().edit().putString("savedDevices", JSONArray(devices.toList()).toString()).apply()
        }
        store(first, second)
        assertEquals(64, DeviceStore.lastCaseBattery(app, "aa"))
        assertEquals(64, DeviceStore.lastCaseBattery(app, "AA"))
        assertNull(DeviceStore.lastCaseBattery(app, "BB"))
        store(first, second.put("lastCasePercent", 54))
        assertEquals(54, DeviceStore.lastCaseBattery(app, "BB"))
        store(first)
        assertNull(DeviceStore.lastCaseBattery(app, "BB"))
        assertEquals(64, DeviceStore.lastCaseBattery(app, "aa"))
        store(first.put("lastCasePercent", 101))
        assertNull(DeviceStore.lastCaseBattery(app, "AA"))
    }

    @Test fun switchingToAnUnpairedSavedDeviceClosesThePreviousSession() {
        val app: Application = RuntimeEnvironment.getApplication()
        WhitelistStore.setAutoEnabled(app, false)
        val a = "AA:BB:CC:DD:EE:01"
        val b = "AA:BB:CC:DD:EE:02"
        DeviceStore.upsertDevice(app, a, "First")
        DeviceStore.upsertDevice(app, b, "Second")
        val activity = launchActivity()
        val service = Robolectric.buildService(MonitorService::class.java).create()
        try {
            Live.service = service.get()
            Live.status = "connecting"
            Live.address = a
            activity.get().selectDevice(a.lowercase())
            assertSame(service.get(), Live.service)
            activity.get().selectDevice("AA:BB:CC:DD:EE:03")
            assertSame(service.get(), Live.service)
            assertEquals(a, DeviceStore.selectedAddress(app))
            activity.get().selectDevice(b)
            assertEquals(b, DeviceStore.selectedAddress(app))
            assertNull(Live.service)
            assertNull(Live.address)
            assertEquals("idle", Live.status)
        } finally {
            Live.service?.end("idle")
            service.destroy()
            activity.pause().stop().destroy()
        }
    }

    @Test fun firstLaunchRecreateAndFinishWithoutBluetooth() {
        val app: Application = RuntimeEnvironment.getApplication()
        WhitelistStore.setAutoEnabled(app, false)
        assertFalse(app.prefs().getBoolean(ONBOARDING_COMPLETE, true))
        val controller = launchActivity()
        try {
            assertTrue(ComponentActivity::class.java.isInstance(controller.get()))
            assertNotNull(Live.sink)
            val previous = Live.sink
            controller.recreate()
            assertNotSame(previous, Live.sink)
            assertFalse(app.prefs().getBoolean(ONBOARDING_COMPLETE, true))
        } finally {
            controller.pause().stop().destroy()
        }
        assertNull(Live.sink)
        assertNull(Live.music)
        assertNull(Live.service)
    }
}
