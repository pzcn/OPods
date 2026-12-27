package dev.pedroz.opods

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/** Bluetooth retains these URIs across reboots and may request an icon after the earbuds disconnect. */
internal object BluetoothArtwork {
    private const val BASE = "content://${BuildConfig.APPLICATION_ID}.bluetoothart/"
    private val path = Regex("""([^/]+)/(main|left|right|case)\.png""")

    // Match the raw URI, including its authority. Do not decode escapes or accept extra components.
    private fun match(uri: String): MatchResult? {
        if (!uri.startsWith(BASE)) return null
        return path.matchEntire(uri.substring(BASE.length))?.takeIf { ArtworkParts.validKey(it.groupValues[1]) }
    }

    fun owns(uri: String): Boolean = match(uri) != null

    internal fun file(context: Context, uri: String): File? {
        val (key, part) = match(uri)?.destructured ?: return null
        val folder = File(context.noBackupFilesDir.canonicalFile, "bluetooth-art")
        return File(folder, "${key}_$part.png").takeIf { it.canonicalFile == it }
    }

    // Called off the main thread. Only re-encoded thumbnails are visible to the Bluetooth UI.
    @Synchronized
    fun prepare(context: Context, key: String, part: String): String? {
        val uri = "${BASE}$key/$part.png"
        return runCatching {
            val target = file(context, uri) ?: return null
            val source = when (part) {
                "main" -> ArtworkStore.notificationFile(context, key)
                else -> ArtworkStore.bluetoothPartFile(context, key, part)
            } ?: return null
            val revision = source.lastModified()
            if (revision > 0 && target.length() > 0 && target.lastModified() == revision) return uri
            val thumbnail = NotificationArtwork.thumbnail(source) ?: return null
            try {
                val folder = requireNotNull(target.parentFile)
                check(folder.isDirectory || folder.mkdirs())
                val temp = File.createTempFile("icon", ".tmp", folder)
                try {
                    temp.outputStream().use { check(thumbnail.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    temp.setLastModified(revision)
                    check(temp.renameTo(target))
                } finally {
                    temp.delete()
                }
            } finally {
                thumbnail.recycle()
            }
            uri
        }.getOrNull()
    }
}

class BluetoothArtworkProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri): String? = if (BluetoothArtwork.owns(uri.toString())) "image/png" else null

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        val file = BluetoothArtwork.file(requireNotNull(context), uri.toString())?.takeIf { it.isFile }
            ?: throw FileNotFoundException("No Bluetooth icon")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}
