package software.rivi.workspace.kit.api.endpoints

import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.chatEvents
import software.rivi.workspace.kit.models.ChatEvent
import software.rivi.workspace.kit.models.ChatRequest
import software.rivi.workspace.kit.models.ConversationDetail
import software.rivi.workspace.kit.models.ConversationList
import software.rivi.workspace.kit.models.OKResponse

/** `GET /assistant/conversations`, newest first. */
public suspend fun WorkspaceClient.conversations(): ConversationList = get("/assistant/conversations")

/** `GET /assistant/conversations/:id`, oldest message first. */
public suspend fun WorkspaceClient.conversation(id: String): ConversationDetail =
    get("/assistant/conversations/${pathComponent(id)}")

/** `DELETE /assistant/conversations/:id`. */
public suspend fun WorkspaceClient.deleteConversation(id: String): OKResponse =
    delete("/assistant/conversations/${pathComponent(id)}")

/**
 * `POST /assistant/chat`: the answer as it comes. [conversationId] null starts a conversation; the
 * stream's `Start` event names it. [timeZone] is the device's, so "today" in a question is the
 * person's today.
 */
public fun WorkspaceClient.chat(
    conversationId: String?,
    text: String,
    timeZone: String? = ZoneId.systemDefault().id,
): Flow<ChatEvent> = chatEvents(ChatRequest(conversationId, text, timeZone))
