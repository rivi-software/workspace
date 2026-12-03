package software.rivi.workspace.kit.notifications

import java.time.Instant
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.Iso8601

/**
 * Where a tapped notification opens the app, read from its extras: the new-mail push the Worker
 * sends (`kind` `mail` with its `threadId`, `app/lib/mail/notify.server.ts`), or one of the
 * reminders the app schedules itself ([ReminderPlan]).
 */
public sealed interface NotificationRoute {
    /** A conversation in Mail. */
    public data class Mail(val threadId: String) : NotificationRoute

    /** An event in Calendar, on the day it is shown on; [start] picks the occurrence of a repeat. */
    public data class Event(val id: String, val day: DayKey, val start: Instant?) : NotificationRoute

    /** The tasks due on a day. */
    public data class Tasks(val day: DayKey) : NotificationRoute

    /** The keys a reminder carries for [from]. */
    public val userInfo: Map<String, String>
        get() =
            when (this) {
                is Mail -> mapOf("kind" to "mail", "threadId" to threadId)
                is Event ->
                    buildMap {
                        put("kind", "event")
                        put("eventId", id)
                        put("day", day.value)
                        start?.let { put("start", it.toString()) }
                    }
                is Tasks -> mapOf("kind" to "tasks", "day" to day.value)
            }

    public companion object {
        /** The route a notification's keys name, or null for one the app does not know. */
        public fun from(userInfo: Map<String, String>): NotificationRoute? =
            when (userInfo["kind"]) {
                "mail" -> userInfo["threadId"]?.takeIf { it.isNotEmpty() }?.let(::Mail)
                "event" -> {
                    val id = userInfo["eventId"]
                    val day = userInfo["day"]
                    if (id == null || day == null) null else Event(id, DayKey(day), userInfo["start"]?.let(Iso8601::date))
                }
                "tasks" -> userInfo["day"]?.let { Tasks(DayKey(it)) }
                else -> null
            }

        /** The string keys among a notification's extras, which may hold anything. */
        public fun fromAny(userInfo: Map<*, *>): NotificationRoute? =
            from(
                buildMap {
                    for ((key, value) in userInfo) {
                        if (key is String && value is String) put(key, value)
                    }
                },
            )
    }
}
