package software.rivi.workspace.kit

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.kit.models.ChatRequest
import software.rivi.workspace.kit.models.ComposeMode
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.DraftRequest
import software.rivi.workspace.kit.models.DueDay
import software.rivi.workspace.kit.models.EventInput
import software.rivi.workspace.kit.models.MoveRequest
import software.rivi.workspace.kit.models.NewFolder
import software.rivi.workspace.kit.models.NewLabel
import software.rivi.workspace.kit.models.ReadAllRequest
import software.rivi.workspace.kit.models.SendRequest
import software.rivi.workspace.kit.models.TaskInput
import software.rivi.workspace.kit.models.TaskPriority
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadIntent
import software.rivi.workspace.kit.models.WorkspaceJson

/** What each request body writes: `null` where the contract wants it, nothing for every other null. */
class EncodingTests {
    private inline fun <reified T> json(value: T): String = WorkspaceJson.encodeToString(value)

    @Test fun taskInputWritesNullOnlyToClearTheDueDay() {
        assertEquals("""{"title":"A"}""", json(TaskInput(title = "A")))
        assertEquals("""{"dueOn":null}""", json(TaskInput(dueOn = DueDay.Cleared)))
        assertEquals(
            """{"dueOn":"2026-11-07","priority":"low"}""",
            json(TaskInput(dueOn = DueDay.On(DayKey("2026-11-07")), priority = TaskPriority.Low)),
        )
    }

    @Test fun writesNullForTheRootAndANewConversation() {
        assertEquals("""{"parentId":null,"name":"A"}""", json(NewFolder(null, "A")))
        assertEquals("""{"parentId":"dn_1","name":"A"}""", json(NewFolder("dn_1", "A")))
        assertEquals("""{"ids":["dn_1","dn_2"],"targetId":null}""", json(MoveRequest(listOf("dn_1", "dn_2"), null)))
        assertEquals(
            """{"conversationId":null,"message":{"role":"user","parts":[{"type":"text","text":"Hi"}]}}""",
            json(ChatRequest(null, "Hi")),
        )
        assertEquals(
            """{"conversationId":"ac_1","message":{"role":"user","parts":[{"type":"text","text":"Hi"}]},"timeZone":"Europe/Amsterdam"}""",
            json(ChatRequest("ac_1", "Hi", "Europe/Amsterdam")),
        )
    }

    @Test fun leavesEveryOtherNullOut() {
        val snooze = Instant.ofEpochSecond(1_800_000_000)
        val action = json(ThreadAction(listOf("th_1"), ThreadIntent.Snooze, until = snooze))
        assertEquals("""{"ids":["th_1"],"intent":"snooze","until":"2027-01-15T08:00:00.000Z"}""", action)
        assertFalse(action.contains("labelId"))
        assertEquals("{}", json(ReadAllRequest()))
        assertEquals("""{"name":"Ops"}""", json(NewLabel("Ops")))
        val send = json(SendRequest(from = "ada@acme.com", to = "bob@acme.com", subject = "Hi", text = "Hello"))
        // Defaults are written, nulls are not.
        assertEquals("""{"from":"ada@acme.com","to":"bob@acme.com","cc":"","bcc":"","subject":"Hi","text":"Hello"}""", send)
        val draft = json(DraftRequest(mode = ComposeMode.New, from = "a", to = "", subject = "", text = ""))
        assertFalse(draft.contains("null"))
        assertTrue(draft.contains(""""mode":"new""""))
        val event =
            json(
                EventInput(
                    title = "Standup",
                    startsAt = snooze,
                    endsAt = snooze.plusSeconds(900),
                    timeZone = null,
                ),
            )
        assertEquals(
            """{"title":"Standup","startsAt":"2027-01-15T08:00:00.000Z","endsAt":"2027-01-15T08:15:00.000Z","allDay":false}""",
            event,
        )
    }
}
