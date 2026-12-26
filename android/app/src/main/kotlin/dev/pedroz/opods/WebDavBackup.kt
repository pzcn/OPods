package dev.pedroz.opods

import android.util.Xml
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import java.util.concurrent.TimeUnit

internal class DavFile private constructor(val name: String, val created: Long) {
    companion object {
        private val pattern = Regex("""OPods-(\d{8}-\d{6})-[0-9a-f]{8}\.opods""")
        private val time = DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)

        fun from(name: String): DavFile? {
            val stamp = pattern.matchEntire(name)?.groupValues?.get(1) ?: return null
            val date = runCatching { LocalDateTime.parse(stamp, time) }.getOrNull() ?: return null
            return DavFile(name, date.toInstant(ZoneOffset.UTC).toEpochMilli())
        }
    }
}

internal class WebDavBackup(private val account: DavAccount, private val client: OkHttpClient = http) {
    private companion object {
        val http by lazy {
            OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                .callTimeout(60, TimeUnit.SECONDS).connectTimeout(12, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
        }
        val properties = """<D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/></D:prop></D:propfind>"""
            .toRequestBody("application/xml; charset=utf-8".toMediaType())
    }

    private val root: HttpUrl = account.url.trim().toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
    }?.newBuilder()?.addPathSegment("")?.build() ?: throw BackupFailure("davUrl")
    private val folder = root.newBuilder().addPathSegment("OPods").addPathSegment("").build()

    init {
        if (account.user.isBlank() || ':' in account.user || account.password.isEmpty() ||
            account.passphrase.length < 8 || account.passphrase == account.password) throw BackupFailure("davFields")
    }

    private fun request(url: HttpUrl) = Request.Builder().url(url)
        .header("Authorization", Credentials.basic(account.user, account.password, Charsets.UTF_8))
        .header("Cache-Control", "no-store")

    private fun execute(
        builder: Request.Builder, vararg accepted: Int, limit: Int = 0,
    ): ByteArray? {
        client.newCall(builder.build()).execute().use { response ->
            if (response.code !in accepted) throw BackupFailure(when (response.code) {
                401, 403 -> "davAuth"
                404, 409 -> "davPath"
                in 300..399 -> "davRedirect"
                507 -> "davSpace"
                else -> "davRequest"
            })
            if (response.code == 404) return null
            if (limit == 0) return ByteArray(0)
            return response.body.byteStream().readBounded(limit)
        }
    }

    private fun query(url: HttpUrl, depth: Int) =
        request(url).header("Depth", depth.toString()).method("PROPFIND", properties)

    fun test() {
        val bytes = execute(query(root, 0), 207, limit = 512 * 1024) ?: throw IOException()
        parse(bytes)
    }

    fun list(): List<DavFile> {
        val bytes = execute(query(folder, 1), 207, 404, limit = 4 * 1024 * 1024) ?: return emptyList()
        return parse(bytes)
    }

    private fun parse(bytes: ByteArray): List<DavFile> {
        val entries = mutableMapOf<String, DavFile>()
        try {
            val xml = Xml.newPullParser()
            xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            xml.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            xml.setInput(bytes.inputStream(), null)
            require(xml.nextTag() == XmlPullParser.START_TAG && xml.name == "multistatus" && xml.namespace == "DAV:")
            var closed = false
            var response = false
            var file: DavFile? = null
            var success = false
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                require(xml.depth <= 32)
                val start = xml.eventType == XmlPullParser.START_TAG
                val end = xml.eventType == XmlPullParser.END_TAG
                if (!start && !end) continue
                require(!closed)
                if (xml.namespace != "DAV:") continue
                when {
                    xml.depth == 1 && end && xml.name == "multistatus" -> closed = true
                    xml.depth == 2 && start -> {
                        response = xml.name == "response"
                        success = true
                        file = null
                    }
                    xml.depth == 2 && end && response -> {
                        if (success) file?.let { entries[it.name] = it }
                        response = false
                    }
                    response && xml.depth == 3 && start && xml.name == "status" ->
                        success = xml.nextText().trim().substringAfter(' ').startsWith("2")
                    response && xml.depth == 3 && start && xml.name == "href" -> {
                        // Never send credentials to a server-provided URL. Accept only a direct
                        // child of the configured folder and rebuild each request from its name.
                        val href = folder.resolve(xml.nextText().trim()) ?: continue
                        val name = href.pathSegments.last()
                        if (href == folder.newBuilder().addPathSegment(name).build()) file = DavFile.from(name)
                    }
                }
            }
            require(closed)
        } catch (_: Exception) {
            throw BackupFailure("davResponse")
        }
        return entries.values.sortedByDescending { it.created }
    }

    fun upload(archive: ByteArray) {
        val sealed = CloudArchive.seal(archive, account.passphrase)
        // A missing collection is normal on a new account. Never create folders while browsing.
        if (execute(query(folder, 0), 207, 404) == null) {
            execute(request(folder).method("MKCOL", null), 201, 405)
        }
        val file = folder.newBuilder().addPathSegment(BackupArchive.fileName()).build()
        execute(request(file).header("If-None-Match", "*")
            .put(sealed.toRequestBody("application/octet-stream".toMediaType())), 200, 201, 204)
    }

    fun download(file: DavFile): BackupSnapshot {
        val url = folder.newBuilder().addPathSegment(file.name).build()
        val sealed = execute(request(url).get(), 200, limit = BackupArchive.LIMIT + 128) ?: throw IOException()
        return BackupArchive.read(CloudArchive.open(sealed, account.passphrase).inputStream())
    }

    fun delete(file: DavFile) {
        val url = folder.newBuilder().addPathSegment(file.name).build()
        execute(request(url).delete(), 200, 204)
    }
}
