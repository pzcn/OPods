package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject

internal data class QuickAction(
    val key: String,
    val label: String,
    val source: Int? = null,
    val target: Int? = null,
    val pending: Boolean = false,
) {
    // PendingIntent compares the action, not extras. A previous button must never
    // turn into a toggle for a state the user hasn't seen yet.
    val token get() = "quick.$key.$source.$target"
    val widgetToken get() = "widget.$token"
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

    fun noise(current: Int, allowed: List<Int>): QuickAction? {
        val target = CardLogic.nextNoise(current, allowed) ?: return null
        val label = if (target == 1) {
            when (noiseFamily(current)) {
                2 -> tr("通透关", "Transparency off")
                10 -> tr("自适应关", "Adaptive off")
                else -> tr("降噪关", "ANC off")
            }
        } else CardLogic.noise(target) ?: return null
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
            else -> tr("空间关", "Spatial off")
        }
        return QuickAction("spatial", label, current, target)
    }

    private fun pendingTask(snapshot: JSONObject): String? {
        val pending = snapshot.optJSONArray("pendingOps") ?: return null
        for (i in 0 until pending.length()) {
            val op = pending.optJSONObject(i) ?: continue
            val key = op.optString("key")
            if (key in tasks && op.optInt("value") > 0) return key
        }
        return null
    }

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

    fun activeTask(snapshot: JSONObject): String? = runningTask(snapshot) ?: pendingTask(snapshot)

    private fun runningTask(snapshot: JSONObject): String? {
        if (snapshot.optJSONObject("toneInstall")?.str("status") == "writing") return "toneTheme"
        if (!snapshot.isNull("activeTask")) {
            val active = snapshot.optString("activeTask")
            if (active.isNotEmpty()) return active
        }
        val controls = snapshot.optJSONObject("controls")
        return tasks.firstOrNull { (controls?.optJSONObject(it)?.optInt("value", 0) ?: 0) > 0 }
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
            val label = if (current == 0) tr("${name}开", "$name on") else tr("${name}关", "$name off")
            return QuickAction(key, label, current, 1 - current)
        }

        val phone = snapshot.optBoolean("findPhone")
        val pendingTask = pendingTask(snapshot)
        val buds = running("ring") || pendingTask == "ring"
        val verified = snapshot.optBoolean("ready") && snapshot.optBoolean("verified")
        val writable = verified && snapshot.optBoolean("controlsReady", true)
        if (phone || buds) {
            if (phone) put("silence", QuickAction("silence", if (buds) tr("停手机", "Stop phone") else tr("停止响铃", "Stop ringing")))
            if (buds && verified && 0 in options(control("ring"))) {
                put("ring", QuickAction("ring", if (phone) tr("停耳机", "Stop earbuds") else tr("停止响铃", "Stop ringing"), 1, 0))
            }
            return@buildMap
        }
        if (writable && pendingTask == null && runningTask(snapshot) == null) {
            control("anc")?.let { noise(it.optInt("value", -1), options(it)) }?.let { put("anc", it) }
            // A reported but unfamiliar mode must not silently switch to a different control.
            val latency = if (control("game")?.number("value") != null) "game" else "gaming"
            toggle(latency, tr("低延迟", "Low latency"))?.let { put("game", it) }
            val field = control("spatial")
            val space = if (field?.number("value") != null) spatial(field) else toggle("surround", tr("空间", "Spatial"))
            space?.let { put("spatial", it) }
            toggle("wind", tr("抗风噪", "Wind"))?.let { put("wind", it) }
        }
        // Keep buttons in place and only mark controls currently awaiting confirmation.
        if (isEmpty()) return@buildMap
        val pending = pendingKeys(snapshot)
        for (entry in entries) {
            if (entry.value.key in pending) {
                entry.setValue(entry.value.copy(label = tr("切换中…", "Switching…"), pending = true))
            }
        }
    }

    fun ringing(actions: Map<String, QuickAction>) =
        "silence" in actions || "ring" in actions

    fun resolve(snapshot: JSONObject, order: List<String>) =
        resolve(available(snapshot), order)

    fun resolve(actions: Map<String, QuickAction>, order: List<String>): List<QuickAction> {
        if (ringing(actions)) return actions.values.toList()
        return order.distinct().mapNotNull(actions::get).take(3)
    }

    // The tile and widget are independent of the notification's button order.
    fun noiseAction(snapshot: JSONObject): QuickAction? =
        available(snapshot)["anc"]?.takeUnless { it.pending }

    // Only these four shortcuts can be sent from the launcher. It cannot ask the
    // user to disable another feature, so wait for conflicting writes to settle.
    fun widgetActions(snapshot: JSONObject, available: Map<String, QuickAction>): List<QuickAction> {
        if (available.isEmpty() || ringing(available)) return emptyList()
        val controls = snapshot.optJSONObject("controls")
        return supported.mapNotNull { id ->
            val action = available[id] ?: return@mapNotNull null
            if (action.pending || action.target == 0) return@mapNotNull action
            val conflicts = controlConflicts(snapshot, action.key)
            if (conflicts.isEmpty()) return@mapNotNull action
            val pending = pendingKeys(snapshot)
            action.takeUnless {
                conflicts.any { it in pending || (controls?.optJSONObject(it)?.optInt("value") ?: 0) > 0 }
            }
        }
    }

    fun widgetCommand(snapshot: JSONObject, token: String): JSONObject? {
        val action = widgetActions(snapshot, available(snapshot))
            .firstOrNull { !it.pending && it.widgetToken == token } ?: return null
        return json("op" to "change", "key" to action.key, "value" to action.target)
    }

    fun command(snapshot: JSONObject, order: List<String>, token: String): JSONObject? {
        val action = resolve(snapshot, order).firstOrNull { it.token == token } ?: return null
        if (action.key == "silence") return json("op" to action.key)
        if (action.key == "ring" && action.target == 0) {
            return JSONObject().put("op", "change").put("key", action.key).put("value", 0)
        }
        if (action.pending) return null
        return JSONObject().put("op", "change").put("key", action.key).put("value", action.target)
    }
}
