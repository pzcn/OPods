package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.zip.GZIPInputStream

object ArtworkResolver {
    private val productPattern = Regex("^[A-F0-9]{4,12}$")

    fun normalizeProduct(product: String?): String? {
        val clean = product?.trim()?.uppercase() ?: return null
        return if (productPattern.matches(clean)) clean else null
    }

    fun cacheKey(product: String, color: Int?): String =
        if (color != null && color in 0..255) "${product}_$color" else product

    // Older versions saved the default image under a reported color's key.
    // The first format only wrote colorName for an exact match.
    fun isFallbackForColor(key: String, entry: JSONObject): Boolean =
        '_' in key && entry.has("path") &&
            entry.optBoolean("defaultImage", entry.optString("colorName").isBlank())

    fun isValidHttpsUrl(raw: String?): Boolean {
        val text = raw?.trim() ?: return false
        if (text.isEmpty() || text.length > 1024) return false
        return runCatching {
            val uri = URI(text)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
                uri.userInfo == null && uri.fragment == null
        }.getOrDefault(false)
    }

    fun resolveAssetUrl(manifestUrl: String?, rawAsset: String?): String? {
        val asset = rawAsset?.trim() ?: return null
        if (asset.isEmpty()) return null
        val resolved = runCatching {
            if (manifestUrl == null) asset else URI(manifestUrl).resolve(asset).toString()
        }.getOrNull() ?: return null
        return if (isValidHttpsUrl(resolved)) resolved else null
    }

    fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        // PNG: 89 50 4E 47
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) return true
        // JPEG: FF D8 FF
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) return true
        // WebP: RIFF....WEBP
        if (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) return true
        return false
    }
}

/**
 * Prefer official HeyMelody cloud artwork (`productId + color`), then verified built-in catalog
 * entries. Unverified multi-colorway fallbacks require one-time user selection.
 */
internal class ArtworkLoader(
    private val catalog: JSONObject,
    private val decode: (ByteArray) -> Boolean,
    private val download: (String, Int) -> Reply = ::get,
    private val cloud: ((String, Int) -> HeyMelodyArtwork.FetchResult)? = null,
) {
    data class Reply(val status: String, val bytes: ByteArray? = null, val retryable: Boolean = false)
    data class Result(
        val info: JSONObject,
        val bytes: ByteArray?,
        val retryable: Boolean,
        val parts: Map<String, ByteArray> = emptyMap(),
    )

    fun load(
        product: String,
        color: Int?,
        custom: String,
        model: String? = null,
        previous: JSONObject? = null,
        selection: String? = null,
    ): Result {
        val attempts = JSONArray()
        val info = JSONObject().put("attempts", attempts)
        val seen = mutableSetOf<String>()
        var transient = false

        fun request(kind: String, url: String, limit: Int): Reply {
            val reply = download(url, limit)
            // Query strings may contain signed parameters. Never include them in diagnostics.
            attempts.put(JSONObject().put("kind", kind).put("url", url.substringBefore('?')).put("result", reply.status))
            transient = transient || reply.retryable
            return reply
        }

        fun note(reason: String) {
            val last = attempts.optJSONObject(attempts.length() - 1) ?: return
            last.put("result", last.optString("result") + " · " + reason)
        }

        fun image(kind: String, url: String, variant: JSONObject?, isDefault: Boolean = (color == null)): ByteArray? {
            if (!seen.add(url)) return null
            val bytes = request(kind, url, MAX_IMAGE).bytes ?: return null
            if (!ArtworkResolver.looksLikeImage(bytes) || !decode(bytes)) {
                note("图片内容无效")
                transient = true
                return null
            }
            if (variant != null) {
                variant.optString("name").takeIf { it.isNotBlank() }?.let { info.put("colorName", it) }
                variant.optString("hex").takeIf { it.isNotBlank() }?.let { info.put("colorHex", it) }
            }
            info.put("defaultImage", isDefault)
            return bytes
        }

        fun catalogVariants(dev: JSONObject?): JSONArray {
            val raw = dev?.optJSONArray("variants") ?: return JSONArray()
            val out = JSONArray()
            val seenUrl = mutableSetOf<String>()
            for (i in 0 until raw.length()) {
                val v = raw.optJSONObject(i) ?: continue
                val url = ArtworkResolver.resolveAssetUrl(null, v.optString("image")) ?: continue
                if (!seenUrl.add(url)) continue
                val item = JSONObject()
                    .put("image", url)
                    .put("name", v.optString("name").ifBlank { "配色 ${out.length() + 1}" })
                v.optString("hex").takeIf { it.isNotBlank() }?.let { item.put("hex", it) }
                ArtworkResolver.resolveAssetUrl(null, v.optString("fallbackImage"))
                    ?.let { item.put("fallbackImage", it) }
                out.put(item)
            }
            return out
        }

        fun downloadVariant(kind: String, variant: JSONObject, isDefault: Boolean): ByteArray? {
            val urls = listOf(variant.optString("image"), variant.optString("fallbackImage"))
                .mapNotNull { ArtworkResolver.resolveAssetUrl(null, it) }
            return urls.firstNotNullOfOrNull { image(kind, it, variant, isDefault) }
        }

        val builtinDev = catalog.optJSONObject("devices")?.optJSONObject(product)
        val builtinVariants = catalogVariants(builtinDev)
        val previousChoices = previous?.optJSONArray("choices")
        val allChoices = if (builtinVariants.length() > 0) builtinVariants else (previousChoices ?: JSONArray())

        fun from(index: JSONObject, manifestUrl: String?): ByteArray? {
            val dev = index.optJSONObject("devices")?.optJSONObject(product)
            if (dev == null) {
                if (manifestUrl != null) note("清单没有这个型号")
                return null
            }
            val colors = dev.optJSONObject("colors")
            val exact = color?.let { colors?.optJSONObject(it.toString()) }
            if (color != null && colors != null && exact == null) {
                if (manifestUrl != null) note("清单没有这个配色")
                return null
            }
            val entry = exact ?: colors?.optJSONObject(dev.optString("defaultColor")) ?: dev
            val urls = listOf(entry.optString("image"), entry.optString("fallbackImage"))
                .mapNotNull { ArtworkResolver.resolveAssetUrl(manifestUrl, it) }
            if (urls.isEmpty()) {
                if (manifestUrl != null) note("没有有效的 HTTPS 图片地址")
                return null
            }
            val kind = if (manifestUrl == null) "官方图源" else "自定义图片"
            val bytes = urls.firstNotNullOfOrNull { image(kind, it, exact, color == null) }
            if (bytes != null && manifestUrl == null && exact != null) {
                info.put("verifiedColor", true)
            }
            return bytes
        }

        fun findChoice(url: String): Pair<JSONObject, Boolean>? {
            for (i in 0 until builtinVariants.length()) {
                val v = builtinVariants.optJSONObject(i) ?: continue
                if (v.optString("image") == url) return v to true
            }
            if (previousChoices != null) {
                for (i in 0 until previousChoices.length()) {
                    val v = previousChoices.optJSONObject(i) ?: continue
                    if (v.optString("image") == url) return v to false
                }
            }
            return null
        }

        fun picked(url: String, markUser: Boolean): ByteArray? {
            val (entry, fromCatalog) = findChoice(url) ?: return null
            if (!fromCatalog && !WebArtwork.isOfficialImage(url)) return null
            if (allChoices.length() > 0) info.put("choices", allChoices)
            val bytes = downloadVariant("官网配色图", entry, isDefault = false) ?: return null
            info.put("selectedImage", url)
            if (markUser) info.put("userSelected", true)
            return bytes
        }

        if (selection != null) {
            val bytes = picked(selection, markUser = true)
            info.put("status", if (bytes != null) "ready" else "error")
            return Result(info, bytes, bytes == null && transient)
        }

        val overrideImage = if (custom.isNotEmpty()) {
            request("自定义清单", custom, MAX_INDEX).bytes?.let { bytes ->
                val index = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
                if (index?.optJSONObject("devices") == null) {
                    note("清单格式错误")
                    null
                } else from(index, custom)
            }
        } else null

        val priorSelected = previous?.optString("selectedImage")?.takeIf { it.isNotBlank() }
        val priorUserSelected = previous?.optBoolean("userSelected", false) == true

        val userOrOverride = overrideImage
            ?: (if (priorUserSelected && priorSelected != null) picked(priorSelected, markUser = true) else null)
        if (userOrOverride != null) {
            if (allChoices.length() > 0 && !info.has("choices")) {
                info.put("choices", allChoices)
            }
            info.put("status", "ready")
            return Result(info, userOrOverride, false)
        }

        var cloudRetryable = false
        val fetchCloud = cloud
        if (fetchCloud != null) {
            val queryColor = color ?: builtinDev?.optString("defaultColor")?.toIntOrNull() ?: -1
            val cloudRes = fetchCloud(product, queryColor)
            for (att in cloudRes.attempts) {
                attempts.put(
                    JSONObject()
                        .put("kind", att.kind)
                        .put("url", att.url)
                        .put("result", att.result),
                )
            }
            transient = transient || cloudRes.retryable
            cloudRetryable = cloudRes.retryable
            if (cloudRes.bytes != null) {
                info.put("defaultImage", color == null)
                info.put("source", "heymelody")
                if (color != null) info.put("verifiedColor", true)
                cloudRes.sha256?.let { info.put("sha256", it) }
                cloudRes.role?.let { info.put("role", it) }
                info.put("status", "ready")
                return Result(info, cloudRes.bytes, false, if (color != null) cloudRes.parts else emptyMap())
            }
        }

        val bytes = from(catalog, null)
            ?: priorSelected?.let { picked(it, markUser = true) }

        if (bytes != null) {
            if (allChoices.length() > 0 && !info.has("choices")) {
                info.put("choices", allChoices)
            }
            info.put("status", "ready")
            return Result(info, bytes, false)
        }

        // If HeyMelody cloud failed transiently (e.g. offline/503), retry before prompting
        // the user to pick from mall fallbacks.
        if (cloudRetryable) {
            info.put("status", "error")
            return Result(info, null, true)
        }

        // Built-in catalog has official colorway variants for this model, but this colorId isn't verified yet.
        if (builtinVariants.length() == 1) {
            val only = builtinVariants.getJSONObject(0)
            val single = downloadVariant("官方图源", only, isDefault = (color == null))
            info.put("choices", builtinVariants)
            info.put("status", if (single != null) "ready" else "error")
            return Result(info, single, single == null && transient)
        }
        if (builtinVariants.length() > 1) {
            info.put("choices", builtinVariants).put("status", "choose")
            return Result(info, null, false)
        }

        // Dynamic web fallback for newer models not yet listed in catalog/artwork.json.
        var searched = false
        val known = color != null && builtinDev?.optJSONObject("colors")?.has(color.toString()) == true
        if (!known && !model.isNullOrBlank()) {
            for (page in WebArtwork.pages(model)) {
                val reply = request("官网配色列表", page, MAX_PAGE)
                val html = reply.bytes?.toString(Charsets.UTF_8) ?: continue
                searched = true
                val choices = WebArtwork.choices(page, model, html)
                if (choices.length() == 0) {
                    note("未匹配到该型号")
                    continue
                }
                note("匹配到 ${choices.length()} 张图片")
                info.put("choices", choices)
                if (choices.length() == 1) {
                    val only = choices.getJSONObject(0)
                    val single = downloadVariant("官网配色图", only, isDefault = (color == null))
                    info.put("status", if (single != null) "ready" else "error")
                    return Result(info, single, single == null && transient)
                }
                info.put("status", "choose")
                return Result(info, null, false)
            }
        }

        info.put("status", when {
            attempts.length() == 0 || (searched && !transient && seen.isEmpty()) -> "missing"
            else -> "error"
        })
        return Result(info, null, transient)
    }

    companion object {
        private const val MAX_INDEX = 512 * 1024
        private const val MAX_PAGE = 2 * 1024 * 1024
        private const val MAX_IMAGE = 8 * 1024 * 1024

        internal fun get(url: String, limit: Int): Reply {
            if (!ArtworkResolver.isValidHttpsUrl(url)) return Reply("地址无效")
            var conn: HttpURLConnection? = null
            return try {
                conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000
                    readTimeout = 10_000
                    useCaches = false
                    setRequestProperty("User-Agent", "OPods/0.9 Android")
                    setRequestProperty("Accept-Encoding", "gzip")
                }
                val code = conn.responseCode
                val status = "HTTP $code"
                if (code !in 200..299) return Reply(status, retryable = code == 408 || code == 429 || code >= 500)
                if (!ArtworkResolver.isValidHttpsUrl(conn.url.toString())) return Reply("重定向地址无效")
                if (conn.contentLengthLong > limit) return Reply("$status · 文件过大")
                val stream = conn.inputStream
                val decoded = if (conn.contentEncoding.equals("gzip", ignoreCase = true)) GZIPInputStream(stream) else stream
                decoded.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        if (out.size() + n > limit) return Reply("$status · 文件过大")
                        out.write(buf, 0, n)
                    }
                    Reply(status, out.toByteArray())
                }
            } catch (_: java.net.SocketTimeoutException) {
                Reply("连接或读取超时", retryable = true)
            } catch (_: java.net.UnknownHostException) {
                Reply("域名解析失败", retryable = true)
            } catch (_: javax.net.ssl.SSLException) {
                Reply("TLS 连接失败")
            } catch (e: java.io.IOException) {
                Reply(e.javaClass.simpleName, retryable = true)
            } finally {
                conn?.disconnect()
            }
        }
    }
}
