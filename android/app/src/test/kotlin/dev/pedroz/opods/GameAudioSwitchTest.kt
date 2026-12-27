package dev.pedroz.opods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameAudioSwitchTest {
    private val presets = listOf(0, 1, 3)
    private val link = GameAudioSwitch()

    @Test fun enteringAnotherGamePreservesTheOriginalPreset() {
        assertEquals(3, link.next(1, 3, presets))
        assertNull(link.next(3, 3, presets))
        assertEquals(1, link.next(3, null, presets))
        assertNull(link.next(1, null, presets))
    }

    @Test fun userOverrideWinsUntilExit() {
        assertEquals(3, link.next(0, 3, presets))
        assertNull(link.next(3, 3, presets))
        assertNull(link.next(1, 3, presets))
        assertNull(link.next(1, null, presets))
        assertEquals(3, link.next(1, 3, presets))
    }

    @Test fun invalidOrRejectedChangesAreNotRepeated() {
        assertNull(link.next(0, 5, presets))
        assertNull(link.next(5, 3, presets))
        assertEquals(3, link.next(0, 3, presets))
        repeat(5) { assertNull(link.next(0, 3, presets)) }
        assertNull(link.next(0, null, presets))
    }

    @Test fun changingGamesDoesNotOverwriteTheRestorePoint() {
        assertEquals(1, link.next(0, 1, presets))
        assertEquals(3, link.next(1, 3, presets))
        assertEquals(0, link.next(3, null, presets))
    }
}
