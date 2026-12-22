package dev.pedroz.opods

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveOptionsTest {
    @Test fun defaultChipIsTransientEvenWithNoExistingPreferences() {
        val options = LiveOptions.fromJson(JSONObject())
        assertEquals("off", options.pin)
        assertEquals("battery", options.content)
        assertEquals(5, options.duration)
        assertEquals(10, options.step)
        assertEquals(20, options.gap)
        for (key in listOf("low", "screenOnly", "hideInApp", "anc", "drop")) {
            assertTrue(options.enabled(key))
        }
        for (key in listOf("wear", "peers", "codec", "unknown")) {
            assertFalse(options.enabled(key))
        }
    }

    @Test fun allChipChoicesAndSwitchOverridesSurvivePersistence() {
        val options = LiveOptions(
            pin = "worn", content = "icon", duration = 10, step = 1, gap = 0,
            flags = mapOf("wear" to true, "connect" to false, "low" to false),
        )
        val stored = options.toJson().toString()
        assertEquals(options, LiveOptions.fromJson(JSONObject(stored)))
    }

    @Test fun invalidFieldsDoNotDiscardValidChoicesOrEnableUnknownEvents() {
        val options = LiveOptions.fromJson(JSONObject(
            """{"pin":"connected","content":"wrong","duration":"3","step":0,"gap":5,
                "wear":true,"low":0,"codec":"true","unknown":true}""",
        ))
        assertEquals(LiveOptions(pin = "connected", step = 0, flags = mapOf("wear" to true)), options)
        assertFalse(options.toJson().has("unknown"))
    }
}
