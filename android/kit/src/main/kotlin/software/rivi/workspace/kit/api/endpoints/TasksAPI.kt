package software.rivi.workspace.kit.api.endpoints

import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.models.DoneRequest
import software.rivi.workspace.kit.models.FromIssueRequest
import software.rivi.workspace.kit.models.GitHubIssue
import software.rivi.workspace.kit.models.OKResponse
import software.rivi.workspace.kit.models.TaskInput
import software.rivi.workspace.kit.models.TaskLinkResult
import software.rivi.workspace.kit.models.TaskResult
import software.rivi.workspace.kit.models.TaskRow
import software.rivi.workspace.kit.models.TaskStatus
import software.rivi.workspace.kit.models.TasksData

/** `GET /tasks?view=open|done`. */
public suspend fun WorkspaceClient.tasks(view: TaskStatus = TaskStatus.Open): TasksData =
    get("/tasks", listOf("view" to view.raw))

/** `POST /tasks`. */
public suspend fun WorkspaceClient.createTask(input: TaskInput): TaskRow =
    post<TaskInput, TaskResult>("/tasks", body = input).task

/** `PUT /tasks/:id`, each field optional. */
public suspend fun WorkspaceClient.updateTask(id: String, input: TaskInput): TaskRow =
    put<TaskInput, TaskResult>("/tasks/${pathComponent(id)}", body = input).task

/** `DELETE /tasks/:id`. */
public suspend fun WorkspaceClient.deleteTask(id: String): OKResponse = delete("/tasks/${pathComponent(id)}")

/**
 * `POST /tasks/:id/done`: marks the task done, or open again with `done = false`. A task made
 * from an issue closes or reopens the issue first; when GitHub refuses, the workspace's words come
 * back as `ApiError.Server` and the task stays as it was.
 */
public suspend fun WorkspaceClient.setTaskDone(id: String, done: Boolean): TaskRow =
    post<DoneRequest, TaskResult>("/tasks/${pathComponent(id)}/done", body = DoneRequest(done)).task

/** `POST /tasks/from-issue`: a task from one of the person's GitHub issues. */
public suspend fun WorkspaceClient.taskFromIssue(issue: GitHubIssue): TaskLinkResult =
    post("/tasks/from-issue", body = FromIssueRequest(issue.repo, issue.number))
