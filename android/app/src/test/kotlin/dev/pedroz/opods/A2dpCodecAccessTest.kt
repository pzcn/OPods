@file:Suppress("DEPRECATION")

package dev.pedroz.opods

import android.app.Application
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothCodecConfig as Codec
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.os.Bundle
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class A2dpCodecAccessTest {
    private fun format(type: Int, rate: Int, bits: Int) = Codec.Builder().setCodecType(type)
        .setSampleRate(rate).setBitsPerSample(bits).setChannelMode(Codec.CHANNEL_MODE_STEREO).build()
    private val aac = format(Codec.SOURCE_CODEC_TYPE_AAC, 2, 1)
    private val sbc = format(Codec.SOURCE_CODEC_TYPE_SBC, 3, 1)
    private val ldac = format(Codec.SOURCE_CODEC_TYPE_LDAC, 8, 2)
    private val status = BluetoothCodecStatus.Builder().setCodecConfig(aac)
        .setCodecsLocalCapabilities(listOf(sbc, aac, ldac, format(Codec.SOURCE_CODEC_TYPE_APTX, 2, 1)))
        .setCodecsSelectableCapabilities(listOf(sbc, aac, ldac, format(Codec.SOURCE_CODEC_TYPE_LDAC, 2, 1)))
        .build()
    private val desired = AudioPreference("ldac", 8, 2, 2, 1003)

    @Test fun requestedFieldsUseTheLiveCodecTypeAndLeaveUnspecifiedFieldsAlone() {
        fun build(pref: AudioPreference) = A2dpCodecAccess.configuration(status, A2dpCodecAccess.request(pref))
        val encoded = build(desired)!!
        assertEquals(ldac.extendedCodecType, encoded.extendedCodecType)
        assertEquals(Codec.CODEC_PRIORITY_HIGHEST, encoded.codecPriority)
        assertEquals(1003L, encoded.codecSpecific1)
        assertEquals("LDAC", A2dpCodecAccess.format(encoded)?.name)
        assertTrue(AudioParameters.matches(A2dpCodecAccess.format(encoded), desired))
        val automatic = build(AudioPreference("aac"))!!
        assertEquals(0, automatic.sampleRate)
        assertEquals(0, automatic.channelMode)
        assertEquals(0, automatic.bitsPerSample)
        assertEquals(0L, automatic.codecSpecific1)
    }

    @Test fun neverAcceptLocalOnlyFormatsMixedCapabilitiesOrMissingFields() {
        for (bad in listOf(
            AudioPreference(), AudioPreference("aptx"), desired.copy(bits = 1),
            desired.copy(rate = 2), AudioPreference("aac", quality = 1000),
        )) {
            assertNull(A2dpCodecAccess.configuration(status, A2dpCodecAccess.request(bad)))
        }
        assertNull(A2dpCodecAccess.configuration(status, Bundle().apply { putString("codec", "aac") }))
    }

    @Test fun exchangeVerifiesTheBondConnectionAndLeaseAndNeverFakesTheNegotiatedValue() {
        val proxy = Shadow.newInstanceOf(BluetoothA2dp::class.java)
        val profile = shadowOf(proxy)
        val device = BluetoothAdapter.getDefaultAdapter().getRemoteDevice("E8:09:12:45:67:AB")
        val write = A2dpCodecAccess.request(desired)
        profile.setCodecStatus(device, status)
        assertNull(A2dpCodecAccess.exchange(proxy, device, write))
        shadowOf(device).setBondState(BluetoothDevice.BOND_BONDED)
        assertNull(A2dpCodecAccess.exchange(proxy, device, write))
        profile.addDevice(device, BluetoothProfile.STATE_CONNECTED)
        val negotiating = BluetoothCodecStatus.Builder().setCodecConfig(aac)
            .setCodecsSelectableCapabilities(listOf(aac, ldac)).build()
        profile.setCodecStatus(device, negotiating)
        val pending = A2dpCodecAccess.exchange(proxy, device, write)!!
        assertTrue(pending.getBoolean("negotiating"))
        assertFalse(pending.getBoolean("canWrite"))
        assertNull(profile.getCodecConfigPreference(device))
        profile.setCodecStatus(device, status)
        val first = A2dpCodecAccess.exchange(proxy, device, null)!!
        assertTrue(first.getBoolean("canWrite"))
        assertFalse(first.getBoolean("submitted"))
        assertFalse(A2dpCodecAccess.exchange(proxy, device, write) { false }!!.getBoolean("submitted"))
        val bad = A2dpCodecAccess.request(desired.copy(rate = 1))
        assertTrue(A2dpCodecAccess.exchange(proxy, device, bad)!!.getBoolean("unsupported"))
        assertNull(profile.getCodecConfigPreference(device))
        assertTrue(A2dpCodecAccess.exchange(proxy, device, write)!!.getBoolean("submitted"))
        assertEquals(ldac.extendedCodecType, profile.getCodecConfigPreference(device)?.extendedCodecType)
        val observed = A2dpCodecAccess.exchange(proxy, device, null)!!
            .getParcelable(BluetoothCodecStatus.EXTRA_CODEC_STATUS, BluetoothCodecStatus::class.java)
        assertEquals(aac, observed?.codecConfig)
        profile.removeDevice(device)
        assertNull(A2dpCodecAccess.exchange(proxy, device, write))
    }
}
