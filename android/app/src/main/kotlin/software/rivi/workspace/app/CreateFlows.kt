package software.rivi.workspace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import software.rivi.workspace.features.calendar.NewEventHost
import software.rivi.workspace.features.drive.DriveAddHost
import software.rivi.workspace.features.mail.NewMessageHost
import software.rivi.workspace.features.tasks.NewTaskHost
import software.rivi.workspace.kit.models.DayKey

/** What Drive's create flows add. */
enum class DriveAddKind { Folder, Photos, Files }

/** A new folder or an upload, and the folder it goes to: "" for My Drive. */
data class DriveAddRequest(val kind: DriveAddKind, val folderId: String)

/** What the create button asked for: what to make, and where. */
data class CreateRequest(
    val kind: CreateKind,
    /** The Drive folder a new folder or an upload goes to, "" for My Drive. */
    val driveFolderId: String = "",
    /** The day a new event starts on, null for today. */
    val day: DayKey? = null,
)

/**
 * Between the create buttons on the tabs and [CreateFlows]: the request, and where it lands when its tab is on show:
 * the Drive folder the person may write to and the day Calendar has selected. The tabs tell it as they show (Drive's
 * listing sets [driveFolderId], Calendar sets [calendarDay]); from another tab a folder or an upload goes to My Drive
 * and an event to today. Read it through `LocalCreateCenter.current`.
 */
@Stable
class CreateCenter {
    /** The last request, until [CreateFlows] has opened and closed it. */
    var request: CreateRequest? by mutableStateOf(null)
        private set

    /** The folder the Drive listing on show adds to, "" for My Drive; null when it takes nothing. */
    var driveFolderId: String? by mutableStateOf(null)

    /** The day Calendar has selected, for a new event. */
    var calendarDay: DayKey? by mutableStateOf(null)

    fun create(kind: CreateKind, from: AppTab) {
        request =
            CreateRequest(
                kind = kind,
                driveFolderId = if (from == AppTab.Drive) driveFolderId.orEmpty() else "",
                day = if (from == AppTab.Calendar) calendarDay else null,
            )
    }

    fun close() {
        request = null
    }

    /** Puts back a request a rotation interrupted. */
    internal fun restore(request: CreateRequest) {
        this.request = request
    }
}

/**
 * Opens what the create button asked for, over whichever tab is on show: each feature's host (in its own package)
 * presents itself as it likes, a sheet, a dialog or the system's picker, and calls back once with whether it made
 * something. What was made reaches the lists that show it through [ChangeSignal]. A new message comes from the mailbox
 * Mail shows, as in the console.
 */
@Composable
fun CreateFlows(center: CreateCenter, app: AppModel) {
    val request = center.request ?: return
    fun closed(signal: ChangeSignal): (Boolean) -> Unit = { made ->
        center.close()
        if (made) signal.bump()
    }
    when (request.kind) {
        CreateKind.Message -> NewMessageHost(box = app.box, onClose = closed(ChangeSignal.mail))
        CreateKind.Event -> NewEventHost(day = request.day, onClose = closed(ChangeSignal.planner))
        CreateKind.Task -> NewTaskHost(onClose = closed(ChangeSignal.planner))
        CreateKind.Folder, CreateKind.Photos, CreateKind.Files -> {
            val kind =
                when (request.kind) {
                    CreateKind.Folder -> DriveAddKind.Folder
                    CreateKind.Photos -> DriveAddKind.Photos
                    else -> DriveAddKind.Files
                }
            DriveAddHost(DriveAddRequest(kind, request.driveFolderId)) { added ->
                center.close()
                if (added) {
                    ChangeSignal.drive.bump()
                    // The storage in use moved.
                    app.refreshMe()
                }
            }
        }
    }
}
