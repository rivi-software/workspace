package software.rivi.workspace.features.assistant

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import software.rivi.workspace.kit.models.AssistantTool
import software.rivi.workspace.kit.models.ChatEvent
import software.rivi.workspace.kit.models.MessageRole
import software.rivi.workspace.kit.models.Part
import software.rivi.workspace.kit.models.StoredMessage

/** One tool's step in an answer: running until its output arrives. */
@Immutable
data class AssistantStep(val id: String, val tool: AssistantTool, val input: JsonElement?, val running: Boolean) {
    /** One line of the input: its query, id or name, when it has one. */
    val summary: String?
        get() {
            val fields = input as? JsonObject ?: return null
            for (key in listOf("query", "id", "name")) {
                val value = fields[key] as? JsonPrimitive ?: continue
                if (value.isString && value.content.isNotEmpty()) return value.content
            }
            return null
        }
}

/** A piece of a message as the chat shows it: a run of text, or a tool's step. [key] is unique within its message. */
@Immutable
sealed interface AssistantBlock {
    val key: String

    /** [sourceId] is the stream's id for the run, which a later step may use again. */
    data class Text(override val key: String, val sourceId: String, val text: String) : AssistantBlock

    data class Step(val step: AssistantStep) : AssistantBlock {
        override val key: String get() = "step-${step.id}"
    }
}

/**
 * A message in the transcript: stored, sent from here, or the answer on its way. [silent] marks an answer that ended
 * without a word for no reason the person knows of (a model that declined), which the chat says under it.
 */
@Immutable
data class AssistantEntry(val id: String, val role: MessageRole, val blocks: List<AssistantBlock>, val silent: Boolean = false) {
    /** The text runs joined, for the person's bubble. */
    val text: String get() = blocks.filterIsInstance<AssistantBlock.Text>().joinToString("") { it.text }

    val hasText: Boolean get() = blocks.any { it is AssistantBlock.Text && it.text.isNotBlank() }

    val isUser: Boolean get() = role == MessageRole.User

    companion object {
        /** A stored message's parts; step boundaries and parts newer than this app are left out. */
        fun stored(message: StoredMessage): AssistantEntry {
            val blocks = mutableListOf<AssistantBlock>()
            message.parts.forEachIndexed { index, part ->
                when (part) {
                    is Part.Text -> blocks += AssistantBlock.Text("${message.id}-$index", "", part.text)
                    is Part.Tool -> {
                        val step = part.step
                        val id = step.toolCallId.ifEmpty { "${message.id}-$index" }
                        blocks += AssistantBlock.Step(AssistantStep(id, step.tool, step.input, running = false))
                    }
                    Part.StepStart, is Part.Other -> Unit
                }
            }
            val entry = AssistantEntry(message.id, message.role, blocks)
            // The workspace keeps an answer without words only when nothing cut it off.
            return if (entry.isUser || entry.hasText) entry else entry.copy(silent = true)
        }
    }
}

/**
 * The answer as it streams: its blocks, where the current step began, and what the stream said went wrong. Pure, so
 * a test feeds it events; [AssistantChatModel] holds one while an answer is on its way.
 */
@Immutable
data class AnswerDraft(val id: String, val blocks: List<AssistantBlock> = emptyList(), val stepStart: Int = 0, val error: String? = null) {
    val hasText: Boolean get() = blocks.any { it is AssistantBlock.Text && it.text.isNotBlank() }

    /** The draft as a transcript entry, its steps as they are. */
    val entry: AssistantEntry get() = AssistantEntry(id, MessageRole.Assistant, blocks)

    /** The draft after [event]. */
    fun apply(event: ChatEvent): AnswerDraft =
        when (event) {
            is ChatEvent.TextStart -> appendText(event.id, "")
            is ChatEvent.TextDelta -> appendText(event.id, event.delta)
            // Text ids count from zero again in each step, so a run is looked for in the current step only.
            ChatEvent.StartStep -> copy(stepStart = blocks.size)
            is ChatEvent.ToolInputStart ->
                if (indexOfStep(event.callId) >= 0) this else appendStep(event.callId, event.name, input = null)
            is ChatEvent.ToolInputAvailable -> {
                val index = indexOfStep(event.callId)
                if (index >= 0) updateStep(index) { it.copy(input = event.input) } else appendStep(event.callId, event.name, event.input)
            }
            is ChatEvent.ToolOutputAvailable -> {
                val index = indexOfStep(event.callId)
                if (index >= 0) updateStep(index) { it.copy(running = false) } else this
            }
            is ChatEvent.Error -> copy(error = event.message)
            is ChatEvent.Start, is ChatEvent.TextEnd, ChatEvent.FinishStep, ChatEvent.Finish, is ChatEvent.Unknown -> this
        }

    /**
     * The answer once its stream ended: every step done. [explained] is whether the person knows why it may have no
     * words (it failed, or they stopped it). Null when there is nothing to keep.
     */
    fun settled(explained: Boolean): AssistantEntry? {
        if (blocks.isEmpty() && explained) return null
        val done = blocks.map { block -> if (block is AssistantBlock.Step) AssistantBlock.Step(block.step.copy(running = false)) else block }
        return AssistantEntry(id, MessageRole.Assistant, done, silent = !explained && !hasText)
    }

    private fun appendText(sourceId: String, delta: String): AnswerDraft {
        var index = -1
        for (candidate in blocks.indices.reversed()) {
            if (candidate < stepStart) break
            val block = blocks[candidate]
            if (block is AssistantBlock.Text && block.sourceId == sourceId) {
                index = candidate
                break
            }
        }
        if (index < 0) return copy(blocks = blocks + AssistantBlock.Text("text-${blocks.size}", sourceId, delta))
        if (delta.isEmpty()) return this
        val block = blocks[index] as AssistantBlock.Text
        return copy(blocks = blocks.toMutableList().also { it[index] = block.copy(text = block.text + delta) })
    }

    private fun appendStep(callId: String, name: String, input: JsonElement?): AnswerDraft {
        val id = callId.ifEmpty { "$id-${blocks.size}" }
        return copy(blocks = blocks + AssistantBlock.Step(AssistantStep(id, AssistantTool(name), input, running = true)))
    }

    private fun indexOfStep(callId: String): Int =
        if (callId.isEmpty()) -1 else blocks.indexOfFirst { it is AssistantBlock.Step && it.step.id == callId }

    private fun updateStep(index: Int, change: (AssistantStep) -> AssistantStep): AnswerDraft {
        val block = blocks[index] as AssistantBlock.Step
        return copy(blocks = blocks.toMutableList().also { it[index] = AssistantBlock.Step(change(block.step)) })
    }
}
