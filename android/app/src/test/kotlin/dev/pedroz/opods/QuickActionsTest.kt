package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class QuickActionsTest {
    private val controls = JSONObject()
    private val snapshot = JSONObject()
        .put("ready", true)
        .put("verified", true)
        .put("controls", controls)
    private val order = listOf("anc", "game", "spatial", "wind")

    private fun control(key: String, value: Int, vararg options: Int) {
        controls.put(key, JSONObject().put("value", value).put("options", JSONArray(options.toList())))
    }

    private fun actions() = QuickActions.resolve(snapshot, order)
    private fun command(action: QuickAction) = QuickActions.command(snapshot, order, action.token)

    private fun assertChange(action: QuickAction, key: String, target: Int, label: String) {
        assertEquals(key, action.key)
        assertEquals(target, action.target)
        assertEquals(label, action.label)
        val cmd = requireNotNull(command(action))
        assertEquals("change", cmd.getString("op"))
        assertEquals(key, cmd.getString("key"))
        assertEquals(target, cmd.getInt("value"))
    }

    @Test fun preferencesKeepOnlyUniqueSupportedButtonsInUserOrder() {
        val raw = JSONArray(listOf("wind", "stop", "anc", "wind", "ring", "refresh", "game", "spatial"))
        assertEquals(listOf("wind", "anc", "game", "spatial"), QuickActions.clean(raw))
        assertEquals(QuickActions.defaults, QuickActions.clean(JSONArray(listOf("anc", "game", "refresh"))))
        assertTrue(QuickActions.clean(JSONArray(listOf("refresh"))).isEmpty())
        assertTrue(QuickActions.clean(JSONArray()).isEmpty())
    }

    @Test fun onlyTheFirstThreeUsableActionsAppearAndRemovedButtonsExpire() {
        control("anc", 1, 1)
        control("game", 0)
        control("spatial", 0, 0, 1, 2)
        control("wind", 1, 0, 1)
        val buttons = actions()
        assertEquals(listOf("spatial", "wind"), buttons.map { it.key })
        control("anc", 1, 1, 2, 5)
        control("game", 0, 0, 1)
        assertEquals(listOf("anc", "game", "spatial"), actions().map { it.key })
        assertNull(command(buttons.last()))
        assertNull(QuickActions.command(snapshot, emptyList(), buttons.first().token))
        assertNull(QuickActions.command(snapshot, order, "invalid"))
    }

    @Test fun ancUsesOneTargetPerGroupIncludingAdaptiveAndVoiceTransparency() {
        val options = intArrayOf(1, 3, 4, 5, 7, 8, 10, 6)
        val cycle = listOf(
            Triple(1, 5, "降噪"), Triple(7, 10, "自适应"),
            Triple(10, 6, "人声增强"), Triple(6, 1, "关闭通透"),
        )
        for ((current, next, label) in cycle) {
            control("anc", current, *options)
            assertChange(actions().first(), "anc", next, label)
        }
    }

    @Test fun tileAndWidgetRespectCommandGatesEvenWhenAncIsNotAPreferredButton() {
        control("anc", 7, 1, 7, 10, 2)
        val button = actions().single()
        assertTrue(QuickActions.resolve(snapshot, emptyList()).isEmpty())
        assertEquals(button, QuickActions.noiseAction(snapshot))
        fun blocked() {
            assertNull(QuickActions.noiseAction(snapshot))
            assertNull(command(button))
        }
        for (key in listOf("ready", "verified")) {
            snapshot.put(key, false)
            blocked()
            snapshot.put(key, true)
        }
        snapshot.put("busy", "anc")
        assertEquals("切换中…", actions().single().label)
        blocked()
        snapshot.put("busy", "wind")
        blocked()
        snapshot.put("busy", JSONObject.NULL)
        snapshot.put("findPhone", true)
        blocked()
        snapshot.put("findPhone", false)
        for (task in listOf("fit", "personal", "ring")) {
            control(task, 1, 0, 1)
            blocked()
            control(task, 0, 0, 1)
        }
        assertEquals(button, QuickActions.noiseAction(snapshot))
        control("anc", 7, 7)
        blocked()
        controls.remove("anc")
        blocked()
    }

    @Test fun closingNoiseNamesTheCurrentModeWhenNoOtherGroupIsAvailable() {
        for ((current, label) in listOf(2 to "关闭通透", 5 to "关闭降噪", 10 to "关闭自适应")) {
            control("anc", current, 1, current)
            assertChange(actions().single(), "anc", 1, label)
        }
    }

    @Test fun ancWithoutGenericNoiseModeUsesAnAvailableLevelInsteadOfSkippingNoise() {
        val levels = listOf(7, 4, 8, 3)
        val labels = listOf("智能降噪", "深度降噪", "中度降噪", "轻度降噪")
        for (start in levels.indices) {
            control("anc", 1, 1, 2, *levels.drop(start).reversed().toIntArray())
            assertChange(actions().first(), "anc", levels[start], labels[start])
        }
        control("anc", 7, 1, 2, 4, 7)
        val transparency = actions().first()
        assertChange(transparency, "anc", 2, "通透")
        control("anc", 4, 1, 2, 4, 7)
        assertNull(command(transparency))
        assertChange(actions().first(), "anc", 2, "通透")
    }

    @Test fun gameUsesItsActualControlAndOldTapsCannotReverseTheChange() {
        control("gaming", 0, 0, 1)
        val enable = actions().first()
        assertChange(enable, "gaming", 1, "开启低延迟")
        control("gaming", 1, 0, 1)
        assertNull(command(enable))
        assertChange(actions().first(), "gaming", 0, "关闭低延迟")
        controls.remove("gaming")
        control("game", 0, 0, 1)
        assertNull(command(enable))
        assertChange(actions().first(), "game", 1, "开启低延迟")
    }

    @Test fun spatialHasThreeModesWhileSurroundAndWindAreBinary() {
        for ((mode, label) in listOf("固定声场", "头部追踪", "关闭空间音频").withIndex()) {
            control("spatial", mode, 0, 1, 2)
            assertChange(actions().first(), "spatial", (mode + 1) % 3, label)
        }
        controls.remove("spatial")
        for (mode in 0..1) {
            control("surround", mode, 0, 1)
            control("wind", mode, 0, 1)
            assertChange(actions()[0], "surround", 1 - mode, if (mode == 0) "开启空间音频" else "关闭空间音频")
            assertChange(actions()[1], "wind", 1 - mode, if (mode == 0) "开启抗风噪" else "关闭抗风噪")
        }
    }

    @Test fun busyKeepsTheButtonInPlaceButBlocksWritesIncludingDuringTests() {
        control("game", 0, 0, 1)
        val enable = actions().first()
        snapshot.put("busy", "game")
        assertEquals("game", actions().first().key)
        assertEquals("切换中…", actions().first().label)
        assertNull(command(enable))
        snapshot.put("busy", JSONObject.NULL)
        for (task in listOf("fit", "personal")) {
            control(task, 1, 0, 1)
            assertNull(command(enable))
            control(task, 0, 0, 1)
        }
        assertChange(enable, "game", 1, "开启低延迟")
        snapshot.put("verified", false)
        assertNull(command(enable))
        assertTrue(actions().isEmpty())
    }

    @Test fun findersOverridePreferencesAndCanOnlyStopTheActiveSignal() {
        control("game", 0, 0, 1)
        val game = actions().first()
        control("ring", 1, 0, 1)
        val stop = actions().single()
        assertChange(stop, "ring", 0, "停止响铃")
        assertNull(command(game))
        snapshot.put("findPhone", true)
        val both = QuickActions.resolve(snapshot, emptyList())
        assertEquals(2, both.size)
        val silence = both.single { it.key == "silence" }
        assertEquals("silence", QuickActions.command(snapshot, emptyList(), silence.token)?.getString("op"))
        assertChange(both.single { it.key == "ring" }, "ring", 0, "停止耳机响铃")
        control("ring", 0, 0, 1)
        assertNull(command(stop))
        assertEquals("silence", actions().single().key)
        snapshot.put("findPhone", false)
        assertNull(command(silence))
        assertTrue(QuickActions.resolve(snapshot, emptyList()).isEmpty())
    }
}
