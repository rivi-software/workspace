package software.rivi.workspace.features.mail

import java.time.Instant
import software.rivi.workspace.kit.models.LabelRef
import software.rivi.workspace.kit.models.ListRow
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.ThreadIntent
import software.rivi.workspace.kit.models.ThreadView

/** What the menus read of one conversation, or of a selection taken together. */
data class MailThreadFacts(
    val ids: List<String>,
    val folder: MailFolder,
    val starred: Boolean,
    val unread: Boolean,
    val muted: Boolean,
    val snoozed: Boolean,
    val labelIds: Set<String>,
) {
    companion object {
        fun of(row: ListRow): MailThreadFacts =
            MailThreadFacts(
                ids = listOf(row.id),
                folder = row.folder,
                starred = row.starred,
                unread = row.unread,
                muted = row.muted,
                snoozed = row.snoozedUntil != null,
                labelIds = row.labels.map { it.id }.toSet(),
            )

        fun of(thread: ThreadView, labels: List<LabelRef>): MailThreadFacts =
            MailThreadFacts(
                ids = listOf(thread.id),
                folder = thread.folder,
                starred = thread.starred,
                unread = thread.unreadCount > 0,
                muted = thread.muted,
                snoozed = thread.snoozedUntil != null,
                labelIds = labels.map { it.id }.toSet(),
            )

        /**
         * A selection: starred, muted and snoozed when every row is, unread when any is, the folder they share or
         * [fallback], the labels they all carry.
         */
        fun of(rows: List<ListRow>, fallback: MailFolder): MailThreadFacts {
            val folders = rows.map { it.folder }.toSet()
            val shared = rows.map { row -> row.labels.map { it.id }.toSet() }.reduceOrNull { a, b -> a intersect b }
            return MailThreadFacts(
                ids = rows.map { it.id },
                folder = folders.singleOrNull() ?: fallback,
                starred = rows.isNotEmpty() && rows.all { it.starred },
                unread = rows.any { it.unread },
                muted = rows.isNotEmpty() && rows.all { it.muted },
                snoozed = rows.isNotEmpty() && rows.all { it.snoozedUntil != null },
                labelIds = shared.orEmpty(),
            )
        }
    }
}

/** What a menu asks for: an action on the server, or a sheet or a question first. */
sealed interface MailMenuAction {
    data class Intent(val intent: ThreadIntent, val until: Instant? = null, val labelId: String? = null) : MailMenuAction

    data object PickSnooze : MailMenuAction

    data object PickLabels : MailMenuAction

    data object DeleteForGood : MailMenuAction
}
