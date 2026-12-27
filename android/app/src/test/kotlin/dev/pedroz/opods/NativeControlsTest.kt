package dev.pedroz.opods

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class NativeControlsTest {
    private val controls = json()
    private val snapshot = json(
        "ready" to true, "verified" to true, "controlsReady" to true, "controls" to controls,
    )

    private fun control(key: String, value: Int, vararg options: Int) {
        controls.put(key, json("value" to value, "options" to options.toList()))
    }

    private fun rows() = NativeControls.rows(snapshot)
    private fun row(id: String) = rows().single { it.id == id }
    private fun command(shown: NativeControl, index: Int) = NativeControls.command(snapshot, shown, index)

    private fun assertChange(shown: NativeControl, index: Int, key: String, target: Int) {
        val request = requireNotNull(command(shown, index))
        assertEquals("change", request.getString("op"))
        assertEquals(key, request.getString("key"))
        assertEquals(target, request.getInt("value"))
    }

    @Test fun allFiveRowsKeepTheirOrderAndUseTheEarbudsActualKeys() {
        control("hires", 0, 0, 1)
        control("wind", 0, 0, 1)
        control("windPlus", 1, 0, 1)
        control("gaming", 0, 0, 1)
        control("spatial", 0, 2, 0, 1)
        control("anc", 1, 1, 2, 5)
        assertEquals(listOf("anc", "spatial", "game", "wind", "hires"), rows().map { it.id })
        assertEquals(listOf(0, 1, 2), row("spatial").targets)
        assertChange(row("spatial"), 2, "spatial", 2)
        assertChange(row("game"), 1, "gaming", 1)
        assertChange(row("wind"), 0, "windPlus", 0)
        assertChange(row("hires"), 1, "hires", 1)
        assertTrue(rows().takeLast(3).all { it.options.isEmpty() })
    }

    @Test fun ancGroupsStrengthAndTransparencyVariantsWithoutInventingModes() {
        control("anc", 8, 1, 3, 4, 6, 7, 8, 10)
        val anc = row("anc")
        assertEquals(listOf(7, 1, 6, 10), anc.targets)
        assertEquals(listOf(5, 1, 2, 10).map(::noiseName), anc.options)
        assertEquals(0, anc.index)
        assertNull(command(anc, 0))
        assertChange(anc, 2, "anc", 6)
        assertChange(anc, 3, "anc", 10)
        control("anc", 6, 1, 2, 4, 5, 6)
        assertEquals(2, row("anc").index)
        assertChange(row("anc"), 0, "anc", 5)
        control("anc", 1, 1, 3)
        assertEquals(listOf(3, 1), row("anc").targets)
        assertChange(row("anc"), 0, "anc", 3)
    }

    @Test fun systemPanelSkipsUnknownTargetsAndHidesUnknownCurrentValues() {
        control("anc", 12, 1, 9, 12, 14)
        control("spatial", 1, 0, 1, 3)
        val anc = row("anc")
        assertEquals(listOf(1, 12), anc.targets)
        assertEquals(listOf(0, 1), row("spatial").targets)
        control("anc", 14, 1, 9, 12, 14)
        control("spatial", 3, 0, 1, 3)
        control("surround", 0, 0, 1)
        assertTrue(rows().isEmpty())
        assertNull(command(anc, 0))
    }

    @Test fun allAdaptiveLevelsSelectTheSameSystemSegment() {
        for (mode in 11..13) {
            control("anc", mode, 5, 7, 10, 11, 12, 13, 1, 2)
            val anc = row("anc")
            assertEquals(listOf(5, 1, 2, 10), anc.targets)
            assertEquals(3, anc.index)
            assertNull(command(anc, 3))
            assertChange(anc, 2, "anc", 2)
        }
    }

    @Test fun segmentPositionsAreMappedToActualModesAndExpireOnCapabilityChanges() {
        control("spatial", 0, 0, 2)
        val shown = row("spatial")
        assertEquals(2, shown.options.size)
        assertChange(shown, 1, "spatial", 2)
        for (bad in listOf(-1, 0, 2, Int.MAX_VALUE)) assertNull(command(shown, bad))
        control("spatial", 0, 0, 1, 2)
        assertNull(command(shown, 1))
        assertChange(row("spatial"), 1, "spatial", 1)
        controls.remove("spatial")
        control("surround", 0, 0, 1)
        assertTrue(row("spatial").options.isEmpty())
        assertNull(command(shown, 1))
        assertChange(row("spatial"), 1, "surround", 1)
    }

    @Test fun unverifiedSnapshotsAndUnusableControlsDoNotCreateSwitches() {
        control("wind", 1, 0, 1)
        val shown = row("wind")
        for (flag in listOf("ready", "verified", "controlsReady")) {
            snapshot.put(flag, false)
            assertTrue(rows().isEmpty())
            assertNull(command(shown, 0))
            snapshot.put(flag, true)
        }
        control("anc", 7, 3, 4, 7)
        control("spatial", 3, 0, 1, 2, 3)
        control("wind", 1, 1)
        control("game", 0)
        controls.put("hires", json("options" to listOf(0, 1)))
        assertTrue(rows().isEmpty())
        assertNull(command(shown, 0))
    }

    @Test fun pendingWritesBlockTheAffectedRowAndExclusiveTasksBlockAllRows() {
        control("gaming", 0, 0, 1)
        control("wind", 0, 0, 1)
        val shown = row("game")
        snapshot.put("pendingOps", JSONArray().put(json("key" to "gaming", "value" to 1)))
        assertFalse(row("game").enabled)
        assertNull(command(shown, 1))
        assertChange(row("wind"), 1, "wind", 1)
        snapshot.remove("pendingOps")
        snapshot.put("busy", "game")
        assertFalse(row("game").enabled)
        snapshot.remove("busy")
        for ((key, value) in listOf(
            "toneInstall" to json("status" to "writing"), "activeTask" to "postureDetect", "findPhone" to true,
        )) {
            snapshot.put(key, value)
            assertTrue(rows().none { it.enabled })
            assertNull(command(shown, 1))
            snapshot.remove(key)
        }
        assertChange(shown, 1, "gaming", 1)
    }

    @Test fun conflictingModesNeverImplicitlyTurnOffAnotherFeature() {
        control("spatial", 0, 0, 1, 2)
        control("hires", 0, 0, 1)
        val shown = row("spatial")
        snapshot.put("pendingOps", JSONArray().put(json("key" to "hires", "value" to 1)))
        assertFalse(row("spatial").enabled)
        assertNull(command(shown, 2))
        snapshot.remove("pendingOps")
        control("hires", 1, 0, 1)
        assertFalse(row("spatial").enabled)
        assertChange(row("hires"), 0, "hires", 0)
        control("spatial", 2, 0, 1, 2)
        assertNull(command(row("spatial"), 1))
        assertChange(row("spatial"), 0, "spatial", 0)
        control("hires", 0, 0, 1)
        assertFalse(row("hires").enabled)
    }

    @Test fun hiResUsesTheSameCodecGateAsTheEngineAndCanAlwaysBeTurnedOff() {
        control("hires", 0, 0, 1)
        val shown = row("hires")
        assertChange(shown, 1, "hires", 1)
        control("codecs", 511)
        assertNull(command(shown, 1))
        for (codec in listOf(1, 2, 4, 5, 6)) {
            control("codec", codec)
            assertFalse(row("hires").enabled)
            assertNotNull(row("hires").summary)
            assertNull(command(row("hires"), 1))
        }
        control("hires", 1, 0, 1)
        assertChange(row("hires"), 0, "hires", 0)
        control("hires", 0, 0, 1)
        for (codec in listOf(3, 7, 8)) {
            control("codec", codec)
            assertNull(row("hires").summary)
            assertChange(row("hires"), 1, "hires", 1)
        }
    }
}
