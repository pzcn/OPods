package dev.pedroz.opods

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PodsStateTest {
    private val env = json("selectedDevice" to "AA", "savedDevices" to listOf(
        json("address" to "AA", "name" to "Saved buds", "controlKeys" to listOf("spatial", "anc")),
        json("address" to "BB", "name" to "Other buds", "controlKeys" to listOf("game"))))

    private fun control(value: Int, vararg options: Int) = json("value" to value, "options" to options.toList())
    private fun frame(id: Long = 1, address: String = "AA", extra: JSONObject = JSONObject()) = json(
        "phase" to "connected", "id" to id, "address" to address,
        "device" to json("verified" to true, "ready" to true, "controlsReady" to true,
            "controls" to json("anc" to control(1, 1, 2, 4), "ring" to control(0, 0, 1),
                "game" to control(0, 0, 1), "eq" to control(1, 0, 1))).merged(extra))
    private fun session(extra: JSONObject = JSONObject()) = PodsState(env, frame(extra = extra))
    private fun pending(key: String, value: Int) = json("pendingOps" to listOf(json("key" to key, "value" to value)))

    @Test fun singleBudFinderRequiresConfirmedRemovalAndIdleControls() {
        fun buds(wear: Int?, charging: Boolean = false) = json("parts" to listOf(
            json("wear" to 2), json("wear" to wear, "charging" to charging)))
        for (wear in listOf(null, 0, 2, 3, 4, 6, 7)) {
            assertFalse(session(buds(wear)).canRingSide("right"))
        }
        for (wear in listOf(1, 5)) {
            val s = session(buds(wear))
            assertTrue(s.canRingSide("right"))
            assertFalse(s.canRingSide("left"))
            assertFalse(s.canRingSide("other"))
            assertFalse(s.ringReady)
            assertFalse(session(buds(wear, true)).canRingSide("right"))
            assertFalse(session(buds(wear).merged(pending("ring", 1))).canRingSide("right"))
            assertFalse(session(buds(wear).put("controlsReady", false)).canRingSide("right"))
        }
        assertFalse(session().canRingSide("right"))
    }

    @Test fun offlineRecordsNeverImplyLiveValues() {
        val s = PodsState(env, frame(address = "BB"))
        assertEquals("Saved buds", s.name)
        assertEquals(setOf("spatial", "anc"), s.keys)
        assertNull(s.value("anc"))
        assertNull(s.shortcut("game"))
        assertFalse(s.accepts("anc", 1))
    }

    @Test fun disconnectImmediatelyAfterFirstSyncKeepsLastConfirmedLayoutAndCase() {
        val original = json("address" to "AA", "name" to "Bluetooth alias", "companion" to true)
        val saved = json("address" to "aa", "name" to "Enco X3", "product" to "067410",
            "color" to 2, "controlKeys" to listOf("anc", "wind"), "lastCasePercent" to 58)
        val state = PodsState(env = json("selectedDevice" to "AA", "savedDevices" to listOf(original)))
        val online = state.update(frame().put("savedDevice", saved))
        val offline = online.update(json("phase" to "idle", "id" to 0))
        assertEquals("Enco X3", offline.name)
        assertEquals("067410", offline.product)
        assertEquals(2, offline.color)
        assertEquals(58, offline.saved?.number("lastCasePercent"))
        assertTrue(offline.saved?.optBoolean("companion") == true)
        assertEquals(setOf("anc", "wind"), offline.keys)
        assertNull(offline.value("anc"))
        assertFalse(offline.canEdit("anc"))
        assertFalse(original.has("product"))
    }

    @Test fun savedDeviceUpdatesNeverResurrectOrOverwriteAnotherPair() {
        val other = json("address" to "BB", "name" to "wrong")
        val mismatched = session().update(frame().put("savedDevice", other))
        assertEquals("Other buds", mismatched.env.arr("savedDevices").getJSONObject(1).str("name"))
        val removed = PodsState().update(frame(address = "BB").put("savedDevice", other))
        assertEquals(0, removed.env.arr("savedDevices").length())
        val preview = session().update(json("phase" to "preview", "id" to 2, "address" to "BB", "savedDevice" to other))
        assertEquals("Other buds", preview.env.arr("savedDevices").getJSONObject(1).str("name"))
    }

    @Test fun previewNeverInheritsPhysicalDeviceCapabilities() {
        val s = PodsState(env, json("phase" to "preview", "id" to 100L, "device" to json("product" to "06E010")))
        assertTrue(s.keys.isEmpty())
        assertEquals("preview:clip2", s.deviceId)
        assertNull(s.saved)
    }

    @Test fun onlyReadyDevicesExposeSupportedShortcutTargets() {
        assertNull(session(json("controlsReady" to false)).shortcut("find"))
        assertNull(session(json("verified" to false)).shortcut("game"))
        val s = session()
        assertNull(s.shortcut("spatial"))
        assertEquals("ring", s.shortcut("find"))
        assertEquals("anc", s.shortcut("anc"))
        assertFalse(s.accepts("anc", 3))
        assertTrue(s.accepts("anc", 4))
    }

    @Test fun earlyControlsRequireLiveValuesAndRespectDependenciesAndSessionGuards() {
        val partial = json("controlsReady" to false)
        val s = session(partial)
        assertFalse(s.ready)
        assertTrue(s.accepts("anc", 2))
        assertTrue(s.accepts("game", 1))
        assertFalse(s.accepts("eq", 0))
        assertFalse(s.accepts("ring", 1))
        assertFalse(s.controlReady("spatial"))
        assertFalse(session(partial.merged(pending("anc", 2))).accepts("anc", 4))
        assertFalse(session(partial.merged(json("activeTask" to "fit"))).accepts("anc", 4))
        for (flag in listOf("verified", "ready")) {
            assertFalse(session(partial.merged(json(flag to false))).accepts("game", 1))
        }
        val missing = session(partial.merged(json("controls" to json("anc" to json("options" to listOf(1, 2))))))
        assertTrue("anc" in missing.keys)
        assertFalse(missing.accepts("anc", 2))
        val vm = PodsViewModel { fail("Stale session must not send") }
        vm.environment(env)
        vm.accept(frame(id = 2, extra = partial))
        vm.change(s, "game", 1)
    }

    @Test fun pendingValuesDisableOnlyTheirOwnControls() {
        val s = session(pending("anc", 4))
        assertEquals(1, s.value("anc"))
        assertEquals(4, s.effective("anc"))
        assertFalse(s.accepts("anc", 2))
        assertTrue(s.accepts("game", 1))
    }

    @Test fun stopWhileSyncingIsAllowedForVerifiedSessionOnly() {
        val op = pending("ring", 1).put("controlsReady", false)
        val s = session(op)
        assertTrue(s.accepts("ring", 0))
        assertEquals("ring", s.shortcut("find"))
        assertFalse(s.accepts("game", 1))
        assertFalse(session(op.put("verified", false)).accepts("ring", 0))
    }

    @Test fun ringRechecksBothEarbudsAtDispatchEvenIfTheConfirmationIsStale() {
        val sent = mutableListOf<Int>()
        val vm = PodsViewModel { sent += it.getInt("value") }
        fun report(wear: Int?, charging: Boolean = false) {
            val parts = listOf(json("wear" to 1), json("wear" to wear, "charging" to charging))
            vm.accept(frame(extra = json("parts" to parts)))
        }
        report(5)
        val confirmation = vm.state.value
        for (wear in listOf(null, 0, 3, 4, 7)) {
            report(wear)
            vm.change(confirmation, "ring", 1)
        }
        report(1, charging = true)
        vm.change(confirmation, "ring", 1)
        assertTrue(sent.isEmpty())
        report(5)
        vm.change(confirmation, "ring", 1)
        report(7)
        vm.closeTask(confirmation, "ring")
        assertEquals(listOf(1, 0), sent)
    }

    @Test fun exitingBeforeAckSendsJustOneStop() {
        val sent = mutableListOf<Int>()
        val vm = PodsViewModel { sent += it.getInt("value") }
        vm.accept(frame(extra = json("parts" to listOf(json("wear" to 1), json("wear" to 5)))))
        val s = vm.state.value
        vm.change(s, "ring", 1)
        vm.closeTask(s, "ring")
        vm.closeTask(s, "ring")
        assertEquals(listOf(1, 0), sent)
    }

    @Test fun calibrationFinishedBeforeFirstPendingFrameDoesNotBlockMobility() {
        val sent = mutableListOf<String>()
        val vm = PodsViewModel { sent += it.getString("key") }
        val controls = json("postureCalibrate" to control(0, 0, 1), "postureDetect" to control(0, 0, 1, 2))
        val idle = json("controls" to controls)
        vm.accept(frame(extra = idle))
        vm.change(vm.state.value, "postureCalibrate", 1)
        val result = json("id" to 1, "key" to "postureCalibrate", "value" to 1,
            "status" to "accepted", "reason" to "postureCalibrated")
        vm.accept(frame(extra = json("controls" to controls, "opOutcomes" to listOf(result))))
        vm.change(vm.state.value, "postureDetect", 2)
        assertEquals(listOf("postureCalibrate", "postureDetect"), sent)
    }

    @Test fun oldPageCannotChangeOrStopNewSession() {
        val sent = mutableListOf<Long>()
        val vm = PodsViewModel { sent += it.getLong("id") }
        vm.accept(frame(extra = json("parts" to listOf(json("wear" to 1), json("wear" to 5)))))
        val s = vm.state.value
        vm.change(s, "ring", 1)
        vm.accept(frame(id = 2, extra = pending("ring", 1)))
        vm.closeTask(s, "ring")
        vm.change(s, "ring", 0)
        assertEquals(listOf(1L), sent)
    }

    @Test fun interruptedSessionRejectsLatePartialEventsAndClearsExpiredEstimate() {
        val s = session()
        assertSame(s, s.update(json("id" to 2, "powerRevision" to 5)))
        val estimate = json("active" to listOf(true, true), "minutes" to listOf(28, 18))
        val active = s.update(json("id" to 1, "endurance" to estimate))
        assertTrue(remaining(active)!!.contains("18"))
        assertNull(remaining(active.update(json("id" to 1, "endurance" to JSONObject.NULL))))
        assertNull(remaining(s))
        assertTrue(active.update(json("connectedAddresses" to listOf("AA"))).ready)
    }

    @Test fun eqOnlyTargetsExistingCurvesOrNewPresets() {
        val s = session(json("bands" to listOf(250, 500), "curves" to listOf(json("id" to 8))))
        assertTrue(s.accepts("curve", -1))
        assertTrue(s.accepts("eq", 8))
        assertTrue(s.accepts("deleteCurve", 8))
        assertFalse(s.accepts("deleteCurve", 9))
        assertFalse(s.accepts("curve", 12))
        assertFalse(session(pending("deleteCurve", 8)).canEdit("curve"))
    }

    @Test fun fullAndReadOnlyEqualizersRejectInvalidWrites() {
        val curves = List(3) { json("id" to (it + 5)) }
        val full = session(json("bands" to listOf(250, 500), "curves" to curves))
        assertFalse(full.accepts("curve", -1))
        assertTrue(full.accepts("curve", 5))
        val readOnly = session(json("curves" to curves))
        assertFalse(readOnly.accepts("curve", 5))
        assertFalse(readOnly.accepts("deleteCurve", 5))
    }

    @Test fun onlyNewScanDataFromCurrentRequestAdvancesHearingTest() {
        val reply = json("scanSeq" to 8L, "scanId" to 600L, "earScan" to "CAFE")
        assertNull(reply.newScan(600, 8))
        assertNull(reply.newScan(601, 7))
        assertEquals("CAFE", reply.newScan(600, 7))
        assertNull(reply.put("earScan", "").newScan(600, 7))
    }

    @Test fun exportExcludesIdentityAndCustomNames() {
        val secret = "private-data-123"
        val s = session(json("model" to secret, "peers" to listOf(json("name" to secret)),
            "curves" to listOf(json("name" to secret)), "discovery" to json("items" to listOf(
                json("cmd" to 32, "alias" to secret)))))
        val report = discoveryExport(s)
        assertFalse(report.contains(secret))
        assertEquals(32, JSONObject(report).getJSONArray("items").getJSONObject(0).getInt("cmd"))
    }

    @Test fun sliderRequiresReleaseAndIgnoresCancelledGestures() {
        val g = SliderCommit()
        g.down()
        assertFalse(g.accept())
        g.cancel()
        assertFalse(g.accept())
        g.down()
        g.up()
        assertTrue(g.accept())
        assertTrue(g.accept()) // accessibility action without touch
    }

    @Test fun malformedAnimationsAndOutOfRangeHearingGainsAreBounded() {
        assertThrows(IllegalArgumentException::class.java) { TurntableFrames(ByteArray(1024)) }
        assertEquals(-55, snapGain(-130))
        assertEquals(-11, snapGain(-12))
        assertEquals(17, snapGain(127))
    }
}
