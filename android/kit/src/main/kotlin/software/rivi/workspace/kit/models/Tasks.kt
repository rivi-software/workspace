@file:UseSerializers(InstantSerializer::class)

package software.rivi.workspace.kit.models

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@JvmInline
@Serializable
public value class TaskStatus(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Open: TaskStatus = TaskStatus("open")
        public val Done: TaskStatus = TaskStatus("done")
        private val KNOWN = setOf(Open.raw, Done.raw)
    }
}

@JvmInline
@Serializable
public value class TaskPriority(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Low: TaskPriority = TaskPriority("low")
        public val Normal: TaskPriority = TaskPriority("normal")
        public val High: TaskPriority = TaskPriority("high")
        public val all: List<TaskPriority> = listOf(Low, Normal, High)
        private val KNOWN = all.map { it.raw }.toSet()
    }
}

@JvmInline
@Serializable
public value class IssueState(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Open: IssueState = IssueState("open")
        public val Closed: IssueState = IssueState("closed")
        private val KNOWN = setOf(Open.raw, Closed.raw)
    }
}

/** The GitHub issue a task was made from, as the task last saw it. */
@Serializable
public data class TaskIssue(
    /** `owner/name`. */
    public val repo: String,
    public val number: Int,
    public val url: String,
    public val title: String? = null,
    public val state: IssueState? = null,
    public val syncedAt: Instant? = null,
)

@Serializable
public data class TaskRow(
    public val id: String,
    public val title: String,
    public val notes: String,
    public val status: TaskStatus,
    public val priority: TaskPriority,
    public val dueOn: DayKey? = null,
    public val completedAt: Instant? = null,
    public val github: TaskIssue? = null,
    public val updatedAt: Instant,
    public val createdAt: Instant,
) {
    public val isDone: Boolean get() = status == TaskStatus.Done
}

/** An open GitHub issue assigned to the person, which a task can be made from. */
@Serializable
public data class GitHubIssue(
    /** `owner/name`. */
    public val repo: String,
    public val number: Int,
    public val title: String,
    public val url: String,
    public val state: IssueState,
    public val updatedAt: Instant,
    public val labels: List<String>,
) {
    public val id: String get() = "$repo#$number"
}

/** `GET /tasks?view=open|done`. */
@Serializable
public data class TasksData(
    public val view: TaskStatus,
    public val tasks: List<TaskRow>,
    public val github: TasksGitHub,
)

/**
 * The person's GitHub connection (Settings → Tasks in the console) and the open issues assigned
 * to them; `issues` is null while GitHub is not connected or does not answer.
 */
@Serializable
public data class TasksGitHub(public val connected: Boolean, public val issues: List<GitHubIssue>? = null)

/** A task's due day in a request: left as it is, cleared (`null`), or set to a day. */
public sealed interface DueDay {
    public data object Unchanged : DueDay

    public data object Cleared : DueDay

    public data class On(val day: DayKey) : DueDay
}

/** `POST /tasks` and `PUT /tasks/:id`: every field optional, a null one left out of the body. */
@Serializable(with = TaskInput.Serializer::class)
public data class TaskInput(
    public val title: String? = null,
    public val notes: String? = null,
    public val dueOn: DueDay = DueDay.Unchanged,
    public val priority: TaskPriority? = null,
) {
    internal object Serializer : JsonObjectSerializer<TaskInput>("TaskInput") {
        override fun toJson(value: TaskInput): JsonObject {
            val fields = linkedMapOf<String, JsonElement>()
            value.title?.let { fields["title"] = JsonPrimitive(it) }
            value.notes?.let { fields["notes"] = JsonPrimitive(it) }
            when (val due = value.dueOn) {
                DueDay.Unchanged -> Unit
                DueDay.Cleared -> fields["dueOn"] = JsonNull
                is DueDay.On -> fields["dueOn"] = JsonPrimitive(due.day.value)
            }
            value.priority?.let { fields["priority"] = JsonPrimitive(it.raw) }
            return JsonObject(fields)
        }

        override fun fromJson(json: JsonObject): TaskInput =
            TaskInput(
                title = json.string("title"),
                notes = json.string("notes"),
                dueOn =
                    when {
                        !json.containsKey("dueOn") -> DueDay.Unchanged
                        json["dueOn"] is JsonNull -> DueDay.Cleared
                        else -> json.string("dueOn")?.let { DueDay.On(DayKey(it)) } ?: DueDay.Unchanged
                    },
                priority = json.string("priority")?.let(::TaskPriority),
            )
    }
}

@Serializable
public data class TaskResult(public val ok: Boolean, public val task: TaskRow)

/** `POST /tasks/from-issue`: `existed` when the task was already there. */
@Serializable
public data class TaskLinkResult(public val ok: Boolean, public val task: TaskRow, public val existed: Boolean)

@Serializable
internal data class DoneRequest(val done: Boolean)

@Serializable
internal data class FromIssueRequest(val repo: String, val number: Int)
