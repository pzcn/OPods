package dev.pedroz.opods

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

/** All transitions run on the main looper. Keep one profile watcher for the picker,
 * the foreground app and the running monitor. A companion wake gets a bounded
 * window for Android to populate profile lists, even if the previous monitor exits. */
internal object DeviceFollow {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val policy = FollowSelection()
    private var watcher: HeadsetWatcher? = null
    private var foreground: DeviceLobby? = null
    private var launch = false
    private var application: Context? = null
    private val arrivals = mutableSetOf<String>()
    private val departures = mutableSetOf<String>()
    private var grace = false
    private var deferred = false
    private var sequence = 0L
    private var pending: FollowRequest? = null
    private val evaluate = Runnable { reconcile() }
    private val retry = Runnable { reconcile(settled = true) }
    private val expire = Runnable {
        // An unassociated headset may have come back while Android was still
        // removing its old route. Allow the final snapshot to see it.
        departures.clear()
        reconcile(settled = true)
        arrivals.clear()
        grace = false
        trim()
    }

    private fun enabled(app: Context) = app.prefs().getBoolean("autoConnect", true)

    private fun observe(app: Context) {
        if (watcher != null) return
        application = app.applicationContext
        watcher = HeadsetWatcher(app.applicationContext) { refresh() }.also { it.start() }
    }

    private fun trim() {
        if (foreground != null || grace || Live.service != null && application?.let(::enabled) == true) return
        main.removeCallbacks(evaluate)
        main.removeCallbacks(retry)
        watcher?.close()
        watcher = null
        application = null
    }

    fun resume(app: Context, lobby: DeviceLobby, onLaunch: Boolean) {
        if (foreground !== lobby) policy.retry()
        foreground = lobby
        launch = launch || onLaunch
        observe(app)
        reconcile()
    }

    fun pause(lobby: DeviceLobby) {
        if (foreground !== lobby) return
        foreground = null
        launch = false
        trim()
    }

    fun refresh() {
        if (watcher == null) return
        main.removeCallbacks(evaluate)
        main.postDelayed(evaluate, 250)
    }

    fun manual(address: String) {
        pending = null
        launch = false
        policy.select(address, watcher?.read()?.outputs?.singleOrNull())
        departures.remove(address.uppercase())
        refresh()
    }

    fun removed(address: String) {
        if (pending?.address.equals(address, true)) pending = null
        policy.lost(address)
        arrivals.remove(address.uppercase())
        refresh()
    }

    fun monitorChanged(context: Context) {
        deferred = false
        if (Live.service != null && enabled(context)) {
            observe(context)
            refresh()
        } else trim()
    }

    fun taskFinished() {
        if (deferred && QuickActions.activeTask(Live.snapshot) == null) {
            deferred = false
            refresh()
        }
    }

    fun preferencesChanged(context: Context) {
        if (!enabled(context)) {
            pending = null
            arrivals.clear()
        }
        policy.retry()
        monitorChanged(context)
        refresh()
    }

    fun presence(context: Context, address: String) {
        if (!DeviceStore.hasDevice(context, address)) return
        val skip = when {
            !enabled(context) -> "disabled"
            Live.preview -> "preview"
            !context.btGranted() -> "permission"
            else -> null
        }
        Diagnostics.record(context, address, skip ?: "requested", wake = true, error = skip == "permission")
        if (skip != null) return
        arrivals.add(address.uppercase())
        departures.remove(address.uppercase())
        if (pending == null) policy.retry()
        settle(context)
    }

    fun disconnected(context: Context, address: String) {
        if (!Live.address.equals(address, true) && !DeviceStore.hasDevice(context, address)) return
        removed(address)
        if (!enabled(context)) {
            if (Live.address.equals(address, true)) Live.service?.end("idle")
            return
        }
        departures.add(address.uppercase())
        settle(context)
    }

    private fun settle(context: Context) {
        grace = true
        observe(context)
        refresh()
        main.removeCallbacks(retry)
        main.postDelayed(retry, 1200)
        main.removeCallbacks(expire)
        main.postDelayed(expire, 4000)
    }

    private fun reconcile(settled: Boolean = false) {
        val app = application ?: return
        val raw = watcher?.read() ?: return
        val auto = enabled(app)
        val service = Live.service
        val current = Live.address.takeIf { service != null }
        val gone = current != null && current.uppercase() in departures
        val routes = raw.afterEvents(arrivals, departures, settled, canProbe = service == null || gone)
        val selected = DeviceStore.selectedAddress(app)
        val lobby = foreground
        val pickerTarget = lobby?.update(routes, service != null || Live.preview || pending != null)
        if (Live.preview || !routes.enabled || !routes.allowed) {
            if (gone) service?.end("idle")
            return
        }
        val initial = launch && lobby != null && service == null
        if (routes.complete || routes.outputs.isNotEmpty() || routes.saved.size <= 1 || service != null) launch = false
        val target = when {
            pending != null -> return
            // A manual request has already been queued for a different address.
            service != null && !current.equals(selected, true) -> return
            service == null && lobby?.visible == true && arrivals.isEmpty() && !grace -> pickerTarget
            initial && routes.saved.size == 1 -> routes.saved.single()
            !auto -> selected?.takeIf { initial && it in routes.connected }
            else -> policy.target(routes, current, selected, viewingOffline = lobby != null && !grace)
        }
        if (target == null || target.uppercase() in departures) {
            deferred = false
            if (gone) service?.end("idle")
            return
        }
        if (service != null && !gone && QuickActions.activeTask(Live.snapshot) != null) {
            deferred = true
            return
        }
        deferred = false
        val viaPresence = target.uppercase() in arrivals
        val request = FollowRequest(++sequence, target, selected, initial || pickerTarget != null)
        policy.attempting(target)
        pending = request
        if (service != null) {
            service.follow(target, viaPresence)
            return
        }
        runCatching {
            app.startForegroundService(Intent(app, MonitorService::class.java)
                .putExtra("address", target).putExtra("silent", true)
                .putExtra("presence", viaPresence).putExtra("follow", request.id))
                ?: error("Service unavailable")
        }.onFailure {
            pending = null
            if (viaPresence) Diagnostics.record(app, target, "startFailed", error = true)
        }
    }

    fun consume(context: Context, address: String, id: Long? = null): Boolean {
        val request = pending ?: return false
        if (id != null && request.id != id || !request.address.equals(address, true)) return false
        pending = null
        return request.valid(DeviceStore.selectedAddress(context), enabled(context), Live.preview) &&
            context.btGranted() && DeviceStore.hasDevice(context, address)
    }
}
