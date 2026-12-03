package software.rivi.workspace.features.drive

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.deleteForever
import software.rivi.workspace.kit.api.endpoints.downloadFile
import software.rivi.workspace.kit.api.endpoints.move
import software.rivi.workspace.kit.api.endpoints.node
import software.rivi.workspace.kit.api.endpoints.rename
import software.rivi.workspace.kit.api.endpoints.restore
import software.rivi.workspace.kit.api.endpoints.star
import software.rivi.workspace.kit.api.endpoints.trash
import software.rivi.workspace.kit.models.DrivePreview
import software.rivi.workspace.kit.models.DriveRow
import software.rivi.workspace.kit.models.NodeDetails

/** A file's page: its details, the file itself once downloaded, and the changes to it. */
class DriveNodeModel(val nodeId: String) : ViewModel() {
    var details: LoadState<NodeDetails> by mutableStateOf(LoadState.Idle)
        private set

    var file: LoadState<DriveLocalFile> by mutableStateOf(LoadState.Idle)
        private set

    /** How far the download is, 0 to 1, while the answer says its length. */
    var progress: Float? by mutableStateOf(null)
        private set

    /** The image, once an image's file is here. */
    var image: ImageBitmap? by mutableStateOf(null)
        private set

    var refreshing: Boolean by mutableStateOf(false)
        private set

    var actionError: String? by mutableStateOf(null)

    /** Set once the node left this page's reach (trashed, restored, deleted): the screen goes back. */
    var left: Boolean by mutableStateOf(false)
        private set

    private var downloading: Deferred<DriveLocalFile?>? = null

    val node: DriveRow? get() = details.value?.node

    /** Whether to download as soon as the details are in: a file that can be shown, up to [AUTO_DOWNLOAD_LIMIT]. */
    val downloadsOnItsOwn: Boolean
        get() {
            val details = details.value ?: return false
            return details.preview != null && details.node.size <= AUTO_DOWNLOAD_LIMIT
        }

    /** The first load, then the file when it downloads on its own. */
    fun start(client: WorkspaceClient, context: Context) {
        if (details != LoadState.Idle) return
        viewModelScope.launch {
            load(client)
            if (downloadsOnItsOwn) download(client, context)
        }
    }

    fun refresh(client: WorkspaceClient) {
        viewModelScope.launch {
            refreshing = true
            try {
                load(client)
            } finally {
                refreshing = false
            }
        }
    }

    suspend fun load(client: WorkspaceClient) {
        details = details.begin()
        details =
            try {
                details.finish(client.node(nodeId))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                details.fail(error)
            }
    }

    /** The file under its name, downloaded once (a second ask joins the first); null when it failed (its words show). */
    suspend fun download(client: WorkspaceClient, context: Context): DriveLocalFile? {
        file.value?.let { return it }
        val node = node ?: return null
        val running = downloading ?: viewModelScope.async { fetch(client, context.applicationContext, node) }.also { downloading = it }
        return running.await()
    }

    private suspend fun fetch(client: WorkspaceClient, context: Context, node: DriveRow): DriveLocalFile? {
        file = file.begin()
        progress = null
        var shown = -1
        return try {
            val download =
                client.downloadFile(nodeId, directory = DriveFiles.downloads(context)) { written, total ->
                    val fraction = total?.takeIf { it > 0 }?.let { written.toFloat() / it } ?: return@downloadFile
                    // A step per percent, so the page is not redrawn for every chunk.
                    val percent = (fraction * 100).roundToInt()
                    if (percent != shown) {
                        shown = percent
                        progress = fraction.coerceIn(0f, 1f)
                    }
                }
            val kept = DriveFiles.keep(context, download, nodeId, node.name)
            if (details.value?.preview == DrivePreview.Image) image = decode(kept)
            file = file.finish(kept)
            kept
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            file = file.fail(error)
            null
        } finally {
            downloading = null
            progress = null
        }
    }

    /** The image scaled down to what a phone screen shows, so a large photo never fills the memory. */
    private suspend fun decode(file: DriveLocalFile): ImageBitmap? =
        withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= MAX_IMAGE_SIDE || bounds.outHeight / (sample * 2) >= MAX_IMAGE_SIDE) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }

    // Changes, in the model's scope so leaving the page never stops one halfway

    fun launch(work: suspend DriveNodeModel.() -> Unit) {
        viewModelScope.launch { work() }
    }

    suspend fun setStar(on: Boolean, client: WorkspaceClient) {
        change {
            client.star(listOf(nodeId), on)
            update { it.copy(node = it.node.copy(starred = on)) }
        }
    }

    suspend fun rename(name: String, client: WorkspaceClient) {
        change {
            val row = client.rename(nodeId, name)
            update { it.copy(node = row) }
            // A kept download carries the old name: it follows, or the next download takes the new.
            file.value?.let { kept ->
                file =
                    try {
                        LoadState.Loaded(DriveFiles.rename(kept, name))
                    } catch (_: Exception) {
                        LoadState.Idle
                    }
            }
        }
    }

    suspend fun move(targetId: String?, client: WorkspaceClient) {
        change {
            client.move(listOf(nodeId), targetId)
            details = details.finish(client.node(nodeId))
        }
    }

    suspend fun trash(client: WorkspaceClient) {
        change {
            client.trash(listOf(nodeId))
            left = true
        }
    }

    suspend fun restore(client: WorkspaceClient) {
        change {
            client.restore(listOf(nodeId))
            left = true
        }
    }

    suspend fun deleteForever(client: WorkspaceClient) {
        change {
            client.deleteForever(listOf(nodeId))
            left = true
        }
    }

    private fun update(edit: (NodeDetails) -> NodeDetails) {
        val current = details.value ?: return
        details = details.finish(edit(current))
    }

    private suspend fun change(work: suspend () -> Unit) {
        actionError = null
        try {
            work()
            ChangeSignal.drive.bump()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            actionError = failureMessage(error)
        }
    }

    companion object {
        /** A file this size or smaller downloads on its own when it can be shown; a larger one waits for a tap. */
        const val AUTO_DOWNLOAD_LIMIT: Long = 16L * 1024 * 1024

        private const val MAX_IMAGE_SIDE = 2048
    }
}
