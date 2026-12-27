package dev.pedroz.opods

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.json.JSONObject

class ArtworkStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private fun loadRepoCatalog(): JSONObject {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { it.resolve("catalog/artwork.json") }.first { it.isFile }
        return JSONObject(file.readText())
    }

    @Test fun normalizesProductAndBuildsSafeCacheKeys() {
        assertEquals("067410", ArtworkResolver.normalizeProduct(" 067410 "))
        assertEquals("06E010", ArtworkResolver.normalizeProduct("06e010"))
        assertNull(ArtworkResolver.normalizeProduct("../etc"))
        assertNull(ArtworkResolver.normalizeProduct(""))
        assertEquals("067410_1", ArtworkResolver.cacheKey("067410", 1))
        assertEquals("067410", ArtworkResolver.cacheKey("067410", null))
        assertEquals("067410", ArtworkResolver.cacheKey("067410", -1))
    }

    @Test fun resolvesRelativeAndAbsoluteHttpsUrlsOnly() {
        val manifest = "https://example.com/catalog/artwork.json"
        assertEquals(
            "https://example.com/assets/devices/enco_x3.webp",
            ArtworkResolver.resolveAssetUrl(manifest, "../assets/devices/enco_x3.webp"),
        )
        assertEquals(
            "https://example.com/custom/x3.png",
            ArtworkResolver.resolveAssetUrl(manifest, "https://example.com/custom/x3.png"),
        )
        assertNull(ArtworkResolver.resolveAssetUrl(manifest, "http://insecure.example/x3.png"))
        assertNull(ArtworkResolver.resolveAssetUrl(manifest, "file:///etc/passwd"))
        assertNull(ArtworkResolver.resolveAssetUrl(null, "../assets/devices/enco_x3.webp"))
        assertFalse(ArtworkResolver.isValidHttpsUrl("https://user:password@example.com/a.json"))
    }

    private val catalog = JSONObject("""{"devices":{"067410":{"defaultColor":1,"colors":{
        "0":{"name":"雅黑","image":"https://www.oppo.com/black.png"},
        "1":{"name":"米白","image":"https://www.oppo.com/white.png","fallbackImage":"https://www.oppo.com/small.png"}
    }}}}""")
    private val valid = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0, 0, 0, 0, 0)

    private fun catalogLoader(
        catalog: JSONObject,
        download: (String, Int) -> ArtworkLoader.Reply,
    ) = ArtworkLoader(catalog = catalog, decode = { true }, download = download)

    @Test fun officialImagesWorkWithoutAnyRemoteManifest() {
        val urls = mutableListOf<String>()
        val loader = catalogLoader(catalog) { url, _ ->
            urls.add(url)
            ArtworkLoader.Reply("HTTP 200", valid)
        }
        val black = loader.load("067410", 0, "")
        assertEquals("雅黑", black.info.getString("colorName"))
        assertTrue(black.info.getBoolean("verifiedColor"))
        assertEquals("missing", loader.load("067410", 9, "").info.getString("status"))
        val noColor = loader.load("067410", null, "")
        assertTrue(noColor.info.getBoolean("defaultImage"))
        assertFalse(noColor.info.has("colorName"))
        assertEquals("missing", loader.load("06E010", null, "").info.getString("status"))
        assertEquals(listOf("https://www.oppo.com/black.png", "https://www.oppo.com/white.png"), urls)
    }

    @Test fun catalogCoversFullSeriesWithValidOfficialUrls() {
        val index = loadRepoCatalog()
        val devices = index.getJSONObject("devices")
        assertTrue("Expected >= 75 models, got ${devices.length()}", devices.length() >= 75)
        for (pid in devices.keys()) {
            assertNotNull("Invalid product key: $pid", ArtworkResolver.normalizeProduct(pid))
            val dev = devices.getJSONObject(pid)
            assertTrue(dev.optString("name").isNotBlank())
            val variants = dev.optJSONArray("variants")
            assertNotNull("Missing variants for $pid", variants)
            assertTrue("Empty variants for $pid", variants!!.length() >= 1)
            val seen = mutableSetOf<String>()
            for (i in 0 until variants.length()) {
                val v = variants.getJSONObject(i)
                assertTrue(v.optString("name").isNotBlank())
                val img = v.getString("image")
                assertTrue("Invalid HTTPS image for $pid: $img", ArtworkResolver.isValidHttpsUrl(img))
                assertTrue("Image not on official host for $pid: $img", WebArtwork.isOfficialImage(img))
                assertTrue("Duplicate variant image for $pid: $img", seen.add(img))
                v.optString("fallbackImage").takeIf { it.isNotEmpty() }?.let { fb ->
                    assertTrue("Invalid fallback for $pid: $fb", WebArtwork.isOfficialImage(fb))
                }
            }
        }
    }

    @Test fun clip2UsesVerifiedFinishAndExposesChoicesForUnverifiedColorId() {
        val index = loadRepoCatalog()
        val urls = mutableListOf<String>()
        val loader = catalogLoader(index) { url, _ ->
            urls.add(url)
            if ("clip2-cn" in url) ArtworkLoader.Reply("HTTP 404")
            else ArtworkLoader.Reply("HTTP 200", valid)
        }
        val dark = loader.load("06E010", 1, "")
        assertEquals(2, urls.size)
        assertTrue(urls[0].contains("clip2-cn"))
        assertTrue(urls[1].contains("clip2-open-earbuds-en"))
        assertEquals("深空灰", dark.info.getString("colorName"))
        assertFalse(dark.info.getBoolean("defaultImage"))
        assertTrue(dark.info.getBoolean("verifiedColor"))
        assertEquals(4, dark.info.getJSONArray("choices").length())

        urls.clear()
        val gold = loader.load("06E010", 0, "")
        assertEquals("高光金", gold.info.getString("colorName"))

        urls.clear()
        val unknown = loader.load("06E010", 9, "")
        assertNull(unknown.bytes)
        assertEquals("choose", unknown.info.getString("status"))
        assertEquals(4, unknown.info.getJSONArray("choices").length())
        assertTrue(urls.isEmpty())
    }

    @Test fun unverifiedMultiVariantModelAsksOnceAndRemembersSelection() {
        val index = loadRepoCatalog()
        val urls = mutableListOf<String>()
        val loader = catalogLoader(index) { url, _ ->
            urls.add(url)
            ArtworkLoader.Reply("HTTP 200", valid)
        }
        // OnePlus Buds 4 (065414) has 2 official variants and no verified colorId yet.
        val first = loader.load("065414", 2, "")
        assertNull(first.bytes)
        assertEquals("choose", first.info.getString("status"))
        val choices = first.info.getJSONArray("choices")
        assertEquals(2, choices.length())
        assertTrue(urls.isEmpty())

        // User picks the first official colorway once.
        val chosen = choices.getJSONObject(0)
        val chosenUrl = chosen.getString("image")
        val picked = loader.load("065414", 2, "", previous = first.info, selection = chosenUrl)
        assertArrayEquals(valid, picked.bytes)
        assertEquals("ready", picked.info.getString("status"))
        assertEquals(chosen.getString("name"), picked.info.getString("colorName"))
        assertEquals(chosenUrl, picked.info.getString("selectedImage"))
        assertTrue(picked.info.getBoolean("userSelected"))
        assertEquals(listOf(chosenUrl), urls)

        // Forced refresh preserves the user's chosen finish.
        urls.clear()
        val refreshed = loader.load("065414", 2, "", previous = picked.info)
        assertArrayEquals(valid, refreshed.bytes)
        assertEquals(chosenUrl, refreshed.info.getString("selectedImage"))
        assertEquals(listOf(chosenUrl), urls)
    }

    @Test fun singleVariantModelDownloadsAutomaticallyWithoutChoosing() {
        val index = loadRepoCatalog()
        val urls = mutableListOf<String>()
        val loader = catalogLoader(index) { url, _ ->
            urls.add(url)
            ArtworkLoader.Reply("HTTP 200", valid)
        }
        // OPPO Enco Air3s (067810) only has one official finish.
        val res = loader.load("067810", 0, "")
        assertArrayEquals(valid, res.bytes)
        assertEquals("ready", res.info.getString("status"))
        assertEquals("香槟金", res.info.getString("colorName"))
        assertEquals(1, urls.size)
    }

    @Test fun webArtworkParsesOppoDslAndOnePlusPages() {
        val oppoHtml = """
            <script>window.pageDsl = {"byId":{"c1":{"type":"CmpProductList","attr":{"productItem":[
                {"productName":"OPPO Enco X4","typeList":[
                    {"imageUrl":"/content/dam/oppo_com/common/mkt/v2-2/oppo-enco-x4-cn/listpage/600-600-white.png","typeColor1":"#f2f2f0"},
                    {"imageUrl":"/content/dam/oppo_com/common/mkt/v2-2/oppo-enco-x4-cn/listpage/600-600-pink.png","typeColor1":"#e5bcc3"}
                ]}
            ]}}}}</script>
        """.trimIndent()
        val oppoChoices = WebArtwork.choices("https://www.oppo.com/cn/headphones/", "OPPO Enco X4", oppoHtml)
        assertEquals(2, oppoChoices.length())
        assertEquals("白色", oppoChoices.getJSONObject(0).getString("name"))
        assertEquals("#F2F2F0", oppoChoices.getJSONObject(0).getString("hex"))
        assertEquals("粉色", oppoChoices.getJSONObject(1).getString("name"))

        val opSpecsHtml = """
            <section id="specs-color"><h2>OnePlus Buds 3</h2>
            <div class="color-img"><img src="//oasisstatics.oneplus.cn/content/dam/oasis/page/2024/global/product/euler/spec_blue.png"><p>晴海蓝</p></div>
            </section>
        """.trimIndent()
        val opSpecsChoices = WebArtwork.choices("https://www.oneplus.com/cn/oneplus-buds-3/specs", "OnePlus Buds 3", opSpecsHtml)
        assertEquals(1, opSpecsChoices.length())
        assertEquals("晴海蓝", opSpecsChoices.getJSONObject(0).getString("name"))
        assertEquals(
            "https://oasisstatics.oneplus.cn/content/dam/oasis/page/2024/global/product/euler/spec_blue.png",
            opSpecsChoices.getJSONObject(0).getString("image"),
        )

        val opStoreHtml = """
            <script type="application/json">{"skus":[{"skuCode":"1","skuName":"OnePlus Nord Buds 4 Pro Raven Black"}]}</script>
            <script type="application/json" id="data-page">{"imageLibrary":[{"skuCode":"1","images":["https://image01-in.oneplus.net/media/202603/03/raven.png"]}]}</script>
        """.trimIndent()
        val opStoreChoices = WebArtwork.choices("https://www.oneplus.in/product/oneplus-nord-buds-4-pro", "OnePlus Nord Buds 4 Pro", opStoreHtml)
        assertEquals(1, opStoreChoices.length())
        assertEquals("Raven Black", opStoreChoices.getJSONObject(0).getString("name"))
        assertEquals("https://image01-in.oneplus.net/media/202603/03/raven.png", opStoreChoices.getJSONObject(0).getString("image"))
    }

    @Test fun missingCustomColorDoesNotOverrideOfficialColor() {
        val urls = mutableListOf<String>()
        val loader = catalogLoader(catalog) { url, _ ->
            urls.add(url)
            if (url.endsWith("custom.json")) {
                val custom = JSONObject(catalog.toString())
                custom.getJSONObject("devices").getJSONObject("067410").getJSONObject("colors").remove("0")
                ArtworkLoader.Reply("HTTP 200", custom.toString().toByteArray())
            } else ArtworkLoader.Reply("HTTP 200", valid)
        }
        val customUrl = "https://example.com/custom.json"
        val result = loader.load("067410", 0, customUrl)
        assertEquals(listOf(customUrl, "https://www.oppo.com/black.png"), urls)
        assertEquals("雅黑", result.info.getString("colorName"))
    }

    @Test fun ignoresLegacyFallbacksOnlyUnderSpecificColorKeys() {
        val old = JSONObject().put("path", "gold.img").put("defaultImage", true)
        assertTrue(ArtworkResolver.isFallbackForColor("06E010_1", old))
        assertFalse(ArtworkResolver.isFallbackForColor("06E010", old))
        val legacy = JSONObject().put("path", "06E010_1.img")
        assertTrue(ArtworkResolver.isFallbackForColor("06E010_1", legacy))
        legacy.put("colorName", "高光金")
        assertFalse(ArtworkResolver.isFallbackForColor("06E010_0", legacy))
        val exact = JSONObject().put("path", "dark.img").put("defaultImage", false)
        assertFalse(ArtworkResolver.isFallbackForColor("06E010_1", exact))
    }

    @Test fun customImageFailureAndBadOfficialContentFallThroughToWorkingImage() {
        val urls = mutableListOf<String>()
        val loader = catalogLoader(catalog) { url, _ ->
            urls.add(url)
            when (urls.size) {
                1 -> ArtworkLoader.Reply("HTTP 200", """{"devices":{"067410":{"image":"../x3.png"}}}""".toByteArray())
                2 -> ArtworkLoader.Reply("HTTP 404")
                3 -> ArtworkLoader.Reply("HTTP 200", "<html>error</html>".toByteArray())
                else -> ArtworkLoader.Reply("HTTP 200", valid)
            }
        }
        val result = loader.load("067410", 1, "https://example.com/m/a.json?token=private")
        assertArrayEquals(valid, result.bytes)
        assertFalse(result.retryable)
        assertEquals("https://example.com/x3.png", urls[1])
        assertEquals("https://www.oppo.com/small.png", urls.last())
        assertEquals(4, result.info.getJSONArray("attempts").length())
        assertFalse(result.info.toString().contains("private"))
    }

    @Test fun transientFailuresCanRetryButMissingResourcesDoNotLoop() {
        val network = catalogLoader(catalog) { _, _ -> ArtworkLoader.Reply("HTTP 503", retryable = true) }
        assertTrue(network.load("067410", 0, "").retryable)
        val missing = catalogLoader(catalog) { _, _ -> ArtworkLoader.Reply("HTTP 404") }
        val failure = missing.load("067410", 1, "")
        assertFalse(failure.retryable)
        assertEquals("error", failure.info.getString("status"))
        assertEquals(2, failure.info.getJSONArray("attempts").length())
        assertFalse(missing.load("000000", 1, "").retryable)
    }

    @Test fun validatesImageMagicHeaders() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0, 0, 0, 0, 0)
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val webp = "RIFF\u0000\u0000\u0000\u0000WEBP".toByteArray(Charsets.US_ASCII)
        val html = "<!DOCTYPE html><html></html>".toByteArray(Charsets.US_ASCII)
        assertTrue(ArtworkResolver.looksLikeImage(png))
        assertTrue(ArtworkResolver.looksLikeImage(jpg))
        assertTrue(ArtworkResolver.looksLikeImage(webp))
        assertFalse(ArtworkResolver.looksLikeImage(html))
        assertFalse(ArtworkResolver.looksLikeImage(ByteArray(4)))
    }

    private fun buildZip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun heyMelodyRequestBodyAndHmacSignMatchOfficialContract() {
        assertEquals(24, HeyMelodyArtwork.DEFAULT_KEY.length)
        assertTrue(HeyMelodyArtwork.DEFAULT_KEY.endsWith('$'))
        val x3Body = HeyMelodyArtwork.buildControlBody("067410", 2)
        assertEquals(
            """{"platform":"android","channel":"2","versionCode":"17006004","productId":"067410","color":"2"}""",
            String(x3Body, Charsets.UTF_8),
        )
        assertEquals(
            "801140e7e242164175582099c829685fe081e8aa",
            HeyMelodyArtwork.sign(HeyMelodyArtwork.DEFAULT_KEY, x3Body),
        )
        val x4Body = HeyMelodyArtwork.buildControlBody("06EC10", 1)
        assertEquals(
            "14dfc898fb3eb6c8fcaa67c441bd41201699e638",
            HeyMelodyArtwork.sign(HeyMelodyArtwork.DEFAULT_KEY, x4Body),
        )
    }

    @Test fun heyMelodyParsesControlResponsesAndEnforcesCdnAllowlist() {
        val hash = "a".repeat(64)
        val cdn = "https://iot-earbuds-cn.heytapimage.com/earphone/android_all_067410_2.zip"
        assertTrue(HeyMelodyArtwork.isApprovedCdnUrl(cdn))
        assertTrue(HeyMelodyArtwork.isApprovedCdnUrl("https://iot-heythings-cn.heytapimage.com/x.zip"))
        assertFalse(HeyMelodyArtwork.isApprovedCdnUrl("http://iot-earbuds-cn.heytapimage.com/x.zip"))
        assertFalse(HeyMelodyArtwork.isApprovedCdnUrl("https://iot-earbuds-cn.heytapimage.com:8443/x.zip"))
        assertFalse(HeyMelodyArtwork.isApprovedCdnUrl("https://evilheytapimage.com/x.zip"))
        assertFalse(HeyMelodyArtwork.isApprovedCdnUrl("https://heytapimage.com/x.zip"))
        assertFalse(HeyMelodyArtwork.isApprovedCdnUrl("https://other.heytapimage.com/x.zip"))
        assertFalse(HeyMelodyArtwork.isApprovedCdnUrl("https://cdn.iot-earbuds-cn.heytapimage.com/x.zip"))
        assertFalse(HeyMelodyArtwork.isApprovedCdnUrl("https://user@iot-earbuds-cn.heytapimage.com/x.zip"))

        val single = HeyMelodyArtwork.parseControlResponse(
            "067410",
            """{"code":0,"data":{"productId":"067410","cartoonUrl":"$cdn","sha256":"${hash.uppercase()}"}}""",
        )
        assertEquals(HeyMelodyArtwork.MetaParse.Found(HeyMelodyArtwork.ControlMeta(cdn, hash)), single)

        val array = HeyMelodyArtwork.parseControlResponse(
            "067410",
            """{"code":200,"data":[{"productId":"067410","cartoonUrl":"$cdn","sha256":"$hash"}]}""",
        )
        assertEquals(HeyMelodyArtwork.MetaParse.Found(HeyMelodyArtwork.ControlMeta(cdn, hash)), array)

        assertEquals(HeyMelodyArtwork.MetaParse.Empty, HeyMelodyArtwork.parseControlResponse("067410", """{"code":0,"data":null}"""))
        assertEquals(HeyMelodyArtwork.MetaParse.Empty, HeyMelodyArtwork.parseControlResponse("067410", """{"code":0,"data":{}}"""))
        assertEquals(
            HeyMelodyArtwork.MetaParse.Empty,
            HeyMelodyArtwork.parseControlResponse("067410", """{"code":0,"data":{"productId":"067410","cartoonUrl":"","sha256":""}}"""),
        )

        assertTrue(
            HeyMelodyArtwork.parseControlResponse(
                "067410",
                """{"code":0,"data":{"productId":"06EC10","cartoonUrl":"$cdn","sha256":"$hash"}}""",
            ) is HeyMelodyArtwork.MetaParse.Invalid,
        )
        assertTrue(
            HeyMelodyArtwork.parseControlResponse(
                "067410",
                """{"code":0,"data":{"productId":"067410","cartoonUrl":"https://evil.example/a.zip","sha256":"$hash"}}""",
            ) is HeyMelodyArtwork.MetaParse.Invalid,
        )
        assertTrue(
            HeyMelodyArtwork.parseControlResponse(
                "067410",
                """{"code":500,"data":null}""",
            ) is HeyMelodyArtwork.MetaParse.Invalid,
        )
    }

    @Test fun modelLookupUsesDetailModuleAndChecksProductAndColor() {
        val cdn = "https://iot-heythings-cn.heytapimage.com/sample.zip"
        val hash = "b".repeat(64)
        val data = JSONObject().put("fileName", "android_all_06E010_1_14.zip")
            .put("resourceUrl", cdn).put("sha256", hash)
        fun query(response: JSONObject) = HeyMelodyArtwork.queryModel("06E010", 1, "test") { url, body, _, _ ->
            assertEquals(HeyMelodyArtwork.FETCH_URL, url)
            val request = JSONObject(String(body))
            assertEquals("06E010", request.getString("productId"))
            assertEquals("1", request.getString("color"))
            assertEquals("14", request.getString("moduleId"))
            HeyMelodyArtwork.HttpReply("HTTP 200", response.toString().toByteArray())
        }
        val response = JSONObject().put("code", 0)
        assertEquals(HeyMelodyArtwork.MetaParse.Empty, query(response))
        response.put("data", data)
        assertEquals(HeyMelodyArtwork.MetaParse.Found(HeyMelodyArtwork.ControlMeta(cdn, hash)), query(response))
        data.put("resourceUrl", "https://cdn.heytapimage.com/model.zip")
        assertTrue(query(response) is HeyMelodyArtwork.MetaParse.Invalid)
        data.put("resourceUrl", cdn).put("fileName", "android_all_06E010_0_14.zip")
        assertTrue(query(response) is HeyMelodyArtwork.MetaParse.Invalid)
        data.put("fileName", "android_all_067410_1_14.zip")
        assertTrue(query(response) is HeyMelodyArtwork.MetaParse.Invalid)
    }

    @Test fun modelUsesVerifiedArchiveAndOnlyConfiguredAnimatedWebp() {
        val cdn = "https://iot-heythings-cn.heytapimage.com/model.zip"
        val webp = ByteArray(30)
        "RIFF".toByteArray().copyInto(webp)
        "WEBPVP8X".toByteArray().copyInto(webp, 8)
        webp[20] = 18
        val path = "res/raw/detail_model.webp"
        val config = """{"modelWebp":{"path":"$path"}}""".toByteArray()
        fun load(archive: ByteArray, hash: String = HeyMelodyArtwork.sha256Hex(archive)) =
            HeyMelodyArtwork.downloadModel(HeyMelodyArtwork.ControlMeta(cdn, hash)) { _, _ ->
                HeyMelodyArtwork.HttpReply("HTTP 200", archive)
            }.singleOrNull()?.bytes
        val files = listOf("config.json" to config, path to webp)
        val archive = buildZip(files)
        assertArrayEquals(webp, load(archive))
        assertNull(HeyMelodyArtwork.extractStaticImage(archive))
        assertNull(load(archive, "0".repeat(64)))
        assertNull(load(buildZip(files + ("../bad" to webp))))
        assertNull(load(buildZip(listOf(path to webp))))
        webp[20] = 16
        assertNull(load(buildZip(files)))
    }

    @Test fun heyMelodyExtractsStaticImagesSafelyAndRejectsTraversal() {
        val dayPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4, 5, 6, 7, 8)
        val nightPng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 9, 9, 9, 9, 9, 9, 9, 9)

        val standard = buildZip(
            listOf(
                "config.json" to """{"detailImageRes":{"path":"res/image/img_detail.png"},"boxImageRes":{"path":"res/image/img_box.png"}}""".toByteArray(),
                "res/image/img_detail.png" to dayPng,
                "res/image/img_box.png" to nightPng,
            ),
        )
        val extStandard = HeyMelodyArtwork.extractStaticImage(standard)
        assertNotNull(extStandard)
        assertEquals("detailImageRes", extStandard!!.role)
        assertArrayEquals(dayPng, extStandard.bytes)

        // Omitted extension + nested day/night preference.
        val nested = buildZip(
            listOf(
                "config.json" to """{"detailImageRes":{"night":{"path":"./res/night"},"day":{"path":"./res/day"}}}""".toByteArray(),
                "res/night.png" to nightPng,
                "res/day.png" to dayPng,
            ),
        )
        val extNested = HeyMelodyArtwork.extractStaticImage(nested)
        assertNotNull(extNested)
        assertArrayEquals(dayPng, extNested!!.bytes)

        // Fallback to boxImageRes when detailImageRes is absent.
        val boxOnly = buildZip(
            listOf(
                "config.json" to """{"boxImageRes":{"path":"res/image/img_box.png"}}""".toByteArray(),
                "res/image/img_box.png" to dayPng,
            ),
        )
        val extBox = HeyMelodyArtwork.extractStaticImage(boxOnly)
        assertNotNull(extBox)
        assertEquals("boxImageRes", extBox!!.role)

        // Rejects zip-slip archive entries and traversal in config.json.
        val zipSlip = buildZip(
            listOf(
                "config.json" to """{"detailImageRes":{"path":"res/a.png"}}""".toByteArray(),
                "../evil.png" to dayPng,
                "res/a.png" to dayPng,
            ),
        )
        assertNull(HeyMelodyArtwork.extractStaticImage(zipSlip))

        val badConfigPath = buildZip(
            listOf(
                "config.json" to """{"detailImageRes":{"path":"../a.png"}}""".toByteArray(),
                "a.png" to dayPng,
            ),
        )
        assertNull(HeyMelodyArtwork.extractStaticImage(badConfigPath))
    }

    @Test fun controlPackageSuppliesThreeSeparatePartsAlongsideThePrimaryImage() {
        val left = valid + byteArrayOf(1)
        val right = valid + byteArrayOf(2)
        val box = valid + byteArrayOf(3)
        val zip = buildZip(listOf(
            "config.json" to """{
                "detailImageRes":{"path":"main.png"}, "boxImageRes":{"path":"box.png"},
                "leftImageRes":{"day":{"path":"left"}}, "rightImageRes":{"path":"right.png"}
            }""".toByteArray(),
            "right.png" to right, "box.png" to box, "left.png" to left, "main.png" to valid,
        ))
        val sha = HeyMelodyArtwork.sha256Hex(zip)
        val url = "https://iot-earbuds-cn.heytapimage.com/earphone/android_all_06E010_1.zip"
        val response = """{"code":0,"data":{"productId":"06E010","color":"1","cartoonUrl":"$url","sha256":"$sha"}}"""
        var downloads = 0
        fun fetch(color: Int) = HeyMelodyArtwork.fetchControlImage(
            "06E010", color, decode = { true },
            post = { _, _, _, _ -> HeyMelodyArtwork.HttpReply("200", response.toByteArray()) },
            get = { _, _ -> downloads++; HeyMelodyArtwork.HttpReply("200", zip) },
        )
        assertNull(fetch(0).bytes)
        val loader = ArtworkLoader(JSONObject(), { true }, cloud = { _, color -> fetch(color) })
        val result = loader.load("06E010", 1, "")
        assertEquals(1, downloads)
        assertArrayEquals(valid, result.bytes)
        assertArrayEquals(left, result.parts["left"])
        assertArrayEquals(right, result.parts["right"])
        assertArrayEquals(box, result.parts["case"])

        val root = temp.newFolder("artwork")
        val key = "06E010_1"
        val main = root.resolve("${key}_123.img").apply { writeBytes(valid) }
        ArtworkParts.save(main, result.parts)
        val info = result.info.put("path", main.path)
        fun find(name: String) = ArtworkParts.find(root, info, key, name)
        for ((name, bytes) in result.parts) assertArrayEquals(bytes, find(name)!!.readBytes())
        assertNull(find("../main"))
        assertNull(ArtworkParts.find(root, info, "06E010_12", "left"))
        info.put("defaultImage", true)
        assertNull(find("left"))
        info.put("defaultImage", false)
        val renewed = root.resolve("${key}_456.img").apply { writeBytes(valid) }
        info.put("path", renewed.path)
        assertNull(find("right"))
        assertNull(find("case"))
        info.put("role", "boxImageRes")
        assertEquals(renewed, find("case"))
        ArtworkParts.remove(main)
        assertEquals(setOf(main, renewed), root.listFiles()!!.toSet())
    }

    @Test fun invalidOrAliasedOptionalPartsDoNotAffectThePrimaryImage() {
        val zip = buildZip(listOf(
            "config.json" to """{
                "detailImageRes":{"path":"main.png"}, "boxImageRes":{"path":"main.png"},
                "leftImageRes":{"path":"../main.png"}, "rightImageRes":{"path":"bad.png"}
            }""".toByteArray(),
            "main.png" to valid, "bad.png" to (valid + byteArrayOf(1)),
        ))
        val url = "https://iot-earbuds-cn.heytapimage.com/earphone/android_all_06E010_1.zip"
        val sha = HeyMelodyArtwork.sha256Hex(zip)
        val response = """{"code":0,"data":{"productId":"06E010","cartoonUrl":"$url","sha256":"$sha"}}"""
        val result = HeyMelodyArtwork.fetchControlImage(
            "06E010", 1, decode = { it.contentEquals(valid) },
            post = { _, _, _, _ -> HeyMelodyArtwork.HttpReply("200", response.toByteArray()) },
            get = { _, _ -> HeyMelodyArtwork.HttpReply("200", zip) },
        )
        assertArrayEquals(valid, result.bytes)
        assertTrue(result.parts.isEmpty())
    }

    @Test fun heyMelodyFetchAndLoaderIntegrationPreferCloudWithCleanFallback() {
        val index = loadRepoCatalog()
        val zip = buildZip(
            listOf(
                "config.json" to """{"detailImageRes":{"path":"res/image/img_detail.png"}}""".toByteArray(),
                "res/image/img_detail.png" to valid,
            ),
        )
        val sha = HeyMelodyArtwork.sha256Hex(zip)
        val cdnUrl = "https://iot-earbuds-cn.heytapimage.com/earphone/android_all_065414_2.zip"
        val metaJson = """{"code":0,"data":{"productId":"065414","cartoonUrl":"$cdnUrl","sha256":"$sha"}}""".toByteArray()

        // End-to-end HeyMelody fetch with signature & SHA-256 verification.
        val fetched = HeyMelodyArtwork.fetchControlImage(
            productId = "065414",
            color = 2,
            decode = { true },
            post = { _, body, headers, _ ->
                assertEquals(HeyMelodyArtwork.sign(HeyMelodyArtwork.DEFAULT_KEY, body), headers["sign"])
                HeyMelodyArtwork.HttpReply("HTTP 200", metaJson)
            },
            get = { url, _ ->
                assertEquals(cdnUrl, url)
                HeyMelodyArtwork.HttpReply("HTTP 200", zip)
            },
        )
        assertArrayEquals(valid, fetched.bytes)
        assertEquals(sha, fetched.sha256)
        assertEquals("detailImageRes", fetched.role)
        assertFalse(fetched.retryable)

        // Tampered archive fails SHA-256 verification and stays retryable.
        val badZip = zip.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 1).toByte() }
        val tampered = HeyMelodyArtwork.fetchControlImage(
            productId = "065414",
            color = 2,
            decode = { true },
            post = { _, _, _, _ -> HeyMelodyArtwork.HttpReply("HTTP 200", metaJson) },
            get = { _, _ -> HeyMelodyArtwork.HttpReply("HTTP 200", badZip) },
        )
        assertNull(tampered.bytes)
        assertTrue(tampered.retryable)

        // Loader prefers HeyMelody cloud on unverified catalog model (065414) without prompting choose.
        val webUrls = mutableListOf<String>()
        val cloudLoader = ArtworkLoader(
            catalog = index,
            decode = { true },
            download = { url, _ ->
                webUrls.add(url)
                ArtworkLoader.Reply("HTTP 200", valid)
            },
            cloud = { _, _ -> fetched },
        )
        val direct = cloudLoader.load("065414", 2, "")
        assertArrayEquals(valid, direct.bytes)
        assertEquals("ready", direct.info.getString("status"))
        assertEquals("heymelody", direct.info.getString("source"))
        assertTrue(direct.info.getBoolean("verifiedColor"))
        assertFalse(direct.info.getBoolean("defaultImage"))
        assertTrue(webUrls.isEmpty())

        // Empty HeyMelody response cleanly falls back to catalog choices.
        val fallbackLoader = ArtworkLoader(
            catalog = index,
            decode = { true },
            download = { _, _ -> ArtworkLoader.Reply("HTTP 200", valid) },
            cloud = { _, _ -> HeyMelodyArtwork.FetchResult(empty = true) },
        )
        val fallback = fallbackLoader.load("065414", 2, "")
        assertNull(fallback.bytes)
        assertEquals("choose", fallback.info.getString("status"))

        // Transient HeyMelody failure retries instead of prematurely asking the user to choose.
        val offlineLoader = ArtworkLoader(
            catalog = index,
            decode = { true },
            download = { _, _ -> ArtworkLoader.Reply("HTTP 200", valid) },
            cloud = { _, _ -> HeyMelodyArtwork.FetchResult(retryable = true) },
        )
        val offline = offlineLoader.load("065414", 2, "")
        assertNull(offline.bytes)
        assertEquals("error", offline.info.getString("status"))
        assertTrue(offline.retryable)
    }
}
