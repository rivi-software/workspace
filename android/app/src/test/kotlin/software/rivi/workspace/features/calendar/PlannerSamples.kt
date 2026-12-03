package software.rivi.workspace.features.calendar

import java.net.URI
import java.time.Instant
import software.rivi.workspace.StubTransport
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.MemoryTokenStore
import software.rivi.workspace.kit.models.AttendeeStatus
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventOccurrence
import software.rivi.workspace.kit.models.EventRepeat
import software.rivi.workspace.kit.models.EventView
import software.rivi.workspace.kit.models.Person
import software.rivi.workspace.kit.models.TaskPriority
import software.rivi.workspace.kit.models.TaskRow
import software.rivi.workspace.kit.models.TaskStatus

/** Events, tasks and a signed-in client for the planners' tests. */
object PlannerSamples {
    private val ada = Person("u_1", "Ada")
    private val created = Instant.parse("2026-11-01T08:00:00Z")

    fun event(id: String, title: String, start: String, end: String, allDay: Boolean = false, repeat: EventRepeat = EventRepeat.None) =
        EventView(
            id = id,
            owner = ada,
            mine = true,
            title = title,
            description = "",
            location = "",
            startsAt = Instant.parse(start),
            endsAt = Instant.parse(end),
            allDay = allDay,
            timeZone = "Europe/Amsterdam",
            repeat = repeat,
            attendees = emptyList(),
            myStatus = null as AttendeeStatus?,
            updatedAt = created,
        )

    fun occurrence(id: String, title: String, start: String, end: String, allDay: Boolean = false) =
        EventOccurrence(event(id, title, start, end, allDay), "$id:$start", Instant.parse(start), Instant.parse(end))

    fun task(
        id: String,
        title: String,
        due: String?,
        priority: TaskPriority = TaskPriority.Normal,
        status: TaskStatus = TaskStatus.Open,
        created: Instant = this.created,
    ) = TaskRow(
        id = id,
        title = title,
        notes = "",
        status = status,
        priority = priority,
        dueOn = due?.let(::DayKey),
        updatedAt = created,
        createdAt = created,
    )

    fun client(transport: StubTransport): WorkspaceClient {
        val server = URI("https://workspace.test")
        return WorkspaceClient(server, MemoryTokenStore(), transport).apply {
            setCredentials(Credentials("ses_1", server, "ada@acme.com"))
        }
    }

    const val TASK_JSON =
        """{"id":"tk_1","title":"Ship the app","notes":"","status":"open","priority":"high","dueOn":"2026-11-10",""" +
            """"completedAt":null,"github":null,"updatedAt":"2026-11-06T08:00:00.000Z","createdAt":"2026-11-05T08:00:00.000Z"}"""

    fun month(from: String, to: String, events: String = "", tasks: String = "") =
        """{"from":"$from","to":"$to","events":[$events],"tasks":[$tasks],"colleagues":[]}"""

    const val STANDUP_JSON =
        """{"id":"ev_1","owner":{"id":"u_1","name":"Ada"},"mine":true,"title":"Standup","description":"","location":"",""" +
            """"startsAt":"2026-11-03T09:00:00.000Z","endsAt":"2026-11-03T09:15:00.000Z","allDay":false,"timeZone":"Europe/Amsterdam",""" +
            """"repeat":"none","repeatUntil":null,"attendees":[],"myStatus":null,"updatedAt":"2026-11-01T08:00:00.000Z",""" +
            """"key":"ev_1:2026-11-03","start":"2026-11-03T09:00:00.000Z","end":"2026-11-03T09:15:00.000Z"}"""
}
