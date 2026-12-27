package dev.pedroz.opods

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import android.os.Parcel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NativePanelConfigTest {
    private fun parcel(block: Parcel.() -> Unit) {
        val data = Parcel.obtain()
        try { data.block() } finally { data.recycle() }
    }

    @Test fun registrationNamesMatchServicesAndPre16CannotBind() {
        val app: Application = RuntimeEnvironment.getApplication()
        assertFalse(NativePanelConfig.supported())
        for (service in listOf(ClipSettingsConfig::class.java, ClipSettingsProvider::class.java)) {
            val info = app.packageManager.getServiceInfo(ComponentName(app, service),
                android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS)
            assertTrue(info.exported)
            assertFalse(info.enabled)
            assertEquals("android.permission.BLUETOOTH_PRIVILEGED", info.permission)
        }
        val metadata = NativePanelConfig.metadata
        assertTrue(metadata.contains(">${BuildConfig.APPLICATION_ID}<"))
        assertTrue(metadata.contains(">${ClipSettingsConfig::class.java.name}<"))
        assertTrue(metadata.contains(">${NativePanelConfig.CONFIG_ACTION}<"))
    }

    @Test fun pre16IgnoresDeviceRequestsWithoutReadingTheParcel() = parcel {
        writeInt(1)
        writeString("11:22:33:44:55:66")
        writeBundle(Bundle.EMPTY)
        setDataPosition(0)
        assertNull(NativePanelConfig.readDevice(this))
        assertEquals(0, dataPosition())
    }

    @Test fun configRequestsPreserveLegacyFormatAndAcceptAndroid17Options() = parcel {
        assertTrue(NativePanelConfig.readOptions(1, this))
        assertFalse(NativePanelConfig.readOptions(2, this))
        writeInt(1)
        writeBundle(Bundle().apply { putBoolean("optionalItems", true) })
        setDataPosition(0)
        assertFalse(NativePanelConfig.readOptions(1, this))
        assertTrue(NativePanelConfig.readOptions(2, this))
        setDataPosition(0)
        assertFalse(NativePanelConfig.readOptions(3, this))
    }

    @Test fun offlineRequestsReleaseLayoutInsteadOfPublishingEmptySettings() = parcel {
        NativePanelConfig.writeConfiguration(this, false)
        setDataPosition(0)
        assertEquals(1, readInt())
        assertFalse(readBoolean())
        assertTrue(requireNotNull(readBundle()).isEmpty)
        assertEquals(0, readInt())
        assertEquals(0, dataAvail())
    }

    @Test fun widgetTypeAndIdMustMatchAndUnknownSelectionsAreRejected() {
        val snapshot = json("ready" to true, "verified" to true, "controlsReady" to true,
            "controls" to json("gaming" to json("value" to 0, "options" to listOf(0, 1)),
                "spatial" to json("value" to 0, "options" to listOf(0, 1, 2))))
        val shown = NativeControls.rows(snapshot)
        fun update(id: Int, index: Int, switch: Boolean) =
            NativePanelConfig.command(snapshot, shown, PanelParcel.Update(id, index, switch))
        val game = NativePanelConfig.ids.getValue("game")
        val spatial = NativePanelConfig.ids.getValue("spatial")
        assertNull(update(NativePanelConfig.MORE, 1, true))
        assertNull(update(game, 1, false))
        assertNull(update(spatial, 1, true))
        assertNull(update(spatial, 3, false))
        assertEquals("gaming", update(game, 1, true)?.getString("key"))
        assertEquals(2, update(spatial, 2, false)?.getInt("value"))
        snapshot.put("verified", false)
        assertNull(update(game, 1, true))
    }
}
