package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI

/**
 * Phone playback has two complementary public feeds, shared by all earbuds.
 * Only the phone file metadata is retained. Never use this catalog for device transfers.
 */
internal object PhoneNoiseCatalog {
    private const val ENDPOINT = "https://iot-earbuds-cn.heytapmobi.com/v1/earphone/meditate"
    private const val CDN = "https://iot-earbuds-cn.heytapimage.com/earbuds/"
    private const val MAX_BYTES = 256 * 1024
    private const val MAX_TRACKS = 256
    private val idPattern = Regex("[1-9][0-9]{0,11}")
    private val shaPattern = Regex("[0-9a-f]{64}")
    private val audioPath = Regex("""/earbuds/[\p{L}\p{N} _.-]{1,240}\.(mp3|m4a)""")

    private data class Track(
        val id: String, val name: String, val english: String, val scene: String,
        val bytes: Int, val sha: String, val url: String,
    ) {
        val category = when (name.substringBefore('|', "")) {
            "音乐" -> "music"
            "颜色噪音" -> "noise"
            else -> "ambient"
        }

        fun view(zh: Boolean): JSONObject = JSONObject()
            .put("id", id)
            .put("name", if (zh) name.substringAfter('|').trim() else english)
            .put("category", category)
            .put("scene", scene)
            .put("audioUrl", url)
            .put("audioDownloadSize", bytes)
            .put("audioSha256", sha)
            .put("custom", false)

        // Keep the original category prefix for a later change of display language.
        fun cache(): JSONObject = JSONObject()
            .put("resourceId", id)
            .put("name", name)
            .put("audioUrl", url)
            .put("audioDownloadSize", bytes)
            .put("audioSha256", sha)
    }

    private data class Feed(val product: String, val color: String, val bundled: List<Track>) {
        val byId = bundled.associateBy { it.id }
        fun matches(item: JSONObject) =
            (!item.has("productId") || item.optString("productId").equals(product, true)) &&
                (!item.has("color") || item.optString("color") == color)
    }

    // Some official .m4a paths contain unescaped spaces and Chinese characters.
    private fun audioUrl(raw: String): String? {
        if (raw.length > 1024 || !raw.startsWith(CDN)) return null
        val uri = runCatching { URI(raw.replace(" ", "%20")) }.getOrNull() ?: return null
        if (uri.rawQuery != null || uri.rawFragment != null || !audioPath.matches(uri.path)) return null
        return uri.toASCIIString()
    }

    private fun parse(feed: Feed, rows: JSONArray?): List<Track> {
        if (rows == null || rows.length() !in 1..MAX_TRACKS) return emptyList()
        val result = mutableListOf<Track>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (!feed.matches(row)) continue
            val id = row.optString("resourceId")
            if (!idPattern.matches(id) || id in legacyIds) continue
            val name = (row.opt("name") as? String)?.trim() ?: continue
            val title = name.substringAfter('|').trim()
            if (name.length > 96 || title.isEmpty() || '|' in title || name.any { it.isISOControl() }) continue
            val url = audioUrl(row.optString("audioUrl")) ?: continue
            val size = row.optString("audioDownloadSize").toIntOrNull() ?: continue
            val sha = row.optString("audioSha256").lowercase()
            if (size !in 1025..30 * 1024 * 1024 || !shaPattern.matches(sha)) continue
            val known = feed.byId[id]?.takeIf { it.name.substringAfter('|') == title }
            val scene = known?.scene ?: if (name.startsWith("音乐|")) "music" else "ambient"
            result.add(Track(id, name, known?.english ?: title, scene, size, sha, url))
        }
        return result.distinctBy { it.id }
    }

    private fun cache(raw: String?): JSONObject {
        if (raw.isNullOrBlank() || raw.length > 2 * MAX_BYTES) return JSONObject()
        return runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
    }

    fun tracks(raw: String?, zh: Boolean): List<JSONObject> {
        val cache = cache(raw)
        val tracks = feeds.flatMap { it.bundled }.associateByTo(linkedMapOf()) { it.id }
        for (feed in feeds) {
            for (track in parse(feed, cache.optJSONArray(feed.product))) {
                // Resource numbers need only be unique within one feed. Preserve existing
                // selections if another model uses the same number for a different file.
                val id = if (track.id in tracks && track.id !in feed.byId) "${feed.product}_${track.id}" else track.id
                tracks[id] = track.copy(id = id)
            }
        }
        return tracks.values.distinctBy { it.sha }.sortedBy {
            when (it.category) {
                "ambient" -> 0
                "music" -> 1
                else -> 2
            }
        }.map { it.view(zh) }
    }

    /** Blocking metadata requests. Keep each feed's last valid catalog independently. */
    fun refresh(
        raw: String?,
        post: (String, ByteArray, Map<String, String>, Int) -> HeyMelodyArtwork.HttpReply = HeyMelodyArtwork::postJson,
    ): String {
        val previous = cache(raw)
        val next = JSONObject()
        var refreshed = false
        for (feed in feeds) {
            // The Chinese feed supplies the category prefixes even for English displays.
            val body = JSONObject()
                .put("platform", "android")
                .put("channel", HeyMelodyArtwork.CHANNEL)
                .put("versionCode", HeyMelodyArtwork.VERSION_CODE)
                .put("productId", feed.product)
                .put("color", feed.color)
                .put("language", "zh-CN")
                .toString().toByteArray()
            val headers = HeyMelodyArtwork.requestHeaders(HeyMelodyArtwork.DEFAULT_KEY, body)
            val fresh = try {
                val reply = post(ENDPOINT, body, headers, MAX_BYTES)
                val root = JSONObject(reply.bytes?.decodeToString() ?: throw IOException(reply.status))
                if (root.optString("code") == "0" && feed.matches(root)) parse(feed, root.optJSONArray("data"))
                else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            if (fresh.isNotEmpty()) refreshed = true
            val tracks = fresh.ifEmpty { parse(feed, previous.optJSONArray(feed.product)) }
            next.put(feed.product, JSONArray(tracks.map { it.cache() }))
        }
        if (!refreshed) throw IOException("No valid phone audio catalog")
        return next.toString()
    }

    private val legacyIds = setOf("22", "23", "24", "25")

    private fun seed(id: String, name: String, english: String, scene: String, bytes: Int, sha: String, file: String) =
        Track(id, name, english, scene, bytes, sha, checkNotNull(audioUrl(CDN + "test-report-" + file)))

    // Metadata only, so first launch and offline browsing need no network connection.
    private val feeds = listOf(
        Feed("06E010", "1", listOf(
            seed("640", "环境音|夏日海边", "Summer Beach", "seashore", 2893887,
                "2ad77289ef628bc41a58ff2967397ce41ba69a078245b07f1eb0d1d543ebde9c", "20260302162912612-640.mp3"),
            seed("630", "环境音|清晨阳光", "Morning Sun", "sunrise", 3217614,
                "0e252375e4cd4e3e2763f1ba991b77b194ebe8f40561ce326551e188d289a42f", "20260302162624088-630.mp3"),
            seed("620", "环境音|夜间露营", "Nighttime Camping", "camping", 3368504,
                "61430c4aab853e5f5fb3f96c4d912015e0e7fe8255eb44dfd82238c15fd86a62", "20260302162209830-620.mp3"),
            seed("610", "环境音|迷幻宇宙", "Cosmic Dream", "space", 2295257,
                "25aa7ca547a09ed45deba5327b36da00eb6f3fe6b4037d9071980a5e8964979a", "20260302161852694-610.mp3"),
            seed("600", "环境音|禅意寺院", "Zen Temple", "meditation", 2700188,
                "2bf7d3fe7606d7fb0ac90a710e02c0f2e67f3fe4bcb28abd931f62a279d4586d", "20260302160758652-600.mp3"),
            seed("590", "音乐|春", "Spring", "music", 4254300,
                "d4b361795517b75f333d17915df0abfd24ae2bf396f005973e0023e181fbc914", "20260302160609254-590.mp3"),
            seed("580", "音乐|冬", "Winter", "music", 1896125,
                "5e3f5b720fae975a646d6adbdbf2334603b8eae4ae5fe506100cb46bc3ccd866", "20260302160232243-580.mp3"),
            seed("570", "音乐|朝霞", "Dawn", "music", 1071609,
                "ab83e1dcee738ddeebe01e7bb33eeee8b8ada777ffd9190f8cbe7fb11c3c6a3b", "20260302160036116-570.mp3"),
            seed("560", "音乐|月光", "Moonlight", "music", 719001,
                "5bd2133365cb897550d21f8ab9af32c6e109f80fbff6a34c1750a8c1359c21cb", "20260302155803623-560.mp3"),
            seed("548", "音乐|虚无缥缈", "Ethereal", "music", 4423768,
                "665e96479463a054cadfbbc9f67032b63a420bb36a4f7b6ce3da94d30054003d", "20260925165903695-548.mp3"),
            seed("546", "音乐|徘徊", "Wandering", "music", 2063128,
                "39096ea7d41ee93e4666414fa65c1b08459843c2c84d9df23e9636bffb544961", "20260925165522220-546.mp3"),
            seed("544", "音乐|烟雾", "Mist", "music", 6255448,
                "c1f50e1f2d04a216a8626c5ca1ac7ee04514b15139f5a1897b4b2019a116c5a5", "20260925165105987-544.mp3"),
            seed("542", "音乐|奇异空间", "Strange Space", "music", 1649368,
                "f46250045983b21ee8fad674302132a059cc917d39745ef78da49e60740d2b39", "20260925164704962-542.mp3"),
            seed("538", "音乐|踌躇", "Hesitation", "music", 2458648,
                "3adaf30da2b3998e1f3a54bbe09cbb241cc48561186f27d240e3d3ae4c452bac", "20260925164310024-538.mp3"),
            seed("536", "音乐|太阳黑子", "Sunspots", "music", 3585688,
                "ae74d9df221998fe6fd03bcfd5e7b993f5e723d9d7fb0d12d6a2fe851b8f8c03", "20260925163835348-536.mp3"),
            seed("534", "音乐|静寂", "Stillness", "music", 1706008,
                "7253add82b301165206501e87c0fa326134fd97dceae40b9ecf9dbce34364871", "20260925161246881-534.mp3"),
            seed("532", "音乐|咖啡馆", "Café", "music", 1737688,
                "a762a1155ad030b3ee0a210ab084375f2b78901da7d2ee45b5fcd6ad73e5d3d8", "20260925153354062-532.mp3"),
            seed("528", "音乐|冥想", "Meditation", "meditation", 2486488,
                "235bea1e461297d3ae49bf9980f5777ee789d07d8d0e92199d8563ef3d7b81e9", "20260925152436555-528.mp3"),
            seed("526", "音乐|浩瀚深渊", "Vast Abyss", "music", 3237208,
                "3597bce815a6c6ebe207fd5bf21bb25eec11ab86b65eaf3cfe7da57ace6e8181", "20260925151504609-526.mp3"),
            seed("490", "颜色噪音|白噪音", "White Noise", "white", 7234744,
                "30b58d1f90916872f13195ee72209f3546ff47550aa621dfeac9d6c84c0d595d", "20260819154800064-white.mp3"),
            seed("480", "颜色噪音|粉红噪音", "Pink Noise", "pink", 7192423,
                "6b7a6f091145f42082b0d5867878a0323dafa345d69bef53920e5c6ef425fc37", "20260819162412227-pink.mp3"),
            seed("470", "颜色噪音|灰噪音", "Gray Noise", "gray", 7157219,
                "0ec2d647bb522e287c3b7796db000c55b91c8a60ee57a15461e52cec7a215fb0", "20260819160722539-gray.mp3"),
            seed("460", "颜色噪音|紫噪音", "Violet Noise", "purple", 7200806,
                "eb1fe1dcd19b474fa1af63d1481d73bdbad4f310d8a39075f1e24d00bdced71a", "20260819141507636-purple.mp3"),
        )),
        Feed("067410", "3", listOf(
            seed("550", "夏日海浪", "Summer Waves", "seashore", 3946875,
                "b15d1b6141c4af9c6357bf314d4d3b6af0177509cccb1a16a9974f287b9b1370", "20240603160154051-夏日海浪 V5 5.1-AAC_0419.m4a"),
            seed("540", "郊外露营", "Countryside Camping", "camping", 2422633,
                "f9403e7c1f186e7e7b6883933a8fffda645d7106b06377f2f7bfedf0591d8a89", "20240603160229151-野外露营 v4_re-render 5.1_0419.m4a"),
            seed("530", "清晨公园", "Morning Park", "park", 2425270,
                "ec7b73d36aeb29a492e605928511d0c942a1880adf06d412c1ec82a4791f91a7", "20240603160023580-清晨公园 v3_re-render 5.1_0419.m4a"),
            seed("520", "林间春雨", "Spring Rain in the Woods", "rain", 3634108,
                "5769a45921edab2165019e69dd5147737104f3c98b80c9b4d050b31aa1202834", "20240603155938637-林间春雨 v8_re-render 5.1_0419.m4a"),
            seed("510", "庭院冥想", "Courtyard Meditation", "meditation", 2422639,
                "07f68e6d7369aa671469b36a6d054680cb131997c8f49c737c1985867bf5947b", "20240603160113753-庭院冥想_0510.m4a"),
        )),
    )
}
