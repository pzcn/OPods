package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Official control pictures and module 14 turntables share the same CDN and ZIP checks.
 */
internal object HeyMelodyArtwork {
    const val CONTROL_URL = "https://iot-earbuds-cn.heytapmobi.com/v1/earphone/resource/control"
    const val FETCH_URL = "https://iot-earbuds-cn.heytapmobi.com/v1/earphone/resource/fetch"
    private val CDN_HOSTS = setOf("iot-earbuds-cn.heytapimage.com", "iot-heythings-cn.heytapimage.com")
    const val DEFAULT_KEY = "&*%earphone-OP7u3423**%\$"
    const val CHANNEL = "2"
    const val VERSION_CODE = "17006004"

    private const val MAX_METADATA = 512 * 1024
    private const val MAX_ARCHIVE = 32 * 1024 * 1024
    private const val MAX_CONFIG = 512 * 1024
    private const val MAX_IMAGE = 8 * 1024 * 1024
    const val MAX_MODEL = 24 * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 1024

    private val SHA256_HEX = Regex("^[0-9a-f]{64}$")
    private val IMAGE_EXTENSIONS = listOf(".png", ".webp", ".jpg", ".jpeg")
    private val STATIC_ROLES = listOf("detailImageRes", "boxImageRes", "capsuleImageRes")
    private val PART_ROLES = mapOf("leftImageRes" to "left", "rightImageRes" to "right", "boxImageRes" to "case")

    data class HttpReply(
        val status: String,
        val bytes: ByteArray? = null,
        val retryable: Boolean = false,
    )

    data class ControlMeta(val url: String, val sha256: String)

    data class ExtractedImage(val role: String, val entryPath: String, val bytes: ByteArray)

    data class Attempt(val kind: String, val url: String, val result: String)

    data class FetchResult(
        val bytes: ByteArray? = null,
        val sha256: String? = null,
        val role: String? = null,
        val empty: Boolean = false,
        val retryable: Boolean = false,
        val attempts: List<Attempt> = emptyList(),
        val parts: Map<String, ByteArray> = emptyMap(),
    )

    sealed class MetaParse {
        data class Found(val meta: ControlMeta) : MetaParse()
        data object Empty : MetaParse()
        data class Invalid(val reason: String) : MetaParse()
    }

    fun buildControlBody(productId: String, color: Int): ByteArray {
        val json = """{"platform":"android","channel":"$CHANNEL","versionCode":"$VERSION_CODE","productId":"$productId","color":"$color"}"""
        return json.toByteArray(Charsets.UTF_8)
    }

    fun sign(key: String, body: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA1"))
        return mac.doFinal(body).joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xFF) }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xFF) }
    }

    fun isApprovedCdnUrl(raw: String?): Boolean {
        if (!ArtworkResolver.isValidHttpsUrl(raw)) return false
        return runCatching {
            val uri = URI(raw!!.trim())
            val host = uri.host?.lowercase(Locale.US) ?: return false
            val portOk = uri.port == -1 || uri.port == 443
            portOk && host in CDN_HOSTS
        }.getOrDefault(false)
    }

    fun parseControlResponse(productId: String, rawJson: String, color: Int = -1): MetaParse {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return MetaParse.Invalid("响应格式错误")
        val code = root.optInt("code", -1)
        if (code != 0 && code != 200) {
            return MetaParse.Invalid("业务码 $code")
        }
        val data = root.opt("data")
        if (data == null || data == JSONObject.NULL) {
            return MetaParse.Empty
        }
        val rows = mutableListOf<JSONObject>()
        when (data) {
            is JSONObject -> rows += data
            is JSONArray -> {
                for (i in 0 until data.length()) {
                    data.optJSONObject(i)?.let { rows += it }
                }
            }
            else -> return MetaParse.Empty
        }
        val nonEmpty = rows.filter { it.length() > 0 }
        if (nonEmpty.isEmpty()) return MetaParse.Empty

        val matched = nonEmpty.filter { row ->
            val pid = row.optString("productId")
            pid.isNotEmpty() && pid.equals(productId, ignoreCase = true)
        }
        if (matched.isEmpty()) {
            return MetaParse.Invalid("响应型号不匹配")
        }
        val images = matched.filter { it.optString("cartoonUrl").isNotBlank() }
        if (images.isEmpty()) return MetaParse.Empty
        val row = if (color in 0..255) {
            images.firstOrNull { it.optInt("color", -1) == color }
                ?: images.singleOrNull { !it.has("color") }
                ?: return MetaParse.Invalid("响应配色不匹配")
        } else images.first()
        return parseDownload(row, "cartoonUrl")
    }

    private fun parseDownload(row: JSONObject, field: String): MetaParse {
        val url = row.optString(field).trim()
        if (!isApprovedCdnUrl(url)) {
            return MetaParse.Invalid("下载地址不受信任")
        }
        val sha256 = row.optString("sha256").trim().lowercase(Locale.US)
        if (!SHA256_HEX.matches(sha256)) {
            return MetaParse.Invalid("缺少有效校验摘要")
        }
        return MetaParse.Found(ControlMeta(url = url, sha256 = sha256))
    }

    fun queryModel(
        product: String,
        color: Int,
        key: String,
        post: (String, ByteArray, Map<String, String>, Int) -> HttpReply = ::postJson,
    ): MetaParse {
        require(ArtworkResolver.normalizeProduct(product) == product && color in 0..255)
        val body = JSONObject(String(buildControlBody(product, color), Charsets.UTF_8))
            .put("moduleId", "14").toString().toByteArray(Charsets.UTF_8)
        val reply = post(FETCH_URL, body, requestHeaders(key, body), MAX_METADATA)
        val bytes = reply.bytes ?: return MetaParse.Invalid(reply.status)
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: return MetaParse.Invalid("响应格式错误")
        val code = root.optInt("code", -1)
        if (code != 0 && code != 200) return MetaParse.Invalid("业务码 $code")
        val rows = when (val data = root.opt("data")) {
            is JSONObject -> listOf(data)
            is JSONArray -> (0 until data.length()).mapNotNull { data.optJSONObject(it) }
            else -> return MetaParse.Empty
        }
        if (rows.none { it.length() > 0 }) return MetaParse.Empty
        val suffix = "_${product}_${color}_14.zip"
        val row = rows.singleOrNull {
            (!it.has("productId") || it.optString("productId").equals(product, true)) &&
                (!it.has("color") || it.optInt("color", -1) == color) &&
                (!it.has("moduleId") || it.optInt("moduleId", -1) == 14) &&
                (if (it.has("fileName")) it.optString("fileName").endsWith(suffix, true)
                 else rows.size == 1)
        } ?: return MetaParse.Invalid("模型或配色不匹配")
        return parseDownload(row, "resourceUrl")
    }

    fun downloadModel(
        meta: ControlMeta,
        get: (String, Int) -> HttpReply = ::getCdn,
    ): List<ExtractedImage> {
        if (!isApprovedCdnUrl(meta.url)) return emptyList()
        val zip = get(meta.url, MAX_ARCHIVE).bytes ?: return emptyList()
        if (sha256Hex(zip) != meta.sha256) return emptyList()
        return extractResources(zip, listOf("model3D", "modelWebp"), MAX_MODEL).orEmpty()
    }

    fun normalizeZipEntryPath(raw: String): String? {
        if (raw.isEmpty() || raw.startsWith('/') || raw.endsWith('/') || '\\' in raw || '\u0000' in raw) {
            return null
        }
        val parts = raw.split('/')
        for (part in parts) {
            if (part.isEmpty() || part == "." || part == "..") return null
            if (part.any { it.code < 32 }) return null
        }
        return raw
    }

    fun normalizeConfigPath(raw: String): String? {
        var s = raw.trim()
        while (s.startsWith("./")) s = s.substring(2)
        if (s.isEmpty() || s.startsWith('/') || '\\' in s || '\u0000' in s) return null
        val parts = s.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        for (part in parts) {
            if (part == "." || part == "..") return null
            if (part.any { it.code < 32 }) return null
        }
        return parts.joinToString("/")
    }

    internal fun collectConfigPaths(node: Any?, depth: Int = 0): List<String> {
        if (node == null || node == JSONObject.NULL || depth > 8) return emptyList()
        if (node is String) return if (node.isNotBlank()) listOf(node) else emptyList()
        if (node is JSONArray) {
            val out = mutableListOf<String>()
            for (i in 0 until node.length()) {
                out += collectConfigPaths(node.opt(i), depth + 1)
            }
            return out
        }
        if (node is JSONObject) {
            val direct = node.opt("path")
            if (direct is String && direct.isNotBlank()) return listOf(direct)
            val keys = buildList {
                val it = node.keys()
                while (it.hasNext()) add(it.next())
            }.sortedBy { key ->
                val lower = key.lowercase(Locale.US)
                when {
                    lower in setOf("day", "light", "default", "normal") -> 0
                    lower in setOf("night", "dark") -> 2
                    else -> 1
                }
            }
            val out = mutableListOf<String>()
            for (key in keys) {
                val child = node.opt(key)
                if (child is JSONObject || child is JSONArray) {
                    out += collectConfigPaths(child, depth + 1)
                }
            }
            return out
        }
        return emptyList()
    }

    private fun controlImages(zipBytes: ByteArray): List<ExtractedImage> =
        extractResources(zipBytes, (STATIC_ROLES + PART_ROLES.keys).distinct(), MAX_IMAGE).orEmpty()

    fun extractStaticImage(zipBytes: ByteArray): ExtractedImage? =
        controlImages(zipBytes).firstOrNull { it.role in STATIC_ROLES }

    private fun extractResources(zipBytes: ByteArray, roles: List<String>, limit: Int): List<ExtractedImage>? {
        val entriesByLower = mutableMapOf<String, String>()
        var configBytes: ByteArray? = null
        var count = 0

        // Pass 1: validate every entry name against path traversal and read only config.json.
        runCatching {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var remaining = 2L * MAX_ARCHIVE
                while (true) {
                    val entry = zis.nextEntry ?: break
                    count++
                    if (count > MAX_ZIP_ENTRIES) return null
                    val name = entry.name
                    if (entry.isDirectory || !name.equals("config.json", ignoreCase = true)) {
                        remaining -= zis.skip(remaining + 1)
                        if (remaining < 0) return null
                    }
                    if (entry.isDirectory) {
                        val stripped = name.trimEnd('/')
                        if (stripped.isNotEmpty() && normalizeZipEntryPath(stripped) == null) return null
                        continue
                    }
                    val normalized = normalizeZipEntryPath(name) ?: return null
                    val lower = normalized.lowercase(Locale.US)
                    if (lower in entriesByLower) return null
                    entriesByLower[lower] = normalized
                    if (lower == "config.json") {
                        configBytes = readBounded(zis, MAX_CONFIG) ?: return null
                    }
                }
            }
        }.getOrElse { return null }

        val rawConfig = configBytes ?: return null
        val cfg = runCatching { JSONObject(String(rawConfig, Charsets.UTF_8)) }.getOrNull() ?: return null

        val targets = linkedMapOf<String, String>()
        for (role in roles) {
            // The capsule is only a fallback for the main image. Preserve explicitly
            // declared part images alongside the main image in the same ZIP pass.
            if (role == "capsuleImageRes" && targets.isNotEmpty()) continue
            val extensions = when (role) {
                "model3D" -> listOf(".vfxms", ".glb")
                "modelWebp" -> listOf(".webp")
                else -> IMAGE_EXTENSIONS
            }
            for (raw in collectConfigPaths(cfg.opt(role))) {
                val path = normalizeConfigPath(raw)?.lowercase(Locale.US)
                if (path == null) {
                    if (role in PART_ROLES && targets.isNotEmpty()) break
                    return null
                }
                val entry = when {
                    extensions.any { path.endsWith(it) } -> entriesByLower[path]
                    '.' !in path.substringAfterLast('/') ->
                        extensions.firstNotNullOfOrNull { entriesByLower[path + it] }
                    else -> null
                } ?: continue
                // A part that aliases the whole product must not replace its role.
                targets.putIfAbsent(entry, role)
                break
            }
        }
        if (targets.isEmpty()) return null
        // Read only declared members, preserving the GLB -> WebP order regardless of ZIP ordering.
        val results = mutableMapOf<String, ExtractedImage>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val role = targets[entry.name] ?: continue
                    val bytes = readBounded(zis, limit) ?: continue
                    val valid = when (role) {
                        "model3D" -> ModelDocument.parse(bytes) != null
                        "modelWebp" -> bytes.size >= 30 && ArtworkResolver.looksLikeImage(bytes) &&
                            String(bytes, 8, 8, Charsets.US_ASCII) == "WEBPVP8X" && (bytes[20].toInt() and 2) != 0
                        else -> ArtworkResolver.looksLikeImage(bytes)
                    }
                    if (valid) results[role] = ExtractedImage(role, entry.name, bytes)
                    if (results.size == targets.size) break
                }
            }
        }.getOrElse { return null }
        val primary = targets.values.firstOrNull { it in STATIC_ROLES }
        if (primary != null && primary !in results) return null
        return roles.mapNotNull { results[it] }
    }

    internal fun requestHeaders(key: String, body: ByteArray): Map<String, String> {
        val activeKey = key.trim().ifEmpty { DEFAULT_KEY }
        return mapOf(
            "Content-Type" to "application/json",
            "appid" to "earphone",
            "sv" to "v1",
            "ts" to System.currentTimeMillis().toString(),
            "nonce" to UUID.randomUUID().toString(),
            "sign" to sign(activeKey, body),
        )
    }

    fun fetchControlImage(
        productId: String,
        color: Int,
        key: String = DEFAULT_KEY,
        decode: (ByteArray) -> Boolean,
        post: (String, ByteArray, Map<String, String>, Int) -> HttpReply = ::postJson,
        get: (String, Int) -> HttpReply = ::getCdn,
    ): FetchResult {
        val body = buildControlBody(productId, color)
        val attempts = mutableListOf<Attempt>()
        val metaReply = post(CONTROL_URL, body, requestHeaders(key, body), MAX_METADATA)
        if (metaReply.bytes == null) {
            attempts += Attempt("云端图源", CONTROL_URL, metaReply.status)
            return FetchResult(retryable = metaReply.retryable, attempts = attempts)
        }
        val parsed = parseControlResponse(productId, String(metaReply.bytes, Charsets.UTF_8), color)
        val meta = when (parsed) {
            is MetaParse.Found -> {
                attempts += Attempt("云端图源", CONTROL_URL, metaReply.status)
                parsed.meta
            }
            MetaParse.Empty -> {
                attempts += Attempt("云端图源", CONTROL_URL, "${metaReply.status} · 未收录")
                return FetchResult(empty = true, attempts = attempts)
            }
            is MetaParse.Invalid -> {
                attempts += Attempt("云端图源", CONTROL_URL, "${metaReply.status} · ${parsed.reason}")
                return FetchResult(attempts = attempts)
            }
        }

        val cleanUrl = meta.url.substringBefore('?')
        val zipReply = get(meta.url, MAX_ARCHIVE)
        if (zipReply.bytes == null) {
            attempts += Attempt("图片资源包", cleanUrl, zipReply.status)
            return FetchResult(retryable = zipReply.retryable, attempts = attempts)
        }
        val actualHash = sha256Hex(zipReply.bytes)
        if (!MessageDigest.isEqual(actualHash.toByteArray(Charsets.US_ASCII), meta.sha256.toByteArray(Charsets.US_ASCII))) {
            attempts += Attempt("图片资源包", cleanUrl, "${zipReply.status} · 摘要校验失败")
            return FetchResult(retryable = true, attempts = attempts)
        }
        val images = controlImages(zipReply.bytes)
        val extracted = images.firstOrNull { it.role in STATIC_ROLES }
        if (extracted == null) {
            attempts += Attempt("图片资源包", cleanUrl, "${zipReply.status} · 不含有效静图")
            return FetchResult(attempts = attempts)
        }
        if (!decode(extracted.bytes)) {
            attempts += Attempt("图片资源包", cleanUrl, "${zipReply.status} · 图片解码失败")
            return FetchResult(attempts = attempts)
        }
        attempts += Attempt("图片资源包", cleanUrl, "${zipReply.status} · ${extracted.role}")
        val parts = buildMap {
            if (color in 0..255) for (image in images) {
                val part = PART_ROLES[image.role] ?: continue
                // A box-only package already stores the case as the primary image.
                if (image !== extracted && !image.bytes.contentEquals(extracted.bytes) && decode(image.bytes)) {
                    put(part, image.bytes)
                }
            }
        }
        return FetchResult(
            bytes = extracted.bytes,
            sha256 = meta.sha256,
            role = extracted.role,
            attempts = attempts,
            parts = parts,
        )
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    internal fun postJson(
        url: String,
        body: ByteArray,
        headers: Map<String, String>,
        limit: Int,
    ): HttpReply {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                instanceFollowRedirects = false
                connectTimeout = 6_000
                readTimeout = 10_000
                useCaches = false
                setFixedLengthStreamingMode(body.size)
                setRequestProperty("Accept-Encoding", "gzip")
                for ((k, v) in headers) setRequestProperty(k, v)
            }
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            val status = "HTTP $code"
            if (code !in 200..299) {
                return HttpReply(status, retryable = code == 408 || code == 429 || code >= 500)
            }
            if (conn.contentLengthLong > limit) return HttpReply("$status · 响应过大")
            val stream = conn.inputStream
            val decoded = if (conn.contentEncoding.equals("gzip", ignoreCase = true)) GZIPInputStream(stream) else stream
            val bytes = decoded.use { readBounded(it, limit) } ?: return HttpReply("$status · 响应过大")
            HttpReply(status, bytes)
        } catch (e: Exception) {
            HttpReply(e.javaClass.simpleName, retryable = true)
        } finally {
            conn?.disconnect()
        }
    }

    internal fun getCdn(url: String, limit: Int): HttpReply {
        if (!isApprovedCdnUrl(url)) return HttpReply("下载地址无效")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 8_000
                readTimeout = 20_000
                useCaches = false
                setRequestProperty("Accept-Encoding", "gzip")
            }
            val code = conn.responseCode
            val status = "HTTP $code"
            if (code !in 200..299) {
                return HttpReply(status, retryable = code == 408 || code == 429 || code >= 500)
            }
            if (conn.contentLengthLong > limit) return HttpReply("$status · 文件过大")
            val stream = conn.inputStream
            val decoded = if (conn.contentEncoding.equals("gzip", ignoreCase = true)) GZIPInputStream(stream) else stream
            val bytes = decoded.use { readBounded(it, limit) } ?: return HttpReply("$status · 文件过大")
            HttpReply(status, bytes)
        } catch (e: Exception) {
            HttpReply(e.javaClass.simpleName, retryable = true)
        } finally {
            conn?.disconnect()
        }
    }
}
