package dev.pedroz.opods

import android.app.Application
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import rikka.shizuku.Shizuku

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [ShizukuShutterTest.Server::class])
class ShizukuShutterTest {
    // Keep the actual transport and generated Binder interface, replace only the external manager.
    @Implements(value = Shizuku::class, isInAndroidSdk = false)
    class Server {
        companion object {
            var granted = false
            var requests = 0
            var presses = 0
            var queries = 0
            var result = true
            var bound = false
            var serverVersion = 13
            var exchanges = 0
            var batteryCalls = 0
            var nativeCalls = 0
            var onAudio: (IAudioLease) -> Unit = {}
            var listener: Shizuku.OnRequestPermissionResultListener? = null
            var dead: Shizuku.OnBinderDeadListener? = null
            @JvmStatic @Implementation fun getVersion() = serverVersion
            @JvmStatic @Implementation fun pingBinder() = true
            @JvmStatic @Implementation fun checkSelfPermission() =
                if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
            @JvmStatic @Implementation fun addBinderDeadListener(value: Shizuku.OnBinderDeadListener) { dead = value }
            @JvmStatic @Implementation fun removeBinderDeadListener(value: Shizuku.OnBinderDeadListener): Boolean {
                if (dead != value) return false
                dead = null
                return true
            }
            @JvmStatic @Implementation fun addRequestPermissionResultListener(value: Shizuku.OnRequestPermissionResultListener) {
                listener = value
            }
            @JvmStatic @Implementation fun removeRequestPermissionResultListener(value: Shizuku.OnRequestPermissionResultListener): Boolean {
                if (listener != value) return false
                listener = null
                return true
            }
            @JvmStatic @Implementation fun requestPermission(code: Int) {
                requests++
                listener!!.onRequestPermissionResult(code + 1, PackageManager.PERMISSION_DENIED)
                granted = true
                listener!!.onRequestPermissionResult(code, PackageManager.PERMISSION_GRANTED)
            }
            @JvmStatic @Implementation fun bindUserService(args: Shizuku.UserServiceArgs, connection: ServiceConnection) {
                check(granted)
                bound = true
                connection.onServiceConnected(ComponentName("dev.pedroz.opods", "ShutterUserService"),
                    object : IShutterService.Stub() {
                        override fun foregroundPackage(): String { queries++; return "com.android.camera" }
                        override fun pressCameraKey(): Boolean { presses++; return result }
                        override fun audioCodec(address: String, request: Bundle?, deadline: Long, lease: IAudioLease): Bundle? {
                            exchanges++
                            onAudio(lease)
                            if (!lease.valid(request != null)) return null
                            return Bundle().apply {
                                putString("address", address)
                                putString("codec", request?.getString("codec"))
                            }
                        }
                        override fun syncBattery(address: String, levels: IntArray, details: Bundle, deadline: Long, lease: IAudioLease): Int {
                            batteryCalls++
                            if (!lease.valid(true) || address != "AC:34:56:78:90:BE") return -1
                            return levels.indices.sumOf { if (levels[it] > 0) 1 shl it else 0 } or
                                BluetoothField.decode(details).keys.sumOf { it.bit }
                        }
                        override fun syncNativeControls(address: String, panelUri: String?, deadline: Long, lease: IAudioLease): Int {
                            if (!lease.valid(true) || address != "AC:34:56:78:90:BE") return -1
                            nativeCalls++
                            return 1
                        }
                        override fun destroy() = Unit
                    })
            }
            @JvmStatic @Implementation fun unbindUserService(args: Shizuku.UserServiceArgs, connection: ServiceConnection, remove: Boolean) {
                if (remove) bound = false
            }
        }
    }

    @Before fun reset() {
        Server.granted = false
        Server.requests = 0
        Server.presses = 0
        Server.queries = 0
        Server.result = true
        Server.bound = false
        Server.serverVersion = 13
        Server.exchanges = 0
        Server.batteryCalls = 0
        Server.nativeCalls = 0
        Server.onAudio = {}
    }

    @Test fun nativeControlsRequireAnExistingGrantAndALiveLeaseEvenOnRemoval() = runBlocking {
        val channel = ShizukuShutter("dev.pedroz.opods", false) {}
        val mac = "ac:34:56:78:90:be"
        val uri = BluetoothPanel.uri(RuntimeEnvironment.getApplication(), mac)
        assertEquals(-1, channel.syncNativeControls(mac, uri) { true })
        Server.granted = true
        assertEquals(AccessStatus.READY, channel.authorize())
        Server.serverVersion = 12
        assertEquals(-3, channel.syncNativeControls(mac, uri) { true })
        Server.serverVersion = 13
        assertEquals(-1, channel.syncNativeControls(mac, "content://other/") { true })
        assertEquals(-1, channel.syncNativeControls(mac, null) { false })
        assertEquals(1, channel.syncNativeControls(mac, uri) { true })
        assertEquals(1, channel.syncNativeControls(mac, null) { true })
        Server.granted = false
        assertEquals(-1, channel.syncNativeControls(mac, null) { true })
        channel.close()
        assertEquals(2, Server.nativeCalls)
        assertEquals(0, Server.presses)
        assertEquals(0, Server.requests)
    }

    @Test fun batteryUsesOnlyCurrentLeaseAndExistingVersion13Grant() = runBlocking {
        val channel = ShizukuShutter("dev.pedroz.opods", false) {}
        val mac = "ac:34:56:78:90:be"
        val levels = intArrayOf(80, -1, 30)
        assertEquals(-1, channel.syncBattery(mac, levels) { true })
        Server.granted = true
        assertEquals(AccessStatus.READY, channel.authorize())
        Server.serverVersion = 12
        assertEquals(-3, channel.syncBattery(mac, levels) { true })
        Server.serverVersion = 13
        assertEquals(-1, channel.syncBattery("02:00:00:00:00:00", levels) { true })
        assertEquals(-1, channel.syncBattery(mac, intArrayOf(80, 100, 101)) { true })
        assertEquals(-1, channel.syncBattery(mac, levels) { false })
        assertEquals(0, Server.batteryCalls)
        val details = mapOf(BluetoothField.LEFT_CHARGING to "false", BluetoothField.FIRMWARE to "1.2")
        assertEquals(5 or BluetoothField.LEFT_CHARGING.bit or BluetoothField.FIRMWARE.bit,
            channel.syncBattery(mac, levels, details) { true })
        Server.granted = false
        assertEquals(-1, channel.syncBattery(mac, levels) { true })
        channel.close()
        assertEquals(-1, channel.syncBattery(mac, levels) { true })
        assertEquals(1, Server.batteryCalls)
        assertEquals(0, Server.requests)
        assertEquals(0, Server.presses)
        assertEquals(0, Server.exchanges)
    }

    @Test fun audioUsesOnlyAnExistingShizukuGrantAndRejectsInvalidAddresses() = runBlocking {
        val controller = PrivilegeController(RuntimeEnvironment.getApplication(), this)
        val mac = "ac:34:56:78:90:be"
        assertNull(controller.audioCodec(mac))
        assertEquals(0, Server.requests)
        Server.granted = true
        controller.perform(PrivilegeAction.AUTHORIZE)
        yield()
        for (bad in listOf("", "12:34:56", "02:00:00:00:00:00", "00:00:00:00:00:00", "FF:FF:FF:FF:FF:FF")) {
            assertNull(controller.audioCodec(bad))
        }
        Server.serverVersion = 12
        assertNull(controller.audioCodec(mac))
        assertEquals(AccessStatus.READY, controller.state.value.status)
        assertEquals(0, Server.exchanges)
        Server.serverVersion = 13
        val read = controller.audioCodec(mac)
        assertEquals(mac.uppercase(), read?.getString("address"))
        assertNull(read?.getString("codec"))
        assertEquals("sbc", controller.audioCodec(mac, Bundle().apply { putString("codec", "sbc") })?.getString("codec"))
        assertNull(controller.audioCodec(mac, Bundle().apply { putString("codec", "aac") }) { false })
        assertEquals(AccessStatus.READY, controller.state.value.status)
        Server.granted = false
        assertNull(controller.audioCodec(mac))
        assertEquals(AccessStatus.UNAVAILABLE, controller.state.value.status)
        controller.perform(PrivilegeAction.SELECT_ROOT)
        assertNull(controller.audioCodec(mac))
        assertEquals(3, Server.exchanges)
        assertEquals(0, Server.requests)
        assertEquals(0, Server.presses)
        controller.close()
    }

    @Test fun cancellingWhileWaitingForProfileRevokesTheWriteLease() = runBlocking {
        val transport = ShizukuShutter("dev.pedroz.opods", false) {}
        Server.granted = true
        assertEquals(AccessStatus.READY, transport.authorize())
        val bound = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        lateinit var lease: IAudioLease
        Server.onAudio = {
            lease = it
            bound.countDown()
            proceed.await(3, TimeUnit.SECONDS)
        }
        val call = launch(start = CoroutineStart.UNDISPATCHED) {
            transport.audioCodec("AC:34:56:78:90:BE", Bundle().apply { putString("codec", "aac") })
        }
        try {
            assertTrue(bound.await(2, TimeUnit.SECONDS))
            assertTrue(lease.valid(true))
            call.cancel()
            assertFalse(lease.valid(true))
        } finally {
            proceed.countDown()
            call.join()
            transport.close()
        }
    }

    @Test fun focusReadRequiresCurrentGrantAndNeverSendsAKey() = runBlocking {
        val transport = ShizukuShutter("dev.pedroz.opods", false) {}
        assertNull(transport.foregroundPackage())
        Server.granted = true
        assertEquals(AccessStatus.READY, transport.authorize())
        assertEquals("com.android.camera", transport.foregroundPackage())
        Server.granted = false
        assertNull(transport.foregroundPackage())
        transport.close()
        assertNull(transport.foregroundPackage())
        assertEquals(1, Server.queries)
        assertEquals(0, Server.presses)
        assertEquals(0, Server.requests)
    }

    @Test fun explicitGrantConnectsOnceAndBinderDeathStopsTheNextPress() = runBlocking {
        var changes = 0
        val transport = ShizukuShutter("dev.pedroz.opods", true) { changes++ }
        assertEquals(AccessStatus.READY, transport.authorize())
        assertEquals(1, Server.requests)
        assertTrue(Server.bound)
        assertNull(Server.listener)
        assertEquals(0, Server.presses)
        assertEquals(ShutterResult.SENT, transport.send())
        assertEquals(1, Server.presses)
        Server.dead!!.onBinderDead()
        assertEquals(1, changes)
        assertEquals(ShutterResult.UNAVAILABLE, transport.send())
        assertEquals(1, Server.presses)
        transport.close()
        assertNull(Server.dead)
        assertFalse(Server.bound)
    }

    @Test fun passiveReconnectNeverRequestsPermissionOrRetriesAFailedPress() = runBlocking {
        val denied = ShizukuShutter("dev.pedroz.opods", false) {}
        assertEquals(AccessStatus.DENIED, denied.authorize())
        assertFalse(Server.bound)
        denied.close()
        Server.granted = true
        val transport = ShizukuShutter("dev.pedroz.opods", false) {}
        assertEquals(AccessStatus.READY, transport.authorize())
        Server.result = false
        assertEquals(ShutterResult.FAILED, transport.send())
        Server.granted = false
        assertEquals(ShutterResult.UNAVAILABLE, transport.send())
        assertEquals(1, Server.presses)
        assertEquals(0, Server.requests)
        transport.close()
    }
}
