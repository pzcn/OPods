package dev.pedroz.opods

import android.bluetooth.BluetoothDevice
import org.junit.Assert.*
import org.junit.Test

class ShizukuBatteryTest {
    @Test fun onlyConfirmedUnpairingCompletesPanelRemovalForMissingDevice() {
        assertEquals(1, ShizukuBattery.missingDeviceResult(true, BluetoothDevice.BOND_NONE, true))
        assertEquals(-1, ShizukuBattery.missingDeviceResult(false, BluetoothDevice.BOND_NONE, true))
        assertEquals(-1, ShizukuBattery.missingDeviceResult(true, BluetoothDevice.BOND_NONE, false))
        assertEquals(-1, ShizukuBattery.missingDeviceResult(true, BluetoothDevice.BOND_BONDING, true))
        assertEquals(-1, ShizukuBattery.missingDeviceResult(true, BluetoothDevice.BOND_BONDED, true))
    }

    private val data = mutableMapOf<Int, String>()
    private val writes = mutableListOf<Pair<Int, String>>()
    private val levels = intArrayOf(40, 79, 100)
    private val uri = "content://${BuildConfig.APPLICATION_ID}.earbudsettings/01234567-0123-0123-0123-0123456789ab"

    private fun panel(link: String?, current: () -> Boolean = { true }) =
        ShizukuBattery.registerPanel(link, current, data::get) { key, value ->
            writes += key to value
            data[key] = value
            true
        }

    @Test fun nativePanelRequiresExactLinkAndNeverTakesOverOtherMetadata() {
        assertEquals(-1, panel(uri))
        data[16] = "content://other/feature"
        assertEquals(-1, panel(data[16]))
        assertEquals(-1, panel(uri))
        data[16] = uri
        data[25] = NativePanelConfig.metadata + "<other/>"
        assertEquals(0, panel(uri))
        assertEquals(1, panel(null))
        assertTrue(writes.isEmpty())
        data.remove(25)
        assertEquals(-1, panel(uri) { false })
        assertEquals(-1, ShizukuBattery.registerPanel(uri, { true }, data::get) { _, _ -> true })
        assertEquals(1, panel(uri))
        assertEquals(1, panel(uri))
        assertEquals(listOf(25 to NativePanelConfig.metadata), writes)
        data.remove(16)
        assertEquals(1, panel(null))
        assertEquals(1, panel(null))
        assertEquals(listOf(25 to NativePanelConfig.metadata, 25 to ""), writes)
    }

    private fun publish(sample: IntArray = levels, current: () -> Boolean = { true }) =
        ShizukuBattery.publish(sample, current, data::get) { key, value ->
            writes += key to value
            data[key] = value
            true
        }

    @Test fun writesOnlyTheMarkerAndFreshReadingsAsDecimalStrings() {
        assertEquals(7, publish())
        assertEquals(listOf(6 to "true", 10 to "40", 11 to "79", 12 to "100"), writes)
        writes.clear()
        assertEquals(7, publish())
        assertTrue(writes.isEmpty())
        assertEquals(3, publish(intArrayOf(40, 65, -1)))
        assertEquals(listOf(11 to "65"), writes)
        assertEquals("100", data[12])
    }

    @Test fun neverRetypesAnExistingDeviceOrWritesForMalformedInput() {
        data[6] = "false"
        assertEquals(-2, publish())
        data[6] = "true"
        data[17] = "Speaker"
        assertEquals(-2, publish())
        data.clear()
        for (invalid in listOf(intArrayOf(10, 20), intArrayOf(0, 31, -1), intArrayOf(101, 30, 40),
            intArrayOf(-1, -1, -1), intArrayOf(1, 2, 3, 4))) assertEquals(-1, publish(invalid))
        assertTrue(writes.isEmpty())
    }

    @Test fun acknowledgementWithoutMatchingReadbackDoesNotCount() {
        data[6] = "true"
        data[17] = "Untethered Headset"
        data[10] = "40"
        data[11] = "88"
        assertEquals(1, ShizukuBattery.publish(levels, { true }, data::get) { key, _ -> key == 11 })
        data.remove(10)
        assertEquals(0, ShizukuBattery.publish(levels, { true }, data::get) { _, _ -> true })
        assertEquals(-2, ShizukuBattery.publish(levels, { true }, data::get) { _, _ -> false })
        data.remove(6)
        assertEquals(-2, ShizukuBattery.publish(levels, { true }, data::get) { key, _ ->
            assertEquals(6, key)
            true
        })
    }

    @Test fun losingTheBondOrLeasePreventsAnyFurtherWrites() {
        assertEquals(-1, publish { false })
        assertTrue(writes.isEmpty())
        data[6] = "true"
        assertEquals(-1, publish { writes.isEmpty() })
        assertEquals(listOf(10 to "40"), writes)
    }

    @Test fun auxiliaryKeysRequireFreshInputsAndVerifiedReadback() {
        val uri = "content://${BuildConfig.APPLICATION_ID}.bluetoothart/06E010_1"
        val extra = mapOf(
            BluetoothField.LEFT_CHARGING to "true", BluetoothField.RIGHT_CHARGING to "false",
            BluetoothField.CASE_CHARGING to "false", BluetoothField.MODEL to "OPPO Enco Clip2",
            BluetoothField.BRAND to "OPPO", BluetoothField.FIRMWARE to "1.1.10",
            BluetoothField.MAIN_ICON to "$uri/main.png", BluetoothField.LEFT_ICON to "$uri/left.png",
            BluetoothField.RIGHT_ICON to "$uri/left.png", BluetoothField.CASE_ICON to "file:///other.png",
        )
        data[7] = "content://other/left.png"
        data[1] = "System model"
        data[15] = "true"
        val confirmed = ShizukuBattery.publish(intArrayOf(80, 80, -1), { true }, data::get, extra) { key, value ->
            if (key == 2) throw SecurityException("Firmware unsupported")
            if (key != 14) data[key] = value
            true
        }
        assertEquals(3 or BluetoothField.LEFT_CHARGING.bit or BluetoothField.BRAND.bit or
            BluetoothField.MAIN_ICON.bit, confirmed)
        assertEquals("true", data[13])
        assertEquals("true", data[15])
        assertEquals("System model", data[1])
        assertEquals("OPPO", data[0])
        assertEquals("$uri/main.png", data[5])
        assertEquals("content://other/left.png", data[7])
        assertNull(data[8])
        assertNull(data[9])
        assertNull(data[4])
    }

    @Test fun changingChargeAloneDoesNotRewritePercentagesOrUnknownComponents() {
        publish()
        writes.clear()
        data[13] = "true"
        val details = mapOf(BluetoothField.LEFT_CHARGING to "false", BluetoothField.CASE_CHARGING to "unknown")
        val confirmed = ShizukuBattery.publish(levels, { true }, data::get, details) { key, value ->
            writes += key to value
            data[key] = value
            true
        }
        assertEquals(7 or BluetoothField.LEFT_CHARGING.bit, confirmed)
        assertEquals(listOf(13 to "false"), writes)
    }
}
