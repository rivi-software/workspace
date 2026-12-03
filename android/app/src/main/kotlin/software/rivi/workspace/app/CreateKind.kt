package software.rivi.workspace.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AddTask
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.ui.graphics.vector.ImageVector

/** What the create button makes. */
enum class CreateKind(val title: String, val icon: ImageVector) {
    Message("New message", Icons.Outlined.Edit),
    Event("New event", Icons.Outlined.EditCalendar),
    Task("New task", Icons.Outlined.AddTask),
    Folder("New folder", Icons.Outlined.CreateNewFolder),
    Photos("Upload a photo or video", Icons.Outlined.AddPhotoAlternate),
    Files("Upload a file", Icons.Outlined.UploadFile),
    ;

    companion object {
        /** What a tap on the create button makes on each tab; a long press offers the rest. */
        fun primary(tab: AppTab): CreateKind =
            when (tab) {
                AppTab.Mail -> Message
                AppTab.Drive -> Files
                AppTab.Calendar -> Event
                AppTab.Tasks -> Task
            }

        /**
         * The menu's sections from the top down: the shown tab's, its primary first, then the rest in the order Mail's,
         * Calendar and Tasks', and Drive's.
         */
        fun sections(tab: AppTab): List<List<CreateKind>> {
            val all = listOf(listOf(Message), listOf(Event, Task), listOf(Folder, Photos, Files))
            val primary = primary(tab)
            val shown = all.indexOfFirst { primary in it }.coerceAtLeast(0)
            val first = listOf(primary) + all[shown].filter { it != primary }
            return listOf(first) + all.filterIndexed { index, _ -> index != shown }
        }
    }
}
