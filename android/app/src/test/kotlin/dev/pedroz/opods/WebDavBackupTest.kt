package dev.pedroz.opods

import android.app.Application
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WebDavBackupTest {
    private val root = "https://example.invalid/cloud/backups/"
    private val folder = "${root}OPods/"
    private val account = DavAccount(root, "测试", "test-password", "test-archive-password")
    private val old = "OPods-20250102-000000-11111111.opods"
    private val latest = "OPods-20261226-084900-abcdef01.opods"
    private val other = "OPods-20241225-084900-22222222.opods"

    // The application interceptor supplies every response. It never calls proceed or opens a socket.
    private fun dav(
        config: DavAccount = account,
        reply: (Request) -> Response,
    ): WebDavBackup {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val login = "${config.user}:${config.password}".encodeToByteArray()
            assertEquals("Basic " + Base64.getEncoder().encodeToString(login), request.header("Authorization"))
            assertEquals("no-store", request.header("Cache-Control"))
            assertEquals("example.invalid", request.url.host)
            reply(request)
        }.build()
        return WebDavBackup(config, client)
    }

    private fun Request.respond(code: Int, payload: ByteArray = ByteArray(0)): Response = Response.Builder()
        .request(this).protocol(Protocol.HTTP_1_1).code(code).message("Mock")
        .body(payload.toResponseBody()).build()

    private fun Request.payload() = Buffer().also { requireNotNull(body).writeTo(it) }.readByteArray()

    private fun failure(code: String, action: () -> Unit) {
        assertEquals(code, assertThrows(BackupFailure::class.java) { action() }.code)
    }

    @Test fun propfindUsesTheConfiguredRootAndOnlyListsValidDirectBackupFiles() {
        val entries = listOf(
            folder, "$folder$old", "/cloud/backups/OPods/$latest", latest,
            "https://elsewhere.invalid/cloud/backups/OPods/$other", "../$other",
            "subfolder/$other", "$other/", "$other?download", "$other#preview",
            "OPods-20250229-000000-12345678.opods", "document.json",
        )
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:" xmlns:x="example">
            ${entries.joinToString("") { "<d:response><d:href>$it</d:href></d:response>" }}
            <x:response><d:href>$other</d:href></x:response>
            <d:response><d:href>$other</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response>
            <d:response><x:href>$other</x:href></d:response>
            </d:multistatus>"""
        val requests = mutableListOf<Pair<String, String?>>()
        val server = dav { request ->
            assertEquals("PROPFIND", request.method)
            assertTrue(request.payload().decodeToString().contains("resourcetype"))
            requests += request.url.toString() to request.header("Depth")
            request.respond(207, xml.encodeToByteArray())
        }
        server.test()
        val files = server.list()
        assertEquals(listOf(root to "0", folder to "1"), requests)
        assertEquals(listOf(latest, old), files.map { it.name })
        assertEquals(Instant.parse("2026-12-26T08:49:00Z").toEpochMilli(), files.first().created)
    }

    @Test fun firstUploadCreatesDirectoryThenRestoresAndDeletesOnlyThatFile() {
        val context: Application = RuntimeEnvironment.getApplication()
        context.prefs().edit().putString("theme", "dark").apply()
        val original = BackupArchive.capture(context)
        val methods = mutableListOf<String>()
        lateinit var file: DavFile
        lateinit var uploaded: ByteArray
        val server = dav { request ->
            methods += request.method
            when (request.method) {
                "PROPFIND" -> {
                    assertEquals(folder, request.url.toString())
                    assertEquals("0", request.header("Depth"))
                    request.respond(404)
                }
                "MKCOL" -> {
                    assertEquals(folder, request.url.toString())
                    request.respond(201)
                }
                "PUT" -> {
                    file = requireNotNull(DavFile.from(request.url.pathSegments.last()))
                    assertEquals(folder + file.name, request.url.toString())
                    assertEquals("*", request.header("If-None-Match"))
                    uploaded = request.payload()
                    assertFalse(uploaded.contentEquals(original))
                    request.respond(201)
                }
                "GET" -> {
                    assertEquals(folder + file.name, request.url.toString())
                    request.respond(200, uploaded)
                }
                "DELETE" -> {
                    assertEquals(folder + file.name, request.url.toString())
                    request.respond(204)
                }
                else -> error("Unexpected request")
            }
        }
        server.upload(original)
        context.prefs().edit().putString("theme", "light").apply()
        val downloaded = server.download(file)
        assertEquals("light", context.prefs().getString("theme", null))
        BackupArchive.restore(context, downloaded, replace = true)
        assertEquals("dark", context.prefs().getString("theme", null))
        server.delete(file)
        assertEquals(listOf("PROPFIND", "MKCOL", "PUT", "GET", "DELETE"), methods)
    }

    @Test fun credentialsAndPathsAreCheckedBeforeAnyRequest() {
        for (url in listOf("http://example.invalid/", "https://user@example.invalid/", "$root?key=value", "$root#file")) {
            failure("davUrl") { dav(DavAccount(url, "test", "pass", "test-archive")) { error("Unexpected request") } }
        }
        for (bad in listOf(
            DavAccount(root, "", "pass", "test-archive"),
            DavAccount(root, "a:b", "pass", "test-archive"),
            DavAccount(root, "test", "pass", "short"),
            DavAccount(root, "test", "test-archive", "test-archive"),
        )) {
            failure("davFields") { dav(bad) { error("Unexpected request") } }
        }
    }

    @Test fun missingDirectoryStaysReadOnlyAndErrorsSurfaceWithoutRetry() {
        val missing = dav {
            assertEquals("PROPFIND", it.method)
            it.respond(404)
        }
        assertTrue(missing.list().isEmpty())
        failure("davPath") { missing.test() }
        for ((status, code) in mapOf(401 to "davAuth", 403 to "davAuth", 302 to "davRedirect",
            409 to "davPath", 507 to "davSpace", 500 to "davRequest")) {
            var requests = 0
            failure(code) { dav { requests++; it.respond(status) }.list() }
            assertEquals(1, requests)
        }
        for (xml in listOf("<html/>", "<multistatus/>", "<multistatus xmlns=\"DAV:\">")) {
            failure("davResponse") { dav { it.respond(207, xml.encodeToByteArray()) }.list() }
        }
        failure("backupTooLarge") { dav { it.respond(207, ByteArray(512 * 1024 + 1)) }.test() }
        val item = requireNotNull(DavFile.from(old))
        failure("backupInvalid") { dav { it.respond(200, "unrelated".encodeToByteArray()) }.download(item) }
        failure("davAuth") { dav { it.respond(403) }.delete(item) }
    }
}
