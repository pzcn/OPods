package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject

internal data class QuickAction(
    val key: String,
    val label: String,
    val source: Int? = null,
    val target: Int? = null,
) {
    // PendingIntent compares the action, not extras. A previous button must never
    // turn into a toggle for a state the user hasn't seen yet.
    val token get() = "quick.$key.$source.$target"
}

internal object QuickActions {
    val defaults = listOf("anc", "game")
    private val supported = defaults + listOf("spatial", "wind")

    fun clean(raw: JSONArray): List<String> =
        (0 until raw.length()).map { raw.optString(it) }.filter { it in supported }.distinct()

    private fun options(control: JSONObject?): List<Int> {
        val values = control?.optJSONArray("options") ?: return emptyList()
        return List(values.length()) { values.optInt(it, -1) }
    }

    private fun noise(control: JSONObject?): QuickAction? {
        val current = control?.optInt("value", -1) ?: return null
        val target = CardLogic.nextNoise(current, options(control)) ?: return null
        val label = if (target == 1) {
            when (current) {
                2, 6 -> tr("关闭通透", "Turn off Transparency")
                10 -> tr("关闭自适应", "Turn off Adaptive")
                else -> tr("关闭降噪", "Turn off ANC")
            }
        } else CardLogic.noise(target)
        return QuickAction("anc", label, current, target)
    }

    private fun spatial(control: JSONObject?): QuickAction? {
        val current = control?.optInt("value", -1) ?: return null
        if (current !in 0..2) return null
        val allowed = options(control)
        val target = (1..2).map { (current + it) % 3 }.firstOrNull { it in allowed } ?: return null
        val label = when (target) {
            1 -> tr("固定声场", "Fixed audio")
            2 -> tr("头部追踪", "Head tracking")
            else -> tr("关闭空间音频", "Disable spatial audio")
        }
        return QuickAction("spatial", label, current, target)
    }

    private val exclusiveTasks = listOf("ring", "fit", "personal", "postureCalibrate", "postureDetect")

    fun pendingKeys(snapshot: JSONObject): Set<String> = buildSet {
        snapshot.optJSONArray("pendingOps")?.let { ops ->
            for (i in 0 until ops.length()) {
                val key = ops.optJSONObject(i)?.optString("key")?.takeIf { it.isNotEmpty() }
                if (key != null) add(key)
            }
        }
        if (!snapshot.isNull("busy")) {
            snapshot.optString("busy").takeIf { it.isNotEmpty() }?.let(::add)
        }
    }

    fun activeTask(snapshot: JSONObject): String? {
        if (!snapshot.isNull("activeTask")) {
            val active = snapshot.optString("activeTask")
            if (active.isNotEmpty()) return active
        }
        val controls = snapshot.optJSONObject("controls") ?: return null
        return exclusiveTasks.firstOrNull { (controls.optJSONObject(it)?.optInt("value", 0) ?: 0) > 0 }
    }

    // The same set drives the OS notification and the Compose action list. IDs are
    // user preferences, whereas action.key is the actual control on this model.
    fun available(snapshot: JSONObject): Map<String, QuickAction> = buildMap {
        val controls = snapshot.optJSONObject("controls")
        fun control(key: String) = controls?.optJSONObject(key)
        fun running(key: String) = control(key)?.optInt("value") == 1
        fun toggle(key: String, name: String): QuickAction? {
            val item = control(key) ?: return null
            val current = item.optInt("value", -1)
            if (current !in 0..1 || 1 - current !in options(item)) return null
            val label = if (current == 0) tr("开启$name", "Enable $name") else tr("关闭$name", "Turn off $name")
            return QuickAction(key, label, current, 1 - current)
        }

        val phone = snapshot.optBoolean("findPhone")
        val buds = running("ring")
        val verified = snapshot.optBoolean("ready") && snapshot.optBoolean("verified")
        val writable = verified && snapshot.optBoolean("controlsReady", true)
        if (phone || buds) {
            if (phone) put("silence", QuickAction("silence", if (buds) tr("停止手机响铃", "Stop phone") else tr("停止响铃", "Stop ringing")))
            if (buds && verified && 0 in options(control("ring"))) {
                put("ring", QuickAction("ring", if (phone) tr("停止耳机响铃", "Stop earbuds") else tr("停止响铃", "Stop ringing"), 1, 0))
            }
            return@buildMap
        }
        if (writable && activeTask(snapshot) == null) {
            noise(control("anc"))?.let { put("anc", it) }
            (toggle("game", tr("低延迟", "Low latency")) ?: toggle("gaming", tr("低延迟", "Low latency")))?.let { put("game", it) }
            (spatial(control("spatial")) ?: toggle("surround", tr("空间音频", "Spatial audio")))?.let { put("spatial", it) }
            toggle("wind", tr("抗风噪", "Wind reduction"))?.let { put("wind", it) }
        }
        // Keep buttons in place and only mark controls currently awaiting confirmation.
        val pending = pendingKeys(snapshot)
        for (entry in entries) {
            if (entry.value.key in pending) {
                entry.setValue(entry.value.copy(label = tr("切换中…", "Switching…")))
            }
        }
    }

    fun resolve(snapshot: JSONObject, order: List<String>): List<QuickAction> {
        val actions = available(snapshot)
        if ("silence" in actions || "ring" in actions) return actions.values.toList()
        return order.distinct().mapNotNull(actions::get).take(3)
    }

    // The tile and widget are independent of the notification's button order.
    fun noiseAction(snapshot: JSONObject): QuickAction? =
        if ("anc" !in pendingKeys(snapshot)) available(snapshot)["anc"] else null

    fun command(snapshot: JSONObject, order: List<String>, token: String): JSONObject? {
        val action = resolve(snapshot, order).firstOrNull { it.token == token } ?: return null
        if (action.key == "silence") return JSONObject().put("op", "silence")
        if (action.key == "ring" && action.target == 0) {
            return JSONObject().put("op", "change").put("key", action.key).put("value", 0)
        }
        if (action.key in pendingKeys(snapshot)) return null
        return JSONObject().put("op", "change").put("key", action.key).put("value", action.target)
    }
}
