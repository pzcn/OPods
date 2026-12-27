package dev.pedroz.opods

import android.Manifest
import android.app.Application
import android.content.Context
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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
@OptIn(ExperimentalCoroutinesApi::class)
class NativeControlSyncTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val first = "11:22:33:44:55:66"
    private val second = "22:33:44:55:66:77"
    private val calls = mutableListOf<Pair<String, String?>>()
    private var report: SystemBatteryReport? = null
    private var confirmLink = true
    private var reply = 1
    private lateinit var lease: () -> Boolean

    @Before fun setup() {
        app.getSharedPreferences("privileges", Context.MODE_PRIVATE).edit().clear().commit()
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        select(first, 12)
    }

    private fun select(address: String, session: Long) {
        DeviceStore.upsertDevice(app, address, "Enco Clip2")
        DeviceStore.setSelectedAddress(app, address)
        report = SystemBatteryReport(session, address, 80, 80, 70,
            mapOf(BluetoothField.SETTINGS to BluetoothPanel.uri(app, address)))
    }

    private fun TestScope.controller() = PrivilegeController(
        app, this, open = { _, _, _ -> object : ShutterTransport {
            override fun current() = AccessStatus.READY
            override suspend fun authorize() = current()
            override suspend fun send() = error("Unexpected key")
            override fun close() = Unit
        } },
        readBattery = { report },
        writeBattery = { _, _, _, _, _ -> if (confirmLink) 7 or BluetoothField.SETTINGS.bit else 7 },
        nativeSupported = { true },
        writeNative = { _, address, uri, valid ->
            assertTrue(valid())
            calls += address to uri
            lease = valid
            delay(20)
            reply
        },
    )

    private fun TestScope.enable() = controller().also {
        it.perform(PrivilegeAction.TOGGLE_BATTERY)
        it.perform(PrivilegeAction.TOGGLE_NATIVE_CONTROLS)
        it.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
    }

    @Test fun onlyRegistersForTheConfirmedConnectionAndRestoresEveryAddress() = runTest {
        val controller = enable()
        assertTrue(controller.nativeControlsRegistered(first, 12))
        assertFalse(controller.nativeControlsRegistered(first, 13))
        assertFalse(controller.nativeControlsRegistered(second, 12))
        controller.updateBattery()
        controller.perform(PrivilegeAction.REFRESH)
        advanceUntilIdle()
        assertEquals(listOf(first to BluetoothPanel.uri(app, first)), calls)
        controller.updateBattery(detached = true)
        assertFalse(controller.nativeControlsRegistered(first, 12))
        select(second, 13)
        controller.updateBattery()
        advanceUntilIdle()
        assertTrue(controller.nativeControlsRegistered(second, 13))
        controller.perform(PrivilegeAction.TOGGLE_BATTERY)
        assertFalse(controller.nativeControlsRegistered(second, 13))
        assertFalse(controller.state.value.nativeControls)
        advanceUntilIdle()
        assertEquals(NativeControlStatus.OFF, controller.state.value.nativeControlStatus)
        assertEquals(4, calls.size)
        assertEquals(setOf(first to null, second to null), calls.takeLast(2).toSet())
        controller.close()
    }

    @Test fun noRegistrationWithoutPanelReadbackOrDuringRootSession() = runTest {
        confirmLink = false
        val controller = enable()
        assertEquals(NativeControlStatus.WAITING, controller.state.value.nativeControlStatus)
        controller.perform(PrivilegeAction.SELECT_ROOT)
        confirmLink = true
        controller.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
        assertTrue(calls.isEmpty())
        assertEquals(NativeControlStatus.NEEDS_SHIZUKU, controller.state.value.nativeControlStatus)
        controller.close()
    }

    @Test fun disablingWhileWritingRevokesLeaseAndRetriesCleanupAfterRestart() = runTest {
        val controller = controller()
        controller.setNativeControls(true)
        assertFalse(controller.state.value.nativeControls)
        controller.perform(PrivilegeAction.TOGGLE_BATTERY)
        controller.setNativeControls(true)
        controller.perform(PrivilegeAction.AUTHORIZE)
        runCurrent()
        assertTrue(lease())
        controller.perform(PrivilegeAction.DISCONNECT)
        assertFalse(lease())
        controller.setNativeControls(false)
        assertEquals(NativeControlStatus.PENDING_REMOVAL, controller.state.value.nativeControlStatus)
        controller.close()
        report = null
        val next = controller()
        reply = -1
        next.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
        assertEquals(NativeControlStatus.PENDING_REMOVAL, next.state.value.nativeControlStatus)
        reply = 1
        next.perform(PrivilegeAction.REFRESH)
        advanceUntilIdle()
        assertEquals(listOf(first to null, first to null), calls.drop(1))
        assertEquals(NativeControlStatus.OFF, next.state.value.nativeControlStatus)
        next.close()
    }

    @Test fun conflictIsNotRetriedOnEverySnapshotAndDoesNotQueueRemoval() = runTest {
        reply = 0
        val controller = enable()
        assertEquals(NativeControlStatus.CONFLICT, controller.state.value.nativeControlStatus)
        controller.updateBattery()
        controller.setNativeControls(false)
        advanceUntilIdle()
        assertEquals(1, calls.size)
        assertTrue(controller.state.value.batterySync)
        controller.close()
    }
}
