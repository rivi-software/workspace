package software.rivi.workspace.features.drive

import java.net.URI
import software.rivi.workspace.StubTransport
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.MemoryTokenStore

/** Drive's answers as the API gives them, and a signed-in client over a stub. */
object DriveSamples {
    fun row(id: String, name: String = "plan.pdf", kind: String = "file", starred: Boolean = false, parentId: String? = null): String =
        """
        {"id":"$id","kind":"$kind","name":"$name","contentType":"${if (kind == "folder") "" else "application/pdf"}","size":4096,
         "updatedAt":"2026-11-02T10:00:00.000Z","createdAt":"2026-11-02T10:00:00.000Z","trashedAt":null,
         "starred":$starred,"shared":false,"linked":false,"role":"owner","owner":{"id":"u_1","name":"Ada"},
         "parentId":${parentId?.let { "\"$it\"" } ?: "null"}}
        """.trimIndent()

    fun listing(vararg rows: String, view: String = "mine", canWrite: Boolean = true): String =
        """{"view":"$view","q":null,"folder":null,"crumbs":[],"rows":[${rows.joinToString(",")}],"canWrite":$canWrite,"used":4096}"""

    fun client(transport: StubTransport): WorkspaceClient {
        val server = URI("https://workspace.test")
        return WorkspaceClient(server, MemoryTokenStore(Credentials("ses_token", server, "ada@example.com")), transport)
    }
}
