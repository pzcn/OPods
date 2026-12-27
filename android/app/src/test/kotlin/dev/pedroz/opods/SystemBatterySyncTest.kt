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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SystemBatterySyncTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val mac = "11:22:33:44:55:66"
    private var report: SystemBatteryReport? = SystemBatteryReport(42, mac, 80, 70, 60)
    private val requests = mutableListOf<List<Int>>()
    private val fields = mutableListOf<Map<BluetoothField, String>>()
    private var iconLoads = 0
    private var reply = 7
    private var canSubmit: (() -> Boolean)? = null

    @Before fun setup() {
        app.getSharedPreferences("privileges", Context.MODE_PRIVATE).edit().clear().commit()
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        DeviceStore.upsertDevice(app, mac, "Enco X3")
        DeviceStore.setSelectedAddress(app, mac)
    }

    private fun TestScope.controller() = PrivilegeController(app, this,
        open = { _, _, _ -> object : ShutterTransport {
            override fun current() = AccessStatus.READY
            override suspend fun authorize() = current()
            override suspend fun send() = error("Unexpected key press")
            override fun close() {}
        } },
        readBattery = { report },
        writeBattery = { _, address, levels, details, valid ->
            assertEquals(mac, address)
            assertTrue(valid())
            canSubmit = valid
            requests += levels.toList()
            fields += details
            delay(20)
            reply
        },
        loadIcons = { key ->
            iconLoads++
            mapOf(BluetoothField.MAIN_ICON to "content://test/$key/main.png")
        },
    )

    @Test fun optInSurvivesRestartButResultsDoNot() = runTest {
        val controller = controller()
        controller.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
        assertFalse(controller.state.value.batterySync)
        assertTrue(requests.isEmpty())
        controller.perform(PrivilegeAction.TOGGLE_BATTERY)
        advanceUntilIdle()
        assertEquals(listOf(80, 70, 60), controller.state.value.batteryReadback)
        assertEquals(BatterySyncStatus.SYNCED, controller.state.value.batteryStatus)
        controller.updateBattery()
        advanceUntilIdle()
        assertEquals(1, requests.size)
        controller.close()
        val restored = controller()
        assertTrue(restored.state.value.batterySync)
        assertTrue(restored.state.value.batteryReadback.isEmpty())
        restored.perform(PrivilegeAction.REFRESH)
        advanceUntilIdle()
        assertEquals(2, requests.size)
        restored.perform(PrivilegeAction.SELECT_ROOT)
        restored.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
        assertEquals(BatterySyncStatus.NEEDS_SHIZUKU, restored.state.value.batteryStatus)
        assertEquals(2, requests.size)
        restored.close()
    }

    @Test fun onlyRetriesMissingFieldsAndDiscardsStaleWrites() = runTest {
        val controller = controller()
        reply = 3
        controller.perform(PrivilegeAction.TOGGLE_BATTERY)
        controller.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
        assertEquals(listOf(listOf(80, 70, 60), listOf(-1, -1, 60)), requests)
        assertEquals(BatterySyncStatus.PARTIAL, controller.state.value.batteryStatus)
        assertEquals(listOf(80, 70, null), controller.state.value.batteryReadback)
        report = report!!.copy(session = 43, left = 70)
        controller.updateBattery()
        runCurrent()
        assertTrue(canSubmit!!())
        controller.updateBattery(detached = true)
        assertFalse(canSubmit!!())
        advanceUntilIdle()
        assertTrue(controller.state.value.batteryReadback.isEmpty())
        controller.updateBattery()
        runCurrent()
        DeviceStore.upsertDevice(app, "22:33:44:55:66:77", "Clip2")
        DeviceStore.setSelectedAddress(app, "22:33:44:55:66:77")
        assertFalse(canSubmit!!())
        advanceUntilIdle()
        assertEquals(BatterySyncStatus.WAITING, controller.state.value.batteryStatus)
        controller.close()
    }

    @Test fun missingPartsAreNeverFilledFromHistoryAndUnverifiedValuesAreRejected() {
        val snapshot = json("verified" to true, "ready" to true, "lastCasePercent" to 60,
            "parts" to listOf(json("percent" to 90), json("percent" to 110)))
        assertEquals(SystemBatteryReport(1, mac, 90, -1, -1), SystemBatteryReport.from(1, mac, snapshot))
        assertNull(SystemBatteryReport.from(0, mac, snapshot))
        assertNull(SystemBatteryReport.from(1, "preview:x3", snapshot))
        assertNull(SystemBatteryReport.from(1, mac, snapshot.put("verified", false)))
    }

    @Test fun onlyLiveChargingKnownBrandAndActualFirmwareAreIncluded() {
        val snapshot = json("verified" to true, "ready" to true, "product" to "06E010", "color" to 1,
            "model" to "OPPO Enco Clip2", "firmware" to "1.0.6", "parts" to listOf(
                json("percent" to 90, "charging" to false), json("percent" to 80, "charging" to true),
                json("charging" to false)))
        val sample = requireNotNull(SystemBatteryReport.from(1, mac, snapshot))
        assertEquals("06E010_1", sample.artworkKey)
        assertEquals(mapOf(
            BluetoothField.MODEL to "OPPO Enco Clip2", BluetoothField.BRAND to "OPPO",
            BluetoothField.FIRMWARE to "1.0.6", BluetoothField.LEFT_CHARGING to "false",
            BluetoothField.RIGHT_CHARGING to "true",
        ), sample.details)
        snapshot.put("model", "My earbuds").put("firmware", "unknown").remove("color")
        val unknown = requireNotNull(SystemBatteryReport.from(1, mac, snapshot))
        assertNull(unknown.artworkKey)
        assertEquals(setOf(BluetoothField.LEFT_CHARGING, BluetoothField.RIGHT_CHARGING), unknown.details.keys)
    }

    @Test fun chargingAndImageChangesSyncEvenWhenPercentagesDoNotMove() = runTest {
        val controller = controller()
        val charge = BluetoothField.RIGHT_CHARGING
        report = report!!.copy(artworkKey = "06E010_1", details = mapOf(charge to "true"))
        reply = 7 or charge.bit
        controller.perform(PrivilegeAction.TOGGLE_BATTERY)
        controller.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
        assertEquals(mapOf(charge to "true"), controller.state.value.bluetoothReadback)
        assertTrue(BluetoothField.MAIN_ICON in fields.single())
        report = report!!.copy(details = mapOf(charge to "false"))
        controller.updateBattery()
        advanceUntilIdle()
        assertEquals("false", fields.last()[charge])
        assertEquals(1, iconLoads)
        report = report!!.copy(artworkRevision = 1)
        controller.updateBattery()
        advanceUntilIdle()
        assertEquals(2, iconLoads)
        assertEquals(3, fields.size)
        controller.close()
    }

    @Test fun deniedWriteDoesNotRevokeCameraAndDisablingCancelsTheLease() = runTest {
        val controller = controller()
        reply = -2
        controller.perform(PrivilegeAction.TOGGLE_BATTERY)
        controller.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
        assertEquals(AccessStatus.READY, controller.state.value.status)
        assertEquals(BatterySyncStatus.DENIED, controller.state.value.batteryStatus)
        report = report!!.copy(session = 99)
        controller.updateBattery()
        runCurrent()
        assertTrue(canSubmit!!())
        controller.perform(PrivilegeAction.TOGGLE_BATTERY)
        assertFalse(canSubmit!!())
        advanceUntilIdle()
        assertEquals(BatterySyncStatus.OFF, controller.state.value.batteryStatus)
        controller.close()
    }
}
