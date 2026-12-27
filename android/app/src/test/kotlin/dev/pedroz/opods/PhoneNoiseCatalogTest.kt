package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.URI

class PhoneNoiseCatalogTest {
    private val cdn = "https://iot-earbuds-cn.heytapimage.com/earbuds/"
    private val sha = "af".repeat(32)

    private fun row(id: Int, hash: String = sha) = JSONObject()
        .put("resourceId", id.toString())
        .put("name", "环境音|寂静森林")
        .put("audioUrl", cdn + "test-report-寂静森林 v2.m4a")
        .put("audioSha256", hash)
        .put("audioDownloadSize", 2048)
        .put("audioBinUrl", cdn + "not-a-phone-track.bin")
        .put("audioBinSha256", "00".repeat(32))

    private fun reply(vararg items: JSONObject): HeyMelodyArtwork.HttpReply {
        val json = JSONObject().put("code", 0).put("data", JSONArray(items.toList()))
        return HeyMelodyArtwork.HttpReply("HTTP 200", json.toString().toByteArray())
    }

    @Test fun offlineCatalogIsCompleteLocalizedAndContainsOnlyPhoneMetadata() {
        val zh = PhoneNoiseCatalog.tracks(null, zh = true)
        assertEquals(28, zh.size)
        assertEquals(mapOf("ambient" to 10, "music" to 14, "noise" to 4),
            zh.groupingBy { it.getString("category") }.eachCount())
        assertEquals(28, zh.distinctBy { it.getString("id") }.size)
        assertEquals(28, zh.distinctBy { it.getString("audioSha256") }.size)
        assertEquals(95_656_642, zh.sumOf { it.getInt("audioDownloadSize") })
        assertEquals(5, zh.count { it.getString("audioUrl").endsWith(".m4a") })
        assertEquals(23, zh.count { it.getString("audioUrl").endsWith(".mp3") })
        assertTrue(zh.all { item ->
            val url = item.getString("audioUrl")
            url.startsWith(cdn) && url == URI(url).toASCIIString() &&
                item.getString("audioSha256").matches(Regex("[0-9a-f]{64}")) &&
                !item.getBoolean("custom") && !item.has("audioBinUrl") && '|' !in item.getString("name")
        })
        assertEquals("夏日海边", zh.first().getString("name"))
        assertEquals("purple", zh.single { it.getString("name") == "紫噪音" }.getString("scene"))
        val en = PhoneNoiseCatalog.tracks(null, zh = false)
        assertEquals(zh.map { it.getString("id") }, en.map { it.getString("id") })
        assertTrue(en.all { it.getString("name").first() in 'A'..'Z' })
        assertEquals("Summer Beach", en.first().getString("name"))
    }

    @Test fun refreshingUsesBothFeedsAndDeduplicatesByAudioContent() {
        val requests = mutableListOf<Pair<String, String>>()
        val cache = PhoneNoiseCatalog.refresh(null) { url, bytes, _, _ ->
            assertTrue(url.endsWith("/earphone/meditate"))
            val request = JSONObject(bytes.decodeToString())
            val product = request.getString("productId")
            val color = request.getString("color")
            requests += product to color
            assertEquals("zh-CN", request.getString("language"))
            reply(row(if (product == "06E010") 901 else 902).put("productId", product).put("color", color))
        }
        assertEquals(listOf("06E010" to "1", "067410" to "3"), requests)
        assertFalse(cache.contains("audioBin"))
        val tracks = PhoneNoiseCatalog.tracks(cache, zh = true)
        assertEquals(29, tracks.size)
        val extra = tracks.single { it.getString("audioSha256") == sha }
        assertEquals("寂静森林", extra.getString("name"))
        assertTrue(extra.getString("audioUrl").contains("%20v2.m4a"))
    }

    @Test fun partialFailureKeepsEarlierSourceAndCompleteFailureDoesNotReplaceCache() {
        val first = PhoneNoiseCatalog.refresh(null) { _, body, _, _ ->
            if (JSONObject(body.decodeToString()).getString("productId") == "06E010") reply(row(901))
            else throw IOException("Unavailable")
        }
        val second = PhoneNoiseCatalog.refresh(first) { _, body, _, _ ->
            if (JSONObject(body.decodeToString()).getString("productId") == "06E010") reply()
            else reply(row(902, "12".repeat(32)))
        }
        val ids = PhoneNoiseCatalog.tracks(second, true).map { it.getString("id") }
        assertEquals(30, ids.size)
        assertTrue(ids.containsAll(listOf("901", "902")))
        assertThrows(IOException::class.java) { PhoneNoiseCatalog.refresh(second) { _, _, _, _ -> reply() } }
        assertEquals(28, PhoneNoiseCatalog.tracks("broken", true).size)
        assertEquals(28, PhoneNoiseCatalog.tracks("""[{"id":"22"}]""", true).size)
    }

    @Test fun aNewEntryCannotReplaceTheOtherFeedsResourceWithTheSameId() {
        val cache = JSONObject().put("06E010", JSONArray().put(row(550))).toString()
        val tracks = PhoneNoiseCatalog.tracks(cache, true)
        assertEquals(29, tracks.size)
        assertEquals("夏日海浪", tracks.single { it.getString("id") == "550" }.getString("name"))
        assertEquals("寂静森林", tracks.single { it.getString("id") == "06E010_550" }.getString("name"))
    }

    @Test fun invalidMetadataCannotAddFilesOrOverrideLegacySelections() {
        val bad = listOf(
            row(22), row(900, "bad"), row(901).put("audioDownloadSize", Int.MAX_VALUE),
            row(902).put("productId", "000000"), row(903).put("color", "2"),
            row(904).put("audioUrl", cdn + "sample.bin"), row(905).put("audioUrl", cdn + "../bad.mp3"),
            row(906).put("audioUrl", cdn + "%2e%2e%2fbad.mp3"), row(907).put("audioUrl", ""),
            row(908).put("audioUrl", "https://example.org/sample.mp3"),
            row(909).put("name", "音乐| "), row(910).put("resourceId", "../bad"),
        )
        val cache = JSONObject().put("06E010", JSONArray(bad)).toString()
        assertEquals(28, PhoneNoiseCatalog.tracks(cache, true).size)
        assertThrows(IOException::class.java) {
            PhoneNoiseCatalog.refresh(null) { _, _, _, _ -> reply(*bad.toTypedArray()) }
        }
    }
}
