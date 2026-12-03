package software.rivi.workspace.features.calendar

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import software.rivi.workspace.StubTransport
import software.rivi.workspace.features.tasks.TaskEditorModel
import software.rivi.workspace.kit.models.DayKey

@OptIn(ExperimentalCoroutinesApi::class)
class EditorModelsTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private val event = """{"id":"ev_9","owner":{"id":"u_1","name":"Ada"},"mine":true,"title":"Review","description":"","location":"",""" +
        """"startsAt":"2026-12-10T09:00:00.000Z","endsAt":"2026-12-10T10:00:00.000Z","allDay":false,"timeZone":"Europe/Amsterdam",""" +
        """"repeat":"none","repeatUntil":null,"attendees":[],"myStatus":null,"updatedAt":"2026-12-03T08:00:00.000Z"}"""

    @Test fun savesANewEventAndSaysSo() {
        val transport = StubTransport { StubTransport.Answer(body = """{"ok":true,"event":$event}""") }
        val model = EventEditorModel(androidx.lifecycle.SavedStateHandle(), ZoneId.of("Europe/Amsterdam"))
        model.begin(null, DayKey("2026-12-10"), now = Instant.parse("2026-12-03T08:20:00Z"))
        model.update { it.copy(title = "Review") }
        var after = false
        runBlocking { model.save(PlannerSamples.client(transport)) { after = true }?.join() }
        assertTrue(after)
        assertEquals("ev_9", (model.outcome as EventEditorModel.Outcome.Saved).event.id)
        assertEquals("POST", transport.requests.single().method)
        assertFalse(model.busy)
        model.reset()
        assertNull(model.draft)
    }

    @Test fun keepsTheDraftAndTheServersWordsWhenASaveFails() {
        val transport = StubTransport { StubTransport.Answer(status = 400, body = """{"ok":false,"error":"An event lasts 31 days at most."}""") }
        val model = EventEditorModel(androidx.lifecycle.SavedStateHandle(), ZoneId.of("Europe/Amsterdam"))
        model.begin(PlannerSamples.event("ev_1", "Offsite", "2026-11-10T00:00:00Z", "2026-11-13T00:00:00Z", allDay = true), null)
        runBlocking { model.save(PlannerSamples.client(transport))?.join() }
        assertEquals("An event lasts 31 days at most.", model.error)
        assertNull(model.outcome)
        assertEquals("Offsite", model.draft?.title)
        assertEquals("PUT", transport.requests.single().method)
    }

    @Test fun refusesAnEventWithoutATitleBeforeAsking() {
        val transport = StubTransport { StubTransport.Answer() }
        val model = EventEditorModel(androidx.lifecycle.SavedStateHandle(), ZoneId.of("Europe/Amsterdam"))
        model.begin(null, DayKey("2026-12-10"))
        assertNull("Nothing to wait for", model.save(PlannerSamples.client(transport)))
        assertEquals("Give the event a title.", model.error)
        assertTrue(transport.requests.isEmpty())
    }

    @Test fun deletesATaskThenReadsTheListAgain() {
        val transport = StubTransport { StubTransport.Answer(body = """{"ok":true}""") }
        val model = TaskEditorModel(androidx.lifecycle.SavedStateHandle())
        model.begin(PlannerSamples.task("tk_1", "Ship", "2026-12-10"))
        var reread = false
        runBlocking { model.delete(PlannerSamples.client(transport)) { reread = true }?.join() }
        assertTrue(model.finished)
        assertTrue(reread)
        assertEquals("DELETE", transport.requests.single().method)
    }

    @Test fun editorsBringBackWhatWasTypedAfterTheProcessEnded() {
        val zone = ZoneId.of("Europe/Amsterdam")
        val eventState = androidx.lifecycle.SavedStateHandle()
        EventEditorModel(eventState, zone).apply {
            begin(null, DayKey("2026-12-10"), Instant.parse("2026-12-03T08:00:00Z"))
            update { it.copy(title = "Demo", invitees = setOf("usr_sam")) }
        }
        val event = EventEditorModel(eventState, zone).apply { begin(null, DayKey("2026-12-11")) }
        assertEquals("Demo", event.draft?.title)
        assertEquals(setOf("usr_sam"), event.draft?.invitees)
        assertEquals(10, event.draft?.start?.dayOfMonth)
        event.reset()
        assertNull(eventState.get<ArrayList<String>>("eventDraft"))

        val taskState = androidx.lifecycle.SavedStateHandle()
        TaskEditorModel(taskState).apply {
            begin(null)
            update { it.copy(title = "Call", hasDue = true) }
        }
        val task = TaskEditorModel(taskState).apply { begin(null) }
        assertEquals("Call", task.draft?.title)
        assertEquals(true, task.draft?.hasDue)
    }
}
