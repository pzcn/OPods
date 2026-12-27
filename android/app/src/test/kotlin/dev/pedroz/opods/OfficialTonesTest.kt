package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class OfficialTonesTest {
    @get:Rule val temp = TemporaryFolder()

    private val gateway = "https://iot-earbuds-cn.allawntech.com/heythings/v1/earphone/personalize/material/123"
    private val cdn = "https://iot-earbuds-cn.heytapimage.com/earbuds"
    private val bytes = byteArrayOf(7, 6, 5, 4)
    private val sample = byteArrayOf(1, 2, 3)

    private fun row(id: Int = 12) = JSONObject()
        .put("id", "123").put("themeId", id.toString()).put("title", "喵言喵语")
        .put("toneUrl", "$gateway/tone/猫.bin")
        .put("toneSHA256", HeyMelodyArtwork.sha256Hex(bytes)).put("toneSize", bytes.size)
        .put("previewToneUrl", "$gateway/previewTone/猫.mp3")
        .put("previewToneSHA256", HeyMelodyArtwork.sha256Hex(sample)).put("previewToneSize", sample.size)

    private fun reply(vararg rows: JSONObject): HeyMelodyArtwork.HttpReply {
        val json = JSONObject().put("code", 0).put("data", JSONArray(rows.toList()))
        return HeyMelodyArtwork.HttpReply("HTTP 200", json.toString().toByteArray())
    }

    private fun catalog(vararg rows: JSONObject) =
        OfficialTones.catalog("067410", 3, "zh-CN") { _, _, _, _ -> reply(*rows) }

    @Test fun queryRequiresAnExactSkuAndNeverFallsBackOnEmptyResults() {
        var calls = 0
        fun query(pid: String, color: Int, language: String) =
            OfficialTones.catalog(pid, color, language) { url, body, headers, _ ->
                calls++
                assertEquals("https://iot-earbuds-cn.heytapmobi.com/v1/earphone/personalize/list_theme", url)
                val request = JSONObject(body.decodeToString())
                assertEquals("06E010", request.getString("productId"))
                assertEquals("0", request.get("color"))
                assertEquals("en-US", request.getString("language"))
                assertEquals(HeyMelodyArtwork.sign(HeyMelodyArtwork.DEFAULT_KEY, body), headers["sign"])
                reply()
            }
        assertThrows(IllegalArgumentException::class.java) { query("", 0, "en-US") }
        assertThrows(IllegalArgumentException::class.java) { query("06E010", -1, "en-US") }
        assertThrows(IllegalArgumentException::class.java) { query("06E010", 256, "en-US") }
        assertThrows(IllegalArgumentException::class.java) { query("06E010", 1, "") }
        assertTrue(query("06E010", 0, "en-US").isEmpty())
        assertEquals(1, calls)
    }

    @Test fun catalogIgnoresAmbiguousEntriesConflictingSkusDefaultAndPreviewOnlyRows() {
        val list = catalog(
            row(1), row(12), row(12).put("title", "Other"),
            row(2).put("productId", "06E010"), row(3).put("color", 2),
            row(4).put("toneUrl", ""), row(5).put("toneSize", 0), row(6).put("toneSize", Int.MAX_VALUE),
            row(7).put("toneSHA256", "xx"), row(8).put("title", "a\nb"),
            row(9).put("previewToneUrl", "http://example.org/a.mp3"),
            row(10).put("color", "3").put("productId", "067410"),
        )
        assertEquals(listOf(9, 10), list.map { it.id })
        assertFalse(list.first().hasPreview)
        val tone = list.last()
        assertTrue(tone.hasPreview)
        assertEquals("067410", tone.productId)
        assertEquals(3, tone.color)
        assertEquals("zh-CN", tone.language)
        assertEquals("$gateway/tone/%E7%8C%AB.bin", tone.binary.url)
    }

    @Test fun urlsStayWithinTheirOfficialMaterialAndFileType() {
        val invalid = listOf(
            "$gateway/previewTone/a.bin", "$gateway/tone/../tone/a.bin",
            "$gateway/tone/%2e%2e%2fa.bin", "$gateway/tone/a.mp3",
            "$cdn/a.bin#frag", "$cdn/a.bin?url=other", "https://other.invalid/a.bin",
            cdn.replace("https:", "http:") + "/a.bin",
            cdn.replace("https://", "https://id@") + "/a.bin",
            cdn.replace(".com/", ".com:9999/") + "/a.bin",
        )
        val source = "$gateway/tone/a.bin"
        for (url in invalid) {
            assertTrue(url, catalog(row().put("toneUrl", url)).isEmpty())
            assertNull(url, OfficialTones.redirectTarget(source, url))
        }
        assertTrue(catalog(row().put("id", "456")).isEmpty())
        assertNull(OfficialTones.redirectTarget("$cdn/a.bin", "$cdn/b.bin"))
        assertNull(OfficialTones.redirectTarget(source, source))
        assertEquals("$cdn/a.bin", OfficialTones.redirectTarget(source, "$cdn/a.bin"))
        assertEquals("$cdn/%E7%8C%AB.mp3", OfficialTones.redirectTarget("$gateway/previewTone/a.mp3", "$cdn/猫.mp3"))
    }

    @Test fun previewAndBinaryAreVerifiedSeparatelyAndDamagedCacheIsRepaired() {
        val tone = catalog(row()).single()
        val cache = temp.root
        val preview = OfficialTones.preview(cache, tone) { sample }
        assertArrayEquals(sample, preview.readBytes())
        assertEquals(preview, OfficialTones.preview(cache, tone) { error("cache miss") })
        preview.writeBytes(sample.reversedArray())
        assertThrows(IOException::class.java) { OfficialTones.preview(cache, tone) { bytes } }
        assertArrayEquals(sample, OfficialTones.preview(cache, tone) { sample }.readBytes())

        val post = { _: String, _: ByteArray, _: Map<String, String>, _: Int -> reply(row()) }
        assertThrows(IOException::class.java) { OfficialTones.download(cache, tone, post) { sample } }
        assertThrows(IOException::class.java) { OfficialTones.download(cache, tone, post) { bytes.reversedArray() } }
        assertArrayEquals(bytes, OfficialTones.download(cache, tone, post) { bytes })
        assertArrayEquals(bytes, OfficialTones.download(cache, tone, post) { error("cache miss") })
    }

    @Test fun staleSelectionCannotUploadEvenWhenTheOriginalFileIsCached() {
        val tone = catalog(row()).single()
        OfficialTones.download(temp.root, tone, { _, _, _, _ -> reply(row()) }) { bytes }
        val wrongSku = JSONObject().put("code", 0).put("productId", "06E010").put("data", JSONArray().put(row()))
        val replies = listOf(
            reply(), reply(row(13)), reply(row().put("productId", "06E010")), reply(row().put("color", 2)),
            reply(row().put("toneUrl", "$gateway/tone/new.bin")),
            reply(row().put("toneSHA256", HeyMelodyArtwork.sha256Hex(bytes.reversedArray()))),
            HeyMelodyArtwork.HttpReply("HTTP 200", wrongSku.toString().toByteArray()),
            HeyMelodyArtwork.HttpReply("HTTP 503"),
        )
        for (response in replies) {
            assertThrows(IOException::class.java) {
                OfficialTones.download(temp.root, tone, { _, _, _, _ -> response }) { error("Unexpected fetch") }
            }
        }
    }
}
