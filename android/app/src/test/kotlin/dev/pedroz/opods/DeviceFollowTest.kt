package dev.pedroz.opods

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothManager
import android.os.Looper
import java.util.concurrent.TimeUnit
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
class DeviceFollowTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val x4 = "00:11:22:33:44:55"
    private val x3 = "00:11:22:33:44:66"

    @Before fun setup() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(app.getSystemService(BluetoothManager::class.java).adapter).setEnabled(true)
        DeviceStore.upsertDevice(app, x4, "Enco X4")
        DeviceStore.upsertDevice(app, x3, "Enco X3")
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS)

    @Test fun companionWakeHandsOffToAnotherSavedPairWithoutOpeningAnActivity() {
        DeviceFollow.presence(app, x3)
        DeviceFollow.disconnected(app, x4)
        DeviceFollow.presence(app, x3)
        settle()
        val intent = requireNotNull(shadowOf(app).nextStartedService)
        assertEquals(MonitorService::class.java.name, intent.component?.className)
        assertEquals(x3, intent.getStringExtra("address"))
        assertTrue(intent.getBooleanExtra("silent", false))
        assertTrue(intent.getBooleanExtra("presence", false))
        assertNull(shadowOf(app).nextStartedService)
        // The service must verify the bond before changing the stored selection.
        assertEquals(x4, DeviceStore.selectedAddress(app))
        val ticket = intent.getLongExtra("follow", -1)
        assertTrue(DeviceFollow.consume(app, x3, ticket))
        assertFalse(DeviceFollow.consume(app, x3, ticket))
    }

    @Test fun manualSelectionCancelsAQueuedWake() {
        DeviceFollow.disconnected(app, x4)
        DeviceFollow.presence(app, x3)
        settle()
        val intent = requireNotNull(shadowOf(app).nextStartedService)
        DeviceFollow.manual(x4)
        assertFalse(DeviceFollow.consume(app, x3, intent.getLongExtra("follow", -1)))
    }

    @Test fun disabledOrUnknownArrivalsCannotStartMonitoring() {
        DeviceFollow.presence(app, "00:11:22:33:44:77")
        app.prefs().edit().putBoolean("autoConnect", false).apply()
        DeviceFollow.presence(app, x3)
        settle()
        assertNull(shadowOf(app).nextStartedService)
    }
}
