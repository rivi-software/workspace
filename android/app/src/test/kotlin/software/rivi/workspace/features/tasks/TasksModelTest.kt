package software.rivi.workspace.features.tasks

import androidx.lifecycle.SavedStateHandle
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.StubTransport
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.features.calendar.PlannerSamples
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.GitHubIssue
import software.rivi.workspace.kit.models.IssueState
import software.rivi.workspace.kit.api.endpoints.createTask
import software.rivi.workspace.kit.api.endpoints.updateTask
import software.rivi.workspace.kit.models.TaskPriority
import software.rivi.workspace.kit.models.TaskRow
import software.rivi.workspace.kit.models.TaskStatus

class TasksModelTest {
    private fun tasks(view: String, tasks: String = "", github: String = """{"connected":false,"issues":null}""") =
        """{"view":"$view","tasks":[$tasks],"github":$github}"""

    @Test fun groupsOpenTasksAsTheIphoneDoes() {
        val today = DayKey("2026-12-03")
        val groups =
            TasksModel.group(
                listOf(
                    PlannerSamples.task("none", "Someday", null),
                    PlannerSamples.task("late", "Late", "2026-12-01"),
                    PlannerSamples.task("later", "Later", "2026-12-20"),
                    PlannerSamples.task("now-low", "Now, low", "2026-12-03", TaskPriority.Low),
                    PlannerSamples.task("now-high", "Now, high", "2026-12-03", TaskPriority.High),
                ),
                today,
            )
        assertEquals(
            listOf(TasksModel.Bucket.Overdue, TasksModel.Bucket.Today, TasksModel.Bucket.Upcoming, TasksModel.Bucket.NoDate),
            groups.map { it.bucket },
        )
        assertEquals(listOf("now-high", "now-low"), groups[1].tasks.map { it.id })
        assertTrue("An empty group is left out", TasksModel.group(listOf(PlannerSamples.task("a", "A", null)), today).size == 1)
    }

    @Test fun loadsTheShownViewAndForgetsTheOtherAfterAChange() =
        runTest {
            val transport =
                StubTransport { request ->
                    when {
                        request.url.path.endsWith("/done") -> StubTransport.Answer(body = """{"ok":true,"task":${PlannerSamples.TASK_JSON}}""")
                        request.url.rawQuery == "view=done" -> StubTransport.Answer(body = tasks("done"))
                        else -> StubTransport.Answer(body = tasks("open", PlannerSamples.TASK_JSON))
                    }
                }
            val client = PlannerSamples.client(transport)
            val model = TasksModel(SavedStateHandle())
            model.load(client)
            assertEquals(listOf("tk_1"), model.open.value?.tasks?.map { it.id })
            model.show(TaskStatus.Done)
            assertEquals(LoadState.Idle, model.current)
            model.load(client)
            model.show(TaskStatus.Open)
            val task = model.task("tk_1") ?: error("The task is loaded")
            model.setDone(client, task, done = true)
            assertNull(model.actionError)
            assertEquals("The done view is read again when shown", LoadState.Idle, model.done)
            assertEquals(listOf("view=open", "view=done", null, "view=open"), transport.requests.map { it.url.rawQuery })
        }

    @Test fun keepsTheTaskOpenWhenGitHubRefuses() =
        runTest {
            val transport =
                StubTransport { request ->
                    if (request.url.path.endsWith("/done")) {
                        StubTransport.Answer(status = 502, body = """{"ok":false,"error":"GitHub refused to close the issue."}""")
                    } else {
                        StubTransport.Answer(body = tasks("open", PlannerSamples.TASK_JSON))
                    }
                }
            val client = PlannerSamples.client(transport)
            val model = TasksModel(SavedStateHandle())
            model.load(client)
            model.setDone(client, model.task("tk_1") ?: error("loaded"), done = true)
            assertEquals("GitHub refused to close the issue.", model.actionError)
            assertEquals(TaskStatus.Open, model.task("tk_1")?.status)
            assertEquals(2, transport.requests.size)
        }

    @Test fun addsAnIssueAndSaysSo() =
        runTest {
            val transport =
                StubTransport { request ->
                    if (request.url.path.endsWith("/from-issue")) {
                        StubTransport.Answer(body = """{"ok":true,"task":${PlannerSamples.TASK_JSON},"existed":true}""")
                    } else {
                        StubTransport.Answer(body = tasks("open"))
                    }
                }
            val model = TasksModel(SavedStateHandle())
            val issue = GitHubIssue("acme/app", 14, "Cannot sign in", "https://github.com/acme/app/issues/14", IssueState.Open, Instant.EPOCH, emptyList())
            model.addIssue(PlannerSamples.client(transport), issue)
            assertEquals("Already a task", model.toast)
            assertEquals(1, model.toastCount)
            assertEquals("Already a task", model.takeToast())
            assertNull("Shown once", model.takeToast())
            assertEquals("""{"repo":"acme/app","number":14}""", transport.requests.first().body?.decodeToString())
        }

    @Test fun clearsADueDayWithAnExplicitNull() =
        runTest {
            val transport = StubTransport { StubTransport.Answer(body = """{"ok":true,"task":${PlannerSamples.TASK_JSON}}""") }
            val existing = PlannerSamples.task("tk_1", "Ship", "2026-11-10")
            val cleared = TaskDraft.of(existing).copy(hasDue = false)
            assertEquals("""{"title":"Ship","notes":"","dueOn":null,"priority":"normal"}""", body(transport, cleared, existing))
            val neverHadOne = TaskDraft.of(PlannerSamples.task("tk_2", "Tidy", null))
            assertEquals("""{"title":"Tidy","notes":"","priority":"normal"}""", body(transport, neverHadOne, null))
            val moved = cleared.copy(hasDue = true, due = LocalDate.of(2026, 12, 24), priority = TaskPriority.High)
            assertEquals("""{"title":"Ship","notes":"","dueOn":"2026-12-24","priority":"high"}""", body(transport, moved, existing))
        }

    @Test fun showsAnUnknownPriorityAsNormal() {
        assertEquals(TaskPriority.Normal, TaskDraft.knownPriority(TaskPriority("urgent")))
        assertEquals(TaskPriority.Low, TaskDraft.knownPriority(TaskPriority.Low))
    }

    @Test fun keepsTheViewForTheNextProcess() {
        val saved = SavedStateHandle()
        TasksModel(saved).show(TaskStatus.Done)
        assertEquals(TaskStatus.Done, TasksModel(saved).view)
    }

    private suspend fun body(transport: StubTransport, draft: TaskDraft, existing: TaskRow?): String? {
        val client = PlannerSamples.client(transport)
        val input = draft.input(existing)
        if (existing != null) {
            client.updateTask(existing.id, input)
        } else {
            client.createTask(input)
        }
        return transport.requests.last().body?.decodeToString()
    }
}
