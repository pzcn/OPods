package dev.pedroz.opods

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Blocking I/O. The earbud resource and its playable preview are separate catalog assets. */
internal object OfficialTones {
    private const val CATALOG = "https://iot-earbuds-cn.heytapmobi.com/v1/earphone/personalize/list_theme"
    private const val MATERIAL_HOST = "iot-earbuds-cn.allawntech.com"
    private const val CDN_HOST = "iot-earbuds-cn.heytapimage.com"
    private const val MAX_METADATA = 1024 * 1024
    private const val MAX_ASSET = 8 * 1024 * 1024
    private val productPattern = Regex("[0-9A-F]{6}")
    private val digestPattern = Regex("[0-9a-f]{64}")
    private val filePattern = Regex("[\\p{L}0-9_.-]{1,240}")

    internal data class Asset(val url: String, val size: Int, val sha256: String)

    class Tone internal constructor(
        val productId: String,
        val color: Int,
        val language: String,
        val id: Int,
        val title: String,
        internal val binary: Asset,
        internal val preview: Asset?,
    ) {
        val hasPreview get() = preview != null
    }

    fun catalog(
        productId: String,
        color: Int,
        language: String,
        post: (String, ByteArray, Map<String, String>, Int) -> HeyMelodyArtwork.HttpReply = HeyMelodyArtwork::postJson,
    ): List<Tone> {
        require(productPattern.matches(productId) && productId != "000000" && color in 0..255)
        require(language == "zh-CN" || language == "en-US")
        val body = JSONObject()
            .put("platform", "android")
            .put("channel", HeyMelodyArtwork.CHANNEL)
            .put("versionCode", "17008000")
            .put("productId", productId)
            .put("color", color.toString())
            .put("language", language)
            .toString().toByteArray()
        val headers = HeyMelodyArtwork.requestHeaders(HeyMelodyArtwork.DEFAULT_KEY, body)
        val reply = post(CATALOG, body, headers, MAX_METADATA)
        val root = JSONObject((reply.bytes ?: throw IOException(reply.status)).decodeToString())
        if (root.optString("code") != "0" || !root.matchesDevice(productId, color)) {
            throw IOException("Tone catalog unavailable")
        }
        val rows = root.getJSONArray("data")
        val items = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
        // The endpoint usually omits product and color in its rows. Bind them to this exact
        // request, reject conflicting fields and never substitute a catalog from another SKU.
        return items.groupBy { it.optString("themeId").toIntOrNull() }.mapNotNull { (id, matches) ->
            if (id == null || id <= 1) return@mapNotNull null
            val row = matches.singleOrNull() ?: return@mapNotNull null
            if (!row.matchesDevice(productId, color)) return@mapNotNull null
            val title = (row.opt("title") as? String)?.trim() ?: return@mapNotNull null
            if (title.isEmpty() || title.length > 50 || title.toByteArray().size > 96 ||
                title.any { it.isISOControl() }
            ) return@mapNotNull null
            val binary = asset(row, "tone", "bin") ?: return@mapNotNull null
            Tone(productId, color, language, id, title, binary, asset(row, "previewTone", "mp3"))
        }
    }

    private fun JSONObject.matchesDevice(productId: String, color: Int): Boolean =
        (!has("productId") || optString("productId").equals(productId, true)) &&
            (!has("color") || optString("color").toIntOrNull() == color)

    private fun asset(row: JSONObject, field: String, extension: String): Asset? {
        val size = row.optString("${field}Size").toIntOrNull()?.takeIf { it in 1..MAX_ASSET } ?: return null
        val hash = row.optString("${field}SHA256").lowercase()
        if (!digestPattern.matches(hash)) return null
        val uri = safeUri(row.optString("${field}Url"), extension) ?: return null
        val material = row.optString("id")
        when (uri.host) {
            MATERIAL_HOST -> {
                if (material.isEmpty() || !material.all { it in '0'..'9' } ||
                    uri.path.substringBeforeLast('/') != "/heythings/v1/earphone/personalize/material/$material/$field"
                ) return null
            }
            CDN_HOST -> if (uri.path.substringBeforeLast('/') != "/earbuds") return null
            else -> return null
        }
        return Asset(uri.toASCIIString(), size, hash)
    }

    private fun safeUri(url: String, extension: String): URI? {
        if (!ArtworkResolver.isValidHttpsUrl(url)) return null
        val uri = URI(url.trim())
        if ((uri.port != -1 && uri.port != 443) || uri.rawQuery != null || uri.normalize() != uri) return null
        val file = uri.path.substringAfterLast('/')
        return uri.takeIf { file.endsWith(".$extension") && filePattern.matches(file) }
    }

    internal fun redirectTarget(source: String, location: String): String? {
        val ext = source.substringAfterLast('.')
        if (ext != "bin" && ext != "mp3" || safeUri(source, ext)?.host != MATERIAL_HOST) return null
        val uri = safeUri(location, ext) ?: return null
        if (uri.host != CDN_HOST || uri.path.substringBeforeLast('/') != "/earbuds") return null
        return uri.toASCIIString()
    }

    // Only the material gateway may redirect, and only once to the official file CDN.
    private fun fetch(asset: Asset): ByteArray {
        val uri = URI(asset.url)
        val target = if (uri.host == MATERIAL_HOST) {
            val connection = uri.toURL().openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 6_000
                connection.readTimeout = 10_000
                if (connection.responseCode !in listOf(301, 302, 303, 307, 308)) throw IOException("Tone redirect missing")
                redirectTarget(asset.url, connection.getHeaderField("Location").orEmpty())
                    ?: throw IOException("Unexpected tone redirect")
            } finally {
                connection.disconnect()
            }
        } else asset.url
        val reply = HeyMelodyArtwork.getCdn(target, asset.size)
        return reply.bytes ?: throw IOException(reply.status)
    }

    private fun cached(cacheDir: File, asset: Asset, get: (Asset) -> ByteArray): Pair<File, ByteArray> {
        fun valid(bytes: ByteArray) = bytes.size == asset.size && HeyMelodyArtwork.sha256Hex(bytes) == asset.sha256
        val dir = cacheDir.resolve("official-tones")
        val file = dir.resolve(asset.sha256 + "." + asset.url.substringAfterLast('.'))
        if (file.isFile && file.length() == asset.size.toLong()) {
            val bytes = try { file.readBytes() } catch (_: IOException) { null }
            if (bytes != null && valid(bytes)) return file to bytes
        }
        val bytes = get(asset)
        if (!valid(bytes)) throw IOException("Tone integrity check failed")
        dir.mkdirs()
        val tmp = File.createTempFile("tone-", ".tmp", dir)
        try {
            tmp.writeBytes(bytes)
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
        return file to bytes
    }

    fun preview(cacheDir: File, tone: Tone, get: (Asset) -> ByteArray = ::fetch): File =
        cached(cacheDir, tone.preview ?: throw IOException("Preview unavailable"), get).first

    fun download(
        cacheDir: File,
        tone: Tone,
        post: (String, ByteArray, Map<String, String>, Int) -> HeyMelodyArtwork.HttpReply = HeyMelodyArtwork::postJson,
        get: (Asset) -> ByteArray = ::fetch,
    ): ByteArray {
        // Even a cache hit must still be listed for this exact device and selected theme.
        val current = catalog(tone.productId, tone.color, tone.language, post)
            .singleOrNull { it.id == tone.id && it.title == tone.title && it.binary == tone.binary }
            ?: throw IOException("Tone changed or withdrawn")
        return cached(cacheDir, current.binary, get).second
    }
}
