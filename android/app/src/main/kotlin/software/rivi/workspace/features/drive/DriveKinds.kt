package software.rivi.workspace.features.drive

import java.util.Locale
import kotlin.math.roundToLong
import software.rivi.workspace.kit.models.DriveRole
import software.rivi.workspace.kit.models.DriveRow
import software.rivi.workspace.kit.models.DriveView

/**
 * A node's kind as the console tells it (`fileKind` in `app/lib/drive/drive.ts`): the content type first, the name's
 * extension second, so every client shows one icon for one file.
 */
enum class DriveFileKind(val label: String) {
    Folder("Folder"),
    Image("Image"),
    Audio("Audio"),
    Video("Video"),
    Pdf("PDF"),
    Text("Text"),
    Code("Code"),
    Archive("Archive"),
    Document("Document"),
    Sheet("Spreadsheet"),
    Slides("Presentation"),
    File("File"),
    ;

    companion object {
        fun of(row: DriveRow): DriveFileKind = classify(row.contentType, row.name, row.isFolder)

        fun classify(contentType: String, name: String, isFolder: Boolean): DriveFileKind {
            if (isFolder) return Folder
            val type = contentType.lowercase(Locale.ROOT)
            val ext = DriveNames.extensionOf(name)
            return when {
                type.startsWith("image/") -> Image
                type.startsWith("audio/") -> Audio
                type.startsWith("video/") -> Video
                type == "application/pdf" -> Pdf
                type in ARCHIVE_TYPES || ext in ARCHIVE_EXTENSIONS -> Archive
                DOCUMENT_MARKERS.any { it in type } -> Document
                SHEET_MARKERS.any { it in type } || type == "text/csv" -> Sheet
                SLIDES_MARKERS.any { it in type } -> Slides
                type in CODE_TYPES || ext in CODE_EXTENSIONS -> Code
                type.startsWith("text/") -> Text
                else -> File
            }
        }

        private val ARCHIVE_TYPES =
            setOf(
                "application/zip", "application/gzip", "application/x-tar", "application/x-7z-compressed",
                "application/vnd.rar", "application/x-bzip2",
            )
        private val ARCHIVE_EXTENSIONS = setOf("zip", "gz", "tgz", "tar", "7z", "rar", "bz2")
        private val DOCUMENT_MARKERS = listOf("wordprocessingml", "msword", "opendocument.text", "apple.pages", "rtf")
        private val SHEET_MARKERS = listOf("spreadsheetml", "ms-excel", "opendocument.spreadsheet", "apple.numbers")
        private val SLIDES_MARKERS = listOf("presentationml", "ms-powerpoint", "opendocument.presentation", "apple.keynote")
        private val CODE_TYPES =
            setOf(
                "text/javascript", "text/typescript", "text/css", "text/html", "text/x-python", "text/x-shellscript",
                "application/json", "application/xml", "application/yaml", "application/sql", "application/javascript",
            )
        private val CODE_EXTENSIONS = setOf("js", "ts", "tsx", "jsx", "py", "sh", "sql", "json", "xml", "yaml", "yml", "css", "html")
    }
}

/** Names and sizes as the console writes them. */
object DriveNames {
    /** "report.pdf" gives "pdf"; "notes" and ".env" give "", as the console's `extensionOf`. */
    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return ""
        return name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    /** A name the file system takes: no slash, no colon, never empty or a dot alone. */
    fun safe(name: String): String {
        val cleaned = name.replace('/', '_').replace(':', '_').replace('\\', '_').trim()
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") "file" else cleaned
    }

    /**
     * A size in decimal units as the iPhone app's file style writes it: "Zero KB", "512 bytes", "12 KB", "1.2 MB",
     * "3.4 GB".
     */
    fun bytes(count: Long, locale: Locale = Locale.getDefault()): String {
        if (count <= 0) return "Zero KB"
        if (count < 1000) return if (count == 1L) "1 byte" else "$count bytes"
        val kilobytes = count / 1000.0
        if (kilobytes < 999.5) return "${kilobytes.roundToLong()} KB"
        var value = kilobytes / 1000.0
        var unit = 0
        while (value >= 999.95 && unit < UNITS.lastIndex) {
            value /= 1000.0
            unit += 1
        }
        return String.format(locale, "%.1f %s", value, UNITS[unit])
    }

    private val UNITS = listOf("MB", "GB", "TB")

    /** Where a node sits as the person sees it: "My Drive / Contracts", or "Shared with me / ..." for another's. */
    fun trail(role: DriveRole?, crumbs: List<String>): String {
        val top = if (role == DriveRole.Owner) "My Drive" else "Shared with me"
        return (listOf(top) + crumbs).joinToString(" / ")
    }
}

/** The views the root offers, in the sidebar's order. */
val DRIVE_VIEWS: List<DriveView> = listOf(DriveView.Mine, DriveView.Shared, DriveView.Recent, DriveView.Starred, DriveView.Trash)

val DriveView.title: String
    get() =
        when (this) {
            DriveView.Mine -> "My Drive"
            DriveView.Shared -> "Shared with me"
            DriveView.Recent -> "Recent"
            DriveView.Starred -> "Starred"
            DriveView.Trash -> "Trash"
            else -> raw.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }

val DriveRole.title: String
    get() =
        when (this) {
            DriveRole.Owner -> "Owner"
            DriveRole.Editor -> "Can edit"
            DriveRole.Viewer -> "Can view"
            else -> raw.replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
