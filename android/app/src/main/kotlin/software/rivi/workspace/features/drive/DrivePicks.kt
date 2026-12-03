package software.rivi.workspace.features.drive

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.InputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A file the person picked for upload, read straight from its provider (the photo picker, the documents app) as it goes
 * up, with no copy on the phone. The read grant the picker gave lasts while the app's task does, which covers a retry.
 */
data class DrivePick(val uri: Uri, val name: String, val size: Long, val contentType: String) {
    fun source(resolver: ContentResolver): DriveUploadSource =
        object : DriveUploadSource {
            override val name: String = this@DrivePick.name
            override val contentType: String = this@DrivePick.contentType
            override val size: Long = this@DrivePick.size

            override fun open(): InputStream =
                try {
                    resolver.openInputStream(uri)
                } catch (_: Exception) {
                    null
                } ?: throw DrivePickError("$name could not be read.")
        }
}

object DrivePicks {
    /**
     * The picks for the chosen items, their names, sizes and types from the provider: a photo without a name gets one
     * from the moment ("Photo 2026-12-03 101500.jpg"), as on the iPhone. An item that cannot be read is left out and
     * named in [failed].
     */
    suspend fun resolve(context: Context, uris: List<Uri>, media: Boolean, failed: (String) -> Unit): List<DrivePick> =
        withContext(Dispatchers.IO) {
            uris.mapNotNull { uri ->
                try {
                    pick(context.contentResolver, uri, media)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failed(error.message ?: "That item could not be read.")
                    null
                }
            }
        }

    private fun pick(resolver: ContentResolver, uri: Uri, media: Boolean): DrivePick {
        var name: String? = null
        var size: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameColumn >= 0 && !cursor.isNull(nameColumn)) name = cursor.getString(nameColumn)
                if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) size = cursor.getLong(sizeColumn)
            }
        }
        val type = resolver.getType(uri)?.takeIf { it.isNotBlank() }
        val named = named(name, type, media)
        val contentType = type ?: DriveFiles.mimeType(named)
        // A provider that does not say the length: count it, since the upload's way depends on it.
        val length = size?.takeIf { it >= 0 } ?: count(resolver, uri)
        return DrivePick(uri, named, length, contentType)
    }

    /** The provider's name, with an extension from the type where it has none; else one made from the moment. */
    fun named(name: String?, type: String?, media: Boolean, now: LocalDateTime = LocalDateTime.now()): String {
        val ext = type?.let { android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        val given = name?.trim()?.takeIf { it.isNotEmpty() }
        if (given != null) {
            return if (DriveNames.extensionOf(given).isEmpty() && ext != null) "$given.$ext" else given
        }
        val what = if (!media) "File" else if (type?.startsWith("video/") == true) "Video" else "Photo"
        val stamp = now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss"))
        return "$what $stamp.${ext ?: "bin"}"
    }

    private fun count(resolver: ContentResolver, uri: Uri): Long {
        val input = resolver.openInputStream(uri) ?: throw DrivePickError("That item could not be read.")
        return input.use { stream ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
            }
            total
        }
    }
}
