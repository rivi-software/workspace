package software.rivi.workspace.features.drive

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import software.rivi.workspace.kit.models.DriveRole

class DriveKindsTest {
    private fun kind(type: String, name: String = "file", folder: Boolean = false) = DriveFileKind.classify(type, name, folder)

    @Test fun readsTheTypeFirstThenTheExtension() {
        assertEquals(DriveFileKind.Folder, kind("image/png", folder = true))
        assertEquals(DriveFileKind.Image, kind("image/heic", "IMG.HEIC"))
        assertEquals(DriveFileKind.Audio, kind("audio/mpeg"))
        assertEquals(DriveFileKind.Video, kind("video/mp4"))
        assertEquals(DriveFileKind.Pdf, kind("application/pdf"))
        assertEquals(DriveFileKind.Archive, kind("application/octet-stream", "backup.tgz"))
        assertEquals(DriveFileKind.Document, kind("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals(DriveFileKind.Sheet, kind("text/csv"))
        assertEquals(DriveFileKind.Slides, kind("application/vnd.ms-powerpoint"))
        assertEquals(DriveFileKind.Code, kind("application/octet-stream", "main.PY"))
        assertEquals(DriveFileKind.Code, kind("application/json"))
        assertEquals(DriveFileKind.Text, kind("text/plain"))
        assertEquals(DriveFileKind.File, kind("application/octet-stream", "data.bin"))
    }

    @Test fun takesTheExtensionAsTheConsoleDoes() {
        assertEquals("pdf", DriveNames.extensionOf("report.PDF"))
        assertEquals("", DriveNames.extensionOf("notes"))
        assertEquals("", DriveNames.extensionOf(".env"))
        assertEquals("", DriveNames.extensionOf("trailing."))
    }

    @Test fun writesSizesInDecimalUnits() {
        val us = Locale.US
        assertEquals("Zero KB", DriveNames.bytes(0, us))
        assertEquals("1 byte", DriveNames.bytes(1, us))
        assertEquals("999 bytes", DriveNames.bytes(999, us))
        assertEquals("1 KB", DriveNames.bytes(1234, us))
        assertEquals("999 KB", DriveNames.bytes(999_400, us))
        assertEquals("1.0 MB", DriveNames.bytes(999_600, us))
        assertEquals("12.3 MB", DriveNames.bytes(12_345_678, us))
        assertEquals("1.5 GB", DriveNames.bytes(1_500_000_000, us))
    }

    @Test fun makesNamesTheFileSystemTakes() {
        assertEquals("a_b_c", DriveNames.safe("a/b:c"))
        assertEquals("file", DriveNames.safe(" "))
        assertEquals("file", DriveNames.safe(".."))
    }

    @Test fun startsTheTrailWhereThePersonSeesIt() {
        assertEquals("My Drive / Contracts / 2026", DriveNames.trail(DriveRole.Owner, listOf("Contracts", "2026")))
        assertEquals("Shared with me", DriveNames.trail(DriveRole.Viewer, emptyList()))
        assertEquals("Shared with me / Team", DriveNames.trail(null, listOf("Team")))
    }
}
