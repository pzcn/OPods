package dev.pedroz.opods

import android.app.Application
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
            var listener: Shizuku.OnRequestPermissionResultListener? = null
            var dead: Shizuku.OnBinderDeadListener? = null
            @JvmStatic @Implementation fun getVersion() = 13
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
