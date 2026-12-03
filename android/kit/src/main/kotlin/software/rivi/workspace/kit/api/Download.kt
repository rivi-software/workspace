package software.rivi.workspace.kit.api

import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A file the client downloaded to a temporary location; move it where it belongs. */
public data class DownloadedFile(
    public val file: File,
    public val contentType: String?,
    public val suggestedFilename: String?,
)

/**
 * Writes an answer's body to a new folder of its own, so two files of one name never meet, and
 * removes what it wrote when the copy fails or is cancelled.
 */
internal suspend fun save(
    response: HttpStreamingResponse,
    directory: File?,
    name: String,
    onProgress: ((Long, Long?) -> Unit)?,
): File {
    val root = directory ?: File(System.getProperty("java.io.tmpdir"))
    val folder = File(root, UUID.randomUUID().toString())
    if (!folder.mkdirs()) throw IOException("Could not make a folder for the download")
    val file = File(folder, name)
    val total = response.headers["Content-Length"]?.toLongOrNull()
    try {
        file.outputStream().use { out ->
            val buffer = ByteArray(64 * 1024)
            var written = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = response.body.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                written += read
                onProgress?.invoke(written, total)
            }
        }
    } catch (error: Throwable) {
        folder.deleteRecursively()
        throw error
    }
    return file
}

/**
 * The name an answer suggests for its file: `Content-Disposition`'s `filename*` (RFC 5987), else
 * its `filename`, else the address's last segment; never a path.
 */
internal fun suggestedFilename(disposition: String?, url: URI): String? {
    val fromHeader = disposition?.let(::dispositionFilename)
    val fromUrl = url.path?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }
    return (fromHeader ?: fromUrl)?.let(::safeFilename)
}

private fun dispositionFilename(header: String): String? {
    val parameters =
        header.split(';').drop(1).mapNotNull { piece ->
            val equals = piece.indexOf('=')
            if (equals < 0) null else piece.substring(0, equals).trim().lowercase() to piece.substring(equals + 1).trim()
        }.toMap()
    parameters["filename*"]?.let { extended ->
        val quote = extended.indexOf("''")
        if (quote >= 0) {
            val charset = extended.substring(0, quote).ifEmpty { "UTF-8" }
            try {
                return URLDecoder.decode(extended.substring(quote + 2).replace("+", "%2B"), charset)
            } catch (_: Exception) {
                // An encoding this runtime does not know: the plain `filename` follows.
            }
        }
    }
    return parameters["filename"]?.removeSurrounding("\"")?.replace("\\\"", "\"")?.takeIf { it.isNotEmpty() }
}

private fun safeFilename(name: String): String? {
    val flat = name.replace('/', '_').replace('\\', '_').trim()
    return flat.takeUnless { it.isEmpty() || it == "." || it == ".." }
}
