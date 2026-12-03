package software.rivi.workspace.features.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import software.rivi.workspace.kit.models.DriveView

val DriveFileKind.icon: ImageVector
    get() =
        when (this) {
            DriveFileKind.Folder -> Icons.Rounded.Folder
            DriveFileKind.Image -> Icons.Outlined.Image
            DriveFileKind.Audio -> Icons.Outlined.GraphicEq
            DriveFileKind.Video -> Icons.Outlined.Movie
            DriveFileKind.Pdf -> Icons.Outlined.PictureAsPdf
            DriveFileKind.Text -> Icons.AutoMirrored.Outlined.Article
            DriveFileKind.Code -> Icons.Outlined.Code
            DriveFileKind.Archive -> Icons.Outlined.FolderZip
            DriveFileKind.Document -> Icons.Outlined.Description
            DriveFileKind.Sheet -> Icons.Outlined.TableChart
            DriveFileKind.Slides -> Icons.Outlined.Slideshow
            DriveFileKind.File -> Icons.AutoMirrored.Outlined.InsertDriveFile
        }

/** A hue per kind from the label palette, as the console's listing; folders carry the accent, plain files stay quiet. */
val DriveFileKind.tint: Color
    @Composable @ReadOnlyComposable
    get() =
        when (this) {
            DriveFileKind.Folder -> Theme.colors.accent
            DriveFileKind.Image -> Theme.label("violet")
            DriveFileKind.Audio -> Theme.label("pink")
            DriveFileKind.Video -> Theme.label("orange")
            DriveFileKind.Pdf -> Theme.colors.red
            DriveFileKind.Text, DriveFileKind.Archive, DriveFileKind.File -> Theme.colors.subtle
            DriveFileKind.Code -> Theme.label("teal")
            DriveFileKind.Document -> Theme.label("blue")
            DriveFileKind.Sheet -> Theme.label("green")
            DriveFileKind.Slides -> Theme.colors.amber
        }

/** The soft fill of the kind's tile, from the same palette as its tint. */
val DriveFileKind.fill: Color
    @Composable @ReadOnlyComposable
    get() =
        when (this) {
            DriveFileKind.Folder -> Theme.colors.accentSoft
            DriveFileKind.Image -> Theme.labelSoft("violet")
            DriveFileKind.Audio -> Theme.labelSoft("pink")
            DriveFileKind.Video -> Theme.labelSoft("orange")
            DriveFileKind.Pdf -> Theme.colors.redSoft
            DriveFileKind.Text, DriveFileKind.Archive, DriveFileKind.File -> Theme.labelSoft("gray")
            DriveFileKind.Code -> Theme.labelSoft("teal")
            DriveFileKind.Document -> Theme.labelSoft("blue")
            DriveFileKind.Sheet -> Theme.labelSoft("green")
            DriveFileKind.Slides -> Theme.colors.amberSoft
        }

val DriveView.icon: ImageVector
    get() =
        when (this) {
            DriveView.Shared -> Icons.Outlined.People
            DriveView.Recent -> Icons.Outlined.AccessTime
            DriveView.Starred -> Icons.Outlined.StarOutline
            DriveView.Trash -> Icons.Outlined.Delete
            else -> Icons.Outlined.Folder
        }

/**
 * A node's kind as a symbol on its soft tile, rounded as the mark's tile, so a listing reads by kind before it reads by
 * name. It grows with the font scale, as the iPhone app's scaled tile, up to twice its side.
 */
@Composable
fun DriveKindTile(kind: DriveFileKind, modifier: Modifier = Modifier, side: Dp = 40.dp) {
    DriveTile(kind.icon, kind.tint, kind.fill, modifier, side)
}

@Composable
fun DriveTile(icon: ImageVector, tint: Color, fill: Color, modifier: Modifier = Modifier, side: Dp = 40.dp) {
    val scaled = side * LocalDensity.current.fontScale.coerceIn(1f, 2f)
    Box(
        modifier.size(scaled).background(fill, RoundedCornerShape(Theme.tileCorner(scaled))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(scaled * 0.5f))
    }
}
