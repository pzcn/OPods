@file:Suppress("DEPRECATION")

package dev.pedroz.opods

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothCodecConfig as Codec
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.companion.CompanionDeviceManager
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import com.google.common.collect.ImmutableList
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.AudioDeviceInfoBuilder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BluetoothAudioSessionTest {
    private val first = "CA:16:68:DD:13:71"
    private val other = "CA:16:68:DD:13:72"
    private val aac = Codec.Builder().setCodecType(Codec.SOURCE_CODEC_TYPE_AAC).setSampleRate(2).build()
    private val sbc = Codec.Builder().setCodecType(Codec.SOURCE_CODEC_TYPE_SBC).setSampleRate(1).build()
    private val status = BluetoothCodecStatus.Builder().setCodecConfig(sbc)
        .setCodecsSelectableCapabilities(listOf(aac, sbc)).build()

    // Handler delays use the simulated clock. The Bluetooth read is dispatched on an IO worker.
    private fun awaitState(accept: (AudioPanelState) -> Boolean): AudioPanelState {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            val value = BluetoothAudio.state.value
            if (accept(value)) return value
            Thread.sleep(5)
        }
        error("Unexpected panel state " + BluetoothAudio.state.value)
    }

    @Test fun companionMustMatchAndAutomaticApplyWaitsForNegotiationAndRunsOnce() {
        val app: Application = RuntimeEnvironment.getApplication()
        WhitelistStore.setAutoEnabled(app, false)
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val manager = shadowOf(app.getSystemService(CompanionDeviceManager::class.java))
        manager.addAssociation(other)
        DeviceStore.upsertDevice(app, first, "First")
        DeviceStore.upsertDevice(app, other, "Other")
        AudioPreferenceStore.save(app, first, AudioPreference("aac", rate = 2, auto = true))
        val device = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(first)
        shadowOf(device).setBondState(BluetoothDevice.BOND_BONDED)
        val proxy = Shadow.newInstanceOf(BluetoothA2dp::class.java)
        val profile = shadowOf(proxy)
        profile.addDevice(device, BluetoothProfile.STATE_CONNECTED)
        profile.setCodecStatus(device, status)
        val service = Robolectric.buildService(MonitorService::class.java).create()
        val owner = service.get()
        val privilege = PrivilegeSession.acquire(app)
        try {
            Live.service = owner
            Live.address = first
            Live.status = "connected"
            BluetoothAudio.attach(owner, device, privilege)
            BluetoothAudio.profile(owner, proxy)
            val basic = awaitState { it.connected }
            assertEquals(AudioAccess.BASIC, basic.access)
            assertFalse(basic.canWrite)
            assertNull(profile.getCodecConfigPreference(device))

            // Simulate the Bluetooth service sending a status broadcast. A different
            // headset's broadcast cannot replace this one or turn on automatic writes.
            shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_PRIVILEGED)
            fun announce(target: BluetoothDevice, codecStatus: BluetoothCodecStatus) {
                app.sendBroadcast(Intent("android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED")
                    .putExtra(BluetoothDevice.EXTRA_DEVICE, target)
                    .putExtra(BluetoothCodecStatus.EXTRA_CODEC_STATUS, codecStatus))
            }
            announce(device, status)
            announce(BluetoothAdapter.getDefaultAdapter().getRemoteDevice(other),
                BluetoothCodecStatus.Builder().setCodecConfig(aac).build())
            val passive = awaitState { it.current != null }
            assertEquals(AudioAccess.BASIC, passive.access)
            assertEquals("sbc", passive.current?.key)
            assertFalse(passive.canWrite)
            assertNull(profile.getCodecConfigPreference(device))

            manager.addAssociation(first)
            val partial = BluetoothCodecStatus.Builder().setCodecConfig(sbc)
                .setCodecsSelectableCapabilities(listOf(aac)).build()
            profile.setCodecStatus(device, partial)
            BluetoothAudio.refresh(first)
            assertFalse(awaitState { it.access == AudioAccess.COMPANION }.canWrite)
            assertNull(profile.getCodecConfigPreference(device))

            profile.setCodecStatus(device, status)
            BluetoothAudio.refresh(first)
            val pending = awaitState { it.choices.size == 2 }
            assertFalse(pending.canWrite)
            assertTrue(pending.waitingForRoute)
            assertNull(profile.getCodecConfigPreference(device))
            val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
            val audio = shadowOf(app.getSystemService(AudioManager::class.java))
            val classic = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
            audio.setAudioDevicesForAttributes(media, ImmutableList.of(classic))
            BluetoothAudio.refresh(first)
            val fallback = awaitState { it.result == AudioResult.FALLBACK }
            assertEquals("sbc", fallback.current?.key)
            assertEquals(aac.extendedCodecType, profile.getCodecConfigPreference(device)?.extendedCodecType)
            // Replace the proxy while the same A2DP connection is active. No second automatic write.
            val replacement = Shadow.newInstanceOf(BluetoothA2dp::class.java)
            val second = shadowOf(replacement)
            second.addDevice(device, BluetoothProfile.STATE_CONNECTED)
            second.setCodecStatus(device, status)
            BluetoothAudio.profile(owner, null)
            BluetoothAudio.profile(owner, replacement)
            assertEquals(AudioResult.IDLE, awaitState { it.canWrite }.result)
            assertNull(second.getCodecConfigPreference(device))
            BluetoothAudio.reset(other)
            assertEquals("aac", AudioPreferenceStore.load(app, first).codec)
            BluetoothAudio.reset(first)
            assertEquals(AudioResult.RESET, BluetoothAudio.state.value.result)
            assertEquals(AudioPreference(), AudioPreferenceStore.load(app, first))
            DeviceStore.setSelectedAddress(app, other)
            BluetoothAudio.apply(first, AudioPreference("aac"))
            assertEquals(AudioResult.RESET, BluetoothAudio.state.value.result)
            assertNull(second.getCodecConfigPreference(device))
        } finally {
            BluetoothAudio.detach(owner)
            PrivilegeSession.release(privilege)
            owner.end("idle")
            service.destroy()
        }
        assertEquals(AudioPanelState(), BluetoothAudio.state.value)
    }
}
