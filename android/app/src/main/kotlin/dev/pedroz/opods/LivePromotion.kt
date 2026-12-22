package dev.pedroz.opods

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject

/** Gates refreshed alongside the app's environment, never on every Bluetooth packet. */
internal data class LiveGates(
    val supported: Boolean,
    val enabled: Boolean,
    val notices: Boolean,
    val importance: Int?,
    val allowed: Boolean,
) {
    fun status(phase: String, hidden: String?, hasChip: Boolean, observed: String?): String = when {
        !supported -> "unsupported"
        !enabled -> "off"
        !notices -> "notices"
        importance == NotificationManager.IMPORTANCE_NONE -> "channel"
        importance == NotificationManager.IMPORTANCE_MIN -> "minimum"
        !allowed -> "permission"
        phase == "preview" -> "preview"
        // A disconnect/reconnect event can have a chip even without a live socket.
        hasChip -> observed ?: "pending"
        phase != "connected" -> "disconnected"
        hidden != null -> hidden
        else -> "waiting"
    }
}

/** Only the system copy of the exact posted notification can confirm promotion. */
internal class PromotionHistory {
    data class Request(val session: Long, val token: Long, val at: Long, var result: String)

    private var last: Request? = null
    var current: Request? = null
        private set

    fun begin(session: Long, token: Long, at: Long, eligible: Boolean): Request {
        val request = Request(session, token, at, if (eligible) "pending" else "invalid")
        last = request
        current = request
        return request
    }

    fun observe(request: Request, token: Long?, promoted: Boolean) {
        if (request !== current || request.result == "invalid") return
        request.result = when {
            token != request.token -> "unknown"
            promoted -> "promoted"
            else -> "standard"
        }
    }

    fun ordinary() {
        current?.takeIf { it.result == "pending" }?.result = "unknown"
        current = null
    }

    fun append(out: JSONObject, session: Long, gates: LiveGates, phase: String, hidden: String?, hasChip: Boolean) {
        val observed = current?.takeIf { it.session == session }?.result
        out.put("liveStatus", gates.status(phase, hidden, hasChip, observed))
        last?.takeIf { it.session == session }?.let {
            out.put("liveLastStatus", it.result).put("liveLastAt", it.at)
        }
    }
}

/** Accessed on the main looper only. No Activity, image or notification is retained. */
internal object LivePromotion {
    // The constant was made public in 36.1, the same extra works on 36.0.
    const val REQUEST = "android.requestPromotedOngoing"
    private const val TOKEN = "dev.pedroz.opods.promotionToken"
    private val history = PromotionHistory()
    private val loop by lazy { Handler(Looper.getMainLooper()) }
    private var gates: LiveGates? = null

    fun refresh(out: JSONObject, importance: Int?) {
        gates = LiveGates(
            Build.VERSION.SDK_INT >= 36, out.optBoolean("live"), out.optBoolean("notices"),
            importance, out.optBoolean("promotable"),
        )
        append(out)
    }

    fun append(out: JSONObject) {
        val policy = gates ?: return
        val service = Live.service?.takeIf { Live.session != 0L }
        history.append(out, Live.session, policy, Live.status, service?.liveHidden, service?.hasLiveChip == true)
    }

    fun post(c: Context, notification: Notification) {
        val nm = c.getSystemService(NotificationManager::class.java)!!
        if (Build.VERSION.SDK_INT < 36) {
            nm.notify(Cards.SESSION, notification)
            return
        }
        val requested = notification.extras.getBoolean(REQUEST)
        val token = SystemClock.elapsedRealtimeNanos()
        if (requested) {
            notification.extras.putLong(TOKEN, token)
        } else {
            // Opening OPods can hide a chip before the scheduled observation.
            history.current?.takeIf { it.result == "pending" }?.let { inspect(nm, it) }
        }
        nm.notify(Cards.SESSION, notification)
        if (!requested) {
            history.ordinary()
            return
        }

        val request = history.begin(
            Live.session, token, System.currentTimeMillis(), notification.hasPromotableCharacteristics(),
        )
        if (request.result == "invalid") {
            if (Live.appVisible) Live.publish()
            return
        }
        // NotificationManager.notify is asynchronous. Sample once after dispatch,
        // discarding callbacks from older posts, other headsets and past sessions.
        val app = c.applicationContext
        loop.postDelayed({
            if (Live.session == request.session && history.current === request) {
                inspect(app.getSystemService(NotificationManager::class.java)!!, request)
                if (Live.appVisible) Live.publish()
            }
        }, 300)
    }

    fun recheck(c: Context) {
        val current = history.current ?: return
        if (current.result != "pending") inspect(c.getSystemService(NotificationManager::class.java)!!, current)
    }

    private fun inspect(nm: NotificationManager, request: PromotionHistory.Request) {
        if (Build.VERSION.SDK_INT < 36 || request.session != Live.session || request.result == "invalid") return
        val active = runCatching {
            nm.activeNotifications.firstOrNull { it.id == Cards.SESSION && it.tag == null }?.notification
        }.getOrNull()
        val token = active?.extras?.getLong(TOKEN)
        history.observe(request, token, active != null && active.flags and Notification.FLAG_PROMOTED_ONGOING != 0)
    }
}
