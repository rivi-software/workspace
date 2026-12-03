@file:UseSerializers(InstantSerializer::class)

package software.rivi.workspace.kit.models

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

@JvmInline
@Serializable
public value class DriveKind(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Folder: DriveKind = DriveKind("folder")
        public val File: DriveKind = DriveKind("file")
        private val KNOWN = setOf(Folder.raw, File.raw)
    }
}

@JvmInline
@Serializable
public value class DriveRole(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Owner: DriveRole = DriveRole("owner")
        public val Editor: DriveRole = DriveRole("editor")
        public val Viewer: DriveRole = DriveRole("viewer")
        private val KNOWN = setOf(Owner.raw, Editor.raw, Viewer.raw)
    }
}

/** The Drive views beside a folder listing. */
@JvmInline
@Serializable
public value class DriveView(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Mine: DriveView = DriveView("mine")
        public val Shared: DriveView = DriveView("shared")
        public val Recent: DriveView = DriveView("recent")
        public val Starred: DriveView = DriveView("starred")
        public val Trash: DriveView = DriveView("trash")
        public val all: List<DriveView> = listOf(Mine, Shared, Recent, Starred, Trash)
        private val KNOWN = all.map { it.raw }.toSet()
    }
}

public enum class DriveSort(public val raw: String) {
    Name("name"),
    Updated("updated"),
    Size("size"),
}

public enum class SortDirection(public val raw: String) {
    Asc("asc"),
    Desc("desc"),
}

@JvmInline
@Serializable
public value class DrivePreview(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Image: DrivePreview = DrivePreview("image")
        public val Audio: DrivePreview = DrivePreview("audio")
        public val Video: DrivePreview = DrivePreview("video")
        public val Pdf: DrivePreview = DrivePreview("pdf")
        public val Text: DrivePreview = DrivePreview("text")
        public val Code: DrivePreview = DrivePreview("code")
        private val KNOWN = listOf(Image, Audio, Video, Pdf, Text, Code).map { it.raw }.toSet()
    }
}

@Serializable
public data class DriveRow(
    public val id: String,
    public val kind: DriveKind,
    public val name: String,
    public val contentType: String,
    public val size: Long,
    public val updatedAt: Instant,
    public val createdAt: Instant,
    public val trashedAt: Instant? = null,
    public val starred: Boolean,
    public val shared: Boolean,
    public val linked: Boolean,
    public val role: DriveRole,
    public val owner: Person,
    public val parentId: String? = null,
) {
    public val isFolder: Boolean get() = kind == DriveKind.Folder
}

@Serializable
public data class FolderView(
    public val id: String,
    public val name: String,
    public val role: DriveRole,
    public val owner: Person,
    public val starred: Boolean,
    public val shared: Boolean,
    public val linked: Boolean,
)

@Serializable
public data class Crumb(public val id: String, public val name: String)

/** `GET /drive`: a folder, a view or a search. */
@Serializable
public data class DriveListing(
    public val view: DriveView,
    public val q: String? = null,
    public val folder: FolderView? = null,
    public val crumbs: List<Crumb>,
    public val rows: List<DriveRow>,
    public val canWrite: Boolean,
    /** Drive bytes in use. */
    public val used: Long,
)

@Serializable
public data class DriveShare(
    /** Null when the share is with everyone. */
    public val person: Person? = null,
    public val role: DriveRole,
)

/** `GET /drive/nodes/:id`. */
@Serializable
public data class NodeDetails(
    public val node: DriveRow,
    public val crumbs: List<Crumb>,
    public val preview: DrivePreview? = null,
    public val shares: List<DriveShare>,
)

@Serializable
public data class NodeResult(public val ok: Boolean, public val node: DriveRow)

/** `POST /drive/upload` with `intent: "start"`. */
@Serializable
public data class UploadStart(
    public val ok: Boolean,
    public val id: String,
    public val uploadId: String,
    public val partSize: Long,
)

@Serializable
public data class UploadedPart(public val partNumber: Int, public val etag: String)

@Serializable
public data class UploadPartResult(public val ok: Boolean, public val part: UploadedPart)

/** `{ parentId: string | null, name }`: `parentId` is written as `null` for the root, never left out. */
@Serializable(with = NewFolder.Serializer::class)
public data class NewFolder(public val parentId: String?, public val name: String) {
    internal object Serializer : JsonObjectSerializer<NewFolder>("NewFolder") {
        override fun toJson(value: NewFolder): JsonObject =
            JsonObject(mapOf("parentId" to value.parentId.orJsonNull(), "name" to JsonPrimitive(value.name)))

        override fun fromJson(json: JsonObject): NewFolder = NewFolder(json.string("parentId"), json.string("name").orEmpty())
    }
}

/** `{ ids, targetId: string | null }`: `targetId` is written as `null` for the root. */
@Serializable(with = MoveRequest.Serializer::class)
public data class MoveRequest(public val ids: List<String>, public val targetId: String?) {
    internal object Serializer : JsonObjectSerializer<MoveRequest>("MoveRequest") {
        override fun toJson(value: MoveRequest): JsonObject =
            JsonObject(
                mapOf(
                    "ids" to JsonArray(value.ids.map(::JsonPrimitive)),
                    "targetId" to value.targetId.orJsonNull(),
                ),
            )

        override fun fromJson(json: JsonObject): MoveRequest =
            MoveRequest(
                (json["ids"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty(),
                json.string("targetId"),
            )
    }
}

@Serializable
internal data class RenameRequest(val name: String)

@Serializable
internal data class StarRequest(val ids: List<String>, val on: Boolean)

@Serializable
internal data class UploadIntent(
    val intent: String,
    val id: String? = null,
    val folder: String? = null,
    val name: String? = null,
    val size: Long? = null,
    val type: String? = null,
    val parts: List<UploadedPart>? = null,
)
