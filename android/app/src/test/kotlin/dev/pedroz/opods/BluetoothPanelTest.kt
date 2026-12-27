@file:Suppress("DEPRECATION")

package dev.pedroz.opods

import android.Manifest
import android.app.Application
import android.app.slice.Slice
import android.app.slice.SliceItem
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BluetoothPanelTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val mac = "11:22:33:44:55:66"
    private val other = "22:33:44:55:66:77"
    private val uri get() = BluetoothPanel.uri(app, mac)
    private val controls = json("gaming" to json("value" to 0, "options" to listOf(0, 1)))
    private val snapshot = json("ready" to true, "verified" to true, "controlsReady" to true, "controls" to controls)

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        DeviceStore.upsertDevice(app, mac, "Enco Clip2")
        DeviceStore.setSelectedAddress(app, mac)
        Live.address = mac
        Live.session = 42L
        Live.status = "connected"
        Live.snapshot = snapshot
        BluetoothPanel.publish(app, uri)
    }

    @After fun tearDown() {
        BluetoothPanel.showInline(app, null)
        BluetoothPanel.publish(app, null)
        Live.status = "idle"
        Live.session = 0
        Live.address = null
        Live.snapshot = json()
    }

    private fun state(id: Long = 42L, address: String = mac) = PodsState(
        frame = json("id" to id, "phase" to "connected", "address" to address, "device" to snapshot))

    @Test fun keepsOtherProvidersAndWritesOnlyOurOwnCanonicalSettingsUri() {
        assertFalse(uri.contains(mac))
        assertEquals(uri, BluetoothPanel.uri(app, mac.lowercase()))
        assertNotEquals(uri, BluetoothPanel.uri(app, other))
        assertFalse(BluetoothPanel.owns("$uri?address=$mac"))
        assertFalse(BluetoothPanel.owns("content://other/" + uri.substringAfterLast('/')))
        val data = mutableMapOf(16 to "content://another/settings")
        fun write(link: String) = ShizukuBattery.publish(intArrayOf(80, -1, -1), { true }, data::get,
            mapOf(BluetoothField.SETTINGS to link)) { k, v -> data[k] = v; true }
        assertEquals(1, write(uri))
        assertEquals("content://another/settings", data[16])
        data.remove(16)
        assertEquals(1, write("content://another/invalid"))
        assertNull(data[16])
        assertEquals(1 or BluetoothField.SETTINGS.bit, write(uri))
        assertEquals(uri, data[16])
    }

    @Test fun settingsRowsHavePlainSummaryAndExplicitIconActionsForAvailableControls() {
        val info = app.packageManager.getProviderInfo(ComponentName(app, BluetoothPanelProvider::class.java), 0)
        assertEquals("android.permission.BLUETOOTH_PRIVILEGED", info.readPermission)
        val provider = BluetoothPanelProvider()
        val target = Uri.parse(uri)
        val panel = requireNotNull(BluetoothPanel.current(target))
        val items = provider.build(app, target, panel).items
        assertEquals(-1L, items.single { it.format == SliceItem.FORMAT_LONG && it.hasHint(Slice.HINT_TTL) }.long)
        val rows = items.filter { it.format == SliceItem.FORMAT_SLICE }
        assertEquals(listOf("control", "game"), panel.rows.map { it.id })
        assertEquals(2, rows.size)
        rows.forEachIndexed { i, item ->
            val parts = item.slice.items
            assertEquals(panel.rows[i].title, parts.single { it.format == SliceItem.FORMAT_TEXT &&
                it.hasHint(Slice.HINT_TITLE) }.text.toString())
            assertTrue(parts.any { it.format == SliceItem.FORMAT_TEXT && it.hints.isEmpty() })
            val action = parts.single { it.format == SliceItem.FORMAT_ACTION }
            assertTrue(action.slice.items.any { it.format == SliceItem.FORMAT_IMAGE })
            val intent = shadowOf(action.action).savedIntent
            assertEquals(ComponentName(app, MainActivity::class.java), intent.component)
            val link = requireNotNull(SystemShortcuts.read(intent))
            assertEquals(panel.rows[i].id, BluetoothPanel.destination(link, state()))
            assertNull(BluetoothPanel.destination(link, state(43)))
            assertNull(BluetoothPanel.destination(link, state(address = other)))
            assertNull(SystemShortcuts.read(intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
        }
    }

    @Test fun nativePanelReplacesTheSliceOnlyForAnActiveSubscription() {
        val target = Uri.parse(uri)
        fun ids() = BluetoothPanel.current(target)?.rows?.map { it.id }
        val defaults = listOf("control", "game")
        BluetoothPanel.showInline(app, Live.session)
        assertNull(ids())
        val panel = requireNotNull(BluetoothPanel.forDevice(mac, Live.session))
        assertNotNull(BluetoothPanel.readRoute(panel.route("control")))
        assertNull(BluetoothPanel.forDevice(other, Live.session))
        BluetoothPanel.showInline(app, null)
        assertEquals(defaults, ids())

        BluetoothPanel.showInline(app, Live.session)
        Live.session++
        BluetoothPanel.publish(app, uri)
        assertEquals(defaults, ids())
        BluetoothPanel.publish(app, null)
        assertNull(ids())
    }

    @Test fun noStaleActionsWhenSwitchingEarbudsOrDisablingSync() {
        val panel = requireNotNull(BluetoothPanel.current(Uri.parse(uri)))
        assertNull(BluetoothPanel.current(Uri.parse(BluetoothPanel.uri(app, other))))
        controls.remove("gaming")
        BluetoothPanel.publish(app, uri)
        assertNull(BluetoothPanel.readRoute(panel.route("game")))
        assertNotNull(BluetoothPanel.readRoute(panel.route("control")))
        Live.session++
        BluetoothPanel.publish(app, uri)
        assertNull(BluetoothPanel.readRoute(panel.route("control")))
        for (key in listOf("ready", "verified", "controlsReady")) {
            snapshot.put(key, false)
            BluetoothPanel.publish(app, uri)
            assertNull(BluetoothPanel.current(Uri.parse(uri)))
            snapshot.put(key, true)
        }
        BluetoothPanel.publish(app, uri)
        BluetoothPanel.publish(app, null)
        assertNull(BluetoothPanel.current(Uri.parse(uri)))
        DeviceStore.upsertDevice(app, other, "Enco X3")
        DeviceStore.setSelectedAddress(app, other)
        BluetoothPanel.publish(app, uri)
        assertNull(BluetoothPanel.current(Uri.parse(uri)))
    }
}
