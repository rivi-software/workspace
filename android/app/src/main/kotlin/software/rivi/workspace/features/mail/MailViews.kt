package software.rivi.workspace.features.mail

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.automirrored.outlined.ScheduleSend
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.ui.graphics.vector.ImageVector
import software.rivi.workspace.kit.models.LabelColor
import software.rivi.workspace.kit.models.LabelRef
import software.rivi.workspace.kit.models.ListRow
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadIntent

/** What the list shows: a folder of the sidebar, or a label's conversations. */
sealed interface MailView {
    data class Folder(val folder: MailFolder) : MailView

    data class Label(val label: LabelRef) : MailView

    val folderOrNull: MailFolder? get() = (this as? Folder)?.folder

    val labelOrNull: LabelRef? get() = (this as? Label)?.label

    val title: String
        get() =
            when (this) {
                is Folder -> folder.title
                is Label -> label.name
            }

    /** Drafts and Scheduled list draft rows, not conversations. */
    val listsDrafts: Boolean get() = folderOrNull == MailFolder.Drafts || folderOrNull == MailFolder.Scheduled

    /** The trash and Spam can be emptied. */
    val canEmpty: Boolean get() = folderOrNull == MailFolder.Trash || folderOrNull == MailFolder.Spam

    companion object {
        val Inbox: MailView = Folder(MailFolder.Inbox)
    }
}

/** The folders of the menu, in the sidebar's order. */
val listedFolders: List<MailFolder> = MailFolder.all

val MailFolder.title: String
    get() =
        when (this) {
            MailFolder.Inbox -> "Inbox"
            MailFolder.Starred -> "Starred"
            MailFolder.Snoozed -> "Snoozed"
            MailFolder.Sent -> "Sent"
            MailFolder.Scheduled -> "Scheduled"
            MailFolder.Drafts -> "Drafts"
            MailFolder.Archive -> "All mail"
            MailFolder.Spam -> "Spam"
            MailFolder.Trash -> "Trash"
            else -> raw
        }

val MailFolder.icon: ImageVector
    get() =
        when (this) {
            MailFolder.Inbox -> Icons.Outlined.Inbox
            MailFolder.Starred -> Icons.Outlined.StarOutline
            MailFolder.Snoozed -> Icons.Outlined.Schedule
            MailFolder.Sent -> Icons.AutoMirrored.Outlined.Send
            MailFolder.Scheduled -> Icons.AutoMirrored.Outlined.ScheduleSend
            MailFolder.Drafts -> Icons.Outlined.Description
            MailFolder.Archive -> Icons.Outlined.Archive
            MailFolder.Spam -> Icons.Outlined.Report
            MailFolder.Trash -> Icons.Outlined.Delete
            else -> Icons.Outlined.Folder
        }

val LabelColor.title: String
    get() =
        when (this) {
            LabelColor.Gray -> "Gray"
            LabelColor.Red -> "Red"
            LabelColor.Orange -> "Orange"
            LabelColor.Amber -> "Amber"
            LabelColor.Green -> "Green"
            LabelColor.Teal -> "Teal"
            LabelColor.Blue -> "Blue"
            LabelColor.Violet -> "Violet"
            LabelColor.Pink -> "Pink"
            else -> raw
        }

/**
 * What the views read of a conversation, to tell whether an action takes it out of the one on screen: the console's
 * `ViewedThread`.
 */
data class MailViewedThread(
    val folder: MailFolder,
    val snoozed: Boolean,
    val starred: Boolean,
    val sent: Boolean,
    val unread: Boolean,
    val labelIds: Set<String>,
) {
    constructor(row: ListRow) : this(
        folder = row.folder,
        snoozed = row.snoozedUntil != null,
        starred = row.starred,
        sent = row.sent,
        unread = row.unread,
        labelIds = row.labels.map { it.id }.toSet(),
    )
}

/** The console's `leavesView`: which view shows what, and what each intent does to a conversation. */
object MailViewRules {
    /**
     * Whether [action] takes [thread] out of [view] (searched with [query]), so its row can go before the list reloads.
     * A search is judged by where it looks, not by its terms.
     */
    fun leaves(thread: MailViewedThread, action: ThreadAction, view: MailView, query: String): Boolean {
        val after = after(thread, action) ?: return true
        if (query.contains("in:anywhere", ignoreCase = true)) return false
        return !shows(view, after)
    }

    /** Whether [view] lists [thread]: the console's `viewCondition`. */
    fun shows(view: MailView, thread: MailViewedThread): Boolean {
        val junk = thread.folder == MailFolder.Trash || thread.folder == MailFolder.Spam
        return when (view) {
            is MailView.Label -> view.label.id in thread.labelIds && !junk
            is MailView.Folder ->
                when (view.folder) {
                    MailFolder.Inbox -> thread.folder == MailFolder.Inbox && !thread.snoozed
                    MailFolder.Starred -> thread.starred && !junk
                    MailFolder.Snoozed -> thread.snoozed && !junk
                    MailFolder.Sent -> thread.sent && !junk
                    MailFolder.Archive -> !junk
                    MailFolder.Spam, MailFolder.Trash -> thread.folder == view.folder
                    else -> false
                }
        }
    }

    /** The conversation as the action leaves it; null once it is deleted. The console's `afterEffect`. */
    fun after(thread: MailViewedThread, action: ThreadAction): MailViewedThread? =
        when (action.intent) {
            ThreadIntent.Archive -> thread.copy(folder = MailFolder.Archive, snoozed = false)
            ThreadIntent.Trash -> thread.copy(folder = MailFolder.Trash, snoozed = false)
            ThreadIntent.Spam -> thread.copy(folder = MailFolder.Spam, snoozed = false)
            ThreadIntent.Inbox -> thread.copy(folder = MailFolder.Inbox, snoozed = false)
            ThreadIntent.Snooze -> thread.copy(folder = MailFolder.Inbox, snoozed = action.until != null)
            ThreadIntent.Unsnooze -> thread.copy(snoozed = false)
            // A muted conversation leaves the inbox; its replies stay out of it.
            ThreadIntent.Mute -> if (thread.folder == MailFolder.Inbox) thread.copy(folder = MailFolder.Archive, snoozed = false) else thread
            ThreadIntent.Star -> thread.copy(starred = true)
            ThreadIntent.Unstar -> thread.copy(starred = false)
            ThreadIntent.Read -> thread.copy(unread = false)
            ThreadIntent.Unread -> thread.copy(unread = true)
            ThreadIntent.Label -> action.labelId?.let { thread.copy(labelIds = thread.labelIds + it) } ?: thread
            ThreadIntent.Unlabel -> action.labelId?.let { thread.copy(labelIds = thread.labelIds - it) } ?: thread
            ThreadIntent.Delete -> null
            else -> thread
        }
}

/** The words for what an action did, on the undo snackbar. */
object MailIntentWords {
    fun done(intent: ThreadIntent, count: Int): String {
        val what =
            when (intent) {
                ThreadIntent.Star -> "starred"
                ThreadIntent.Unstar -> "unstarred"
                ThreadIntent.Archive -> "archived"
                ThreadIntent.Trash -> "moved to Trash"
                ThreadIntent.Spam -> "marked as spam"
                ThreadIntent.Inbox -> "moved to Inbox"
                ThreadIntent.Read -> "marked as read"
                ThreadIntent.Unread -> "marked as unread"
                ThreadIntent.Delete -> "deleted"
                ThreadIntent.Mute -> "muted"
                ThreadIntent.Unmute -> "unmuted"
                ThreadIntent.Snooze -> "snoozed"
                ThreadIntent.Unsnooze -> "unsnoozed"
                ThreadIntent.Label -> "labeled"
                ThreadIntent.Unlabel -> "unlabeled"
                else -> "changed"
            }
        return if (count == 1) "Conversation $what" else "$count conversations $what"
    }
}
