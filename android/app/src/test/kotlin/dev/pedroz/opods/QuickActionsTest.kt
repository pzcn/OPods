package dev.pedroz.opods

import android.service.quicksettings.Tile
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
    private fun widget() = QuickActions.widgetActions(snapshot, QuickActions.available(snapshot))

    @Test fun transferringTonesDisablesStaleNotificationAndWidgetCommands() {
        control("anc", 1, 1, 5, 2)
        val original = actions().single()
        snapshot.put("toneInstall", json("status" to "writing", "percent" to 30))
        assertTrue(actions().isEmpty())
        assertNull(QuickActions.command(snapshot, order, original.token))
        assertNull(QuickActions.widgetCommand(snapshot, original.widgetToken))
        snapshot.put("toneInstall", json("status" to "confirmed"))
        assertEquals(original, actions().single())
    }

    private fun command(action: QuickAction) = QuickActions.command(snapshot, order, action.token)
    private fun tile(id: String, connected: Boolean = true) =
        TileReading.read(id, 12L, connected, QuickActions.available(snapshot))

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

    @Test fun widgetClickCannotFollowAnUnseenModeOrRunWhileBusy() {
        control("anc", 1, 1, 5, 2)
        val action = requireNotNull(QuickActions.noiseAction(snapshot))
        val click = action.widgetToken
        assertEquals(5, QuickActions.widgetCommand(snapshot, click)?.getInt("value"))
        assertNull(QuickActions.widgetCommand(snapshot, "cycle"))
        assertNull(QuickActions.widgetCommand(snapshot, action.token))
        control("ring", 1, 0, 1)
        assertNull(QuickActions.widgetCommand(snapshot, click))
        control("ring", 0, 0, 1)
        snapshot.put("busy", "anc")
        assertNull(QuickActions.widgetCommand(snapshot, click))
        snapshot.remove("busy")
        control("anc", 5, 1, 5, 2)
        assertNull(QuickActions.widgetCommand(snapshot, click))
        control("anc", 1, 1, 7, 2)
        assertNull(QuickActions.widgetCommand(snapshot, click))
    }

    @Test fun widgetUsesAllFourSupportedActionsWithActualDeviceKeysAndFreshTargets() {
        control("wind", 1, 0, 1)
        control("surround", 0, 0, 1)
        control("gaming", 0, 0, 1)
        control("anc", 1, 1, 5)
        val first = widget()
        assertEquals(listOf("anc", "gaming", "surround", "wind"), first.map { it.key })
        assertEquals(listOf(5, 1, 1, 0), first.map { it.target })
        first.forEach {
            val request = requireNotNull(QuickActions.widgetCommand(snapshot, it.widgetToken))
            assertEquals("change", request.getString("op"))
            assertEquals(it.key, request.getString("key"))
            assertEquals(it.target, request.getInt("value"))
            assertNull(QuickActions.widgetCommand(snapshot, it.token))
        }
        control("game", 0, 0, 1)
        control("spatial", 1, 0, 1, 2)
        control("wind", 0, 0, 1)
        first.drop(1).forEach { assertNull(QuickActions.widgetCommand(snapshot, it.widgetToken)) }
        assertEquals(listOf("anc", "game", "spatial", "wind"), widget().map { it.key })
        val spatial = widget()[2]
        assertEquals(2, QuickActions.widgetCommand(snapshot, spatial.widgetToken)?.getInt("value"))
        control("spatial", 1, 0, 1)
        assertNull(QuickActions.widgetCommand(snapshot, spatial.widgetToken))
    }

    @Test fun widgetNeverEnablesConflictingAudioOrReplaysPendingActions() {
        control("wind", 0, 0, 1)
        for (key in listOf("spatial", "surround")) {
            control(key, 0, 0, 1)
            val enable = widget().first().widgetToken
            for (other in listOf("hires", "gameAudio")) {
                control(other, 1, 0, 1)
                assertEquals("wind", widget().single().key)
                assertNull(QuickActions.widgetCommand(snapshot, enable))
                control(other, 0, 0, 1)
                snapshot.put("pendingOps", JSONArray().put(json("key" to other, "value" to 1)))
                assertNull(QuickActions.widgetCommand(snapshot, enable))
                snapshot.remove("pendingOps")
            }
            snapshot.put("busy", key)
            assertTrue(widget().first().pending)
            assertNull(QuickActions.widgetCommand(snapshot, enable))
            assertNotNull(QuickActions.widgetCommand(snapshot, widget().last().widgetToken))
            snapshot.remove("busy")
            assertNotNull(QuickActions.widgetCommand(snapshot, enable))
            controls.remove(key)
        }
    }

    @Test fun widgetCannotIssueFinderCommandsOrWriteWhenControlsAreUnavailable() {
        control("game", 0, 0, 1)
        val click = widget().single().widgetToken
        for (flag in listOf("verified", "ready", "controlsReady")) {
            snapshot.put(flag, false)
            assertTrue(widget().isEmpty())
            assertNull(QuickActions.widgetCommand(snapshot, click))
            snapshot.put(flag, true)
        }
        control("ring", 1, 0, 1)
        snapshot.put("findPhone", true)
        assertTrue(widget().isEmpty())
        assertNull(QuickActions.widgetCommand(snapshot, click))
        assertEquals(2, actions().size)
        actions().forEach { assertNull(QuickActions.widgetCommand(snapshot, it.widgetToken)) }
    }

    @Test fun obsoleteSingleBudButtonsCannotStopCurrentFindersOrChangeControls() {
        control("anc", 1, 1, 5)
        val oldTokens = listOf("quick.stopRingSide.1.0", "quick.stopRingSide.2.0")
        for (token in oldTokens) assertNull(QuickActions.command(snapshot, order, token))
        control("ring", 1, 0, 1)
        snapshot.put("findPhone", true)
        assertEquals(setOf("silence", "ring"), actions().map { it.key }.toSet())
        for (token in oldTokens) assertNull(QuickActions.command(snapshot, order, token))
    }

    @Test fun aPendingFinderStartCanAlreadyBeStoppedButCannotBeStartedFromNotification() {
        control("anc", 1, 1, 5)
        control("ring", 0, 0, 1)
        snapshot.put("pendingOps", JSONArray().put(json("key" to "ring", "value" to 1)))
        val stop = actions().single()
        assertChange(stop, "ring", 0, "停止响铃")
        assertNull(QuickActions.noiseAction(snapshot))
        snapshot.remove("pendingOps")
        assertNull(command(stop))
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
            Triple(1, 5, "降噪开"), Triple(7, 10, "自适应"),
            Triple(10, 6, "人声增强"), Triple(6, 1, "通透关"),
        )
        for ((current, next, label) in cycle) {
            control("anc", current, *options)
            assertChange(actions().first(), "anc", next, label)
        }
    }

    @Test fun shortcutsCycleAdaptiveAsOneModeAndUseTheReportedSource() {
        for (mode in 11..13) {
            control("anc", mode, 1, 5, 10, 11, 12, 13, 2)
            val action = actions().single()
            assertEquals(mode, action.source)
            assertEquals("自适应", CardLogic.noise(mode))
            assertChange(action, "anc", 2, "通透")
            control("anc", mode, 1, 10, 11, 12, 13)
            assertChange(actions().single(), "anc", 1, "自适应关")
        }
    }

    @Test fun unknownModesDoNotBecomeButtonsOrActiveTiles() {
        control("anc", 1, 1, 9, 12, 14)
        val button = actions().single()
        assertChange(button, "anc", 12, "自适应")
        control("anc", 14, 1, 9, 12, 14)
        control("spatial", 3, 0, 1, 2, 3)
        control("surround", 0, 0, 1)
        control("game", 7, 0, 1, 7)
        control("gaming", 0, 0, 1)
        control("wind", 2, 0, 1, 2)
        assertTrue(actions().isEmpty())
        assertTrue(widget().isEmpty())
        assertNull(command(button))
        for (key in order) assertEquals(Tile.STATE_UNAVAILABLE, tile(key).state)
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
        for (key in listOf("ready", "verified", "controlsReady")) {
            snapshot.put(key, false)
            blocked()
            snapshot.put(key, true)
        }
        snapshot.put("busy", "anc")
        assertEquals("切换中…", actions().single().label)
        blocked()
        // An unrelated pending control must not block ANC actions.
        snapshot.put("busy", "wind")
        assertEquals(button, QuickActions.noiseAction(snapshot))
        assertChange(button, "anc", 10, "自适应")
        snapshot.put("pendingOps", JSONArray().put(JSONObject().put("key", "wind")).put(JSONObject().put("key", "anc")))
        assertEquals("切换中…", actions().single().label)
        blocked()
        snapshot.remove("pendingOps")
        snapshot.put("busy", JSONObject.NULL)
        snapshot.put("findPhone", true)
        blocked()
        snapshot.put("findPhone", false)
        for (task in listOf("fit", "personal", "ring", "postureCalibrate", "postureDetect")) {
            control(task, 1, 0, 1)
            blocked()
            control(task, 0, 0, 1)
        }
        snapshot.put("activeTask", "postureCalibrate")
        blocked()
        snapshot.remove("activeTask")
        assertEquals(button, QuickActions.noiseAction(snapshot))
        control("anc", 7, 7)
        blocked()
        controls.remove("anc")
        blocked()
    }

    @Test fun tilesReflectConfirmedValuesAndIgnoreNotificationOrderAndLimit() {
        control("anc", 7, 1, 5, 7, 2)
        control("gaming", 0, 0, 1)
        control("spatial", 2, 0, 1, 2)
        control("wind", 1, 0, 1)
        assertEquals(3, actions().size)
        val expected = listOf(
            Triple("智能降噪", "anc", 2),
            Triple("已关闭", "gaming", 1),
            Triple("头部追踪", "spatial", 0),
            Triple("已开启", "wind", 0),
        )
        for ((id, value) in order.zip(expected)) {
            val reading = tile(id)
            assertEquals(value.first, reading.detail)
            assertEquals(if (id == "game") Tile.STATE_INACTIVE else Tile.STATE_ACTIVE, reading.state)
            val cmd = requireNotNull(reading.command(12, true, snapshot))
            assertEquals(value.second, cmd.getString("key"))
            assertEquals(value.third, cmd.getInt("value"))
        }
        control("anc", 1, 1, 5)
        assertEquals(Tile.STATE_INACTIVE, tile("anc").state)
        controls.remove("spatial")
        control("surround", 1, 0, 1)
        assertEquals("空间音频", tile("spatial").compactTitle)
        assertEquals("surround", tile("spatial").command(12, true, snapshot)?.getString("key"))
    }

    @Test fun tileDoesNotFlashOrRetargetWhenBusyOrWaitingForUnlock() {
        control("game", 0, 0, 1)
        val beforeUnlock = tile("game")
        assertNull(beforeUnlock.command(13, true, snapshot))
        assertNull(beforeUnlock.command(12, false, snapshot))
        assertEquals(Tile.STATE_UNAVAILABLE, tile("game", connected = false).state)
        assertEquals(Tile.STATE_UNAVAILABLE, tile("wind").state)
        snapshot.put("busy", "game")
        assertEquals(Tile.STATE_INACTIVE, tile("game").state)
        assertEquals(beforeUnlock.detail, tile("game").detail)
        assertNull(beforeUnlock.command(12, true, snapshot))
        snapshot.remove("busy")
        control("game", 1, 0, 1)
        assertEquals(Tile.STATE_ACTIVE, tile("game").state)
        assertNull(beforeUnlock.command(12, true, snapshot))
        val enabled = tile("game")
        control("ring", 1, 0, 1)
        assertEquals(Tile.STATE_UNAVAILABLE, tile("game").state)
        assertNull(enabled.command(12, true, snapshot))
    }

    @Test fun closingNoiseNamesTheCurrentModeWhenNoOtherGroupIsAvailable() {
        for ((current, label) in listOf(2 to "通透关", 5 to "降噪关", 10 to "自适应关")) {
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
        assertChange(enable, "gaming", 1, "低延迟开")
        control("gaming", 1, 0, 1)
        assertNull(command(enable))
        assertChange(actions().first(), "gaming", 0, "低延迟关")
        controls.remove("gaming")
        control("game", 0, 0, 1)
        assertNull(command(enable))
        assertChange(actions().first(), "game", 1, "低延迟开")
    }

    @Test fun spatialHasThreeModesWhileSurroundAndWindAreBinary() {
        for ((mode, label) in listOf("固定声场", "头部追踪", "空间关").withIndex()) {
            control("spatial", mode, 0, 1, 2)
            assertChange(actions().first(), "spatial", (mode + 1) % 3, label)
        }
        controls.remove("spatial")
        for (mode in 0..1) {
            control("surround", mode, 0, 1)
            control("wind", mode, 0, 1)
            assertChange(actions()[0], "surround", 1 - mode, if (mode == 0) "空间开" else "空间关")
            assertChange(actions()[1], "wind", 1 - mode, if (mode == 0) "抗风噪开" else "抗风噪关")
        }
    }

    @Test fun busyOnlyBlocksMatchingControlAndKeepsOtherControlsAndExclusiveTaskGates() {
        control("anc", 1, 1, 2, 5)
        control("game", 0, 0, 1)
        val ancAction = actions().first { it.key == "anc" }
        val enableGame = actions().first { it.key == "game" }
        snapshot.put("busy", "game")
        assertEquals("切换中…", actions().first { it.key == "game" }.label)
        assertEquals("降噪开", actions().first { it.key == "anc" }.label)
        assertNull(command(enableGame))
        assertChange(ancAction, "anc", 5, "降噪开")
        snapshot.put("busy", JSONObject.NULL)
        for (task in listOf("fit", "personal", "postureCalibrate", "postureDetect")) {
            control(task, 1, 0, 1)
            assertNull(command(enableGame))
            assertNull(command(ancAction))
            control(task, 0, 0, 1)
        }
        assertChange(enableGame, "game", 1, "低延迟开")
        snapshot.put("verified", false)
        assertNull(command(enableGame))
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
        assertChange(both.single { it.key == "ring" }, "ring", 0, "停耳机")
        control("ring", 0, 0, 1)
        assertNull(command(stop))
        assertEquals("silence", actions().single().key)
        snapshot.put("findPhone", false)
        assertNull(command(silence))
        assertTrue(QuickActions.resolve(snapshot, emptyList()).isEmpty())
    }
}
