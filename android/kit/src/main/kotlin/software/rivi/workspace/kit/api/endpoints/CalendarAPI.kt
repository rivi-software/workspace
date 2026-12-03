package software.rivi.workspace.kit.api.endpoints

import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.models.AttendeeStatus
import software.rivi.workspace.kit.models.CalendarData
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventInput
import software.rivi.workspace.kit.models.EventResult
import software.rivi.workspace.kit.models.EventView
import software.rivi.workspace.kit.models.OKResponse
import software.rivi.workspace.kit.models.RespondRequest

/**
 * `GET /calendar?from&to`: [to] excluded, at most 64 days. Ask a day of leeway each side of what
 * is shown, since the reader's zone moves a UTC day.
 */
public suspend fun WorkspaceClient.calendar(from: DayKey, to: DayKey): CalendarData =
    get("/calendar", listOf("from" to from.value, "to" to to.value))

/** `POST /calendar/events`. */
public suspend fun WorkspaceClient.createEvent(input: EventInput): EventView =
    post<EventInput, EventResult>("/calendar/events", body = input).event

/** `PUT /calendar/events/:id`. */
public suspend fun WorkspaceClient.updateEvent(id: String, input: EventInput): EventView =
    put<EventInput, EventResult>("/calendar/events/${pathComponent(id)}", body = input).event

/** `DELETE /calendar/events/:id`. */
public suspend fun WorkspaceClient.deleteEvent(id: String): OKResponse = delete("/calendar/events/${pathComponent(id)}")

/** `POST /calendar/events/:id/respond` with `accepted` or `declined`. */
public suspend fun WorkspaceClient.respond(eventId: String, status: AttendeeStatus): EventView =
    post<RespondRequest, EventResult>("/calendar/events/${pathComponent(eventId)}/respond", body = RespondRequest(status)).event
