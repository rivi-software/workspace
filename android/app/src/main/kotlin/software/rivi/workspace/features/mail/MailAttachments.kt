package software.rivi.workspace.features.mail

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import software.rivi.workspace.kit.api.ApiError
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.models.Attachment

/** Serves the attachments Mail downloaded to other apps, by a content address that lasts while they read it. */
class MailFileProvider : FileProvider()

/** A downloaded attachment, ready for a preview or another app. */
data class MailAttachmentFile(val file: File, val name: String, val contentType: String) {
    val isImage: Boolean get() = contentType.startsWith("image/")
}

/**
 * Attachments on the phone: downloaded into the app's cache (`cache/mail_attachments`, which `mail_file_paths.xml`
 * shares through [MailFileProvider]), each under its own name in a folder of its own, kept for a day.
 */
object MailAttachments {
    const val FOLDER = "mail_attachments"
    private val KEEP: Duration = Duration.ofDays(1)

    fun authority(context: Context): String = "${context.packageName}.mail.files"

    /** Downloads [attachment] through its signed link into the cache, under its own name. */
    suspend fun download(context: Context, client: WorkspaceClient, attachment: Attachment): MailAttachmentFile {
        val root = File(context.cacheDir, FOLDER)
        withContext(Dispatchers.IO) {
            root.mkdirs()
            prune(root, Instant.now())
        }
        val url = client.resolve(attachment.url) ?: throw ApiError.BadResponse(0)
        val downloaded = client.download(url, directory = root)
        val named =
            withContext(Dispatchers.IO) {
                val name = safeName(attachment.filename)
                val wanted = File(downloaded.file.parentFile, name)
                if (name != downloaded.file.name && downloaded.file.renameTo(wanted)) wanted else downloaded.file
            }
        return MailAttachmentFile(named, attachment.filename, attachment.contentType.ifEmpty { downloaded.contentType ?: "application/octet-stream" })
    }

    /** A file name without a path in it. */
    fun safeName(filename: String): String {
        val flat = filename.replace('/', '-').replace('\\', '-').trim()
        return if (flat.isEmpty() || flat == "." || flat == "..") "attachment" else flat
    }

    /** Removes downloads older than a day, so the cache does not keep every file ever opened. */
    internal fun prune(root: File, now: Instant) {
        root.listFiles()?.forEach { folder ->
            if (Instant.ofEpochMilli(folder.lastModified()).plus(KEEP).isBefore(now)) folder.deleteRecursively()
        }
    }

    private fun uri(context: Context, file: MailAttachmentFile): Uri = FileProvider.getUriForFile(context, authority(context), file.file)

    /** Opens the file in the app that reads its kind; the share sheet when none does. */
    fun openExternally(context: Context, file: MailAttachmentFile) {
        val uri = uri(context, file)
        val view =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, file.contentType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(Intent.createChooser(view, file.name))
        } catch (_: ActivityNotFoundException) {
            share(context, file)
        }
    }

    /** The system's share sheet for the file. */
    fun share(context: Context, file: MailAttachmentFile) {
        val uri = uri(context, file)
        val send =
            Intent(Intent.ACTION_SEND)
                .setType(file.contentType)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(file.name, uri)
        try {
            context.startActivity(Intent.createChooser(send, file.name))
        } catch (_: ActivityNotFoundException) {
            // Nothing on the phone takes a file.
        }
    }

    /** The image, scaled down to about [maxSide] pixels on its longer side, off the main thread; null if it does not decode. */
    suspend fun decode(file: File, maxSide: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
}
