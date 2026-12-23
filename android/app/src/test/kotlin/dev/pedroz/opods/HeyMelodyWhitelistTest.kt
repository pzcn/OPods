package dev.pedroz.opods

import org.junit.Assert.*
import org.junit.Test

class HeyMelodyWhitelistTest {
    private val sampleMeta = """
        {
          "code": 0,
          "data": {
            "downloadUrl": "https://iot-earbuds-cn.heytapimage.com/earbuds/hey-17.6.headset",
            "fileName": "hey-17.6.headset",
            "id": "999348546147443712",
            "size": "240486",
            "version": "2610120001"
          },
          "msg": "成功"
        }
    """.trimIndent()

    private val sampleWhitelist = """
        {
          "compatVersionCode": 117006008,
          "whiteList": [],
          "compatWhiteList": [
            {"id": "067410", "name": "OPPO Enco X3", "function": {"wearDetection": 1}},
            {"id": "06EC10", "name": "OPPO Enco X4", "function": {"spineHealth": 2}}
          ]
        }
    """.trimIndent()

    @Test fun parsesValidMetaAndRejectsUntrustedCdnOrOversized() {
        val ok = HeyMelodyWhitelist.parseMetaResponse(sampleMeta)
        assertTrue(ok is HeyMelodyWhitelist.MetaParse.Found)
        val meta = (ok as HeyMelodyWhitelist.MetaParse.Found).meta
        assertEquals(2610120001L, meta.version)
        assertEquals("hey-17.6.headset", meta.fileName)

        val badHost = sampleMeta.replace("iot-earbuds-cn.heytapimage.com", "evil.example.com")
        assertTrue(HeyMelodyWhitelist.parseMetaResponse(badHost) is HeyMelodyWhitelist.MetaParse.Invalid)

        val tooBig = sampleMeta.replace("240486", (HeyMelodyWhitelist.MAX_WHITELIST + 1).toString())
        assertTrue(HeyMelodyWhitelist.parseMetaResponse(tooBig) is HeyMelodyWhitelist.MetaParse.Invalid)

        val badCode = sampleMeta.replace("\"code\": 0", "\"code\": 500")
        assertTrue(HeyMelodyWhitelist.parseMetaResponse(badCode) is HeyMelodyWhitelist.MetaParse.Invalid)
    }

    @Test fun fetchesUpdatesAndSkipsUnchangedVersionsUnlessForced() {
        var downloads = 0
        val post: (String, ByteArray, Map<String, String>, Int) -> HeyMelodyArtwork.HttpReply = { url, body, headers, _ ->
            assertEquals(HeyMelodyWhitelist.LATEST_URL, url)
            assertEquals("earphone", headers["appid"])
            assertTrue(String(body, Charsets.UTF_8).contains("\"platform\":\"android\""))
            HeyMelodyArtwork.HttpReply("HTTP 200", sampleMeta.toByteArray(Charsets.UTF_8))
        }
        val get: (String, Int) -> HeyMelodyArtwork.HttpReply = { _, _ ->
            downloads++
            HeyMelodyArtwork.HttpReply("HTTP 200", sampleWhitelist.toByteArray(Charsets.UTF_8))
        }

        val first = HeyMelodyWhitelist.fetch(currentVersion = 0L, force = false, post = post, get = get)
        assertTrue(first is HeyMelodyWhitelist.FetchResult.Updated)
        val updated = first as HeyMelodyWhitelist.FetchResult.Updated
        assertEquals(2, updated.summary.modelCount)
        assertEquals(117006008L, updated.summary.compatVersionCode)
        assertEquals(1, downloads)

        val unchanged = HeyMelodyWhitelist.fetch(currentVersion = 2610120001L, force = false, post = post, get = get)
        assertTrue(unchanged is HeyMelodyWhitelist.FetchResult.NotModified)
        assertEquals(1, downloads)

        val forced = HeyMelodyWhitelist.fetch(currentVersion = 2610120001L, force = true, post = post, get = get)
        assertTrue(forced is HeyMelodyWhitelist.FetchResult.Updated)
        assertEquals(2, downloads)
    }

    @Test fun rejectsEmptyWhitelistPayload() {
        assertNull(HeyMelodyWhitelist.parseContentSummary("""{"whiteList":[],"compatWhiteList":[]}"""))
        assertNull(HeyMelodyWhitelist.parseContentSummary("not json"))
    }
}
