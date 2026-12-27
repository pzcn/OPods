package dev.pedroz.opods

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ControlLabelsTest {
    @Before fun chinese() { NativeLanguage.resolve("zh", "zh") }
    @After fun reset() { NativeLanguage.resolve("system", "zh") }

    private fun state(key: String, values: List<Int>, current: Int = 99, device: JSONObject = json()): PodsState {
        val control = json("value" to current, "options" to values)
        device.put("controls", json(key to control))
        return PodsState(frame = json("id" to 1L, "phase" to "preview", "device" to device))
    }

    @Test fun onlyNamedChoicesAreOfferedWithoutChangingWhatTheDeviceReported() {
        val choices = mapOf(
            "anc" to listOf(1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13),
            "spatial" to listOf(0, 1, 2),
            "gameSound" to listOf(0, 1, 3),
            "earbudCodec" to (1..8).toList(),
            "headAction" to listOf(0, 1),
            "gesture.1.1.2" to listOf(0, 1, 3, 5, 6, 7, 8, 9, 10, 11, 12, 13, 17, 18, 22, 25, 26, 27, 28, 29),
        )
        for (language in listOf("zh", "en")) {
            NativeLanguage.resolve(language, "zh")
            for ((key, known) in choices) {
                val raw = listOf(99) + known + known.first()
                val s = state(key, raw)
                assertEquals(key, known, s.visibleOptions(key))
                assertEquals(raw, s.options(key))
                assertEquals(99, s.value(key))
                assertFalse(s.optionName(key, 99).contains("99"))
                assertTrue(known.all { s.optionName(key, it).any(Char::isLetter) })
            }
        }
    }

    @Test fun slotZeroUsesTheModelMappingAndCustomCurveNamesArePreserved() {
        for ((type, expected) in mapOf(26 to "至臻原音", 42 to "丹拿原声", 11 to "均衡（默认）")) {
            val s = state("eq", listOf(0, 1, 5), device = json(
                "eqModes" to json("0" to type, "1" to 27, "5" to 999),
                "curves" to listOf(json("id" to 128, "name" to "Mix 42")),
            ))
            assertEquals(expected, s.optionName("eq", 0))
            assertEquals("Mix 42", s.optionName("eq", 128))
            assertEquals(listOf(0, 1), s.visibleOptions("eq"))
            assertNull(s.optionLabel("eq", 5))
            assertNull(s.optionLabel("eq", 99))
        }
    }

    @Test fun unnamedPresetsKeepTheirOwnSlotsAndUnreportedOnesAreHidden() {
        val slots = listOf(2, 0, 3, 1)
        val s = state("eq", slots)
        assertEquals(slots, s.visibleOptions("eq"))
        assertEquals(listOf("预设 C", "预设 A", "预设 D", "预设 B"), slots.map { s.optionName("eq", it) })
        assertNull(s.optionLabel("eq", 42))
    }

    @Test fun gestureLabelsDistinguishVendorCommandsAndPreserveOlderModels() {
        val k = "gesture.1.1.2"
        val s = state(k, listOf(0, 1, 2, 34, 35), 42)
        assertEquals(listOf(0, 1), s.visibleOptions(k))
        assertEquals("耳机当前设置", s.optionName(k, 42))
        assertEquals("唤起 Gemini", s.optionName(k, 35))
        assertEquals("AI 实时翻译", s.optionName(k, 26))
        assertEquals("同声传译", s.optionName(k, 27))
        assertEquals("播放收藏歌曲", s.optionName(k, 9))
        assertEquals("收藏音乐", s.optionName(k, 22))
        assertNull(s.optionLabel(k, 4))
        s.controls.obj(k).put("oldTracks", true)
        assertEquals("上一首", s.optionName(k, 4))
        assertEquals("下一首", s.optionName(k, 5))
        assertTrue("gesture.4.5.2".isGestureKey())
        assertFalse("gesture.1.1.99".isGestureKey())
        assertNull(state("gesture.1.1.99", listOf(18), 18).focusGestureBindingLabel())
    }

    @Test fun preserveUnitsWhileHidingUnrecognizedControlNamesAndCodecIds() {
        val s = state("prompt", listOf(1, 2, 3), device = json("promptVolumePercent" to true))
        assertEquals("30%", s.optionName("prompt", 3))
        assertEquals("-4", s.optionName("boost", -4))
        assertEquals("5 秒", s.optionName("dialogDelay", 5))
        assertNull(knownControlName("futureKey"))
        assertEquals("耳机手势", controlName("gesture.1.1.2"))
        assertEquals("移除设备", controlName("forget.3"))
        assertNull(resultLabel("futureStatus"))
        assertFalse(failureLabel("futureStatus").contains("futureStatus"))
        for (name in listOf("", "Unknown", "UNKNOWN CODEC", "Codec 999", "123", "0xFF")) {
            assertNull(vendorCodecLabel(name))
        }
        assertEquals("aptX Adaptive", vendorCodecLabel(" aptX Adaptive "))
    }
}
