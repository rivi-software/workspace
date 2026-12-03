package software.rivi.workspace.features.assistant

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.kit.models.AssistantTool
import software.rivi.workspace.kit.models.ChatEvent
import software.rivi.workspace.kit.models.MessageRole
import software.rivi.workspace.kit.models.Part
import software.rivi.workspace.kit.models.StoredMessage
import software.rivi.workspace.kit.models.ToolStep

class AnswerDraftTest {
    private fun feed(vararg events: ChatEvent): AnswerDraft = events.fold(AnswerDraft("draft-1")) { draft, event -> draft.apply(event) }

    private fun texts(draft: AnswerDraft) = draft.blocks.filterIsInstance<AssistantBlock.Text>().map { it.text }

    private val query = JsonObject(mapOf("query" to JsonPrimitive("invoice")))

    @Test fun joinsDeltasOfOneRun() {
        val draft = feed(ChatEvent.Start("m", "c"), ChatEvent.TextStart("0"), ChatEvent.TextDelta("0", "Hel"), ChatEvent.TextDelta("0", "lo"), ChatEvent.TextEnd("0"))
        assertEquals(listOf("Hello"), texts(draft))
        assertTrue(draft.hasText)
    }

    @Test fun keepsTextAcrossStepsInOrderEvenWhenIdsRepeat() {
        val draft =
            feed(
                ChatEvent.StartStep,
                ChatEvent.TextStart("0"),
                ChatEvent.TextDelta("0", "Let me look."),
                ChatEvent.ToolInputStart("call_1", "search_mail"),
                ChatEvent.ToolInputAvailable("call_1", "search_mail", query),
                ChatEvent.ToolOutputAvailable("call_1", JsonObject(emptyMap())),
                ChatEvent.FinishStep,
                ChatEvent.StartStep,
                ChatEvent.TextStart("0"),
                ChatEvent.TextDelta("0", "Found it."),
                ChatEvent.FinishStep,
                ChatEvent.Finish,
            )
        assertEquals(listOf("text", "step", "text"), draft.blocks.map { if (it is AssistantBlock.Text) "text" else "step" })
        assertEquals(listOf("Let me look.", "Found it."), texts(draft))
        assertEquals(draft.blocks.size, draft.blocks.map { it.key }.toSet().size)
    }

    @Test fun aToolStepRunsWithItsInputUntilItsOutput() {
        var draft = feed(ChatEvent.ToolInputStart("call_1", "search_mail"))
        val started = (draft.blocks.single() as AssistantBlock.Step).step
        assertTrue(started.running)
        assertNull(started.summary)
        assertEquals(AssistantTool.SearchMail, started.tool)

        draft = draft.apply(ChatEvent.ToolInputAvailable("call_1", "search_mail", query))
        val withInput = (draft.blocks.single() as AssistantBlock.Step).step
        assertTrue(withInput.running)
        assertEquals("invoice", withInput.summary)

        draft = draft.apply(ChatEvent.ToolOutputAvailable("call_1", JsonNull))
        assertFalse((draft.blocks.single() as AssistantBlock.Step).step.running)
    }

    @Test fun inputWithoutItsStartMakesTheStep() {
        val draft = feed(ChatEvent.ToolInputAvailable("call_9", "read_file", JsonObject(mapOf("id" to JsonPrimitive("f_1")))))
        val step = (draft.blocks.single() as AssistantBlock.Step).step
        assertEquals("f_1", step.summary)
        assertTrue(step.running)
    }

    @Test fun anErrorMidStreamKeepsWhatCame() {
        val draft = feed(ChatEvent.TextDelta("0", "Part"), ChatEvent.Error("The model is busy."))
        assertEquals("The model is busy.", draft.error)
        val entry = draft.settled(explained = true)
        assertEquals(listOf("Part"), entry?.blocks?.map { (it as AssistantBlock.Text).text })
        assertEquals(false, entry?.silent)
    }

    @Test fun settlingStopsRunningSteps() {
        val draft = feed(ChatEvent.ToolInputStart("call_1", "search_drive"))
        val entry = draft.settled(explained = true)
        assertFalse((entry?.blocks?.single() as AssistantBlock.Step).step.running)
        assertEquals(MessageRole.Assistant, entry.role)
    }

    @Test fun anAnswerWithoutWordsIsSilentUnlessExplained() {
        assertNull(AnswerDraft("d").settled(explained = true))
        assertEquals(true, AnswerDraft("d").settled(explained = false)?.silent)
        val onlySteps = feed(ChatEvent.ToolInputStart("c", "search_mail"), ChatEvent.ToolOutputAvailable("c", JsonNull))
        assertEquals(true, onlySteps.settled(explained = false)?.silent)
        assertEquals(false, onlySteps.settled(explained = true)?.silent)
    }

    @Test fun unknownEventsChangeNothing() {
        val draft = feed(ChatEvent.TextDelta("0", "a"))
        assertEquals(draft, draft.apply(ChatEvent.Unknown("reasoning-delta")))
        assertEquals(draft, draft.apply(ChatEvent.ToolOutputAvailable("missing", JsonNull)))
    }

    @Test fun storedMessagesLeaveBoundariesOutAndMarkSilence() {
        val message =
            StoredMessage(
                "msg_1",
                MessageRole.Assistant,
                listOf(
                    Part.StepStart,
                    Part.Tool(ToolStep(AssistantTool.SearchMail, "call_1", "output-available", query, JsonNull)),
                    Part.Text("Here."),
                    Part.Other("reasoning"),
                ),
            )
        val entry = AssistantEntry.stored(message)
        assertEquals(2, entry.blocks.size)
        assertFalse(entry.silent)
        assertEquals("Here.", entry.text)
        assertTrue(AssistantEntry.stored(StoredMessage("msg_2", MessageRole.Assistant, listOf(Part.StepStart))).silent)
        assertFalse(AssistantEntry.stored(StoredMessage("msg_3", MessageRole.User, listOf(Part.Text("Hi")))).silent)
    }

    @Test fun anUnknownToolHasTheGenericLabel() {
        assertEquals("Worked on it", AssistantTool("summon_cat").stepLabel)
        assertEquals("Working on it…", AssistantTool("summon_cat").runningLabel)
        assertEquals("Searching mail…", AssistantTool.SearchMail.runningLabel)
    }
}
