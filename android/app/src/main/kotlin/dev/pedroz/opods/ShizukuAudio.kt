package dev.pedroz.opods

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** One request against an already connected, bonded device. Never initiates a connection. */
@RequiresApi(33)
internal object ShizukuAudio {
    const val TIMEOUT_MS = 4_000L

    fun target(address: String): String? = address.uppercase().takeIf {
        BluetoothAdapter.checkBluetoothAddress(it) && it != "00:00:00:00:00:00" &&
            it != "02:00:00:00:00:00" && it != "FF:FF:FF:FF:FF:FF"
    }

    @SuppressLint("MissingPermission")
    fun exchange(context: Context, address: String, request: Bundle?, deadline: Long, lease: IAudioLease): Bundle? {
        val mac = target(address) ?: return null
        val main = Looper.getMainLooper() ?: return null
        if (Looper.myLooper() === main || deadline - SystemClock.elapsedRealtime() !in 1..TIMEOUT_MS) return null
        try {
            if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_PRIVILEGED) != PackageManager.PERMISSION_GRANTED ||
                !lease.valid(false)) return null
            val adapter = localAdapter() ?: return null
            if (!adapter.isEnabled) return null
            val device = adapter.bondedDevices.firstOrNull { mac == it.address } ?: return null
            Binding(adapter).use { binding ->
                if (!adapter.getProfileProxy(context, binding, BluetoothProfile.A2DP)) return null
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0 || !binding.ready.await(remaining, TimeUnit.MILLISECONDS)) return null
                val profile = binding.proxy ?: return null
                // exchange rechecks both the bond and A2DP connection before
                // reading and again before submitting the selected parameters.
                fun current(submitting: Boolean) =
                    binding.proxy === profile && lease.valid(submitting) && SystemClock.elapsedRealtime() < deadline
                if (!current(false)) return null
                return A2dpCodecAccess.exchange(profile, device, request) { current(true) }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            // A revoked grant or unavailable profile only disables this channel.
        } catch (_: LinkageError) {
            // Some vendor frameworks omit the Bluetooth initializer.
        }
        return null
    }

    // A UserService may run without ActivityThread.main(). Initialize its own
    // Bluetooth service lookup only when the framework has not supplied one.
    @Suppress("DEPRECATION")
    @Synchronized
    internal fun localAdapter(): BluetoothAdapter? {
        try {
            BluetoothAdapter.getDefaultAdapter()?.let { return it }
        } catch (denied: SecurityException) {
            throw denied
        } catch (_: RuntimeException) {
            // Some builds throw instead of returning null before service setup.
        }
        val init = Class.forName("android.bluetooth.BluetoothFrameworkInitializer")
        if (init.getMethod("getBluetoothServiceManager").invoke(null) == null) {
            val manager = Class.forName("android.os.BluetoothServiceManager")
            init.getMethod("setBluetoothServiceManager", manager).invoke(null, manager.getConstructor().newInstance())
        }
        return BluetoothAdapter.getDefaultAdapter()
    }

    private class Binding(private val adapter: BluetoothAdapter) : BluetoothProfile.ServiceListener, AutoCloseable {
        val ready = CountDownLatch(1)
        @Volatile var proxy: BluetoothA2dp? = null
            private set
        private var closed = false

        override fun onServiceConnected(profile: Int, service: BluetoothProfile) {
            synchronized(this) {
                if (proxy === service) return
                if (!closed && proxy == null && profile == BluetoothProfile.A2DP && service is BluetoothA2dp) {
                    proxy = service
                    ready.countDown()
                    return
                }
            }
            // A late callback after timeout must release its own proxy.
            release(profile, service)
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) close()
        }

        override fun close() {
            val previous = synchronized(this) {
                closed = true
                val old = proxy
                proxy = null
                ready.countDown()
                old
            }
            if (previous != null) release(BluetoothProfile.A2DP, previous)
        }

        private fun release(id: Int, service: BluetoothProfile) {
            try {
                adapter.closeProfileProxy(id, service)
            } catch (_: RuntimeException) {
                // The system service may have already disconnected.
            }
        }
    }
}
