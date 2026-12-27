package dev.pedroz.opods

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BluetoothArtworkTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val authority = "${BuildConfig.APPLICATION_ID}.bluetoothart"
    private val key = "06E010_1"

    private fun image(file: File, color: Int) {
        val bitmap = Bitmap.createBitmap(360, 180, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }

    private fun cache(default: Boolean = false): File {
        val root = app.filesDir.resolve("artwork").apply { mkdirs() }
        val source = root.resolve("${key}_1234.img")
        image(source, Color.BLUE)
        val entry = JSONObject().put("source", "heymelody").put("role", "detailImageRes")
            .put("verifiedColor", true).put("defaultImage", default).put("path", source.path)
        root.resolve("meta.json").writeText(JSONObject().put(key, entry).toString())
        return source
    }

    @Test fun onlyThePrivilegedBluetoothUiCanOpenPublishedThumbnailsReadOnly() {
        val info = app.packageManager.getProviderInfo(ComponentName(app, BluetoothArtworkProvider::class.java), 0)
        assertEquals(authority, info.authority)
        assertEquals("android.permission.BLUETOOTH_PRIVILEGED", info.readPermission)
        assertEquals(info.readPermission, info.writePermission)
        assertFalse(info.grantUriPermissions)
        val provider = Robolectric.setupContentProvider(BluetoothArtworkProvider::class.java, authority)
        val source = cache()
        val value = requireNotNull(BluetoothArtwork.prepare(app, key, "main"))
        assertEquals("content://$authority/$key/main.png", value)
        assertEquals(value, BluetoothArtwork.prepare(app, key, "main"))
        val uri = Uri.parse(value)
        java.nio.file.Files.delete(source.toPath())
        assertEquals("image/png", provider.getType(uri))
        val bitmap = ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(uri, "r")).use {
            requireNotNull(BitmapFactory.decodeStream(it))
        }
        assertEquals(192, bitmap.width)
        assertEquals(192, bitmap.height)
        assertEquals(Color.TRANSPARENT, bitmap.getPixel(0, 0))
        assertEquals(Color.BLUE, bitmap.getPixel(96, 96))
        for (mode in listOf("w", "rw", "rwt", "wa")) {
            assertThrows(FileNotFoundException::class.java) { provider.openFile(uri, mode) }
        }
        assertThrows(FileNotFoundException::class.java) {
            provider.openFile(Uri.parse("content://$authority/$key/right.png"), "r")
        }
    }

    @Test fun onlyUsesRealMatchingImagesAndNeverSubstitutesTheMainIconForAPart() {
        cache(default = true)
        assertNull(BluetoothArtwork.prepare(app, key, "main"))
        val source = cache()
        assertNull(BluetoothArtwork.prepare(app, "06E010_2", "main"))
        assertNull(BluetoothArtwork.prepare(app, key, "case"))
        image(File("${source.path}.left"), Color.RED)
        assertNull(BluetoothArtwork.prepare(app, key, "right"))
        assertEquals("content://$authority/$key/left.png", BluetoothArtwork.prepare(app, key, "left"))
        source.writeText("invalid image")
        assertNull(BluetoothArtwork.prepare(app, key, "main"))
    }

    @Test fun rejectsTraversalNonCanonicalKeysAndUnrelatedAuthorities() {
        val base = "content://$authority/"
        for (part in listOf("main", "left", "right", "case")) {
            assertTrue(BluetoothArtwork.owns("${base}06E010_0/$part.png"))
            assertTrue(BluetoothArtwork.owns("${base}06E010_255/$part.png"))
        }
        for (path in listOf("06E010/main.png", "06E010_256/main.png", "06E010_01/main.png",
            "../$key/main.png", "$key/../../secret.png", "$key/%2fmain.png", "$key/main.png?x",
            "$key/main.png#fragment", "$key/../$key/main.png", "$key/unknown.png", "$key/main.jpg")) {
            assertFalse(path, BluetoothArtwork.owns(base + path))
        }
        assertFalse(BluetoothArtwork.owns("content://$authority.other/$key/main.png"))
        assertFalse(BluetoothArtwork.owns("file://$authority/$key/main.png"))
    }
}
