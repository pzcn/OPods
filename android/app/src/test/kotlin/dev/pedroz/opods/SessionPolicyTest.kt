package dev.pedroz.opods

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPolicyTest {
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
