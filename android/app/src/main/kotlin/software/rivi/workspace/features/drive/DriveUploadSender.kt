package software.rivi.workspace.features.drive

import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.SINGLE_UPLOAD_LIMIT
import software.rivi.workspace.kit.api.endpoints.abortUpload
import software.rivi.workspace.kit.api.endpoints.finishUpload
import software.rivi.workspace.kit.api.endpoints.startUpload
import software.rivi.workspace.kit.api.endpoints.upload
import software.rivi.workspace.kit.api.endpoints.uploadPart
import software.rivi.workspace.kit.models.DriveRow
import software.rivi.workspace.kit.models.UploadedPart

/** A file on its way up: its name, type and length, and a way to read its bytes from the start. */
interface DriveUploadSource {
    val name: String
    val contentType: String
    val size: Long

    /** A new stream of the bytes; the caller closes it. Blocking, so called off the main thread. */
    fun open(): InputStream
}

/** A pick that could not be read, in the person's words (never a "could not reach the workspace"). */
class DrivePickError(message: String) : Exception(message)

/**
 * Sends one file: in one request up to [SINGLE_UPLOAD_LIMIT], else in the parts the server asks for (16 MiB), read one
 * part at a time so a large file never sits in memory whole, with the upload aborted when a part fails or the person
 * cancels. [progress] hears 0 to 1 as the parts go up, in the caller's context.
 */
object DriveUploadSender {
    /** The part size when a server names none it can be read in. */
    const val FALLBACK_PART_SIZE: Int = 16 * 1024 * 1024

    suspend fun send(
        source: DriveUploadSource,
        folderId: String,
        client: WorkspaceClient,
        singleLimit: Long = SINGLE_UPLOAD_LIMIT,
        progress: (Float) -> Unit = {},
    ): DriveRow {
        if (source.size <= singleLimit) {
            val data = withContext(Dispatchers.IO) { source.open().use { it.readBytes() } }
            val row = client.upload(data, folderId, source.name, source.contentType)
            progress(1f)
            return row
        }
        val start = client.startUpload(folderId, source.name, source.size, source.contentType)
        try {
            val partSize = start.partSize.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt() ?: FALLBACK_PART_SIZE
            val parts = mutableListOf<UploadedPart>()
            withContext(Dispatchers.IO) { source.open() }.use { input ->
                var sent = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val chunk = withContext(Dispatchers.IO) { readPart(input, partSize) } ?: break
                    parts += client.uploadPart(start.id, parts.size + 1, chunk)
                    sent += chunk.size
                    progress((sent.toDouble() / source.size.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f))
                }
            }
            return client.finishUpload(start.id, parts)
        } catch (error: Throwable) {
            // Outside the cancellation, which would stop the abort's own request too.
            withContext(NonCancellable) {
                try {
                    client.abortUpload(start.id)
                } catch (_: Exception) {
                    // The server lets an abandoned upload go after a day on its own.
                }
            }
            throw error
        }
    }

    /** Up to [size] bytes, fewer only at the end; null once nothing is left. */
    fun readPart(input: InputStream, size: Int): ByteArray? {
        val buffer = ByteArray(size)
        var filled = 0
        while (filled < size) {
            val read = input.read(buffer, filled, size - filled)
            if (read < 0) break
            filled += read
        }
        return when (filled) {
            0 -> null
            size -> buffer
            else -> buffer.copyOf(filled)
        }
    }
}
