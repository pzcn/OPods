package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Public product pages publish marketing colors, not Bluetooth color IDs. */
internal object WebArtwork {
    private const val OPPO_CN = "https://www.oppo.com/cn/headphones/"
    private const val OPPO_GLOBAL = "https://www.oppo.com/en/audio/"
    private const val OPPO_ONEPLUS_CN = "https://www.oppo.com/cn/oneplus/headphones/"

    private val officialHosts = setOf(
        "www.oppo.com",
        "image.oppo.com",
        "www.oneplus.com",
        "www.oneplus.in",
        "oasisstatics.oneplus.cn",
        "oasis.opstatics.com",
        "image01.oneplus.cn",
        "image01.oneplus.net",
        "image01-in.oneplus.net",
        "image01-eu.oneplus.net",
        "opsg-img-cdn-gl.heytapimg.com",
        "opsg-imgcdn-sg.heytapimg.com",
        "opsg-imgcdn-eu.heytapimg.com",
    )

    private val hexPattern = Regex("^#[0-9A-Fa-f]{6}$")

    fun pages(model: String): List<String> {
        if (model.startsWith("OPPO ")) return listOf(OPPO_CN, OPPO_GLOBAL)
        if (!model.startsWith("OnePlus ")) return emptyList()
        val out = mutableListOf(OPPO_ONEPLUS_CN)
        val cleaned = model
            .replace(Regex("[（(][^）)]*[）)]"), "")
            .replace("BulletsWireless", "Bullets Wireless", ignoreCase = true)
            .trim()
            .lowercase()
            .replace(Regex("\\s+"), "-")
        if (cleaned.matches(Regex("oneplus-[a-z0-9-]{4,50}"))) {
            val regions = when {
                "nord" in cleaned || "bullets" in cleaned -> listOf("in", "global")
                else -> listOf("cn", "global")
            }
            for (r in regions) out.add("https://www.oneplus.com/$r/$cleaned/specs")
            out.add("https://www.oneplus.in/product/$cleaned")
        }
        return out
    }

    fun isOfficialImage(url: String): Boolean {
        if (!ArtworkResolver.isValidHttpsUrl(url)) return false
        val uri = URI(url)
        val host = uri.host?.lowercase() ?: return false
        val ext = uri.path.lowercase().substringAfterLast('.')
        return uri.port in setOf(-1, 443) &&
            host in officialHosts &&
            uri.rawQuery == null &&
            ext in setOf("png", "jpg", "jpeg", "webp")
    }

    private fun identity(name: String) = name.trim()
        .replace("一加", "OnePlus")
        .replace("Open Earbuds", "", ignoreCase = true)
        .replace(Regex("[\\s()（）]"), "")
        .lowercase()

    private val colors = mapOf(
        "white" to "白色", "black" to "黑色", "grey" to "灰色", "gray" to "灰色",
        "silver" to "银色", "blue" to "蓝色", "green" to "绿色", "gold" to "金色",
        "pink" to "粉色", "purple" to "紫色", "red" to "红色", "yellow" to "黄色",
        "teal" to "青绿", "rose" to "玫瑰粉", "mint" to "薄荷绿", "orange" to "橙色",
    )

    private fun label(path: String): String? =
        path.substringAfterLast('/').lowercase().split('-', '_', '.').firstNotNullOfOrNull { colors[it] }

    private fun cleanHex(raw: String?): String? {
        val trimmed = raw?.trim()?.uppercase() ?: return null
        return if (hexPattern.matches(trimmed)) trimmed else null
    }

    private val pageData = Regex("""window\.pageDsl\s*=\s*""")
    private val title = Regex("""<h2\b[^>]*>\s*([^<]{1,90})</h2>""", RegexOption.IGNORE_CASE)
    private val slide = Regex(
        """<div[^>]{0,140}\bcolor-img\b[^>]*>\s*<img\s+[^>]{0,512}?\b(?:src|data-src)="([^"]{1,1024})"[^>]*>\s*<p\b[^>]*>\s*([^<]{1,100})</p>""",
        RegexOption.IGNORE_CASE,
    )
    private val jsonScript = Regex(
        """<script[^>]{0,200}type="application/json"[^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val damImage = Regex("""(?:/content/dam/[^\s"<>\r\n]+?\.(?:png|webp))""", RegexOption.IGNORE_CASE)

    fun choices(page: String, model: String, html: String): JSONArray {
        val entries = JSONArray()
        val seen = mutableSetOf<String>()
        fun add(raw: String, name: String?, hex: String? = null) {
            if (entries.length() >= 8 || raw.isBlank()) return
            val sanitized = raw.trim().replace("&amp;", "&").replace(" ", "%20")
            val url = ArtworkResolver.resolveAssetUrl(page, sanitized) ?: return
            if (!isOfficialImage(url) || !seen.add(url)) return
            val display = name?.trim()?.takeIf { it.isNotBlank() } ?: "配色 ${entries.length() + 1}"
            val item = JSONObject().put("image", url).put("name", display)
            cleanHex(hex)?.let { item.put("hex", it) }
            entries.put(item)
        }

        if (page == OPPO_CN || page == OPPO_GLOBAL || page == OPPO_ONEPLUS_CN) {
            val start = pageData.find(html)?.range?.last?.plus(1) ?: return entries
            val data = runCatching { JSONObject(html.substring(start)) }.getOrNull() ?: return entries
            val components = data.optJSONObject("byId") ?: return entries
            for (key in components.keys()) {
                val list = components.optJSONObject(key) ?: continue
                if (list.optString("type") != "CmpProductList") continue
                val products = list.optJSONObject("attr")?.optJSONArray("productItem") ?: continue
                for (i in 0 until products.length()) {
                    val product = products.optJSONObject(i) ?: continue
                    if (identity(product.optString("productName")) != identity(model)) continue
                    val variants = product.optJSONArray("typeList") ?: continue
                    for (v in 0 until variants.length()) {
                        val variant = variants.optJSONObject(v) ?: continue
                        val raw = variant.optString("imageUrl")
                        add(raw, label(raw), variant.optString("typeColor1"))
                    }
                }
            }
            return entries
        }

        if (page !in pages(model)) return entries

        // 1. Legacy OnePlus specs page: <section id="specs-color">
        if ("id=\"specs-color\"" in html) {
            val section = html.substringAfter("<section id=\"specs-color\"", "").substringBefore("</section>")
            val name = title.find(section)?.groupValues?.get(1)
            if (name != null && identity(name) == identity(model)) {
                for (match in slide.findAll(section)) add(match.groupValues[1], match.groupValues[2])
                if (entries.length() > 0) return entries
            }
        }

        // 2. Newer OnePlus specs page: window.pageDsl with /content/dam/oneplus/... PNGs
        val dslStart = pageData.find(html)?.range?.last?.plus(1)
        if (dslStart != null) {
            val dsl = runCatching { JSONObject(html.substring(dslStart)) }.getOrNull()
            if (dsl != null) {
                val dslText = dsl.toString()
                for (m in damImage.findAll(dslText)) {
                    val path = m.value
                    if ("187" in path.lowercase()) continue
                    add(path, label(path))
                }
                if (entries.length() > 0) return entries
            }
        }

        // 3. OnePlus store product page: <script type="application/json"> with skus + imageLibrary
        if ("/product/" in page) {
            val skuNames = mutableMapOf<String, String>()
            val skuImages = linkedMapOf<String, String>()
            fun walk(node: Any?) {
                when (node) {
                    is JSONObject -> {
                        node.optJSONArray("skus")?.let { arr ->
                            for (i in 0 until arr.length()) {
                                val s = arr.optJSONObject(i) ?: continue
                                val code = s.optString("skuCode")
                                val nm = s.optString("skuName")
                                if (code.isNotEmpty() && nm.isNotEmpty()) skuNames[code] = nm
                            }
                        }
                        node.optJSONArray("imageLibrary")?.let { arr ->
                            for (i in 0 until arr.length()) {
                                val lib = arr.optJSONObject(i) ?: continue
                                val code = lib.optString("skuCode")
                                val img = lib.optJSONArray("images")?.optString(0).orEmpty()
                                if (code.isNotEmpty() && img.isNotEmpty()) skuImages.putIfAbsent(code, img)
                            }
                        }
                        for (k in node.keys()) walk(node.opt(k))
                    }
                    is JSONArray -> {
                        for (i in 0 until node.length()) walk(node.opt(i))
                    }
                }
            }
            for (m in jsonScript.findAll(html)) {
                val body = m.groupValues[1].trim()
                if (!body.startsWith("{")) continue
                runCatching { JSONObject(body) }.getOrNull()?.let { walk(it) }
            }
            for ((code, img) in skuImages) {
                val rawName = skuNames[code]?.removePrefix(model)?.trim()?.takeIf { it.isNotEmpty() }
                add(img, rawName ?: label(img))
            }
        }
        return entries
    }
}
