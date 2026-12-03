@file:UseSerializers(InstantSerializer::class)

package software.rivi.workspace.kit.models

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
public data class ConversationRef(public val id: String, public val title: String, public val updatedAt: Instant)

/** `GET /assistant/conversations`, newest first, with the opening questions. */
@Serializable
public data class ConversationList(
    public val conversations: List<ConversationRef>,
    public val suggestions: List<String>,
)

@JvmInline
@Serializable
public value class MessageRole(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val User: MessageRole = MessageRole("user")
        public val Assistant: MessageRole = MessageRole("assistant")
        private val KNOWN = setOf(User.raw, Assistant.raw)
    }
}

/** The Assistant's tools, with the line a client shows for a step of each. */
@JvmInline
@Serializable
public value class AssistantTool(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in LABELS

    override fun toString(): String = raw

    /** The step's line; a tool this app does not know gets a line without a label of its own. */
    public val stepLabel: String get() = LABELS[raw] ?: "Worked on it"

    public companion object {
        public val SearchMail: AssistantTool = AssistantTool("search_mail")
        public val ReadConversation: AssistantTool = AssistantTool("read_conversation")
        public val ReadAttachment: AssistantTool = AssistantTool("read_attachment")
        public val SearchDrive: AssistantTool = AssistantTool("search_drive")
        public val ReadFile: AssistantTool = AssistantTool("read_file")
        public val CreateDraft: AssistantTool = AssistantTool("create_draft")
        public val ListEvents: AssistantTool = AssistantTool("list_events")
        public val ListTasks: AssistantTool = AssistantTool("list_tasks")
        public val CreateTask: AssistantTool = AssistantTool("create_task")
        public val CreateEvent: AssistantTool = AssistantTool("create_event")
        public val OrganizeMail: AssistantTool = AssistantTool("organize_mail")

        private val LABELS =
            mapOf(
                SearchMail.raw to "Searched mail",
                ReadConversation.raw to "Read a conversation",
                ReadAttachment.raw to "Read an attachment",
                SearchDrive.raw to "Searched Drive",
                ReadFile.raw to "Read a file",
                CreateDraft.raw to "Prepared a draft",
                ListEvents.raw to "Read the calendar",
                ListTasks.raw to "Read the tasks",
                CreateTask.raw to "Added a task",
                CreateEvent.raw to "Added an event",
                OrganizeMail.raw to "Organized mail",
            )
    }
}

/** A tool's step in a stored message. */
public data class ToolStep(
    val tool: AssistantTool,
    val toolCallId: String,
    val state: String,
    val input: JsonElement? = null,
    val output: JsonElement? = null,
)

/**
 * A part of a stored message: text (Markdown, with links on console paths), a step boundary, a
 * tool's step, or something newer than this app.
 */
@Serializable(with = Part.Serializer::class)
public sealed class Part {
    public data class Text(val text: String) : Part()

    public data object StepStart : Part()

    public data class Tool(val step: ToolStep) : Part()

    public data class Other(val type: String) : Part()

    internal object Serializer : JsonObjectSerializer<Part>("Part") {
        private const val TOOL_PREFIX = "tool-"

        override fun toJson(value: Part): JsonObject =
            when (value) {
                is Text -> JsonObject(mapOf("type" to JsonPrimitive("text"), "text" to JsonPrimitive(value.text)))
                StepStart -> JsonObject(mapOf("type" to JsonPrimitive("step-start")))
                is Tool -> {
                    val step = value.step
                    val fields =
                        linkedMapOf<String, JsonElement>(
                            "type" to JsonPrimitive(TOOL_PREFIX + step.tool.raw),
                            "toolCallId" to JsonPrimitive(step.toolCallId),
                            "state" to JsonPrimitive(step.state),
                        )
                    step.input?.let { fields["input"] = it }
                    step.output?.let { fields["output"] = it }
                    JsonObject(fields)
                }
                is Other -> JsonObject(mapOf("type" to JsonPrimitive(value.type)))
            }

        override fun fromJson(json: JsonObject): Part {
            val type = json.string("type") ?: throw SerializationException("A part without its type")
            return when {
                type == "text" -> Text(json.string("text") ?: throw SerializationException("A text part without text"))
                type == "step-start" -> StepStart
                type.startsWith(TOOL_PREFIX) ->
                    Tool(
                        ToolStep(
                            tool = AssistantTool(type.removePrefix(TOOL_PREFIX)),
                            toolCallId = json.string("toolCallId").orEmpty(),
                            state = json.string("state").orEmpty(),
                            input = json["input"],
                            output = json["output"],
                        ),
                    )
                else -> Other(type)
            }
        }
    }
}

@Serializable
public data class StoredMessage(public val id: String, public val role: MessageRole, public val parts: List<Part>) {
    /** The text parts joined, for a list's preview. */
    public val text: String get() = parts.filterIsInstance<Part.Text>().joinToString("") { it.text }
}

/** `GET /assistant/conversations/:id`, oldest message first. */
@Serializable
public data class ConversationDetail(public val conversation: ConversationRef, public val messages: List<StoredMessage>)

/**
 * `POST /assistant/chat`: `conversationId` is written as `null` to start a new conversation.
 * `timeZone`, the device's IANA zone, says what "today" and "14:00" mean in the question; left
 * out when null, and the workspace reads UTC.
 */
@Serializable(with = ChatRequest.Serializer::class)
public data class ChatRequest(
    public val conversationId: String?,
    public val text: String,
    public val timeZone: String? = null,
) {
    internal object Serializer : JsonObjectSerializer<ChatRequest>("ChatRequest") {
        override fun toJson(value: ChatRequest): JsonObject {
            val part = JsonObject(mapOf("type" to JsonPrimitive("text"), "text" to JsonPrimitive(value.text)))
            val message = JsonObject(mapOf("role" to JsonPrimitive("user"), "parts" to JsonArray(listOf(part))))
            val fields = linkedMapOf("conversationId" to value.conversationId.orJsonNull(), "message" to message)
            value.timeZone?.let { fields["timeZone"] = JsonPrimitive(it) }
            return JsonObject(fields)
        }

        override fun fromJson(json: JsonObject): ChatRequest {
            val parts = (json["message"] as? JsonObject)?.get("parts") as? JsonArray
            val text = parts?.mapNotNull { (it as? JsonObject)?.string("text") }?.joinToString("").orEmpty()
            return ChatRequest(json.string("conversationId"), text, json.string("timeZone"))
        }
    }
}
