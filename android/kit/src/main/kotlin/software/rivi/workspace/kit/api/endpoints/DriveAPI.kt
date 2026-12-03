package software.rivi.workspace.kit.api.endpoints

import java.io.File
import software.rivi.workspace.kit.api.DownloadedFile
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.models.CountResponse
import software.rivi.workspace.kit.models.DriveListing
import software.rivi.workspace.kit.models.DriveRow
import software.rivi.workspace.kit.models.DriveSort
import software.rivi.workspace.kit.models.DriveView
import software.rivi.workspace.kit.models.IdsRequest
import software.rivi.workspace.kit.models.MoveRequest
import software.rivi.workspace.kit.models.NewFolder
import software.rivi.workspace.kit.models.NodeDetails
import software.rivi.workspace.kit.models.NodeResult
import software.rivi.workspace.kit.models.OKResponse
import software.rivi.workspace.kit.models.RenameRequest
import software.rivi.workspace.kit.models.SortDirection
import software.rivi.workspace.kit.models.StarRequest
import software.rivi.workspace.kit.models.UploadIntent
import software.rivi.workspace.kit.models.UploadPartResult
import software.rivi.workspace.kit.models.UploadStart
import software.rivi.workspace.kit.models.UploadedPart

/** The largest file [upload] sends whole; a larger one goes in parts ([startUpload]). */
public const val SINGLE_UPLOAD_LIMIT: Long = 32L * 1024 * 1024

/** `GET /drive`: a folder by id, else a view (`mine` by default), or a search by name with [q]. */
public suspend fun WorkspaceClient.drive(
    folder: String? = null,
    view: DriveView? = null,
    q: String? = null,
    sort: DriveSort? = null,
    direction: SortDirection? = null,
): DriveListing =
    get(
        "/drive",
        listOf("folder" to folder, "view" to view?.raw, "q" to q, "sort" to sort?.raw, "dir" to direction?.raw),
    )

/** `GET /drive/nodes/:id`. */
public suspend fun WorkspaceClient.node(id: String): NodeDetails = get("/drive/nodes/${pathComponent(id)}")

/** `GET /drive/files/:id`, the bytes to a temporary file; [asAttachment] adds `download=1`. */
public suspend fun WorkspaceClient.downloadFile(
    id: String,
    asAttachment: Boolean = false,
    directory: File? = null,
    onProgress: ((written: Long, total: Long?) -> Unit)? = null,
): DownloadedFile =
    download("/drive/files/${pathComponent(id)}", listOf("download" to (if (asAttachment) "1" else null)), directory, onProgress)

/** `PUT /drive/upload?folder&name` with the whole file as the body (at most 32 MB, [SINGLE_UPLOAD_LIMIT]). */
public suspend fun WorkspaceClient.upload(data: ByteArray, folder: String, name: String, contentType: String): DriveRow =
    put<NodeResult>("/drive/upload", listOf("folder" to folder, "name" to name), data, contentType).node

/** `POST /drive/upload` with `intent: "start"`, for a larger file in parts. */
public suspend fun WorkspaceClient.startUpload(folder: String, name: String, size: Long, type: String): UploadStart =
    post("/drive/upload", body = UploadIntent("start", folder = folder, name = name, size = size, type = type))

/** `PUT /drive/upload?id&part`, one part (`partSize` bytes, the last one smaller). */
public suspend fun WorkspaceClient.uploadPart(id: String, part: Int, data: ByteArray): UploadedPart =
    put<UploadPartResult>("/drive/upload", listOf("id" to id, "part" to part.toString()), data, "application/octet-stream").part

/** `POST /drive/upload` with `intent: "finish"`. */
public suspend fun WorkspaceClient.finishUpload(id: String, parts: List<UploadedPart>): DriveRow =
    post<UploadIntent, NodeResult>("/drive/upload", body = UploadIntent("finish", id = id, parts = parts)).node

/** `POST /drive/upload` with `intent: "abort"`. */
public suspend fun WorkspaceClient.abortUpload(id: String): OKResponse =
    post("/drive/upload", body = UploadIntent("abort", id = id))

/** `POST /drive/folders`; [parentId] null for the root. */
public suspend fun WorkspaceClient.createFolder(parentId: String?, name: String): DriveRow =
    post<NewFolder, NodeResult>("/drive/folders", body = NewFolder(parentId, name)).node

/** `POST /drive/nodes/:id/rename`. */
public suspend fun WorkspaceClient.rename(id: String, name: String): DriveRow =
    post<RenameRequest, NodeResult>("/drive/nodes/${pathComponent(id)}/rename", body = RenameRequest(name)).node

/** `POST /drive/nodes/star`. */
public suspend fun WorkspaceClient.star(ids: List<String>, on: Boolean): Int =
    post<StarRequest, CountResponse>("/drive/nodes/star", body = StarRequest(ids, on)).count

/** `POST /drive/nodes/trash`. */
public suspend fun WorkspaceClient.trash(ids: List<String>): Int =
    post<IdsRequest, CountResponse>("/drive/nodes/trash", body = IdsRequest(ids)).count

/** `POST /drive/nodes/restore`. */
public suspend fun WorkspaceClient.restore(ids: List<String>): Int =
    post<IdsRequest, CountResponse>("/drive/nodes/restore", body = IdsRequest(ids)).count

/** `POST /drive/nodes/delete`: for good, from the trash. */
public suspend fun WorkspaceClient.deleteForever(ids: List<String>): Int =
    post<IdsRequest, CountResponse>("/drive/nodes/delete", body = IdsRequest(ids)).count

/** `POST /drive/nodes/move`; [targetId] null for the root. */
public suspend fun WorkspaceClient.move(ids: List<String>, targetId: String?): Int =
    post<MoveRequest, CountResponse>("/drive/nodes/move", body = MoveRequest(ids, targetId)).count

/** `POST /drive/trash/empty`. */
public suspend fun WorkspaceClient.emptyDriveTrash(): Int = post<CountResponse>("/drive/trash/empty").count
