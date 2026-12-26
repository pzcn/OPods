package dev.pedroz.opods

import android.content.Context
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One instance per actual Bluetooth connection. Camera availability alone never triggers a key. */
internal class EarbudShutter(
    private val scope: CoroutineScope,
    private val access: PrivilegeController,
    private val packages: () -> Set<String>,
    private val current: () -> Boolean,
    private val report: (Boolean) -> Unit,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private var generation = 0L
    private var checking: Job? = null
    private var sending: Job? = null
    private var occupied = false
    private var ready = false

    private fun publish(value: Boolean, force: Boolean = false) {
        if (value == ready && !force) return
        ready = value
        report(value)
    }

    fun availability(inUse: Boolean, force: Boolean = false) {
        occupied = inUse
        val token = ++generation
        checking?.cancel()
        if (!inUse || access.state.value.status != AccessStatus.READY || !current()) {
            publish(false, force)
            return
        }
        checking = scope.launch {
            // Camera services may open the sensor before their window takes focus.
            delay(100)
            val candidates = packages()
            var focused = access.foregroundCamera(candidates)
            if (!focused && candidates.isNotEmpty() && token == generation && current()) {
                delay(350)
                focused = access.foregroundCamera(candidates)
            }
            if (token == generation) publish(focused && current(), force)
        }
    }

    fun requestStatus() = availability(occupied, force = true)

    fun trigger(receivedAt: Long) {
        val token = generation
        fun valid() = token == generation && ready && occupied && current() &&
            clock() - receivedAt in 0L..1_200L
        if (!valid() || sending?.isActive == true) return
        sending = scope.launch {
            // Recheck foreground after the earbud request, even if the camera
            // hardware stayed occupied while another window took focus.
            val focused = access.foregroundCamera(packages())
            if (!valid()) return@launch
            if (!focused) {
                publish(false)
                return@launch
            }
            if (access.pressShutter() != ShutterResult.SENT && token == generation) publish(false)
        }
    }
}

/** Observe occupancy only while an enabled earbud and an authorized transport are both present. */
internal class CameraLink(
    context: Context,
    private val access: PrivilegeController,
    current: () -> Boolean,
    report: (Boolean) -> Unit,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val manager = context.getSystemService(CameraManager::class.java)
    private val unavailable = mutableSetOf<String>()
    private val shutter = EarbudShutter(scope, access, context::cameraPackages, current, report)
    private var observing = false
    private val callback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) {
            if (observing && unavailable.add(cameraId)) shutter.availability(true)
        }

        override fun onCameraAvailable(cameraId: String) {
            if (observing && unavailable.remove(cameraId)) shutter.availability(unavailable.isNotEmpty())
        }
    }

    init {
        access.perform(PrivilegeAction.REFRESH)
        scope.launch {
            access.state.collect { state ->
                if (state.status != AccessStatus.READY) {
                    stopObserving()
                    shutter.availability(false)
                } else if (!observing && manager != null) {
                    observing = true
                    try {
                        manager.registerAvailabilityCallback(callback, Handler(Looper.getMainLooper()))
                    } catch (_: RuntimeException) {
                        observing = false
                    }
                }
            }
        }
    }

    fun screenChanged(unlocked: Boolean) {
        if (observing) shutter.availability(unlocked && unavailable.isNotEmpty())
    }

    fun onRequest(query: Boolean, capture: Boolean, receivedAt: Long) {
        if (!observing) return
        if (query) shutter.requestStatus()
        if (capture) shutter.trigger(receivedAt)
    }

    private fun stopObserving() {
        if (!observing) return
        observing = false
        unavailable.clear()
        try {
            manager?.unregisterAvailabilityCallback(callback)
        } catch (_: RuntimeException) {
            // A stopped camera service has already dropped its callbacks.
        }
    }

    override fun close() {
        stopObserving()
        scope.cancel()
    }
}
