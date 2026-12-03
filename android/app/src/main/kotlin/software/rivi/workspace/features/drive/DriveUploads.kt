package software.rivi.workspace.features.drive

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.kit.api.WorkspaceClient

/**
 * The uploads in flight, one queue for the activity, so an upload started from the create button goes on while the
 * person browses elsewhere, and a listing shows the ones bound for its folder. It lives as long as the app's own model
 * (the activity's view models), past the add flow that started it and past a rotation. Two go up at a time, so twenty
 * large photos never hold twenty files in memory at once.
 */
class DriveUploads(application: Application) : AndroidViewModel(application) {
    @Immutable
    data class Item(
        val id: String,
        val name: String,
        val folderId: String,
        val size: Long,
        /** Whether it is sending yet, or waiting for its turn. */
        val started: Boolean = false,
        /** 0 to 1 as the parts go up; null while a whole file goes in one request. */
        val progress: Float? = null,
        val error: String? = null,
    )

    /** What a retry needs: the pick, and who to tell when it lands. */
    private class Entry(val pick: DrivePick, val client: WorkspaceClient, val finished: () -> Unit)

    var items: List<Item> by mutableStateOf(emptyList())
        private set

    private val entries = mutableMapOf<String, Entry>()
    private val jobs = mutableMapOf<String, Job>()
    private val gate = Semaphore(2)

    fun items(folderId: String): List<Item> = items.filter { it.folderId == folderId }

    /** Starts one upload per pick; [finished] runs after each that lands. */
    fun start(picks: List<DrivePick>, folderId: String, client: WorkspaceClient, finished: () -> Unit) {
        for (pick in picks) {
            val id = UUID.randomUUID().toString()
            entries[id] = Entry(pick, client, finished)
            items = items + Item(id, pick.name, folderId, pick.size)
            run(id, folderId)
        }
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        forget(id)
    }

    /** Drops a failed upload's row. */
    fun dismiss(id: String) {
        forget(id)
    }

    /** Sends a failed upload again, from the start. */
    fun retry(id: String) {
        val item = items.firstOrNull { it.id == id } ?: return
        if (item.error == null || jobs.containsKey(id)) return
        update(id) { it.copy(error = null, progress = null, started = false) }
        run(id, item.folderId)
    }

    private fun run(id: String, folderId: String) {
        val entry = entries[id] ?: return
        val source = entry.pick.source(getApplication<Application>().contentResolver)
        jobs[id] =
            viewModelScope.launch {
                try {
                    gate.withPermit {
                        update(id) { it.copy(started = true) }
                        DriveUploadSender.send(source, folderId, entry.client) { fraction ->
                            update(id) { it.copy(progress = fraction) }
                        }
                    }
                    forget(id)
                    entry.finished()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    update(id) { it.copy(error = failureMessage(error) ?: "The upload failed.", progress = null) }
                } finally {
                    if (jobs[id] == coroutineContext[Job]) jobs.remove(id)
                }
            }
    }

    private fun forget(id: String) {
        entries.remove(id)
        items = items.filterNot { it.id == id }
    }

    private fun update(id: String, change: (Item) -> Item) {
        items = items.map { if (it.id == id) change(it) else it }
    }

    companion object {
        /** The activity's one queue, wherever it is asked for: a Drive screen, or the add flow over another tab. */
        @Composable
        fun current(): DriveUploads {
            val activity = checkNotNull(LocalActivity.current as? ComponentActivity) { "Drive's uploads need the activity" }
            return viewModel(viewModelStoreOwner = activity)
        }
    }
}
