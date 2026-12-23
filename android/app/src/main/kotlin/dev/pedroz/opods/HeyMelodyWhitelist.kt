package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject

/**
 * Fetches HeyMelody's official earbud model whitelist (`v1/earphone/new/latestWhiteList`)
 * using the same request signing and approved CDN checks as [HeyMelodyArtwork].
 */
internal object HeyMelodyWhitelist {
    const val LATEST_URL = "https://iot-earbuds-cn.heytapmobi.com/v1/earphone/new/latestWhiteList"
    private const val MAX_META = 128 * 1024
    const val MAX_WHITELIST = 4 * 1024 * 1024

    data class Meta(
        val id: String,
        val version: Long,
        val fileName: String,
        val downloadUrl: String,
        val size: Long,
    )

    data class ContentSummary(
        val versionCode: Long,
        val compatVersionCode: Long,
        val modelCount: Int,
    )

    sealed class MetaParse {
        data class Found(val meta: Meta) : MetaParse()
        data class Invalid(val reason: String) : MetaParse()
    }

    sealed class FetchResult {
        data class Updated(
            val meta: Meta,
            val json: String,
            val summary: ContentSummary,
        ) : FetchResult()

        data class NotModified(val meta: Meta) : FetchResult()
        data class Failed(val reason: String, val retryable: Boolean = false) : FetchResult()
    }

    fun buildRequestBody(): ByteArray {
        val json = """{"platform":"android","channel":"${HeyMelodyArtwork.CHANNEL}","versionCode":"${HeyMelodyArtwork.VERSION_CODE}"}"""
        return json.toByteArray(Charsets.UTF_8)
    }

    fun parseMetaResponse(rawJson: String): MetaParse {
        val root = runCatching { JSONObject(rawJson) }.getOrNull()
            ?: return MetaParse.Invalid("响应格式错误")
        val code = root.optInt("code", -1)
        if (code != 0 && code != 200) {
            return MetaParse.Invalid("业务码 $code")
        }
        val data = root.optJSONObject("data")
            ?: return MetaParse.Invalid("白名单元数据为空")
        val url = data.optString("downloadUrl").trim()
        if (!HeyMelodyArtwork.isApprovedCdnUrl(url)) {
            return MetaParse.Invalid("下载地址不受信任")
        }
        val size = data.optString("size").toLongOrNull() ?: data.optLong("size", 0L)
        if (size > MAX_WHITELIST) {
            return MetaParse.Invalid("白名单文件过大")
        }
        val version = data.optString("version").toLongOrNull() ?: data.optLong("version", 0L)
        val fileName = data.optString("fileName").trim()
        val id = data.optString("id").trim()
        return MetaParse.Found(
            Meta(
                id = id,
                version = version,
                fileName = fileName,
                downloadUrl = url,
                size = size,
            ),
        )
    }

    fun parseContentSummary(rawJson: String): ContentSummary? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val primary = root.optJSONArray("whiteList")
        val compat = root.optJSONArray("compatWhiteList")
        val list: JSONArray = when {
            primary != null && primary.length() > 0 -> primary
            compat != null && compat.length() > 0 -> compat
            else -> return null
        }
        var valid = 0
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            val name = item.optString("name").trim()
            if (id.length == 6 && id.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } && name.isNotEmpty()) {
                valid++
            }
        }
        if (valid == 0) return null
        return ContentSummary(
            versionCode = root.optLong("versionCode", 0L),
            compatVersionCode = root.optLong("compatVersionCode", 0L),
            modelCount = valid,
        )
    }

    fun fetch(
        key: String = HeyMelodyArtwork.DEFAULT_KEY,
        currentVersion: Long = 0L,
        force: Boolean = false,
        post: (String, ByteArray, Map<String, String>, Int) -> HeyMelodyArtwork.HttpReply = HeyMelodyArtwork::postJson,
        get: (String, Int) -> HeyMelodyArtwork.HttpReply = HeyMelodyArtwork::getCdn,
    ): FetchResult {
        val body = buildRequestBody()
        val metaReply = post(LATEST_URL, body, HeyMelodyArtwork.requestHeaders(key, body), MAX_META)
        val metaBytes = metaReply.bytes
            ?: return FetchResult.Failed(metaReply.status, retryable = metaReply.retryable)
        val meta = when (val parsed = parseMetaResponse(String(metaBytes, Charsets.UTF_8))) {
            is MetaParse.Found -> parsed.meta
            is MetaParse.Invalid -> return FetchResult.Failed("${metaReply.status} · ${parsed.reason}")
        }
        if (!force && currentVersion > 0L && meta.version > 0L && meta.version <= currentVersion) {
            return FetchResult.NotModified(meta)
        }
        val dlReply = get(meta.downloadUrl, MAX_WHITELIST)
        val dlBytes = dlReply.bytes
            ?: return FetchResult.Failed(dlReply.status, retryable = dlReply.retryable)
        val text = String(dlBytes, Charsets.UTF_8)
        val summary = parseContentSummary(text)
            ?: return FetchResult.Failed("白名单内容无效")
        return FetchResult.Updated(meta = meta, json = text, summary = summary)
    }
}
