package software.rivi.workspace.features.mail

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reading what the system's pickers hand the composer. */
object MailComposeFiles {
    /** A picked file's name and size as its provider tells them, before a byte is read. */
    suspend fun describe(context: Context, uri: Uri): Pair<String, Long?> =
        withContext(Dispatchers.IO) {
            var name: String? = null
            var size: Long? = null
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameColumn >= 0 && !cursor.isNull(nameColumn)) name = cursor.getString(nameColumn)
                    if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) size = cursor.getLong(sizeColumn)
                }
            }
            (name ?: uri.lastPathSegment ?: "file") to size
        }

    /** Reads a picked file's bytes off the main thread, at most [limit] of them; past that it fails. */
    suspend fun read(context: Context, uri: Uri, name: String, limit: Long): MailPickedFile =
        withContext(Dispatchers.IO) {
            val type = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val bytes =
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > limit) throw IOException("Too large")
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                } ?: throw IOException("Unreadable")
            MailPickedFile(name, type, bytes)
        }
}
