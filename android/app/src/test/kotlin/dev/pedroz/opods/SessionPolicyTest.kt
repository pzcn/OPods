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

    @Test fun localFinderRequiresRecentReportsFromTheRequestedEarInThisSession() {
        val reports = WearReports()
        assertFalse(reports.fresh("left", 0))
        reports.record(1, 100)
        assertTrue(reports.fresh("left", 30_099))
        assertFalse(reports.fresh("right", 110))
        reports.record(0, 30_000)
        reports.record(2, 30_001)
        assertFalse(reports.fresh("left", 30_100))
        assertTrue(reports.fresh("right", 30_100))
        reports.record(3, 31_000)
        assertFalse(reports.fresh("left", 30_999))
        assertTrue(reports.fresh("left", 31_000))
        assertFalse(reports.fresh("both", 31_000))
        reports.reset()
        assertFalse(reports.fresh("right", 31_001))
        assertFalse(reports.fresh("left", 31_001))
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

    @Test fun launchCanTryTheSelectedHeadsetWithBackgroundDetectionOff() {
        assertTrue(SessionPolicy.allowAuto("AA", "aa", false, false, onLaunch = true))
        assertTrue(SessionPolicy.allowAuto("AA", "aa", true, false, onLaunch = true))
        assertFalse(SessionPolicy.allowAuto("AA", "aa", false, false))
    }

    @Test fun launchNeverTakesOverOrConnectsAStaleTarget() {
        assertFalse(SessionPolicy.allowAuto("AA", "AA", true, true, onLaunch = true))
        assertFalse(SessionPolicy.allowAuto("AA", "BB", true, false, onLaunch = true))
        assertFalse(SessionPolicy.allowAuto("AA", null, true, false, onLaunch = true))
        assertFalse(SessionPolicy.allowAuto("", "", true, false, onLaunch = true))
    }

    @Test fun presenceNeverOverridesSelectionOrAnExistingSession() {
        assertTrue(SessionPolicy.allowAuto("AA", "aa", true, false))
        assertFalse(SessionPolicy.allowAuto("BB", "AA", true, false))
        assertFalse(SessionPolicy.allowAuto("AA", "AA", false, false))
        assertFalse(SessionPolicy.allowAuto("AA", "AA", true, true))
        assertFalse(SessionPolicy.allowAuto("AA", null, true, false))
    }

    @Test fun onlyActiveHeadsetCanIndicateLocalPlayback() {
        assertFalse(SessionPolicy.playing("AA", "connected", emptySet()))
        assertFalse(SessionPolicy.playing("AA", "connected", setOf("BB")))
        assertFalse(SessionPolicy.playing("AA", "connecting", setOf("AA")))
        assertTrue(SessionPolicy.playing("AA", "connected", setOf("aa")))
    }
}
