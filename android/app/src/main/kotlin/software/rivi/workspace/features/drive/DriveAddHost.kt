package software.rivi.workspace.features.drive

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import software.rivi.workspace.app.AppModel
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.app.DriveAddKind
import software.rivi.workspace.app.DriveAddRequest
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.kit.api.endpoints.createFolder

/** As many photos and videos as the iPhone's picker takes at once. */
private const val MAX_PHOTOS = 20

/**
 * The create button's Drive items: a new folder's name, the photo picker or the file picker, adding to
 * [DriveAddRequest.folderId] ("" for My Drive). Presents itself and calls [onClose] once, with whether something was
 * added (an upload started counts); `CreateFlows` then moves `ChangeSignal.drive` and reads `/me` again. The uploads go
 * to [DriveUploads], which outlives this host, and each one that lands moves the signal again.
 */
@Composable
fun DriveAddHost(request: DriveAddRequest, onClose: (added: Boolean) -> Unit) {
    when (request.kind) {
        DriveAddKind.Folder -> NewFolderDialog(request.folderId, onClose)
        DriveAddKind.Photos, DriveAddKind.Files -> UploadPicker(request, onClose)
    }
}

@Composable
private fun NewFolderDialog(folderId: String, onClose: (Boolean) -> Unit) {
    val client = LocalWorkspaceClient.current
    val scope = rememberCoroutineScope()
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    DriveNameDialog(
        title = "New folder",
        message = "A name for the folder.",
        confirm = "Create",
        busy = busy,
        error = error,
        onDismiss = { onClose(false) },
        onConfirm = { name ->
            busy = true
            error = null
            scope.launch {
                try {
                    client.createFolder(parentId = folderId.ifEmpty { null }, name = name)
                    onClose(true)
                } catch (failure: CancellationException) {
                    throw failure
                } catch (failure: Exception) {
                    error = failureMessage(failure)
                    busy = false
                }
            }
        },
    )
}

/**
 * The system's photo picker or documents picker, launched once (a rotation while it shows brings its answer back here
 * rather than opening it again), then the uploads started for what was picked.
 */
@Composable
private fun UploadPicker(request: DriveAddRequest, onClose: (Boolean) -> Unit) {
    val client = LocalWorkspaceClient.current
    val app = LocalAppModel.current
    val context = LocalContext.current
    val uploads = DriveUploads.current()
    val scope = rememberCoroutineScope()
    val media = request.kind == DriveAddKind.Photos
    var launched by rememberSaveable { mutableStateOf(false) }
    var failure by rememberSaveable { mutableStateOf<String?>(null) }
    var started by rememberSaveable { mutableStateOf(false) }

    fun picked(uris: List<Uri>) {
        if (uris.isEmpty()) {
            onClose(false)
            return
        }
        scope.launch {
            val problems = mutableListOf<String>()
            val picks = DrivePicks.resolve(context, uris, media) { problems += it }
            if (picks.isNotEmpty()) {
                uploads.start(picks, request.folderId, client) { landed(app) }
                started = true
            }
            if (problems.isEmpty()) onClose(started) else failure = problems.joinToString("\n")
        }
    }

    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { picked(it) }
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { picked(it) }
    LaunchedEffect(Unit) {
        if (launched) return@LaunchedEffect
        launched = true
        if (media) {
            photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        } else {
            documents.launch(arrayOf("*/*"))
        }
    }
    failure?.let { words ->
        DriveFailureDialog("Nothing added", words) {
            failure = null
            onClose(started)
        }
    }
}

/** An upload landed: every listing reads again, and the storage in use moved. */
internal fun landed(app: AppModel) {
    ChangeSignal.drive.bump()
    app.refreshMe()
}
