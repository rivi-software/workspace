package software.rivi.workspace.kit.models

import kotlinx.serialization.Serializable

@JvmInline
@Serializable
public value class Role(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Admin: Role = Role("admin")
        public val Member: Role = Role("member")
        private val KNOWN = setOf(Admin.raw, Member.raw)
    }
}

@Serializable
public data class MeUser(
    public val id: String,
    public val name: String,
    public val email: String,
    public val role: Role,
)

/**
 * The sidebar's counts: unread in the inbox and Spam, snoozed, drafts, scheduled, and unread per
 * label by its id.
 */
@Serializable
public data class FolderCounts(
    public val inboxUnread: Int = 0,
    public val spamUnread: Int = 0,
    public val snoozed: Int = 0,
    public val drafts: Int = 0,
    public val scheduled: Int = 0,
    public val labels: Map<String, Int> = emptyMap(),
)

@Serializable
public data class MailPreferences(
    /** The console's layout name; the contract does not enumerate it. */
    public val layout: String,
    public val undoSendSeconds: Int,
    public val pageSize: Int,
)

/** `GET /me`: the person, their counts, labels, preferences and colleagues. */
@Serializable
public data class Me(
    public val user: MeUser,
    public val appName: String,
    public val counts: FolderCounts,
    public val labels: List<LabelRef>,
    /** The shared group inboxes the person is in, by name; Mail opens one with `box`. */
    public val mailboxes: List<SharedMailbox>,
    public val preferences: MailPreferences,
    /** Drive bytes in use. */
    public val driveUsed: Long,
    public val github: GitHubConnection,
    public val colleagues: List<Colleague>,
    /** Whether the workspace's AI is on (`AI_FEATURES`): off, the Assistant is neither shown nor answered. */
    public val assistant: AssistantAvailability,
    /** The Assistant's opening questions, none while it is off. */
    public val suggestions: List<String>,
)

/**
 * A shared group inbox: one mailbox every member of the group reads and answers in Mail, with its
 * own counts and labels. Every Mail request takes its `id` as `box`.
 */
@Serializable
public data class SharedMailbox(
    public val id: String,
    public val name: String,
    public val email: String,
    public val counts: FolderCounts,
    public val labels: List<LabelRef>,
)

@Serializable
public data class GitHubConnection(public val connected: Boolean)

@Serializable
public data class AssistantAvailability(public val enabled: Boolean)
