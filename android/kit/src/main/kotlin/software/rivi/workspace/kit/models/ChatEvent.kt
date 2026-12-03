package software.rivi.workspace.kit.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/** One event of the chat's stream (the AI SDK's UI message stream over server-sent events). */
public sealed class ChatEvent {
    /** The answer's message and the conversation it belongs to (a new one's id when the request named none). */
    public data class Start(val messageId: String?, val conversationId: String?) : ChatEvent()

    public data class TextStart(val id: String) : ChatEvent()

    public data class TextDelta(val id: String, val delta: String) : ChatEvent()

    public data class TextEnd(val id: String) : ChatEvent()

    public data class ToolInputStart(val callId: String, val name: String) : ChatEvent()

    public data class ToolInputAvailable(val callId: String, val name: String, val input: JsonElement) : ChatEvent()

    public data class ToolOutputAvailable(val callId: String, val output: JsonElement) : ChatEvent()

    public data object StartStep : ChatEvent()

    public data object FinishStep : ChatEvent()

    public data object Finish : ChatEvent()

    public data class Error(val message: String) : ChatEvent()

    /** An event type this app does not know; the stream goes on. */
    public data class Unknown(val type: String) : ChatEvent()

    public companion object {
        /** Reads one `data:` payload, a JSON object; throws a `SerializationException` for anything else. */
        public fun parse(json: String): ChatEvent {
            val raw = WorkspaceJson.decodeFromString(RawChatEvent.serializer(), json)
            return when (raw.type) {
                "start" -> Start(raw.messageId, raw.messageMetadata?.get("conversationId")?.stringValue)
                "text-start" -> TextStart(raw.id.orEmpty())
                "text-delta" -> TextDelta(raw.id.orEmpty(), raw.delta.orEmpty())
                "text-end" -> TextEnd(raw.id.orEmpty())
                "tool-input-start" -> ToolInputStart(raw.toolCallId.orEmpty(), raw.toolName.orEmpty())
                "tool-input-available" ->
                    ToolInputAvailable(raw.toolCallId.orEmpty(), raw.toolName.orEmpty(), raw.input ?: JsonNull)
                "tool-output-available" -> ToolOutputAvailable(raw.toolCallId.orEmpty(), raw.output ?: JsonNull)
                "start-step" -> StartStep
                "finish-step" -> FinishStep
                "finish" -> Finish
                "error" -> Error(raw.errorText ?: "The assistant could not answer.")
                else -> Unknown(raw.type)
            }
        }
    }
}

@Serializable
internal data class RawChatEvent(
    val type: String,
    val messageId: String? = null,
    val messageMetadata: JsonElement? = null,
    val id: String? = null,
    val delta: String? = null,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val input: JsonElement? = null,
    val output: JsonElement? = null,
    val errorText: String? = null,
)
