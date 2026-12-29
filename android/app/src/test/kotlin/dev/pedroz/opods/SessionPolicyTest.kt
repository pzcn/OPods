package dev.pedroz.opods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPolicyTest {
    private val pairs = setOf("AA", "BB")

    @Test fun queuedDeviceSwitchRejectsOldWritesButCanStillStopSignals() {
        assertTrue(SessionPolicy.allowChange("aa", "AA", "anc", 1))
        assertFalse(SessionPolicy.allowChange("AA", "BB", "anc", 1))
        assertFalse(SessionPolicy.allowChange("AA", null, "game", 0))
        assertFalse(SessionPolicy.allowChange("AA", "BB", "ring", 1))
        assertFalse(SessionPolicy.allowChange("AA", "BB", "ring", null))
        assertTrue(SessionPolicy.allowChange("AA", "BB", "ring", 0))
        assertTrue(SessionPolicy.allowChange("AA", null, "postureDetect", 0))
    }

    @Test fun queuedManualRequestCannotOverrideANewerSelectionRemovalOrPreview() {
        assertTrue(SessionPolicy.currentSelection("aa", "AA", false))
        assertFalse(SessionPolicy.currentSelection("AA", "BB", false))
        assertFalse(SessionPolicy.currentSelection("AA", null, false))
        assertFalse(SessionPolicy.currentSelection("AA", "AA", true))
        assertFalse(SessionPolicy.currentSelection(null, null, false))
    }

    @Test fun firstLaunchProbesOnlyAnUnambiguousSavedPairOnce() {
        val lobby = LobbySelection(automatic = true)
        assertEquals("AA", lobby.target(setOf("AA"), emptySet(), emptySet(), false, false))
        assertNull(lobby.target(setOf("AA"), emptySet(), emptySet(), true, false))
        assertNull(lobby.target(pairs, emptySet(), emptySet(), true, false))
        assertNull(lobby.target(pairs, setOf("other"), setOf("other"), true, false))
    }

    @Test fun waitForBothProfilesUnlessAnActualOutputIsKnown() {
        val lobby = LobbySelection(automatic = true)
        assertNull(lobby.target(pairs, setOf("BB"), emptySet(), false, false))
        assertNull(lobby.target(pairs, pairs, emptySet(), true, false))
        assertNull(lobby.target(pairs, pairs, pairs, true, false))
        assertEquals("BB", lobby.target(pairs, pairs, setOf("BB"), true, false))
        assertNull(lobby.target(pairs, pairs, setOf("BB"), true, false))
        val routed = LobbySelection(automatic = true)
        assertEquals("AA", routed.target(pairs, setOf("AA"), setOf("AA"), false, false))
    }

    @Test fun connectOncePerArrivalWithoutTakingOverAnExistingService() {
        val lobby = LobbySelection(automatic = true)
        assertNull(lobby.target(pairs, setOf("BB"), emptySet(), true, true))
        assertEquals("BB", lobby.target(pairs, setOf("BB"), emptySet(), true, false))
        assertNull(lobby.target(pairs, setOf("BB"), emptySet(), true, false))
        assertNull(lobby.target(pairs, emptySet(), emptySet(), true, false))
        assertEquals("BB", lobby.target(pairs, setOf("BB"), emptySet(), true, false))
    }

    @Test fun manualTapWinsOverLateBluetoothResultsAndRetriesOnlyTheChosenPair() {
        val lobby = LobbySelection(automatic = true)
        lobby.select("aa")
        assertNull(lobby.target(pairs, pairs, setOf("BB"), true, false))
        assertNull(lobby.target(pairs, setOf("BB"), setOf("BB"), true, false))
        assertEquals("AA", lobby.target(pairs, pairs, setOf("BB"), true, false))
        assertNull(lobby.target(pairs, pairs, setOf("BB"), true, false))
    }

    @Test fun explicitSwitcherWaitsForATapEvenWhenOnlyOneHeadsetIsOnline() {
        val lobby = LobbySelection(automatic = false)
        assertNull(lobby.target(setOf("BB"), setOf("BB"), setOf("BB"), true, false))
        lobby.select("AA")
        assertNull(lobby.target(pairs, setOf("BB"), setOf("BB"), true, false))
        assertEquals("AA", lobby.target(pairs, pairs, setOf("BB"), true, false))
    }

    @Test fun waitForBluetoothPermissionAndReleaseRemovedManualChoice() {
        val lobby = LobbySelection(automatic = true)
        assertNull(lobby.target(emptySet(), emptySet(), emptySet(), true, false))
        assertEquals("AA", lobby.target(setOf("AA"), emptySet(), emptySet(), false, false))
        lobby.select("AA")
        assertNull(lobby.target(pairs, pairs, setOf("AA"), true, false))
        assertNull(lobby.target(pairs, emptySet(), emptySet(), false, false))
        assertNull(lobby.target(pairs, pairs, setOf("AA"), true, false))
        lobby.remove("aa")
        assertEquals("BB", lobby.target(setOf("BB"), setOf("BB"), emptySet(), true, false))
    }

    @Test fun queuedFollowRequiresOriginalSelectionAndPermissionToFollow() {
        val request = FollowRequest(7, "BB", "AA", onLaunch = false)
        assertTrue(request.valid("aa", enabled = true, preview = false))
        assertFalse(request.valid("BB", enabled = true, preview = false))
        assertFalse(request.valid(null, enabled = true, preview = false))
        assertFalse(request.valid("AA", enabled = false, preview = false))
        assertFalse(request.valid("AA", enabled = true, preview = true))
        assertTrue(request.copy(onLaunch = true).valid("AA", enabled = false, preview = false))
    }

    private fun routes(connected: Set<String>, outputs: Set<String> = emptySet(), complete: Boolean = true) =
        HeadsetRoutes(pairs, connected, outputs, complete)

    @Test fun arrivalBeforeDepartureRetainsTheNewDeviceAndRejectsTheStaleRoute() {
        val following = FollowSelection()
        val stale = routes(pairs, setOf("AA"))
        assertNull(following.target(stale, "AA", "AA"))
        following.lost("AA")
        val next = stale.afterEvents(setOf("BB"), setOf("AA"), settled = false, canProbe = true)
        assertEquals(setOf("BB"), next.connected)
        assertTrue(next.outputs.isEmpty())
        assertEquals("BB", following.target(next, "AA", "AA"))
        following.attempting("BB")
        assertNull(following.target(next, null, "AA"))
        assertNull(following.target(next, "BB", "BB"))
    }

    @Test fun departureBeforeArrivalOrColdWakeCanSelectADifferentSavedPair() {
        val following = FollowSelection()
        assertNull(following.target(routes(emptySet()), null, "AA"))
        assertEquals("BB", following.target(routes(setOf("BB")), null, "AA"))
        assertNull(following.target(routes(setOf("BB"), complete = false), null, "AA"))
        val waiting = routes(emptySet(), complete = false)
        fun probe(arrivals: Set<String>, settled: Boolean, canProbe: Boolean = true) =
            following.target(waiting.afterEvents(arrivals, setOf(), settled, canProbe), null, "AA")
        assertNull(probe(setOf("BB"), false))
        assertNull(probe(setOf("BB"), true, canProbe = false))
        assertNull(probe(setOf("other"), true))
        assertNull(probe(pairs, true))
        assertEquals("BB", probe(setOf("BB"), true))
    }

    @Test fun departureCanLeaveOneConfirmedPairEvenIfAProfileProxyNeverArrives() {
        val following = FollowSelection()
        val partial = routes(pairs, complete = false)
        fun target(settled: Boolean) = following.target(
            partial.afterEvents(emptySet(), setOf("AA"), settled, canProbe = true), null, "AA")
        assertNull(target(false))
        assertEquals("BB", target(true))
    }

    @Test fun ambiguousOutputKeepsCurrentAndOnlyRealRouteCanTakeOver() {
        val following = FollowSelection()
        assertNull(following.target(routes(pairs), "AA", "AA"))
        assertNull(following.target(routes(pairs, pairs), "AA", "AA"))
        assertNull(following.target(routes(setOf("AA", "other"), setOf("other")), "AA", "AA"))
        assertEquals("BB", following.target(routes(pairs, setOf("BB")), "AA", "AA"))
        assertNull(following.target(routes(pairs, setOf("BB")), "BB", "BB"))
    }

    @Test fun manualChoiceSurvivesUnchangedOutputUntilItDisconnectsOrTheRouteChanges() {
        val following = FollowSelection()
        following.select("aa", "BB")
        assertNull(following.target(routes(pairs, setOf("BB")), "AA", "AA"))
        assertNull(following.target(routes(pairs), "AA", "AA"))
        assertNull(following.target(routes(pairs, setOf("AA")), "AA", "AA"))
        assertEquals("BB", following.target(routes(pairs, setOf("BB")), "AA", "AA"))
        following.select("aa", "BB")
        following.lost("AA")
        assertEquals("BB", following.target(routes(setOf("BB")), "AA", "AA"))
        following.select("AA", null)
        assertEquals("BB", following.target(routes(pairs, setOf("BB")), "AA", "AA"))
    }

    @Test fun unchangedMediaOutputDoesNotCloseOfflineHistoryButCanResumeInBackground() {
        val following = FollowSelection()
        val playing = routes(setOf("BB"), setOf("BB"))
        following.select("AA", "BB")
        assertNull(following.target(playing, null, "AA", viewingOffline = true))
        assertEquals("BB", following.target(playing, null, "AA"))
    }

    @Test fun sameDeviceCanReconnectAfterARealDeparture() {
        val following = FollowSelection()
        following.attempting("BB")
        val fresh = routes(setOf("BB"))
        assertNull(following.target(fresh, null, "BB"))
        following.lost("bb")
        val stale = fresh.afterEvents(emptySet(), setOf("BB"), settled = true, canProbe = true)
        assertNull(following.target(stale, null, "BB"))
        assertEquals("BB", following.target(fresh, null, "BB"))
    }

    @Test fun onlyActiveHeadsetCanIndicateLocalPlayback() {
        assertFalse(SessionPolicy.playing("AA", "connected", emptySet()))
        assertFalse(SessionPolicy.playing("AA", "connected", setOf("BB")))
        assertFalse(SessionPolicy.playing("AA", "connecting", setOf("AA")))
        assertTrue(SessionPolicy.playing("AA", "connected", setOf("aa")))
    }
}
