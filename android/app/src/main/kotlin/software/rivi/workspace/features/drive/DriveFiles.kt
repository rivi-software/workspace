package software.rivi.workspace.features.drive

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import software.rivi.workspace.kit.api.DownloadedFile

/** A file on this phone: a download kept under its node's name, for opening, sharing or saving. */
data class DriveLocalFile(val path: String, val name: String, val contentType: String?) {
    val file: File get() = File(path)

    /** The type to hand another app: the answer's own, else the one the name says. */
    val mimeType: String
        get() = contentType?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() && it != "application/octet-stream" }
            ?: DriveFiles.mimeType(name)
}

/**
 * The feature's corner of the app's cache: downloads kept under their node's name in a folder per node, so the app that
 * opens or receives one sees the right name and type. They go out through the app's `FileProvider`
 * (`${applicationId}.files`, `res/xml/file_paths.xml`), which exposes the cache and nothing else. The system clears the
 * cache when it needs the room.
 */
object DriveFiles {
    private fun root(context: Context): File = File(context.cacheDir, "drive")

    /** Where the client writes a download before [keep] names it. */
    fun downloads(context: Context): File = File(root(context), "downloads").apply { mkdirs() }

    /** Moves a download under the node's name, replacing an earlier copy. */
    suspend fun keep(context: Context, download: DownloadedFile, nodeId: String, name: String): DriveLocalFile =
        withContext(Dispatchers.IO) {
            val folder = File(root(context), "nodes/${DriveNames.safe(nodeId)}")
            folder.deleteRecursively()
            if (!folder.mkdirs()) throw IOException("Could not keep the file")
            val destination = File(folder, DriveNames.safe(name))
            moveFile(download.file, destination)
            download.file.parentFile?.delete()
            DriveLocalFile(destination.path, name, download.contentType)
        }

    /** Moves a kept download beside itself under a new name, after a rename. */
    suspend fun rename(file: DriveLocalFile, name: String): DriveLocalFile =
        withContext(Dispatchers.IO) {
            val destination = File(file.file.parentFile, DriveNames.safe(name))
            if (destination.path != file.path) moveFile(file.file, destination)
            DriveLocalFile(destination.path, name, file.contentType)
        }

    private fun moveFile(from: File, to: File) {
        if (to.exists()) to.delete()
        if (from.renameTo(to)) return
        from.copyTo(to, overwrite = true)
        from.delete()
    }

    /** The media type the name's extension says, else bytes. */
    fun mimeType(name: String): String {
        val ext = DriveNames.extensionOf(name)
        if (ext.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun uri(context: Context, file: DriveLocalFile): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file.file)

    /**
     * Opens the file in the app the person picks for its type. Answers the words to show when no app on the phone opens
     * it.
     */
    fun open(context: Context, file: DriveLocalFile): String? {
        val uri = uri(context, file)
        val intent =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, file.mimeType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            context.startActivity(Intent.createChooser(intent, "Open ${file.name}"))
            null
        } catch (_: ActivityNotFoundException) {
            "No app on this phone opens this kind of file. Share it, or save it to the phone."
        }
    }

    /** Hands the file to the system's share sheet. */
    fun share(context: Context, file: DriveLocalFile) {
        val uri = uri(context, file)
        val intent =
            Intent(Intent.ACTION_SEND)
                .setType(file.mimeType)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The share sheet's preview reads the file through the clip.
        intent.clipData = ClipData.newRawUri(file.name, uri)
        try {
            context.startActivity(Intent.createChooser(intent, null))
        } catch (_: ActivityNotFoundException) {
            // No share sheet at all: nothing to hand it to.
        }
    }

    /** Copies the file to where the person chose with the system's save picker. */
    suspend fun saveTo(context: Context, file: DriveLocalFile, target: Uri) {
        withContext(Dispatchers.IO) {
            val output = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("Could not save the file")
            output.use { out -> file.file.inputStream().use { it.copyTo(out) } }
        }
    }
}
