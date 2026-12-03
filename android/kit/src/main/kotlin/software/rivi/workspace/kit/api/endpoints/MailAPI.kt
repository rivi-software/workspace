package software.rivi.workspace.kit.api.endpoints

// Every Mail call takes `box`: the id of a shared group inbox the person is in (`Me.mailboxes`),
// whose mail it then reads and changes; null for the person's own mailbox. The workspace answers
// `404` for a box the person is not in.

import software.rivi.workspace.kit.api.ApiError
import software.rivi.workspace.kit.api.DownloadedFile
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.models.Address
import software.rivi.workspace.kit.models.Attachment
import software.rivi.workspace.kit.models.ComposeData
import software.rivi.workspace.kit.models.ComposeSource
import software.rivi.workspace.kit.models.ContactsResponse
import software.rivi.workspace.kit.models.CountResponse
import software.rivi.workspace.kit.models.DraftRequest
import software.rivi.workspace.kit.models.DraftResult
import software.rivi.workspace.kit.models.LabelRef
import software.rivi.workspace.kit.models.LabelResult
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.NewLabel
import software.rivi.workspace.kit.models.OKResponse
import software.rivi.workspace.kit.models.ReadAllRequest
import software.rivi.workspace.kit.models.SendRequest
import software.rivi.workspace.kit.models.SendResult
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadActionResult
import software.rivi.workspace.kit.models.ThreadDetail
import software.rivi.workspace.kit.models.ThreadList
import software.rivi.workspace.kit.models.UndoRequest
import java.net.URI
import java.net.URISyntaxException

/**
 * `GET /mail/threads`: a folder's page, a label's conversations (`folder` is then ignored), or a
 * search in the search box's language (`from:`, `to:`, `subject:`, `has:attachment`,
 * `is:unread`, `in:anywhere`, `label:`, `before:`, `after:`).
 */
public suspend fun WorkspaceClient.threads(
    folder: MailFolder? = null,
    label: String? = null,
    q: String? = null,
    page: Int? = null,
    pageSize: Int? = null,
    box: String? = null,
): ThreadList =
    get(
        "/mail/threads",
        listOf(
            "folder" to folder?.raw,
            "label" to label,
            "q" to q,
            "page" to page?.toString(),
            "pageSize" to pageSize?.toString(),
            "box" to box,
        ),
    )

/** `GET /mail/threads/:id`; opening reads it unless [keepUnread]. */
public suspend fun WorkspaceClient.thread(id: String, keepUnread: Boolean = false, box: String? = null): ThreadDetail =
    get("/mail/threads/${pathComponent(id)}", listOf("keepUnread" to (if (keepUnread) "1" else null), "box" to box))

/** `POST /mail/threads/actions`. */
public suspend fun WorkspaceClient.act(action: ThreadAction, box: String? = null): ThreadActionResult =
    post("/mail/threads/actions", listOf("box" to box), action)

/** `POST /mail/undo` with the `undo` an action answered. */
public suspend fun WorkspaceClient.undo(undo: String, box: String? = null): OKResponse =
    post("/mail/undo", listOf("box" to box), UndoRequest(undo))

/** `POST /mail/read-all`. */
public suspend fun WorkspaceClient.readAll(list: ReadAllRequest, box: String? = null): OKResponse =
    post("/mail/read-all", listOf("box" to box), list)

/** `POST /mail/folders/:folder/empty`, for `trash` or `spam`. */
public suspend fun WorkspaceClient.empty(folder: MailFolder, box: String? = null): CountResponse =
    post("/mail/folders/${pathComponent(folder.raw)}/empty", listOf("box" to box))

/** `GET /mail/compose`: what a composer starts from. */
public suspend fun WorkspaceClient.compose(source: ComposeSource = ComposeSource.Blank, box: String? = null): ComposeData {
    val query: List<Pair<String, String?>> =
        when (source) {
            ComposeSource.Blank -> emptyList()
            is ComposeSource.Reply -> listOf("reply" to source.messageId, "mode" to source.mode.raw)
            is ComposeSource.Draft -> listOf("draft" to source.id)
            is ComposeSource.To -> listOf("to" to source.address)
        }
    return get("/mail/compose", query + ("box" to box))
}

/** `POST /mail/send`. */
public suspend fun WorkspaceClient.send(message: SendRequest, box: String? = null): SendResult =
    post("/mail/send", listOf("box" to box), message)

/** `POST /mail/drafts`. */
public suspend fun WorkspaceClient.saveDraft(draft: DraftRequest, box: String? = null): DraftResult =
    post("/mail/drafts", listOf("box" to box), draft)

/** `DELETE /mail/drafts/:id`. */
public suspend fun WorkspaceClient.deleteDraft(id: String, box: String? = null): OKResponse =
    delete("/mail/drafts/${pathComponent(id)}", listOf("box" to box))

/** `GET /mail/contacts?q=`: at most 8, most used first. */
public suspend fun WorkspaceClient.contacts(q: String, box: String? = null): List<Address> =
    get<ContactsResponse>("/mail/contacts", listOf("q" to q, "box" to box)).contacts

/** `POST /mail/labels`. */
public suspend fun WorkspaceClient.createLabel(label: NewLabel, box: String? = null): LabelRef =
    post<NewLabel, LabelResult>("/mail/labels", listOf("box" to box), label).label

/** An attachment's bytes through its signed link, as a download when [asAttachment]. */
public suspend fun WorkspaceClient.download(attachment: Attachment, asAttachment: Boolean = false): DownloadedFile {
    val resolved = resolve(attachment.url) ?: throw ApiError.BadResponse(0)
    if (!asAttachment) return download(resolved)
    val withoutFragment = resolved.toString().substringBefore('#')
    val separator = if (resolved.rawQuery == null) "?" else "&"
    val url =
        try {
            URI("$withoutFragment${separator}download=1")
        } catch (_: URISyntaxException) {
            throw ApiError.BadResponse(0)
        }
    return download(url)
}
