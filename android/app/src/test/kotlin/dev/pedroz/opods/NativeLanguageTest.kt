package dev.pedroz.opods

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class NativeLanguageTest {
    @After fun reset() {
        NativeLanguage.resolve("system", "zh")
    }

    @Test fun followsSystemUntilOverriddenAndFallsBackToEnglish() {
        assertTrue(NativeLanguage.resolve("system", "en"))
        assertFalse(NativeLanguage.resolve("system", "es"))
        assertTrue(NativeLanguage.english)
        assertTrue(NativeLanguage.resolve("zh", "en"))
        assertEquals("通透", CardLogic.noise(2))
        assertTrue(NativeLanguage.resolve("en", "zh"))
        assertEquals("Transparency", CardLogic.noise(2))
        assertTrue(NativeLanguage.resolve("system", "zh"))
        assertEquals("通透", CardLogic.noise(2))
    }

    @Test fun adaptiveRangeLabelsHaveContextOutsideTheCard() {
        NativeLanguage.resolve("zh", "en")
        assertEquals(listOf("更少噪音", "标准", "更多噪音"), (11..13).map(::noiseName))
        assertEquals("自适应 · 标准", noiseOptionName(12))
        NativeLanguage.resolve("en", "zh")
        assertEquals(listOf("Less noise", "Standard", "More noise"), (11..13).map(::noiseName))
        assertEquals("Adaptive · Standard", noiseOptionName(12))
    }

    @Test fun translatesCatalogNamesWithoutModifyingAliases() {
        val name = "OPPO Enco Free4（丹拿版）"
        assertEquals(name, NativeLanguage.model(name))
        NativeLanguage.resolve("en", "zh")
        assertEquals("OPPO Enco Free4 (Dynaudio Edition)", NativeLanguage.model(name))
        assertEquals("我的耳机（星光版）", NativeLanguage.model("我的耳机（星光版）"))
    }

    @Test fun languageChangesLabelsButDoesNotChangeActionTokens() {
        val data = JSONObject("""{"ready":true,"verified":true,
            "parts":[{"percent":12,"wear":7},{"percent":25,"charging":true}],
            "controls":{"game":{"value":0,"options":[0,1]},"anc":{"value":7,"options":[1,7]}}}""")
        val actions = QuickActions.available(data)
        assertEquals("降噪关", actions.getValue("anc").label)
        NativeLanguage.resolve("en", "zh")
        val translated = QuickActions.available(data)
        assertEquals("ANC off", translated.getValue("anc").label)
        assertEquals("Low latency on", translated.getValue("game").label)
        assertEquals(actions.mapValues { it.value.token }, translated.mapValues { it.value.token })
        val readings = LiveReadings.read(data)
        val card = CardLogic.content("X3", readings, NotifConfig(showWear = true), lastCase = 71)
        assertEquals("Left battery low", card.title)
        assertEquals("Left 12% · Worn\nRight 25% · Charging\nCase 71% (last seen)", card.body)
        assertEquals("L 12%", readings.power.lowChip(15)?.text)
        assertEquals("Smart", readings.noise())
    }

    @Test fun activeDropAlertKeepsTheSameDeadlineInAnotherLanguage() {
        val display = SmartLive()
        val data = JSONObject()
        fun tick(time: Long) = display.update(time, "connected", data, LiveOptions(), 15, true)
        tick(0)
        tick(800)
        data.put("dropSeq", 1)
        assertEquals("疑似掉落", tick(1000)?.text)
        val deadline = display.nextUpdateAt
        NativeLanguage.resolve("en", "zh")
        assertEquals("Dropped", tick(1100)?.text)
        assertEquals(deadline, display.nextUpdateAt)
        assertNull(tick(6000))
    }

    @Test fun cachedArtworkTranslatesOnlyKnownLabelsAndDiagnostics() {
        val entry = JSONObject("""{"colorName":"曜石黑","choices":[{"name":"配色 2"},{"name":"My custom color"}],
            "localError":"读取图片地址表 失败 · IOException",
            "attempts":[{"kind":"云端图源","result":"HTTP 200 · 业务码 24","url":"https://example.com/白色"}]}""")
        ArtworkText.translate(entry)
        assertEquals("Obsidian Black", entry.getString("colorName"))
        assertEquals("Color 2", entry.getJSONArray("choices").getJSONObject(0).getString("name"))
        assertEquals("My custom color", entry.getJSONArray("choices").getJSONObject(1).getString("name"))
        assertEquals("Failed to read the artwork index · IOException", entry.getString("localError"))
        val attempt = entry.getJSONArray("attempts").getJSONObject(0)
        assertEquals("Cloud artwork", attempt.getString("kind"))
        assertEquals("HTTP 200 · Service code 24", attempt.getString("result"))
        assertEquals("https://example.com/白色", attempt.getString("url"))
    }
}
